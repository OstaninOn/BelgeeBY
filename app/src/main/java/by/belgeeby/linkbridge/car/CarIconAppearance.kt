package by.belgeeby.linkbridge.car

import android.graphics.*
import android.graphics.drawable.Drawable
import android.content.Context
import com.andrerinas.openheadunit.R
import kotlin.math.*

internal enum class CarIconStyle(val title: String) {
    STANDARD("Стандарт"), ROUNDED("Закруглённые"), CIRCLE("Круглые"),
    GLASS("Прозрачные"), NEON("Неоновые"), PLAIN("Без фона"),
    FT_SQUARE("Квадратные 3D"), FT_WHITE("Белые 3D"), FT_GLOSS("Глянец");
    companion object {
        fun read(value: String?) = values().firstOrNull { it.name == value } ?: STANDARD
    }
}

internal enum class CarIconKind(val title: String, val color: Int, val original: Int, val noName: Int) {
    BROWSER("Браузер", 0xFF00C853.toInt(), R.drawable.belgee_menu_browser, R.drawable.belgee_menu_browser_noname),
    YOUTUBE("YouTube", 0xFFFF3030.toInt(), R.drawable.belgee_menu_youtube, R.drawable.belgee_menu_youtube_noname),
    AUTO("Android Auto", 0xFF448AFF.toInt(), R.drawable.belgee_menu_auto, R.drawable.belgee_menu_auto_noname),
    SETTINGS("Настройки", 0xFF00C853.toInt(), R.drawable.belgee_menu_settings, R.drawable.belgee_menu_settings_noname),
    MUSIC("Яндекс Музыка", 0xFFFFCF38.toInt(), 0, 0)
}

/** Keeps the approved original artwork; alternate styles are vector drawings. */
internal class CarIconArt(context: Context) {
    private val bitmaps = HashMap<Int, Bitmap>()
    private val resources = context.resources
    fun pack(style: CarIconStyle, kind: CarIconKind): Int = when (style) {
        CarIconStyle.FT_SQUARE -> when (kind) {
            CarIconKind.BROWSER -> R.drawable.ft5_square_browser
            CarIconKind.YOUTUBE -> R.drawable.ft5_square_youtube
            CarIconKind.MUSIC -> R.drawable.ft5_square_music
            CarIconKind.AUTO -> R.drawable.ft5_square_navigator
            CarIconKind.SETTINGS -> R.drawable.ft5_square_settings
        }
        CarIconStyle.FT_WHITE -> when (kind) {
            CarIconKind.BROWSER -> R.drawable.ft5_white_browser
            CarIconKind.YOUTUBE -> R.drawable.ft5_white_youtube
            CarIconKind.MUSIC -> R.drawable.ft5_white_music
            CarIconKind.AUTO -> R.drawable.ft5_white_navigator
            CarIconKind.SETTINGS -> R.drawable.ft5_white_settings
        }
        CarIconStyle.FT_GLOSS -> when (kind) {
            CarIconKind.BROWSER -> R.drawable.ft5_gloss_browser
            CarIconKind.YOUTUBE -> R.drawable.ft5_gloss_youtube
            CarIconKind.MUSIC -> R.drawable.ft5_gloss_music
            CarIconKind.AUTO -> R.drawable.ft5_gloss_navigator
            CarIconKind.SETTINGS -> R.drawable.ft5_gloss_settings
        }
        else -> 0
    }

    fun packedImage(id: Int): Bitmap? {
        bitmaps[id]?.let { return it }
        val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeResource(resources,id,opts)
        opts.inJustDecodeBounds = false
        opts.inSampleSize = if (opts.outWidth >= 1024) 2 else 1
        val bitmap = BitmapFactory.decodeResource(resources,id,opts) ?: return null
        bitmaps[id] = bitmap
        return bitmap
    }

    fun image(id: Int): Bitmap? {
        bitmaps[id]?.let { return it }
        val image = BitmapFactory.decodeResource(resources, id) ?: return null
        bitmaps[id] = image
        return image
    }
}

