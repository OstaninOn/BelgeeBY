package by.belgeeby.linkbridge.car

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.os.SystemClock
import android.view.View
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import kotlin.math.*

/** A single vector renderer for the car clock and its style thumbnails. */
internal class CarClockView(context: Context, private val thumbnail: Boolean = false) : View(context) {
    var clockStyle = CarClockStyle.CLASSIC
        set(value) { if (field != value) { field = value; previousTime = ""; lastTime = ""; invalidate() } }
    var dateOnly = false
        set(value) { if (field != value) { field = value; invalidate() } }
    // 0 = style's original colors; any other value is an accent override.
    var customColor = 0
        set(value) { if (field != value) { field = value; invalidate() } }
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val cal = Calendar.getInstance()
    private val sample = Calendar.getInstance().apply { set(2026, Calendar.DECEMBER, 16, 10, 45, 28); set(Calendar.MILLISECOND, 0) }
    private val rect = RectF()
    private val path = Path()
    private var lastTime = ""
    private var previousTime = ""
    private var flipStart = 0L
    private var cachedDay = ""
    private var cachedDate = ""
    private var cachedDateKey = ""
    private val white = 0xFFF4F6F8.toInt()
    private val gray = 0xFFB4BDC5.toInt()
    private val green = 0xFF00E85B.toInt()
    private val red = 0xFFFF3939.toInt()
    private val gold = 0xFFD3B77B.toInt()
    private val blue = 0xFF448AFF.toInt()
    private val bold = Typeface.create("sans-serif", Typeface.BOLD)
    private val light = Typeface.create("sans-serif-light", Typeface.NORMAL)
    private val mono = Typeface.create("monospace", Typeface.BOLD)
    private val sport = Typeface.create("sans-serif-black", Typeface.BOLD_ITALIC)
    private val normal = Typeface.create("sans-serif", Typeface.NORMAL)
    private val dateLocale = Locale("ru", "RU")
    private val dayFormatter = SimpleDateFormat("EEEE", dateLocale)
    private val dateFormatter = SimpleDateFormat("dd MMMM yyyy", dateLocale)

    init { importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO; setWillNotDraw(false) }

    private fun accent(fallback: Int) = if (customColor == 0) fallback else customColor
    private fun paint(color: Int, stroke: Float = 0f) {
        p.reset(); p.isAntiAlias = true; p.color = color
        p.style = if (stroke > 0) Paint.Style.STROKE else Paint.Style.FILL
        p.strokeWidth = stroke; p.strokeCap = Paint.Cap.ROUND; p.strokeJoin = Paint.Join.ROUND
    }
    private fun line(c: Canvas, x1: Float, y1: Float, x2: Float, y2: Float, color: Int, stroke: Float) {
        paint(color, stroke); c.drawLine(x1, y1, x2, y2, p)
    }
    private fun circle(c: Canvas, x: Float, y: Float, r: Float, color: Int, stroke: Float = 0f) {
        paint(color, stroke); c.drawCircle(x, y, r, p)
    }
    private fun round(c: Canvas, l: Float, t: Float, r: Float, b: Float, radius: Float, color: Int, stroke: Float = 0f) {
        paint(color, stroke); rect.set(l, t, r, b); c.drawRoundRect(rect, radius, radius, p)
    }
    private fun text(c: Canvas, value: String, x: Float, centerY: Float, size: Float, color: Int,
                     font: Typeface = normal, maxWidth: Float = Float.MAX_VALUE, glow: Float = 0f) {
        paint(color); p.typeface = font; p.textAlign = Paint.Align.CENTER; p.textSize = size
        val measured = p.measureText(value)
        if (measured > maxWidth && measured > 0f) p.textSize *= maxWidth / measured
        val baseline = centerY - (p.ascent() + p.descent()) / 2f
        if (glow > 0f) p.setShadowLayer(glow, 0f, 0f, color)
        c.drawText(value, x, baseline, p)
    }
    private fun fit(c: Canvas, w: Float, h: Float, target: RectF): Int {
        val save = c.save()
        val scale = min(target.width() / w, target.height() / h).coerceAtLeast(0.001f)
        c.translate(target.centerX() - w * scale / 2, target.centerY() - h * scale / 2)
        c.scale(scale, scale)
        return save
    }
    private fun timeString(calendar: Calendar): String = String.format(Locale.US, "%02d:%02d", calendar.get(Calendar.HOUR_OF_DAY), calendar.get(Calendar.MINUTE))

