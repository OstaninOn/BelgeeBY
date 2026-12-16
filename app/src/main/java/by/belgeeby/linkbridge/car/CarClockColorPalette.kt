package by.belgeeby.linkbridge.car

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ComposeShader
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.RectF
import android.graphics.Shader
import android.view.MotionEvent
import android.view.View

/** HSV picker: saturation/brightness field and continuous hue strip. */
internal class CarClockColorPalette(
    context: Context,
    initialColor: Int,
    private val onColor: (Int) -> Unit
) : View(context) {
    private val hsv = FloatArray(3).also { Color.colorToHSV(initialColor, it) }
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val field = RectF()
    private val hueBar = RectF()
    private val density = resources.displayMetrics.density
    private var fieldShader: Shader? = null
    private var hueShader: Shader? = null
    private var activeArea = 0
    private var activePointer = -1

    init {
        isClickable = true
        contentDescription = "Палитра цвета часов: насыщенность, яркость и оттенок"
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        val inset = 9f * density
        val barHeight = 24f * density
        val gap = 12f * density
        field.set(inset, inset, w - inset, h - inset - barHeight - gap)
        hueBar.set(inset, field.bottom + gap, w - inset, h - inset)
        if (field.width() <= 0f || field.height() <= 0f || hueBar.width() <= 0f) return
        hueShader = LinearGradient(hueBar.left, 0f, hueBar.right, 0f,
            intArrayOf(Color.RED, Color.YELLOW, Color.GREEN, Color.CYAN, Color.BLUE, Color.MAGENTA, Color.RED),
            null, Shader.TileMode.CLAMP)
        rebuildField()
    }

    private fun rebuildField() {
        if (field.width() <= 0f || field.height() <= 0f) return
        val hueColor = Color.HSVToColor(floatArrayOf(hsv[0], 1f, 1f))
        val saturation = LinearGradient(field.left, 0f, field.right, 0f,
            Color.WHITE, hueColor, Shader.TileMode.CLAMP)
        val brightness = LinearGradient(0f, field.top, 0f, field.bottom,
            Color.WHITE, Color.BLACK, Shader.TileMode.CLAMP)
        fieldShader = ComposeShader(saturation, brightness, PorterDuff.Mode.MULTIPLY)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (field.width() <= 0f || field.height() <= 0f) return
        paint.style = Paint.Style.FILL
        paint.shader = fieldShader
        canvas.drawRoundRect(field, 5f * density, 5f * density, paint)
        paint.shader = hueShader
        canvas.drawRoundRect(hueBar, 5f * density, 5f * density, paint)
        paint.shader = null
        val x = field.left + hsv[1] * field.width()
        val y = field.top + (1f - hsv[2]) * field.height()
        marker(canvas, x, y)
        marker(canvas, hueBar.left + hsv[0] / 360f * hueBar.width(), hueBar.centerY())
    }

    private fun marker(canvas: Canvas, x: Float, y: Float) {
        paint.style = Paint.Style.STROKE
        paint.color = Color.BLACK; paint.strokeWidth = 3.5f * density
        canvas.drawCircle(x, y, 7f * density, paint)
        paint.color = Color.WHITE; paint.strokeWidth = 1.8f * density
        canvas.drawCircle(x, y, 7f * density, paint)
        paint.style = Paint.Style.FILL
    }

    private fun select(x: Float, y: Float) {
        if (activeArea == 1) {
            hsv[1] = ((x - field.left) / field.width()).coerceIn(0f, 1f)
            hsv[2] = (1f - (y - field.top) / field.height()).coerceIn(0f, 1f)
        } else if (activeArea == 2) {
            hsv[0] = (((x - hueBar.left) / hueBar.width()).coerceIn(0f, 1f) * 360f).coerceAtMost(359.999f)
            // Make a newly selected hue visible even if the previous color was white/black.
            if (hsv[1] < 0.01f) hsv[1] = 1f
            if (hsv[2] < 0.01f) hsv[2] = 1f
            rebuildField()
        }
        onColor(Color.HSVToColor(hsv))
        invalidate()
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                if (field.width() <= 0f || field.height() <= 0f) return false
                val x = event.x; val y = event.y
                activeArea = when {
                    y >= field.top - density * 4 && y <= field.bottom + density * 4 -> 1
                    y >= hueBar.top - density * 4 && y <= hueBar.bottom + density * 4 -> 2
                    else -> 0
                }
                if (activeArea == 0) return false
                activePointer = event.getPointerId(0)
                parent?.requestDisallowInterceptTouchEvent(true)
                select(x, y)
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                val index = event.findPointerIndex(activePointer)
                if (index >= 0 && activeArea != 0) select(event.getX(index), event.getY(index))
                return true
            }
            MotionEvent.ACTION_POINTER_UP -> {
                if (event.getPointerId(event.actionIndex) == activePointer) finishGesture()
                return true
            }
            MotionEvent.ACTION_UP -> {
                if (activeArea != 0) {
                    select(event.x, event.y)
                    performClick()
                }
                finishGesture()
                return true
            }
            MotionEvent.ACTION_CANCEL -> { finishGesture(); return true }
        }
        return activeArea != 0
    }

    private fun finishGesture() {
        activeArea = 0
        activePointer = -1
        parent?.requestDisallowInterceptTouchEvent(false)
    }

    override fun performClick(): Boolean { super.performClick(); return true }
}
