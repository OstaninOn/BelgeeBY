package by.belgeeby.linkbridge.car

import android.content.Context
import android.graphics.*
import android.os.SystemClock
import android.text.TextPaint
import android.text.TextUtils
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import com.andrerinas.openheadunit.App
import com.andrerinas.openheadunit.connection.CommManager
import kotlin.math.min

/** Only the current Android Auto presentation. No player, audio focus or notification access. */
internal object FtPlayback {
    private var song = ""
    private var artist = ""
    private var album = ""
    private var source = ""
    private var art: Bitmap? = null
    private var playing = false
    private var length = 0L
    private var base = 0L
    private var stamp = 0L
    private var received = false

    fun clear() {
        song = ""; artist = ""; album = ""; source = ""
        art = null; playing = false; length = 0; base = 0; stamp = 0; received = false
    }

    fun metadata(title: String, byArtist: String, record: String, duration: Long) {
        if (song.isNotBlank() && (title != song || artist != byArtist)) {
            base = 0
            stamp = SystemClock.elapsedRealtime()
        }
        song = title; artist = byArtist; album = record; length = duration
        art = null
        received = true
    }

    fun artwork(bitmap: Bitmap?) { art = bitmap }

    private fun position(now: Long): Long {
        val delta = if (playing) (now - stamp).coerceAtLeast(0L) else 0L
        return (base + delta).coerceIn(0L, if (length > 0) length else Long.MAX_VALUE)
    }

    fun status(name: String, active: Boolean, millis: Long?) {
        val now = SystemClock.elapsedRealtime()
        base = millis ?: position(now)
        stamp = now
        playing = active
        source = when {
            name.contains("yandex", true) || name.contains("яндекс", true) -> "Яндекс Музыка"
            else -> "Android Auto"
        }
        received = true
    }

    fun snapshot(): MusicReading? {
        if (!received) return null
        val now = position(SystemClock.elapsedRealtime())
        return MusicReading(song.ifBlank { "Нет трека" }, artist, album,
            if (playing) "playing" else "paused", art,
            now / 1000, length / 1000, source.ifBlank { "Android Auto" })
    }

    fun command(context: Context, action: MusicCommand): Boolean {
        val comm = App.provide(context).commManager
        if (comm.connectionState.value !is CommManager.ConnectionState.TransportStarted) return false
        val key = when (action) {
            MusicCommand.NEXT -> KeyEvent.KEYCODE_MEDIA_NEXT
            MusicCommand.PREVIOUS -> KeyEvent.KEYCODE_MEDIA_PREVIOUS
            MusicCommand.TOGGLE -> KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE
        }
        comm.sendKey(key, true, null, "ft-player")
        comm.sendKey(key, false, null, "ft-player")
        return true
    }
}