    // Cache the rendered outline, independent of any parent rotation or scaling.
    private var probing = false
    private var measuredInk: RectF? = null
    private var inkStamp = ""
    var onInkChanged: (() -> Unit)? = null

    fun visibleInk(): RectF {
        if (width <= 0 || height <= 0) return RectF()
        val stamp = "$width/$height/$clockStyle/$dateOnly/$customColor"
        if (stamp == inkStamp) measuredInk?.let { return RectF(it) }
        val bitmap = android.graphics.Bitmap.createBitmap(width,height,android.graphics.Bitmap.Config.ARGB_8888)
        val data = IntArray(width*height)
        probing = true
        try {
            onDraw(Canvas(bitmap))
            bitmap.getPixels(data,0,width,0,0,width,height)
        } finally {
            probing = false
            bitmap.recycle()
        }
        var l=width; var t=height; var r=-1; var b=-1
        for (y in 0 until height) for (x in 0 until width) {
            if ((data[y*width+x] ushr 24) > 16) {
                l=min(l,x); r=max(r,x); t=min(t,y); b=max(b,y)
            }
        }
        val result=if(r<l) RectF(0f,0f,width.toFloat(),height.toFloat())
            else RectF(l.toFloat(),t.toFloat(),r+1f,b+1f)
        inkStamp=stamp
        measuredInk=RectF(result)
        return result
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (width <= 0 || height <= 0) return
        if (!thumbnail) { cal.timeZone = java.util.TimeZone.getDefault(); cal.timeInMillis = System.currentTimeMillis() }
        val now = if (thumbnail) sample else cal
        val time = timeString(now)
        val dateKey = "${now.get(Calendar.YEAR)}-${now.get(Calendar.DAY_OF_YEAR)}-${now.timeZone.id}"
        if (!probing && !thumbnail && measuredInk!=null &&
            (if (dateOnly) dateKey!=cachedDateKey else !clockStyle.isAnalog && lastTime!=time)) {
            measuredInk=null
            onInkChanged?.invoke()
        }
        if (dateKey != cachedDateKey) {
            dayFormatter.timeZone = now.timeZone; dateFormatter.timeZone = now.timeZone
            cachedDay = dayFormatter.format(now.time).replaceFirstChar { it.uppercase(dateLocale) }
            cachedDate = dateFormatter.format(now.time)
            cachedDateKey = dateKey
        }
        val elapsed = SystemClock.uptimeMillis()
        if (lastTime != time) {
            previousTime = lastTime; lastTime = time; flipStart = elapsed
        }
        val phase = if (thumbnail || previousTime.length != 5) 1f else ((elapsed - flipStart) / 420f).coerceIn(0f, 1f)
        val w = width.toFloat(); val h = height.toFloat()
        if (dateOnly) {
            if (clockStyle == CarClockStyle.CLASSIC) {
                val value = "${cachedDay.lowercase(dateLocale)} · $cachedDate"
                text(canvas, value, w/2, h/2, h*.49f, accent(white), normal, w*.96f)
            } else {
                text(canvas, cachedDay, w/2, h*.29f, h*.34f, accent(white), bold, w*.95f)
                text(canvas, cachedDate, w/2, h*.71f, h*.29f, accent(gray), normal, w*.95f)
            }
            if (!probing && isShown && isAttachedToWindow) postInvalidateDelayed(60000L - now.timeInMillis % 60000L)
            return
        }
        if (clockStyle.isAnalog) {
            val save = fit(canvas, 180f, 180f, RectF(0f,0f,w,h))
            analog(canvas, now, time)
            canvas.restoreToCount(save)
        } else if (clockStyle == CarClockStyle.CLASSIC) {
            text(canvas, time, w/2, h/2, h*.71f, accent(white), bold, w*.97f)
        } else {
            val save = fit(canvas, 220f, 100f, RectF(0f,0f,w,h))
            digital(canvas, time, phase)
            canvas.restoreToCount(save)
        }
        // No timers for thumbnails. Hidden/detached views do not keep updating.
        if (!probing && !thumbnail && isShown && isAttachedToWindow) {
            if (clockStyle == CarClockStyle.FLIP && phase < 1f) postInvalidateOnAnimation()
            else if (clockStyle.isAnalog) postInvalidateDelayed(100L)
            else postInvalidateDelayed(if (clockStyle == CarClockStyle.FLIP) 100L else 1000L)
        }
    }

