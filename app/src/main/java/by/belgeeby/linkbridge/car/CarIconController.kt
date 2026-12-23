package by.belgeeby.linkbridge.car

import android.content.SharedPreferences
import android.os.SystemClock
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.widget.FrameLayout
import android.widget.ImageView
import kotlin.math.*

/** One hit target per visible icon. Existing launcher callbacks remain authoritative. */
internal class CarIconController(
    private val host: FrameLayout,
    private val prefs: SharedPreferences,
    targets: List<View>,
    private val canEdit: () -> Boolean,
    private val onActivated: () -> Unit,
    private val onChanged: () -> Unit
) {
    private class Item(val kind: CarIconKind, val view: ImageView, val index: Int) {
        var w = 0; var h = 0; var x = 0f; var y = 0f; var artScale=1f; var imageH=0
    }
    private val items = targets.mapIndexed { i, v -> Item(CarIconKind.values()[i], v as ImageView, i) }
    private val art = CarIconArt(host.context)
    var sizePercent = prefs.getInt("menuIconSize",100).coerceIn(50,150); private set
    var transparency = prefs.getInt("menuIconTransparency",0).coerceIn(0,80); private set
    var style = CarIconStyle.read(prefs.getString("menuIconStyle",null)); private set
    var showNames = prefs.getBoolean("menuIconNames",true); private set
    private val slop = ViewConfiguration.get(host.context).scaledTouchSlop.toFloat()
    private var selected: Item? = null
    private var pointer = -1
    private var downX=0f; private var downY=0f; private var startX=0f; private var startY=0f
    private var active=false; private var consumed=false; private var started=0L
    val deskIconEditing get() = editing
    var blockedAreas: () -> List<android.graphics.RectF> = { emptyList() }
    var onGridChanged: () -> Unit = {}
    fun deskBoxes() = items.filter { it.view.isShown && it.w>0 && it.h>0 }.map {
        android.graphics.RectF(it.x,it.y,it.x+it.w,it.y+it.h)
    }
    private var editing=false
    private var exitTap=false
    private var editOrigin: List<IconPoint>? = null
    private var dragOrigin: List<IconPoint>? = null
    private var dragOriginalZ = 0f
    private val compact: Boolean get() = true
    private var gap = 4f
    private val innerNames: Boolean get() = when (style) {
        CarIconStyle.STANDARD, CarIconStyle.ROUNDED, CarIconStyle.CIRCLE, CarIconStyle.GLASS, CarIconStyle.NEON -> true
        else -> false
    }
    private val outerNames: Boolean get() = showNames && !innerNames
    private val horizontalGap: Float get() = gap
    private var compactNeedsPacking = false
    private var stableCenters: List<IconPoint>? = null
    private fun rememberCenters() {
        if (host.width>0 && host.height>0 && items.all { it.w>0 }) {
            stableCenters=items.map { IconPoint((it.x+it.w/2f)/host.width,(it.y+it.imageH/2f)/host.height) }
        }
    }
    private val moveDurationMs = 260L
    private var motion: IconMotion? = null
    private var motionAnchor = 0
    private data class IconMotion(
        val from: List<IconPoint>, val to: List<IconPoint>,
        val alpha: List<Float>, val hidden: Set<Int>,
        val route: List<List<IconPoint>>?,
        val started: Long, val duration: Long
    )

    private data class IconPoint(val x: Float, val y: Float)

    /** Fixed top/left lattice with independent right/bottom edge slots.
     *  Never translate the entire grid in response to a drag.
     */
    private class IconPacking(
        val minX: Float, val minY: Float,
        val maxX: Float, val maxY: Float,
        val stepX: Float, val stepY: Float
    ) {
        fun clamp(p: IconPoint) = IconPoint(p.x.coerceIn(minX,maxX),p.y.coerceIn(minY,maxY))
        private fun axis(low: Float, high: Float, step: Float): List<Float> {
            val count=(floor((high-low+.001f)/step).toInt()+1).coerceAtLeast(1)
            val result=MutableList(count) { i -> (low+i*step).coerceAtMost(high) }
            // The final partial cell is a legal edge position, not a new grid origin.
            if (high-result.last()>.001f) result.add(high)
            return result
        }
        private val columns=axis(minX,maxX,stepX)
        private val rows=axis(minY,maxY,stepY)
        private val slots=rows.flatMap { y -> columns.map { x -> IconPoint(x,y) } }

        // Add local landing positions without shifting the rest of the grid.
        private fun landingSlots(wanted:List<IconPoint>, anchor:Int, dragging:Boolean,
                                 blocks:List<android.graphics.RectF>):Set<IconPoint> {
            val result=LinkedHashSet<IconPoint>()
            result.addAll(slots)
            fun add(x:Float,y:Float) {
                if(x in minX..maxX && y in minY..maxY) result.add(IconPoint(x,y))
            }
            // Restored positions can be between grid lines. Never add the finger as a slot.
            for((i,p) in wanted.withIndex()) {
                if(dragging && i==anchor) continue
                result.add(p)
                if(dragging) {
                    add(p.x-stepX,p.y)
                    add(p.x+stepX,p.y)
                    add(p.x,p.y-stepY)
                    add(p.x,p.y+stepY)
                }
            }
            val width=stepX-minX
            val height=stepY-minY
            for(r in blocks) {
                val left=r.left-stepX
                val right=r.right+minX
                val above=r.top-stepY
                val below=r.bottom+minY
                fun sides(y:Float) {
                    if(y<r.bottom && y+height>r.top) {
                        add(left,y)
                        add(right,y)
                    }
                }
                fun ends(x:Float) {
                    if(x<r.right && x+width>r.left) {
                        add(x,above)
                        add(x,below)
                    }
                }
                for(y in rows) sides(y)
                for(x in columns) ends(x)
                sides(r.top)
                sides(r.bottom-height)
                sides(r.centerY()-height/2f)
                ends(r.left)
                ends(r.right-width)
                ends(r.centerX()-width/2f)
                // Include corners of neighbouring widgets in narrow spaces.
                for(other in blocks) {
                    if(other===r) continue
                    sides(other.top-stepY)
                    sides(other.bottom+minY)
                    ends(other.left-stepX)
                    ends(other.right+minX)
                }
            }
            return result
        }
        private fun distance(a: IconPoint,b: IconPoint): Double {
            val dx=(a.x-b.x).toDouble(); val dy=(a.y-b.y).toDouble()
            return dx*dx+dy*dy
        }
        private fun cost(a: IconPoint,b: IconPoint): Double {
            val dx=(a.x-b.x).toDouble(); val dy=(a.y-b.y).toDouble()
            return dx*dx+2.8*dy*dy
        }
        private fun conflicts(a: IconPoint,b: IconPoint) =
            abs(a.x-b.x)<stepX-.005f && abs(a.y-b.y)<stepY-.005f

        fun solve(preferred: List<IconPoint>, anchor: Int,
                  previous: IconPoint? = null,
                  blocks:List<android.graphics.RectF> = emptyList(),
                  free: (Float,Float)->Boolean = { _,_ -> true }): List<IconPoint>? {
            val wanted=preferred.map(::clamp)
            val slots=landingSlots(wanted,anchor,previous!=null,blocks).filter { free(it.x,it.y) }
            if(slots.size<wanted.size) return null
            val ordered=slots.indices.sortedBy { distance(slots[it],wanted[anchor]) }.toMutableList()
            val nearest=ordered.first()
            val old=previous?.let { p -> slots.indexOfFirst { distance(it,p)<.01 } } ?: -1
            val hysteresis=min(stepX,stepY)*.045f
            val atEdgeX=abs(wanted[anchor].x-minX)<.01f || abs(wanted[anchor].x-maxX)<.01f
            val atEdgeY=abs(wanted[anchor].y-minY)<.01f || abs(wanted[anchor].y-maxY)<.01f
            if(old>=0 && (!atEdgeX || abs(slots[old].x-wanted[anchor].x)<.01f) &&
                (!atEdgeY || abs(slots[old].y-wanted[anchor].y)<.01f) &&
                sqrt(distance(slots[old],wanted[anchor]))<=sqrt(distance(slots[nearest],wanted[anchor]))+hysteresis) {
                ordered.remove(old); ordered.add(0,old)
            }
            val others=wanted.indices.filter { it!=anchor }
            // A partial edge slot may overlap a regular cell. Check the actual
            // rectangles instead of only requiring distinct cell indices.
            for(chosen in ordered) {
                val placed=arrayOfNulls<IconPoint>(wanted.size)
                placed[anchor]=slots[chosen]
                // No neighbour needs to move when the landing spot is clear.
                if(others.all { i -> free(wanted[i].x,wanted[i].y) &&
                    !conflicts(wanted[i],slots[chosen]) &&
                    others.none { j -> j<i && conflicts(wanted[i],wanted[j]) } }) {
                    return wanted.toMutableList().apply { this[anchor]=slots[chosen] }
                }
                val candidates=others.associateWith { i ->
                    slots.filter { !conflicts(it,slots[chosen]) }.sortedBy { cost(it,wanted[i]) }
                }
                if(candidates.values.any { it.isEmpty() }) continue
                val order=others.sortedBy { candidates.getValue(it).size }
                var best: List<IconPoint>?=null
                var bestCost=Double.POSITIVE_INFINITY
                fun search(depth: Int,total: Double) {
                    if(total>=bestCost) return
                    if(depth==order.size) { best=placed.map { it!! }; bestCost=total; return }
                    val i=order[depth]
                    for(p in candidates.getValue(i)) {
                        val nextCost=total+cost(p,wanted[i])
                        if(nextCost>=bestCost) break
                        if(placed.any { it!=null && conflicts(it,p) }) continue
                        placed[i]=p
                        search(depth+1,nextCost)
                        placed[i]=null
                    }
                }
                search(0,0.0)
                // Prefer the nearest landing slot. If it is free and the other
                // icons already occupy legal slots, their total movement is zero.
                best?.let { return it }
            }
            return null
        }
    }

    private fun packing() = IconPacking(
        gap, gap,
        (host.width-items[0].w-gap).coerceAtLeast(gap),
        (host.height-items[0].h-gap).coerceAtLeast(gap),
        items[0].w+horizontalGap, items[0].h+gap
    )
    private fun arrange(preferred: List<IconPoint>, anchor: Int) {
        val box=packing()
        val result=box.solve(preferred,anchor) ?: return
        items.forEachIndexed { i,item -> place(item,result[i].x,result[i].y) }
    }
    private data class Ink(val w: Float,val h: Float,val cx:Float,val cy:Float)
    private val inkCache = mutableMapOf<Triple<CarIconStyle,CarIconKind,Boolean>,Ink>()
    private fun inkBounds(kind: CarIconKind): Ink = inkCache.getOrPut(Triple(style,kind,showNames && innerNames)) {
        val bitmap = android.graphics.Bitmap.createBitmap(470,319,android.graphics.Bitmap.Config.ARGB_8888)
        val drawable = CarIconDrawable(art,kind,style,showNames && innerNames,1f)
        drawable.setBounds(0,0,470,319)
        drawable.draw(android.graphics.Canvas(bitmap))
        val pixels = IntArray(470*319)
        bitmap.getPixels(pixels,0,470,0,0,470,319)
        bitmap.recycle()
        var left=470; var top=319; var right=-1; var bottom=-1
        for (y in 0 until 319) for (x in 0 until 470) {
            if ((pixels[y*470+x] ushr 24) > 16) {
                left=min(left,x); top=min(top,y); right=max(right,x); bottom=max(bottom,y)
            }
        }
        if (right<left) Ink(470f,319f,235f,159.5f)
        else Ink((right-left+1).toFloat(),(bottom-top+1).toFloat(),(left+right+1)/2f,(top+bottom+1)/2f)
    }
    private var nightLabels = prefs.getBoolean(FtWallpapers.MODE, false)
    private val labelListener = SharedPreferences.OnSharedPreferenceChangeListener { _, changed ->
        if (changed == FtWallpapers.MODE || changed == null) {
            nightLabels = prefs.getBoolean(FtWallpapers.MODE, false)
            if (outerNames) {
                items.forEach { it.view.invalidate() }
                onChanged()
            }
        }
    }
    private fun labeledIcon(kind: CarIconKind, ink: Ink, w: Int, imageH: Int, labelH: Int): android.graphics.drawable.Drawable {
        val image = CarIconDrawable(art,kind,style,false,1f)
        image.setBounds(0,0,470,319)
        return object : android.graphics.drawable.Drawable() {
            private val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                color = android.graphics.Color.WHITE
                textAlign = android.graphics.Paint.Align.CENTER
                typeface = android.graphics.Typeface.create("sans-serif-medium",android.graphics.Typeface.NORMAL)
            }
            override fun getIntrinsicWidth() = w
            override fun getIntrinsicHeight() = imageH+labelH
            override fun draw(canvas: android.graphics.Canvas) {
                val saved=canvas.save()
                canvas.translate(bounds.left.toFloat(),bounds.top.toFloat())
                canvas.scale(bounds.width().toFloat()/w,bounds.height().toFloat()/(imageH+labelH))
                val imageSave=canvas.save()
                canvas.clipRect(0f,0f,w.toFloat(),imageH.toFloat())
                val sx=w/ink.w; val sy=imageH/ink.h
                canvas.translate(w/2f-ink.cx*sx,imageH/2f-ink.cy*sy)
                canvas.scale(sx,sy)
                image.draw(canvas)
                canvas.restoreToCount(imageSave)
                val opacity = paint.alpha
                paint.color = if (nightLabels) android.graphics.Color.WHITE else 0xFF10202C.toInt()
                paint.alpha = opacity
                paint.setShadowLayer(2f,0f,1f,if(nightLabels) 0xAA000000.toInt() else 0xAAFFFFFF.toInt())
                paint.textSize=(labelH*.66f).coerceAtLeast(1f)
                val maxWidth=(w-2f).coerceAtLeast(1f)
                val measured=paint.measureText(kind.title)
                if(measured>maxWidth) paint.textSize *= maxWidth/measured
                val fm=paint.fontMetrics
                val baseline=imageH+labelH/2f-(fm.ascent+fm.descent)/2f
                canvas.drawText(kind.title,w/2f,baseline,paint)
                canvas.restoreToCount(saved)
            }
            override fun setAlpha(alpha: Int) { image.alpha=alpha; paint.alpha=alpha; invalidateSelf() }
            override fun setColorFilter(filter: android.graphics.ColorFilter?) { image.colorFilter=filter; paint.colorFilter=filter; invalidateSelf() }
            @Suppress("DEPRECATION") override fun getOpacity() = android.graphics.PixelFormat.TRANSLUCENT
        }
    }
    private data class Size(val w:Int,val h:Int)
    private data class Rect(val p:IconPoint,val size:Size)
    private fun tightRow(sizes:List<Size>,w:Int,h:Int,g:Float):List<IconPoint> {
        val rows=mutableListOf<MutableList<Size>>()
        var rowWidth=0f
        for (size in sizes) {
            if (rows.isEmpty() || rowWidth+g+size.w>w-2*g) {
                rows.add(mutableListOf()); rowWidth=0f
            }
            val row=rows.last()
            if (row.isNotEmpty()) rowWidth+=g
            row.add(size); rowWidth+=size.w
        }
        val totalHeight=rows.sumOf { row -> row.maxOf { it.h } }+g*(rows.size-1)
        var y=(h*.445f-totalHeight/2f).coerceIn(g,max(g,h-totalHeight-g))
        return rows.flatMap { row ->
            val rowHeight=row.maxOf { it.h }
            var x=(w-row.sumOf { it.w }-g*(row.size-1))/2f
            val points=row.map { size ->
                val pt=IconPoint(x,y+(rowHeight-size.h)/2f)
                x+=size.w+g
                pt
            }
            y+=rowHeight+g
            points
        }
    }
    // Nearest free point in continuous space. Only neighbouring edges can
    // constrain a move; dropping beside a tile never shifts that tile away.
    private fun closest(target:IconPoint,size:Size,others:List<Rect>,w:Int,h:Int,g:Float,snap:Boolean):IconPoint? {
        val maxX=max(g,w-size.w-g); val maxY=max(g,h-size.h-g)
        val x=target.x.coerceIn(g,maxX); val y=target.y.coerceIn(g,maxY)
        val xs=mutableListOf(x,g,maxX); val ys=mutableListOf(y,g,maxY)
        val radius=min(size.w,size.h)*.14f
        var sx=x; var sy=y; var dx=radius; var dy=radius
        for (r in others) {
            val left=r.p.x-size.w-g; val right=r.p.x+r.size.w+g
            val up=r.p.y-size.h-g; val down=r.p.y+r.size.h+g
            xs.add(left); xs.add(right); ys.add(up); ys.add(down)
            if (snap && y>up && y<down) for (a in listOf(left,right)) {
                if (abs(x-a)<dx && a in g..maxX) { sx=a; dx=abs(x-a) }
            }
            if (snap && x>left && x<right) for (b in listOf(up,down)) {
                if (abs(y-b)<dy && b in g..maxY) { sy=b; dy=abs(y-b) }
            }
        }
        var best:IconPoint?=null
        var score=Float.POSITIVE_INFINITY
        for (a in xs) for (b in ys) {
            if (a !in g..maxX || b !in g..maxY) continue
            val cost=(a-sx)*(a-sx)+(b-sy)*(b-sy)
            if (cost>=score) continue
            if (others.any { r ->
                a+size.w+g>r.p.x+.001f && a+.001f<r.p.x+r.size.w+g &&
                b+size.h+g>r.p.y+.001f && b+.001f<r.p.y+r.size.h+g
            }) continue
            score=cost; best=IconPoint(a,b)
        }
        return best
    }

    private fun moveWithNeighbours(item: Item,x: Float,y: Float) {
        val box=packing()
        // Same direct finger tracking as the confirmed working version.
        val finger=box.clamp(IconPoint(x,y))
        val obstacles=blockedAreas()
        fun freeAt(a:Float,b:Float) = obstacles.none {
            a+item.w+3.99f>it.left && a<it.right+3.99f &&
            b+item.h+3.99f>it.top && b<it.bottom+3.99f
        }
        item.view.alpha=baseAlpha()
        val preferred=(dragOrigin ?: items.map { IconPoint(it.x,it.y) }).toMutableList()
        preferred[item.index]=finger
        val result=box.solve(preferred,item.index,IconPoint(item.x,item.y),obstacles,::freeAt) ?: return
        val visual=if(freeAt(finger.x,finger.y)) finger else result[item.index]
        item.view.translationX=visual.x
        item.view.translationY=visual.y
        val neighboursChanged=items.indices.any { i -> i!=item.index &&
            (abs(items[i].x-result[i].x)>=.05f || abs(items[i].y-result[i].y)>=.05f) }
        items.forEachIndexed { i,moved -> moved.x=result[i].x; moved.y=result[i].y }
        motionAnchor=item.index
        if (neighboursChanged && motion?.hidden?.isNotEmpty()!=true && motion?.route==null) startMotion()
    }

    private fun visualPoints() = items.map { IconPoint(it.view.translationX,it.view.translationY) }
    private fun targetPoints() = items.map { IconPoint(it.x,it.y) }
    private fun isFingerItem(index: Int) = active && selected?.index==index
    private fun sameMotionPoints(a: List<IconPoint>,b: List<IconPoint>) = a.indices.all { i ->
        isFingerItem(i) || (abs(a[i].x-b[i].x)<.05f && abs(a[i].y-b[i].y)<.05f)
    }
    private fun baseAlpha() = 1f-transparency/100f
    private fun smooth(t: Float): Float { val u=t.coerceIn(0f,1f); return u*u*(3f-2f*u) }
    private fun mix(a: Float,b: Float,t: Float) = a+(b-a)*t

    // Continuous swept collision test, not just endpoint intersection.
    private fun pathsCross(a: IconPoint,b: IconPoint,c: IconPoint,d: IconPoint): Boolean {
        fun interval(start: Float,end: Float,limit: Float): Pair<Float,Float>? {
            val delta=end-start
            if (abs(delta)<.00001f) return if (abs(start)<limit) 0f to 1f else null
            val x=(-limit-start)/delta; val y=(limit-start)/delta
            return max(0f,min(x,y)) to min(1f,max(x,y))
        }
        val ix=interval(a.x-c.x,b.x-d.x,items[0].w+horizontalGap-.01f) ?: return false
        val iy=interval(a.y-c.y,b.y-d.y,items[0].h+gap-.01f) ?: return false
        return max(ix.first,iy.first)<min(ix.second,iy.second)-.00001f
    }
    private fun safeSegment(from: List<IconPoint>,to: List<IconPoint>) = items.indices.all { i ->
        isFingerItem(i) || (0 until i).none { j ->
            !isFingerItem(j) && pathsCross(from[i],to[i],from[j],to[j])
        }
    }
    private fun findDetour(from: List<IconPoint>,to: List<IconPoint>,crossing: Set<Int>): List<List<IconPoint>>? {
        if(crossing.size!=1) return null
        val i=crossing.first(); val box=packing()
        val ys=(listOf(box.minY,box.maxY)+ (from+to).flatMap { listOf(it.y-box.stepY,it.y+box.stepY) }).map { it.coerceIn(box.minY,box.maxY) }.distinct()
        val xs=(listOf(box.minX,box.maxX)+ (from+to).flatMap { listOf(it.x-box.stepX,it.x+box.stepX) }).map { it.coerceIn(box.minX,box.maxX) }.distinct()
        val candidates=ys.map { lane -> IconPoint(from[i].x,lane) to IconPoint(to[i].x,lane) } +
            xs.map { lane -> IconPoint(lane,from[i].y) to IconPoint(lane,to[i].y) }
        for((a,b) in candidates.sortedBy { (a,b) -> abs(a.x-from[i].x)+abs(a.y-from[i].y)+abs(b.x-to[i].x)+abs(b.y-to[i].y) }) {
            val first=from.toMutableList().apply { set(i,a) }
            val second=to.toMutableList().apply { set(i,b) }
            if(safeSegment(from,first)&&safeSegment(first,second)&&safeSegment(second,to)) return listOf(from,first,second,to)
        }
        return null
    }
    private fun startMotion() {
        host.removeCallbacks(motionTick)
        val from=visualPoints()
        val to=targetPoints().mapIndexed { i,p -> if(isFingerItem(i)) from[i] else p }
        val alpha=items.map { it.view.alpha }
        if (sameMotionPoints(from,to)) { settleMotion(); return }
        val hidden=mutableSetOf<Int>()
        for (i in items.indices) for (j in 0 until i) {
            if (isFingerItem(i) || isFingerItem(j) || i in hidden || j in hidden) continue
            if (pathsCross(from[i],to[i],from[j],to[j])) {
                // In a narrow row two icons cannot physically pass one another.
                // Keep the dragged icon visible and briefly fade the crossing neighbour.
                hidden.add(when { i==motionAnchor -> j; j==motionAnchor -> i; alpha[i]<=alpha[j] -> i; else -> j })
            }
        }
        val route=if(hidden.isNotEmpty()) findDetour(from,to,hidden) else null
        motion=IconMotion(from,to,alpha,if(route!=null) emptySet() else hidden,route,SystemClock.uptimeMillis(),if(route!=null) 340L else moveDurationMs)
        host.post(motionTick)
    }
    private val motionTick=object: Runnable {
        override fun run() {
            val plan=motion ?: return
            if (!host.isShown || !host.isAttachedToWindow) { settleMotion(); return }
            val t=((SystemClock.uptimeMillis()-plan.started).toFloat()/plan.duration).coerceIn(0f,1f)
            val crossing=plan.hidden.isNotEmpty()
            // Fade only when paths cross. Ordinary pushes use a continuous slide.
            val progress=if(crossing) smooth((t-.18f)/.64f) else 1f-(1f-t)*(1f-t)*(1f-t)
            val route=plan.route
            val routeStep=if(t<.25f) 0 else if(t<.75f) 1 else 2
            val routeT=smooth(when(routeStep) { 0 -> t/.25f; 1 -> (t-.25f)/.5f; else -> (t-.75f)/.25f })
            items.forEachIndexed { i,item ->
                if (isFingerItem(i)) return@forEachIndexed
                val a=route?.get(routeStep)?.get(i) ?: plan.from[i]
                val b=route?.get(routeStep+1)?.get(i) ?: plan.to[i]
                val f=if(route!=null) routeT else progress
                item.view.translationX=mix(a.x,b.x,f)
                item.view.translationY=mix(a.y,b.y,f)
                item.view.alpha=if(i in plan.hidden) {
                    when { t<.18f -> mix(plan.alpha[i],0f,smooth(t/.18f)); t<=.82f -> 0f; else -> baseAlpha()*smooth((t-.82f)/.18f) }
                } else mix(plan.alpha[i],baseAlpha(),smooth(t))
            }
            onChanged()
            if(t<1f) host.postDelayed(this,16L)
            else { motion=null; if(!sameMotionPoints(plan.to,targetPoints())) startMotion() else settleMotion() }
        }
    }
    private fun settleMotion() {
        host.removeCallbacks(motionTick); motion=null
        items.forEach { item ->
            if (!isFingerItem(item.index)) {
                item.view.translationX=item.x; item.view.translationY=item.y; item.view.alpha=baseAlpha()
            }
        }
        onChanged()
    }

    init {
        require(items.size == CarIconKind.values().size)
        items.forEach { item ->
            require(item.view.parent == null) { "Icon already has a parent" }
            host.addView(item.view, FrameLayout.LayoutParams(0,0, Gravity.TOP or Gravity.LEFT))
            item.view.scaleType = ImageView.ScaleType.FIT_CENTER
            item.view.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> onChanged() }
        }
        updateArt()
        host.addOnLayoutChangeListener { _,l,t,r,b,ol,ot,orr,ob ->
            if (r-l != orr-ol || b-t != ob-ot) { if (editing || selected!=null) cancel(); refresh() }
        }
        host.addOnAttachStateChangeListener(object: View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) {
                prefs.registerOnSharedPreferenceChangeListener(labelListener)
                nightLabels = prefs.getBoolean(FtWallpapers.MODE, false)
                refresh()
            }
            override fun onViewDetachedFromWindow(v: View) {
                prefs.unregisterOnSharedPreferenceChangeListener(labelListener)
                cancel()
            }
        })
        if (host.isAttachedToWindow) prefs.registerOnSharedPreferenceChangeListener(labelListener)
        refresh()
    }
    fun thumbnail(kind: CarIconKind, style: CarIconStyle) = CarIconDrawable(art,kind,style,true)
    private fun updateArt() {
        items.forEach { it.view.setImageDrawable(CarIconDrawable(art,it.kind,style,showNames,it.artScale)); it.view.alpha = 1f-transparency/100f }
        onChanged()
    }
    fun setSize(value: Int) {
        if (editing || selected!=null) finishEditing(true)
        if (stableCenters==null) rememberCenters()
        sizePercent=value.coerceIn(50,150); prefs.edit().putInt("menuIconSize",sizePercent).apply(); refresh()
    }
    fun setTransparency(value: Int) {
        transparency=value.coerceIn(0,80); prefs.edit().putInt("menuIconTransparency",transparency).apply()
        settleMotion()
    }
    fun setStyle(value: CarIconStyle) {
        if (value == style) return
        if (editing || selected != null) finishEditing(true)
        if (stableCenters==null) rememberCenters()
        style=value

        prefs.edit().putString("menuIconStyle",value.name).apply()
        refresh()
    }
    fun setShowNames(value: Boolean) {
        if (showNames == value) return
        if (editing || selected != null) finishEditing(true)
        if (stableCenters==null) rememberCenters()
        showNames=value

        prefs.edit().putBoolean("menuIconNames",value).apply()
        refresh()
    }
    private fun regularKey(item: Item) = "menuIconPosition_${item.kind.name}"
    private fun key(item: Item) = "menuIconStable4px_${item.kind.name}"
    private fun legacyKey(item: Item) = "menuIconVisible4px_${style.name}_${showNames}_${item.kind.name}"
    private fun center(item: Item, axis: String, fallback: Float): Float {
        val old = prefs.getFloat(regularKey(item)+axis, fallback)
        return (if (compact) prefs.getFloat(key(item)+axis, prefs.getFloat(legacyKey(item)+axis, old)) else old).coerceIn(0f,1f)
    }
    private fun place(item: Item, x: Float, y: Float) {
        item.x=x.coerceIn(gap,(host.width-item.w-gap).coerceAtLeast(gap))
        item.y=y.coerceIn(gap,(host.height-item.h-gap).coerceAtLeast(gap))
        item.view.translationX=item.x; item.view.translationY=item.y
    }
    fun refresh() {
        if (host.width<4 || host.height<4 || editing) return
        settleMotion()
        val ratio=470f/319f
        val baseWidth=min(host.width*.22f,host.height*.45f*ratio)
        // Logical 8 px at 720p, with the same inset on all four edges.
        gap=4f
        gap=min(gap,((min(host.width,host.height)-4)/5f).coerceAtLeast(0f))
        val usableW=host.width-2*gap
        val usableH=host.height-2*gap
        // Guarantee legal cells for every icon, including the fifth tile.
        val limit=(1..items.size).maxOf { columns ->
            val rows=(items.size+columns-1)/columns
            min(floor((usableW-(columns-1)*gap)/columns),
                floor((usableH-(rows-1)*gap)/rows)*ratio)
        }.coerceAtLeast(1f)
        var fullWidth=min((baseWidth*sizePercent/100f).roundToInt(),floor(limit).toInt()).coerceAtLeast(1)
        if (outerNames) {
            val inkW=items.maxOf { inkBounds(it.kind).w }/470f
            val inkH=items.maxOf { inkBounds(it.kind).h }/470f
            val labelLimit=(1..items.size).maxOf { columns ->
                val rows=(items.size+columns-1)/columns
                min(((usableW-(columns-1)*horizontalGap)/columns-1f)/inkW,
                    ((usableH-(rows-1)*gap)/rows-3f)/(inkH*1.20f))
            }
            fullWidth=min(fullWidth,floor(labelLimit).toInt().coerceAtLeast(1))
        }
        val fullHeight=(fullWidth/ratio).roundToInt().coerceIn(1,host.height)
        val scale = min(fullWidth / 470f, fullHeight / 319f)
        val cellW=items.maxOf { ceil(inkBounds(it.kind).w*scale).toInt() }.coerceAtLeast(1)
        val imageH=items.maxOf { ceil(inkBounds(it.kind).h*scale).toInt() }.coerceAtLeast(1)
        val labelH=if(outerNames) max(8,(imageH*.20f).roundToInt()) else 0
        val cellH=imageH+labelH
        val preferred=items.map { item ->
            val ink = if (compact) inkBounds(item.kind) else Ink(470f,319f,235f,159.5f)
            val width = if (compact) cellW else fullWidth
            val height = if (compact) cellH else fullHeight
            item.w=width; item.h=height; item.imageH=imageH
            val requested=sizePercent
            item.artScale=if (compact) 1f else (baseWidth*requested/100f/fullWidth).coerceIn(0.01f,1f)
            item.view.setImageDrawable(CarIconDrawable(art,item.kind,style,showNames,item.artScale))
            if (outerNames) {
                item.view.setImageDrawable(labeledIcon(item.kind,ink,width,imageH,labelH))
                item.view.scaleType = ImageView.ScaleType.FIT_XY
            } else if (compact) {
                item.view.scaleType = ImageView.ScaleType.MATRIX
                item.view.imageMatrix = android.graphics.Matrix().apply {
                    val sx=width/ink.w
                    val sy=height/ink.h
                    setScale(sx, sy)
                    postTranslate(width / 2f - ink.cx * sx, height / 2f - ink.cy * sy)
                }
            } else {
                item.view.scaleType = ImageView.ScaleType.FIT_CENTER
            }
            val lp=item.view.layoutParams as FrameLayout.LayoutParams
            if (lp.width!=width || lp.height!=height) {
                lp.width=width; lp.height=height; item.view.layoutParams=lp
            }
            val music=item.kind==CarIconKind.MUSIC
            val centerX=(stableCenters?.get(item.index)?.x ?: center(item,"X",if(music) .86f else .14f+item.index*.24f))*host.width
            val centerY=(stableCenters?.get(item.index)?.y ?: center(item,"Y",if(music) .80f else .445f))*host.height
            IconPoint(centerX-width/2f,centerY-imageH/2f)
        }
        val saved=stableCenters!=null || items.all { prefs.contains(key(it)+"X") || prefs.contains(legacyKey(it)+"X") }
        val initial=tightRow(items.map { Size(it.w,it.h) },host.width,host.height,horizontalGap)
        arrange(if(saved) preferred else initial,0)
        if (stableCenters==null) {
            rememberCenters()
            val editor=prefs.edit()
            items.forEach { item ->
                editor.putFloat(key(item)+"X",(item.x+item.w/2f)/host.width)
                    .putFloat(key(item)+"Y",(item.y+item.imageH/2f)/host.height)
            }
            editor.apply()
        }
        compactNeedsPacking=false
        onChanged()
        onGridChanged()
    }
    private fun hit(x: Float,y: Float): Item? = items.asReversed().firstOrNull { item ->
        if (!item.view.isShown || item.w<=0 || item.h<=0) false
        else if (item.view.alpha<=.01f) false
        else if (style==CarIconStyle.CIRCLE) {
            val dx=x-item.view.translationX-item.w/2f; val dy=y-item.view.translationY-item.h/2f
            val r=item.h*item.artScale/2f
            dx*dx+dy*dy <= r*r
        } else abs(x-item.view.translationX-item.w/2f)<=item.w*item.artScale/2f && abs(y-item.view.translationY-item.h/2f)<=item.h*item.artScale/2f
    }
    private fun localX(p: TouchPointers.Pointer) = p.x-host.left-((host.parent as? View)?.left ?: 0)
    private fun localY(p: TouchPointers.Pointer) = p.y-host.top-((host.parent as? View)?.top ?: 0)
    fun owns(view: View) = items.any { it.view === view }
    fun contains(view: View,p: TouchPointers.Pointer) = hit(localX(p),localY(p))?.view === view
    fun hasIconAt(p: TouchPointers.Pointer) = hit(localX(p),localY(p)) != null

    private fun beginDrag(item: Item) {
        settleMotion()
        dragOrigin=targetPoints()
        selected=item
        active=true; consumed=true; startX=item.x; startY=item.y
        dragOriginalZ=item.view.translationZ
        item.view.translationZ=dragOriginalZ+max(1f,gap*2f)
        onActivated()
    }
    private val hold = Runnable {
        val item=selected
        if (item!=null && canEdit() && host.isShown) {
            editOrigin=targetPoints()
            editing=true
            beginDrag(item)
            started=SystemClock.uptimeMillis()
            // Same constant inset and slow +/-2.1 degree swing as before.
            val radians=2.1*PI/180.0
            val c=cos(radians); val s=sin(radians)
            items.forEach {
                val w=it.w.toDouble().coerceAtLeast(1.0); val h=it.h.toDouble().coerceAtLeast(1.0)
                val scale=min(1.0,min(w/(w*c+h*s),h/(w*s+h*c))).toFloat()
                it.view.scaleX=scale; it.view.scaleY=scale
            }
            host.post(wiggle)
        } else { selected=null; pointer=-1 }
    }
    private val wiggle = object: Runnable {
        override fun run() {
            if (!editing) return
            if (!canEdit() || !host.isShown) { finishEditing(false); return }
            val phase=(SystemClock.uptimeMillis()-started)/1000.0*PI*7
            items.forEach { it.view.rotation = (sin(phase+it.index*1.5)*2.1).toFloat() }
            onChanged(); host.postDelayed(this,16L)
        }
    }
    // Release just the lifted icon. Keep the edit session and wiggle alive.
    private fun finishDrag(keep: Boolean) {
        host.removeCallbacks(hold)
        val item=selected
        val wasActive=active && item!=null
        if (wasActive && item!=null) {
            item.view.translationZ=dragOriginalZ
            if (!keep) dragOrigin?.let { origin ->
                host.removeCallbacks(motionTick); motion=null
                items.forEachIndexed { i,moved -> place(moved,origin[i].x,origin[i].y); moved.view.alpha=baseAlpha() }
            }
        }
        dragOrigin=null; selected=null; pointer=-1; active=false; exitTap=false
        if (wasActive && keep) {
            startMotion()
        }
        onChanged()
    }
    private fun finishEditing(save: Boolean) {
        finishDrag(save)
        host.removeCallbacks(wiggle)
        if (editing) {
            if (save && canEdit() && host.width>0 && host.height>0) {
                rememberCenters()
                val editor=prefs.edit()
                items.forEach { moved ->
                    editor.putFloat(key(moved)+"X",((moved.x+moved.w/2f)/host.width).coerceIn(0f,1f))
                        .putFloat(key(moved)+"Y",((moved.y+moved.imageH/2f)/host.height).coerceIn(0f,1f))
                }
                editor.apply()
            } else editOrigin?.let { origin ->
                items.forEachIndexed { i,moved -> place(moved,origin[i].x,origin[i].y) }
            }
        }
        editOrigin=null; editing=false
        items.forEach { it.view.rotation=0f; it.view.scaleX=1f; it.view.scaleY=1f }
        settleMotion()
    }
    fun cancel() { finishEditing(false); consumed=false }
    fun handle(e: TouchPointers.Event, allowStart: Boolean): Boolean {
        if (e.action==MotionEvent.ACTION_DOWN) {
            finishDrag(false); consumed=false
            if (!canEdit() || !host.isShown) {
                if (editing) finishEditing(false)
                return false
            }
            val p=e.pointers.firstOrNull() ?: return false
            downX=localX(p); downY=localY(p)
            if (editing) {
                pointer=p.id; consumed=true
                val item=if (allowStart) hit(downX,downY) else null
                if (item!=null) beginDrag(item) else {
                    exitTap=true
                    onActivated()
                }
                return true // Never launch an app or start a clock drag in icon edit mode.
            }
            if (!allowStart) return false
            selected=hit(downX,downY) ?: return false
            pointer=p.id; host.postDelayed(hold,800L)
            return false // preserve the normal app-launch tap
        }
        val wasConsumed=consumed
        if (!canEdit() || !host.isShown) {
            finishEditing(false)
            if (e.action==MotionEvent.ACTION_UP || e.action==MotionEvent.ACTION_CANCEL) consumed=false
            return wasConsumed
        }
        val p=e.pointers.firstOrNull { it.id==pointer }
        when(e.action) {
            MotionEvent.ACTION_MOVE -> {
                val item=selected
                if (p==null) finishDrag(false)
                else {
                    val dx=localX(p)-downX; val dy=localY(p)-downY
                    if (active && item!=null) { moveWithNeighbours(item,startX+dx,startY+dy); onChanged() }
                    else if (dx*dx+dy*dy>slop*slop) finishDrag(false)
                }
            }
            MotionEvent.ACTION_UP -> {
                val item=selected
                if (exitTap && p!=null && editing) {
                    val dx=localX(p)-downX; val dy=localY(p)-downY
                    if (dx*dx+dy*dy<=slop*slop) finishEditing(true) else finishDrag(false)
                } else {
                    if (active && item!=null && p!=null) moveWithNeighbours(item,startX+localX(p)-downX,startY+localY(p)-downY)
                    finishDrag(p!=null)
                }
                consumed=false
            }
            MotionEvent.ACTION_CANCEL -> { finishDrag(false); consumed=false }
            MotionEvent.ACTION_POINTER_DOWN, MotionEvent.ACTION_POINTER_UP -> finishDrag(false)
        }
        return wasConsumed
    }
}