/** Drawing and hit testing share one coordinate system on both car displays. */
internal class FtPlayerView(
    context: Context,
    private val dismissPlayer: () -> Unit,
    private val gotoAuto: () -> Unit,
    private val send: (MusicCommand) -> Unit
) : View(context) {
    private val yellow = 0xffffce46.toInt()
    private val muted = 0xffb5c3d6.toInt()
    private val paint = TextPaint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private var pressedIndex = -1
    private var info: MusicReading? = null
    // Blend both layouts in the same coordinate system as the touch targets.
    private var fraction = 0f
    private var transition: android.animation.ValueAnimator? = null
    private var shrink = 0f
    private val anchor = RectF()
    private fun mix(full: Float, half: Float) = full + (half - full) * fraction
    private fun stopMotion() {
        val old = transition
        transition = null
        old?.cancel()
        shrink = 0f
        alpha = 1f
    }

    private fun motion(ms: Long, frame: (Float) -> Unit, finish: () -> Unit) {
        val animator = android.animation.ValueAnimator.ofFloat(0f,1f)
        transition = animator
        animator.duration = ms
        animator.interpolator = android.view.animation.AccelerateDecelerateInterpolator()
        animator.addUpdateListener {
            if (transition === animator) {
                frame(it.animatedValue as Float)
                invalidate()
            }
        }
        animator.addListener(object : android.animation.AnimatorListenerAdapter() {
            override fun onAnimationEnd(animation: android.animation.Animator) {
                if (transition !== animation) return
                transition = null
                frame(1f)
                finish()
                invalidate()
            }
        })
        frame(0f)
        invalidate()
        animator.start()
    }

    fun revealFrom(bounds: RectF, opening: Boolean, done: () -> Unit) {
        stopMotion()
        settle?.cancel()
        if (slideAway && !opening) {
            slideAway = false
            val start = offset
            val end = if (dockLeft) -panelWidth else width.toFloat()
            motion(150L, { t -> offset = start + (end - start)*t }, done)
            return
        }
        anchor.set(bounds)
        motion(300L, { t ->
            shrink = if (opening) 1f-t else t
            alpha = 1f - shrink*shrink
        }, {
            done()
            shrink = 0f
            alpha = 1f
        })
    }

    private fun resizePanel() {
        settle?.cancel()
        val from = fraction
        val startX = offset
        compact = !compact
        if (compact) widthRatio = 1f
        val to = if (compact) 1f else 0f
        val endX = if (compact && !dockLeft) travel else 0f
        motion(300L, { t ->
            fraction = from + (to-from)*t
            offset = startX + (endX-startX)*t
        }, { alignPanel() })
    }

    // Move the panel's own centre (also when docked), preserving the cover aspect ratio.
    private fun drawSurface(c: Canvas) {
        val w = panelWidth
        val h = height.toFloat()
        if (shrink > 0f) {
            val cx = offset + w*.5f
            val cy = h*.5f
            val small = min(anchor.width()/w,anchor.height()/h).coerceIn(.02f,1f)
            val s = 1f + (small-1f)*shrink
            c.translate((anchor.centerX()-cx)*shrink,(anchor.centerY()-cy)*shrink)
            c.scale(s,s,cx,cy)
        }
        val right = offset + w
        val radius = min(w,h)*.075f*fraction
        val leftR = radius
        val rightR = radius
        val extra = min(w,h)*.08f*shrink
        val l = leftR + extra
        val r = rightR + extra
        val path = Path()
        path.addRoundRect(RectF(offset,0f,right,h),floatArrayOf(l,l,r,r,r,r,l,l),Path.Direction.CW)
        c.clipPath(path)
        c.drawColor(0xff0d151f.toInt())
    }

    private val prefs = context.getSharedPreferences("belgee_menu_appearance", Context.MODE_PRIVATE)
    private var dockLeft = prefs.getBoolean("ft_player_left_v2", false)
    private var compact = false
    private var offset = 0f
    private val halfWidth get() = width / 2f
    private val panelWidth get() = mix(width.toFloat(),splitWidth)
    private val scaleFactor get() = min(panelWidth / 1100f,height / 760f)
    private val designWidth get() = panelWidth / scaleFactor.coerceAtLeast(.0001f)
    private val designHeight get() = height / scaleFactor.coerceAtLeast(.0001f)
    private val dx get() = offset
    private val dy get() = 0f
    private val gripPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    // The launcher passes the same logical coordinates for phone and car displays.
    private var widthRatio = 1f
    private val splitWidth get() = halfWidth * widthRatio
    private val travel get() = (width - splitWidth).coerceAtLeast(0f)
    private var resizing = false
    private var bodyTouch = false
    private var moved = false
    private var slideAway = false
    private var startRatio = 1f
    private var touchTime = 0L
    private var tapTime = -1L
    private var tapX = 0f
    private var tapY = 0f
    private val touchSlop by lazy { android.view.ViewConfiguration.get(context).scaledTouchSlop.toFloat() }
    private val handleX get() = if (dockLeft) offset + panelWidth else offset
    private val startMoving = Runnable {
        if (ownsGesture && bodyTouch && compact && !moved && isShown && transition == null) {
            tapTime = -1L
            dragging = true
            offset = (origin + lastX - downX).coerceIn(0f, travel)
            invalidate()
        }
    }

    private fun drawHandle(canvas: Canvas) {
        if (fraction <= 0f || shrink > 0f) return
        val s = min(height*.017f, panelWidth*.025f)
        val x = handleX + (if (dockLeft) -1f else 1f) * s*1.12f
        val y = height*.5f
        val length = height * (if (resizing) .125f else .10f)
        gripPaint.style = Paint.Style.STROKE
        gripPaint.strokeWidth = s * 1.36f
        gripPaint.color = Color.BLACK
        gripPaint.alpha = (85f*fraction).toInt()
        canvas.drawLine(x,y-length,x,y+length,gripPaint)
        gripPaint.strokeWidth = s
        gripPaint.color = if (resizing) yellow else Color.WHITE
        gripPaint.alpha = (235f*fraction).toInt()
        canvas.drawLine(x,y-length,x,y+length,gripPaint)
    }

    private fun controlAt(px: Float, py: Float): Boolean {
        val k = scaleFactor.coerceAtLeast(.0001f)
        val x = (px - dx) / k
        val y = (py - dy) / k
        return (x in 20f..(barEnd+25f) && kotlin.math.abs(y-barY) <= 42f) ||
                targets().any { it.contains(x,y) }
    }

    private fun pullEdge(x: Float, up: Boolean) {
        val delta = if (dockLeft) x - downX else downX - x
        val wanted = (startRatio * halfWidth + delta).coerceIn(0f, halfWidth)
        // Below the minimum usable width slide the window out instead of crushing controls.
        widthRatio = (wanted / halfWidth.coerceAtLeast(1f)).coerceIn(.54f, 1f)
        offset = if (dockLeft) wanted - splitWidth else width - wanted
        if (up) {
            resizing = false
            if (wanted <= halfWidth * .12f) {
                slideAway = true
                dismissPlayer()
            } else {
                val start = offset
                val end = if (dockLeft) 0f else travel
                if (kotlin.math.abs(start-end) > .5f) {
                    motion(170L, { t -> offset = start + (end-start)*t }, { alignPanel() })
                } else alignPanel()
            }
        }
        invalidate()
    }

    fun consume(e: TouchPointers.Event): Boolean {
        if (transition != null) return true
        val pt = e.pointers.singleOrNull()
        if (e.action == MotionEvent.ACTION_DOWN) {
            if (ownsGesture) abortInput()
            if (pt == null || width <= 0 || height <= 0) return false
            val handle = compact && kotlin.math.abs(pt.x-handleX) <= min(height*.08f,panelWidth*.15f) &&
                    kotlin.math.abs(pt.y-height*.5f) <= height*.155f
            if (!handle && (pt.x < offset || pt.x >= offset+panelWidth)) {
                tapTime = -1L
                return false
            }
            if (settle?.isRunning == true) {
                settle?.cancel()
                alignPanel()
            }
            ownsGesture = true
            finger = pt.id
            downX = pt.x
            downY = pt.y
            lastX = pt.x
            origin = offset
            startedCompact = compact
            startRatio = widthRatio
            touchTime = SystemClock.uptimeMillis()
            moved = false
            resizing = handle
            bodyTouch = !handle && !controlAt(pt.x,pt.y)
            if (!bodyTouch) tapTime = -1L
            if (bodyTouch && compact) postDelayed(startMoving, 420L)
            invalidate()
        }
        if (!ownsGesture) return false
        if (pt == null || pt.id != finger || e.action == MotionEvent.ACTION_CANCEL ||
            e.action == MotionEvent.ACTION_POINTER_DOWN || e.action == MotionEvent.ACTION_POINTER_UP) {
            abortInput()
            return true
        }
        val up = e.action == MotionEvent.ACTION_UP
        if (up) {
            ownsGesture = false
            removeCallbacks(startMoving)
        }
        if (resizing) {
            pullEdge(pt.x, up)
            return true
        }
        if (!bodyTouch) {
            input(e)
            return true
        }
        lastX = pt.x
        if (dragging) {
            offset = (origin + pt.x - downX).coerceIn(0f, travel)
            if (up) {
                dragging = false
                bodyTouch = false
                snap()
            }
            invalidate()
            return true
        }
        if (kotlin.math.abs(pt.x-downX) > touchSlop || kotlin.math.abs(pt.y-downY) > touchSlop) {
            moved = true
            tapTime = -1L
            removeCallbacks(startMoving)
        }
        if (up) {
            bodyTouch = false
            val now = SystemClock.uptimeMillis()
            val timeout = android.view.ViewConfiguration.getDoubleTapTimeout().toLong()
            val near = android.view.ViewConfiguration.get(context).scaledDoubleTapSlop.toFloat()
            val ax = pt.x - tapX
            val ay = pt.y - tapY
            if (moved || now - touchTime > timeout) {
                tapTime = -1L
            } else if (tapTime >= 0L && touchTime - tapTime <= timeout && ax*ax+ay*ay <= near*near) {
                tapTime = -1L
                resizePanel()
            } else {
                tapTime = now
                tapX = pt.x
                tapY = pt.y
            }
        }
        return true
    }

    private var dragging = false
        set(value) {
            if (field == value) return
            field = value
            // Only fade once long-press is confirmed. Release and cancel share this setter.
            alpha = if (value) .78f else 1f
        }
    private var ownsGesture = false
    private var finger = -1
    private var downX = 0f
    private var downY = 0f
    private var lastX = 0f
    private var origin = 0f
    private var startedCompact = false
    private var settle: android.animation.ValueAnimator? = null
    private fun alignPanel() {
        fraction = if (compact) 1f else 0f
        offset = if (compact && !dockLeft) travel else 0f
        invalidate()
    }

    private fun abortInput() {
        removeCallbacks(startMoving)
        if (resizing) widthRatio = startRatio
        resizing = false
        slideAway = false
        bodyTouch = false
        tapTime = -1L
        scrub = null
        settle?.cancel()
        settle = null
        if (dragging) compact = startedCompact
        dragging = false
        ownsGesture = false
        pressedIndex = -1
        finger = -1
        alignPanel()
    }

    fun resetPanel(half: Boolean = false) {
        stopMotion()
        abortInput()
        message("")
        widthRatio = 1f
        compact = half
        alignPanel()
    }

    override fun onSizeChanged(w:Int,h:Int,oldw:Int,oldh:Int) {
        super.onSizeChanged(w,h,oldw,oldh)
        abortInput()
    }

    private fun snap() {
        dockLeft = offset < travel / 2f
        prefs.edit().putBoolean("ft_player_left_v2",dockLeft).apply()
        val end = if (dockLeft) 0f else travel
        settle = android.animation.ValueAnimator.ofFloat(offset,end).apply {
            duration = 180L
            interpolator = android.view.animation.DecelerateInterpolator()
            addUpdateListener { offset = it.animatedValue as Float; invalidate() }
            start()
        }
    }

    private val controls = FtSongControls(context)
    private var ui = FtSongControls.Ui("")
    private var scrub: Float? = null
    private var blockedUntilUp = false
    private var backdrop: Bitmap? = null
    private var notice = ""
    private val clearNotice = Runnable { notice = ""; invalidate() }
    private fun message(text: String) {
        removeCallbacks(clearNotice)
        notice = text
        if (text.isNotBlank()) postDelayed(clearNotice, 3200L)
        invalidate()
    }
    private val barEnd get() = designWidth - 258f
    private val barY get() = designHeight - 190f
    private val buttonY get() = designHeight - 88f
    private val likeX get() = designWidth - 96f
    private val buttonRects = List(7) { RectF() }
    private fun targets(): List<RectF> {
        val y = buttonY
        buttonRects[0].setEmpty()
        buttonRects[1].setEmpty()
        buttonRects[2].set(268f,y-57f,384f,y+57f)
        buttonRects[3].set(44f,y-55f,246f,y+55f)
        buttonRects[4].set(400f,y-57f,516f,y+57f)
        buttonRects[5].set(likeX-182f,y-56f,likeX-70f,y+56f)
        buttonRects[6].set(likeX-56f,y-56f,likeX+56f,y+56f)
        return buttonRects
    }

    fun update(value: MusicReading?) {
        val old = info
        if (old?.title != value?.title || old?.artist != value?.artist) {
            if (scrub != null || pressedIndex >= 5) blockedUntilUp = true
            scrub = null
            pressedIndex = -1
        }
        if (old?.cover !== value?.cover) {
            backdrop = value?.cover?.let { bitmap ->
                runCatching { Bitmap.createScaledBitmap(bitmap, 6, 6, true) }.getOrNull()
            }
        }
        info = value
        if (visibility == VISIBLE && value != null) {
            val next = controls.read(value)
            if (next != ui || old != value) invalidate()
            ui = next
        } else {
            ui = FtSongControls.Ui("")
            if (old != value) invalidate()
        }
    }

    private fun input(e: TouchPointers.Event) {
        val pt = e.pointers.singleOrNull() ?: return
        val k = scaleFactor
        if (k <= 0f) return
        val x = (pt.x - dx) / k
        val y = (pt.y - dy) / k
        val up = e.action == MotionEvent.ACTION_UP
        val down = e.action == MotionEvent.ACTION_DOWN
        if (down) blockedUntilUp = false
        if (blockedUntilUp) return
        if (scrub != null || (down && x in 20f..(barEnd+25f) &&
                kotlin.math.abs(y-barY) <= 42f)) {
            pressedIndex = -1
            val progress = ((x-48f)/(barEnd-48f)).coerceIn(0f,1f)
            if (up) {
                scrub = null
                message(controls.send(info,progress))
            } else scrub = progress
            invalidate()
            return
        }
        val hit = targets().indexOfFirst { it.contains(x,y) }
        val prev = pressedIndex
        pressedIndex = if (down || (!up && prev == hit)) hit else -1
        if (pressedIndex != prev) invalidate()
        if (!up || hit < 0 || hit != prev) return
        message("")
        when (hit) {
            2 -> send(MusicCommand.PREVIOUS)
            3 -> send(MusicCommand.TOGGLE)
            4 -> send(MusicCommand.NEXT)
            5,6 -> message(controls.send(info,null,hit == 5))
        }
        invalidate()
    }

    private fun time(value: Long) = "${value / 60}:" + (value % 60).toString().padStart(2,'0')
    private fun heart(c: Canvas,x: Float,y: Float,negative: Boolean,selected: Boolean,enabled: Boolean) {
        c.save()
        c.translate(x,y)
        val shape = Path().apply {
            moveTo(0f,23f)
            cubicTo(-6f,18f,-27f,4f,-27f,-10f)
            cubicTo(-27f,-26f,-9f,-29f,0f,-16f)
            cubicTo(9f,-29f,27f,-26f,27f,-10f)
            cubicTo(27f,4f,6f,18f,0f,23f)
            close()
        }
        paint.color = when {
            selected -> Color.WHITE
            enabled -> 0xfff7f5ff.toInt()
            else -> 0x80ffffff.toInt()
        }
        paint.strokeWidth = 5f
        paint.strokeJoin = Paint.Join.ROUND
        paint.style = if (selected) Paint.Style.FILL_AND_STROKE else Paint.Style.STROKE
        c.drawPath(shape,paint)
        if (negative) {
            val col = paint.color
            paint.color = 0xff48454f.toInt()
            paint.strokeWidth = 12f
            c.drawLine(-28f,-27f,28f,25f,paint)
            paint.color = col
            paint.strokeWidth = 5f
            c.drawLine(-28f,-27f,28f,25f,paint)
        }
        paint.style = Paint.Style.FILL
        c.restore()
    }

    override fun onDraw(canvas: Canvas) {
        if (scaleFactor <= 0f) return
        canvas.save()
        drawSurface(canvas)
        canvas.save()
        canvas.translate(dx,dy)
        canvas.scale(scaleFactor,scaleFactor)
        val w = designWidth
        val h = designHeight
        val r = info
        paint.style = Paint.Style.FILL
        paint.color = Color.WHITE
        paint.isFilterBitmap = true
        val bg = backdrop
        if (bg != null && !bg.isRecycled) {
            canvas.drawBitmap(bg,null,RectF(-60f,-60f,w+60f,h+60f),paint)
        } else canvas.drawColor(0xff7c7889.toInt())
        paint.shader = LinearGradient(0f,0f,0f,h,0x85404758.toInt(),0xc5251e29.toInt(),Shader.TileMode.CLAMP)
        canvas.drawRect(0f,0f,w,h,paint)
        paint.shader = null
        paint.strokeCap = Paint.Cap.ROUND
        fun label(s:String,x:Float,y:Float,size:Float,max:Float,center:Boolean = false,
                  bold:Boolean = false,color:Int = Color.WHITE) {
            paint.typeface = if (bold) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
            paint.textSize = size
            paint.color = color
            paint.textAlign = if (center) Paint.Align.CENTER else Paint.Align.LEFT
            canvas.drawText(TextUtils.ellipsize(s,paint,max,TextUtils.TruncateAt.END).toString(),x,y,paint)
        }
        val rects = targets()
        if (pressedIndex in rects.indices) {
            paint.color = 0x35ffffff
            canvas.drawRoundRect(rects[pressedIndex],60f,60f,paint)
        }
        paint.color = Color.WHITE
        paint.strokeWidth = 6f
        paint.color = 0xff171619.toInt()
        canvas.drawRoundRect(46f,36f,118f,108f,22f,22f,paint)
        drawMusicStar(canvas,paint,82f,72f,32f)
        val artRight = w - 48f
        val artSize = min(w*.43f,barY-78f)
        val cy = (barY-22f)*.5f
        val box = RectF(artRight-artSize,cy-artSize/2f,artRight,cy+artSize/2f)
        val cover = r?.cover
        if (cover != null && !cover.isRecycled) {
            canvas.save()
            canvas.clipPath(Path().apply { addRoundRect(box,19f,19f,Path.Direction.CW) })
            val side = min(cover.width,cover.height)
            val x = (cover.width-side)/2
            val y = (cover.height-side)/2
            canvas.drawBitmap(cover,Rect(x,y,x+side,y+side),box,paint)
            canvas.restore()
        } else {
            paint.color = 0x60000000
            canvas.drawRoundRect(box,19f,19f,paint)
            drawMusicStar(canvas,paint,box.centerX(),box.centerY(),artSize*.28f)
        }
        val max = box.left-105f
        val title = r?.title ?: "Выберите трек"
        paint.textSize = 51f
        paint.typeface = Typeface.DEFAULT_BOLD
        val limit = paint.breakText(title,true,max,null)
        if (limit < title.length) {
            val split = title.lastIndexOf(' ',limit).takeIf { it > 0 } ?: limit
            label(title.take(split),48f,cy-38f,51f,max,false,true)
            label(title.drop(split).trimStart(),48f,cy+21f,51f,max,false,true)
        } else label(title,48f,cy-8f,51f,max,false,true)
        label(if(r == null) "Откройте Яндекс Музыку в Android Auto" else r.artist.ifBlank { r.album },
            48f,cy+83f,37f,max,false,false,0xe6ffffff.toInt())
        val total = if (ui.duration > 0) ui.duration else (r?.totalSec ?: 0L)*1000L
        val pos = ui.position ?: ((r?.elapsedSec ?: 0L)*1000L)
        val progress = scrub ?: if (total > 0) (pos.toFloat()/total).coerceIn(0f,1f) else 0f
        val px = 48f+(barEnd-48f)*progress
        val y = barY
        paint.color = 0x64ffffff
        paint.strokeWidth = 6f
        canvas.drawLine(48f,y,barEnd,y,paint)
        paint.color = 0xffffcc96.toInt()
        paint.strokeWidth = 9f
        paint.style = Paint.Style.STROKE
        val wave = Path()
        var x = 48f
        wave.moveTo(x,y)
        while (x < px) {
            x = min(x+3f,px)
            wave.lineTo(x,y+6f*kotlin.math.sin((x-48f)*.095f))
        }
        canvas.drawPath(wave,paint)
        canvas.drawLine(px,y-17f,px,y+17f,paint)
        paint.style = Paint.Style.FILL
        if (scrub != null) canvas.drawCircle(px,y,18f,paint)
        val stamp = if(total>0) time((progress*total/1000f).toLong())+" / "+time(total/1000) else "–:–– / –:––"
        label(stamp,w-137f,y+11f,32f,231f,true,true)
        val mid = buttonY
        paint.color = if (pressedIndex == 3) Color.WHITE else 0xffffd6a5.toInt()
        canvas.drawRoundRect(rects[3],58f,58f,paint)
        fun triangle(cx:Float,dir:Float) {
            canvas.drawPath(Path().apply {
                moveTo(cx-13f*dir,mid-22f);lineTo(cx+19f*dir,mid);lineTo(cx-13f*dir,mid+22f);close()
            },paint)
        }
        paint.color = 0xff4a2d21.toInt()
        if (r?.state == "playing") {
            for (a in listOf(128f,151f)) canvas.drawRoundRect(a,mid-21f,a+11f,mid+21f,3f,3f,paint)
        } else triangle(145f,1f)
        paint.color = Color.WHITE
        for (i in listOf(2,4)) {
            val dir = if (i==2) -1f else 1f
            val cx = rects[i].centerX()
            triangle(cx,dir)
            canvas.drawRoundRect(cx+dir*21f-4f,mid-20f,cx+dir*21f+4f,mid+20f,3f,3f,paint)
        }
        heart(canvas,likeX-126f,mid,true,ui.disliked,ui.canDislike)
        heart(canvas,likeX,mid,false,ui.liked == true,ui.canLike)
        if (notice.isNotBlank()) {
            paint.color = 0xe5161519.toInt()
            val end = w - 18f
            canvas.drawRoundRect(34f,15f,end,122f,40f,40f,paint)
            label(notice,(34f+end)*.5f,79f,29f,end-90f,true)
        }
        canvas.restore()
        drawHandle(canvas)
        canvas.restore()
    }
}