    private fun digital(c: Canvas, time: String, phase: Float) {
        when (clockStyle) {
            CarClockStyle.MINIMAL -> text(c, time, 110f, 49f, 65f, accent(white), light, 212f)
            CarClockStyle.NEON -> {
                val color = accent(0xFF71FF9E.toInt())
                // Layered soft strokes work on both hardware and software canvases.
                for (i in 3 downTo 1) {
                    paint(Color.argb(24, Color.red(color), Color.green(color), Color.blue(color)), i*2.7f)
                    p.typeface = mono; p.textSize = 57f; p.textAlign = Paint.Align.CENTER
                    c.drawText(time,110f,50f-(p.ascent()+p.descent())/2,p)
                }
                text(c, time, 110f, 50f, 57f, color, mono, 212f)
            }
            CarClockStyle.FLIP -> flip(c, time, phase)
            CarClockStyle.LED -> led(c, time)
            CarClockStyle.SPORT -> {
                val a = accent(red)
                text(c, time.substring(0,2), 53f, 42f, 58f, white, sport, 92f)
                text(c, ":", 110f, 42f, 56f, a, sport)
                text(c, time.substring(3), 167f, 42f, 58f, white, sport, 92f)
                line(c, 24f, 71f, 196f, 71f, a, 3f)
                text(c, "BELGEE PERFORMANCE", 110f, 85f, 10f, gray, sport, 200f)
            }
            else -> text(c,time,110f,50f,60f,accent(white),bold,212f)
        }
    }

    private fun flip(c: Canvas, time: String, phase: Float) {
        val digits = time.replace(":", "")
        val old = previousTime.replace(":", "")
        val digitColor = accent(white)
        for (i in 0..3) {
            val x = 5f + i*51f + if (i>=2) 6f else 0f
            round(c,x,14f,x+46f,86f,6f,0xFF262C32.toInt())
            round(c,x,14f,x+46f,86f,6f,0xFF454C53.toInt(),1f)
            val changing = old.length==4 && old[i]!=digits[i] && phase<1f
            val display = if (changing && phase<.5f) old[i] else digits[i]
            // Animate the moving split flap over the stationary other half.
            if (changing) {
                text(c, digits[i].toString(),x+23f,50f,53f,digitColor,bold,42f)
                val s=c.save()
                if(phase<.5f) c.clipRect(x,14f,x+46f,50f) else c.clipRect(x,50f,x+46f,86f)
                val factor = abs(cos(phase * PI)).toFloat().coerceAtLeast(.02f)
                c.scale(1f,factor,x+23f,50f)
                round(c,x,14f,x+46f,86f,5f,0xFF2C3339.toInt())
                text(c,display.toString(),x+23f,50f,53f,digitColor,bold,42f)
                c.restoreToCount(s)
            } else text(c, display.toString(),x+23f,50f,53f,digitColor,bold,42f)
            line(c,x+1f,50f,x+45f,50f,0xFF0B0D10.toInt(),2f)
        }
        circle(c,110f,38f,2.1f,digitColor); circle(c,110f,62f,2.1f,digitColor)
    }

    private val segments = arrayOf(
        floatArrayOf(7f,0f,30f,0f,35f,5f,30f,10f,7f,10f,2f,5f),
        floatArrayOf(31f,11f,36f,6f,41f,11f,41f,31f,36f,36f,31f,31f),
        floatArrayOf(31f,43f,36f,38f,41f,43f,41f,63f,36f,68f,31f,63f),
        floatArrayOf(7f,64f,30f,64f,35f,69f,30f,74f,7f,74f,2f,69f),
        floatArrayOf(0f,43f,5f,38f,10f,43f,10f,63f,5f,68f,0f,63f),
        floatArrayOf(0f,11f,5f,6f,10f,11f,10f,31f,5f,36f,0f,31f),
        floatArrayOf(7f,32f,30f,32f,35f,37f,30f,42f,7f,42f,2f,37f)
    )
    private val masks = intArrayOf(63,6,91,79,102,109,125,7,127,111)
    private fun led(c: Canvas,time: String) {
        val on = accent(0xFFFF4141.toInt())
        val off = Color.argb(45, Color.red(on), Color.green(on), Color.blue(on))
        time.replace(":", "").forEachIndexed { i, digit ->
            val x=8f+i*49f+if(i>=2) 14f else 0f
            val s=c.save(); c.translate(x,13f)
            val mask=masks[digit-'0']
            segments.forEachIndexed { j, xy ->
                path.reset(); path.moveTo(xy[0],xy[1]); var n=2
                while(n<xy.size) {path.lineTo(xy[n],xy[n+1]); n+=2}; path.close()
                paint(if(mask and (1 shl j) !=0) on else off); c.drawPath(path,p)
            }
            c.restoreToCount(s)
        }
        circle(c,110f,38f,3.2f,on); circle(c,110f,62f,3.2f,on)
    }