internal class CarIconDrawable(
    private val art: CarIconArt,
    private val kind: CarIconKind,
    private val style: CarIconStyle,
    private val showName: Boolean,
    private val iconScale: Float = 1f
) : Drawable() {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private var drawableAlpha = 255
    private var filter: ColorFilter? = null
    override fun getIntrinsicWidth() = 470
    override fun getIntrinsicHeight() = 319
    override fun setAlpha(alpha: Int) { drawableAlpha = alpha; invalidateSelf() }
    override fun setColorFilter(colorFilter: ColorFilter?) { filter = colorFilter; invalidateSelf() }
    @Suppress("DEPRECATION") override fun getOpacity() = PixelFormat.TRANSLUCENT

    private fun fill(color: Int) { p.style = Paint.Style.FILL; p.color = color; p.shader = null }
    private fun stroke(color: Int, width: Float) {
        p.style = Paint.Style.STROKE; p.color = color; p.strokeWidth = width; p.shader = null
        p.strokeCap = Paint.Cap.ROUND; p.strokeJoin = Paint.Join.ROUND
    }
    private fun path(c: Canvas, color: Int, vararg xy: Float) {
        val q = Path(); q.moveTo(xy[0], xy[1]); var i = 2
        while (i < xy.size) { q.lineTo(xy[i], xy[i+1]); i += 2 }; q.close()
        fill(color); c.drawPath(q, p)
    }
    override fun draw(canvas: Canvas) {
        if (bounds.isEmpty) return
        val saved = canvas.save()
        canvas.translate(bounds.left.toFloat(), bounds.top.toFloat())
        val s = min(bounds.width()/470f, bounds.height()/319f) * iconScale.coerceIn(0.01f,1f)
        canvas.translate((bounds.width()-470f*s)/2f, (bounds.height()-319f*s)/2f)
        canvas.scale(s,s)
        // A single layer applies alpha to the entire icon, not each overlapping shape.
        val layer = if (drawableAlpha != 255 || filter != null) {
            val lp = Paint().apply { alpha = drawableAlpha; colorFilter = filter }
            canvas.saveLayer(0f,0f,470f,319f,lp)
        } else -1
        val asset = art.pack(style,kind)
        if (asset != 0) {
            val bitmap = art.packedImage(asset)
            if (bitmap != null) {
                val size = if (showName) 253f else 314f
                val left = (470f-size)*.5f
                val top = if (showName) 1f else 2.5f
                fill(Color.WHITE)
                canvas.drawBitmap(bitmap,null,RectF(left,top,left+size,top+size),p)
                if (showName) {
                    p.typeface = Typeface.create("sans-serif-medium",Typeface.NORMAL)
                    p.textAlign = Paint.Align.CENTER
                    p.textSize = 38f
                    p.setShadowLayer(5f,0f,2f,Color.BLACK)
                    canvas.drawText(kind.title,235f,298f,p)
                    p.clearShadowLayer()
                }
                if (layer >= 0) canvas.restoreToCount(layer)
                canvas.restoreToCount(saved)
                return
            }
        }
        if (style == CarIconStyle.STANDARD && kind.original != 0) {
            val b = art.image(if (showName) kind.original else kind.noName)
            if (b != null) {
                fill(Color.WHITE)
                canvas.drawBitmap(b, null, RectF(0f,0f,470f,319f), p)
                if (layer >= 0) canvas.restoreToCount(layer)
                canvas.restoreToCount(saved); return
            }
        }
        val circle = style == CarIconStyle.CIRCLE
        val bg = if (circle) RectF(82f,6f,388f,312f) else RectF(5f,5f,465f,314f)
        val radius = when(style) { CarIconStyle.CIRCLE -> 153f; CarIconStyle.ROUNDED -> 74f; else -> 45f }
        if (style != CarIconStyle.PLAIN) {
            if (style == CarIconStyle.NEON) {
                for (i in 8 downTo 1) {
                    stroke(Color.argb(10 + (8-i)*4,Color.red(kind.color),Color.green(kind.color),Color.blue(kind.color)), i*2.7f)
                    canvas.drawRoundRect(bg, radius,radius,p)
                }
            }
            fill(if (style == CarIconStyle.GLASS) 0x306C8793 else 0xFF1C252D.toInt())
            canvas.drawRoundRect(bg,radius,radius,p)
            stroke(if (style == CarIconStyle.NEON) kind.color else 0x806B7780.toInt(), if (style == CarIconStyle.NEON) 4f else 2f)
            canvas.drawRoundRect(bg,radius,radius,p)
        }
        val y = if (showName) 123f else 159.5f
        canvas.save()
        canvas.translate(235f,y)
        val symbolScale = if (circle) 0.87f else 1f
        canvas.scale(symbolScale,symbolScale)
        drawSymbol(canvas)
        canvas.restore()
        if (showName) {
            fill(Color.WHITE); p.typeface = Typeface.create("sans-serif-medium",Typeface.NORMAL)
            p.textAlign = Paint.Align.CENTER; p.textSize = if (circle) 33f else 38f
            val maxWidth = if (circle) 240f else 418f
            if (p.measureText(kind.title)>maxWidth) p.textSize *= maxWidth/p.measureText(kind.title)
            canvas.drawText(kind.title,235f, if (circle) 248f else 258f,p)
        }
        if (layer >= 0) canvas.restoreToCount(layer)
        canvas.restoreToCount(saved)
    }

    private fun drawSymbol(c: Canvas) {
        val color = kind.color
        when(kind) {
            CarIconKind.BROWSER -> {
                stroke(color,7f); c.drawCircle(0f,0f,73f,p)
                stroke(color,4f); c.drawOval(RectF(-36f,-73f,36f,73f),p)
                c.drawLine(-73f,0f,73f,0f,p); c.drawLine(-59f,-42f,59f,-42f,p); c.drawLine(-59f,42f,59f,42f,p)
            }
            CarIconKind.YOUTUBE -> {
                fill(color); c.drawRoundRect(RectF(-93f,-65f,93f,65f),29f,29f,p)
                path(c,Color.WHITE,-24f,-38f,43f,0f,-24f,38f)
            }
            CarIconKind.AUTO -> {
                path(c,color,0f,-88f,79f,65f,0f,35f,-79f,65f)
                path(c,0xFFC6E4FF.toInt(),0f,-54f,0f,35f,-49f,55f)
                path(c,Color.WHITE,0f,-54f,49f,55f,0f,35f)
            }
            CarIconKind.MUSIC -> {
                drawMusicStar(c,p,0f,0f,94f)
            }
            CarIconKind.SETTINGS -> {
                fill(color)
                for (i in 0 until 8) {
                    val saved=c.save(); c.rotate(i*45f)
                    c.drawRoundRect(RectF(-15f,-89f,15f,-42f),6f,6f,p); c.restoreToCount(saved)
                }
                // Ring rather than painting a dark disk, so the transparent style stays transparent.
                stroke(color,35f); c.drawCircle(0f,0f,51f,p)
            }
        }
    }
}


// Asymmetric yellow burst based on the mark in the supplied desktop photo.
internal fun drawMusicStar(c:Canvas,p:Paint,x:Float,y:Float,r:Float){
    val star=Path()
    val radii=floatArrayOf(.89f,.85f,.95f,.89f,1f,.91f,.86f,1f,.93f,1f,.87f,.9f)
    for(i in 0 until 24){
        val angle=Math.toRadians(i*15.0-8.0)
        val len=r*if(i%2==0)radii[i/2] else .44f
        val px=x+cos(angle).toFloat()*len
        val py=y+sin(angle).toFloat()*len
        if(i==0)star.moveTo(px,py)else star.lineTo(px,py)
    }
    star.close()
    val paint=Paint(p).apply{
        style=Paint.Style.FILL_AND_STROKE
        strokeJoin=Paint.Join.ROUND
        strokeWidth=r*.045f
        shader=null
        color=0xFFFFE600.toInt()
    }
    c.drawPath(star,paint)
}