    private fun analog(c: Canvas, now: Calendar, time: String) {
        val st=clockStyle
        val minimal=st==CarClockStyle.ANALOG_MINIMAL
        val luxury=st==CarClockStyle.ANALOG_LUXURY
        val neon=st==CarClockStyle.ANALOG_NEON
        val gt=st==CarClockStyle.ANALOG_GT
        val car=st==CarClockStyle.ANALOG_CAR
        val ring=accent(when { luxury->gold; neon->green; gt->red; car->blue; minimal->0xFF6B747C.toInt(); else->0xFFB4BAC0.toInt() })
        val ink=accent(if(luxury) gold else if(neon) 0xFF00F57A.toInt() else white)
        paint(0xFF181D21.toInt())
        p.shader=RadialGradient(76f,58f,115f,intArrayOf(if(minimal) 0xFF22262B.toInt() else 0xFF30343A.toInt(),0xFF080B0E.toInt()),null,Shader.TileMode.CLAMP)
        c.drawCircle(90f,90f,83f,p); p.shader=null
        for(j in 0 until 60) {
            if(minimal && j%5!=0) continue
            val major=j%5==0
            val angle=j*PI/30
            val a=if(major) 67f else 73f
            val b=77f
            val color=if(gt&&j>=46) red else ink
            line(c,90f+(a*sin(angle)).toFloat(),90f-(a*cos(angle)).toFloat(),90f+(b*sin(angle)).toFloat(),90f-(b*cos(angle)).toFloat(),color,if(major) 2.4f else .75f)
        }
        if(!minimal) {
            val roman=arrayOf("I","II","III","IV","V","VI","VII","VIII","IX","X","XI","XII")
            for(n in 1..12) {
                if(luxury&&n%3!=0) continue
                val angle=n*PI/6
                text(c,if(luxury) roman[n-1] else n.toString(),90f+(56*sin(angle)).toFloat(),90f-(56*cos(angle)).toFloat(),if(gt) 15f else 13f,ink,if(gt) bold else normal,31f)
            }
        }
        if(gt||car) {
            paint(ring,4.4f); rect.set(18f,18f,162f,162f); c.drawArc(rect,137f,86f,false,p)
            text(c,if(gt) "GT SPORT" else "BelgeeBY",90f,55f,9f,white,sport,65f)
            round(c,62f,112f,118f,135f,5f,0xFF080B0F.toInt())
            round(c,62f,112f,118f,135f,5f,0xFF454C53.toInt(),1f)
            text(c,time,90f,123.5f,12f,white,mono,50f)
        }
        val sec=now.get(Calendar.SECOND)+now.get(Calendar.MILLISECOND)/1000f
        val min=now.get(Calendar.MINUTE)+sec/60f
        val hour=now.get(Calendar.HOUR)+min/60f
        hand(c,hour*30f,38f,6.6f,ink,if(neon) 2.5f else 0f)
        hand(c,min*6f,61f,3.8f,ink,if(neon) 2f else 0f)
        if(!minimal) hand(c,sec*6f,67f,1.3f,accent(if(neon) 0xFFA0FFBB.toInt() else red),0f,13f)
        circle(c,90f,90f,4.5f,ink); circle(c,90f,90f,1.8f,0xFF24282A.toInt())
    }
    private fun hand(c: Canvas,angle: Float,length: Float,stroke: Float,color: Int,glow: Float,tail: Float=5f) {
        val s=c.save(); c.rotate(angle,90f,90f)
        if(glow>0f) line(c,90f,90f+tail,90f,90f-length,Color.argb(48,Color.red(color),Color.green(color),Color.blue(color)),stroke+glow*2)
        line(c,90f,90f+tail,90f,90f-length,color,stroke)
        c.restoreToCount(s)
    }
}

// Both clock placement and drag collision checks use the same local rectangle.
internal fun View.ftClockRenderer(): CarClockView? = when(this) {
    is CarClockView -> this
    is android.widget.LinearLayout -> getChildAt(0) as? CarClockView
    else -> null
}

internal fun View.ftLocalInk(): RectF {
    val renderer=ftClockRenderer()
    if (renderer==null || renderer.width!=width || renderer.height!=height)
        return RectF(0f,0f,width.toFloat(),height.toFloat())
    return renderer.visibleInk()
}
