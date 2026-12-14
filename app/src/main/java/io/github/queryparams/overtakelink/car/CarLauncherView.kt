package io.github.queryparams.overtakelink.car

import android.content.Context
import android.graphics.Color
import android.graphics.Rect
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.SystemClock
import android.view.InputDevice
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import com.andrerinas.openheadunit.R
import io.github.queryparams.overtakelink.BrowserPanel

/** Local overlay on the existing car display; never creates an Activity or a new display. */
internal class CarLauncherView(
    context: Context,
    private val onAutoRequested: () -> Unit,
    private val parkedVerified: () -> Boolean,
) : FrameLayout(context) {
    companion object {
        // Coordinates relative to the projected AA area, not the car's own sidebar.
        internal fun dockLayout(width: Int, height: Int): FrameLayout.LayoutParams {
            val size = (height * 0.089f).toInt().coerceAtLeast(1)
            return FrameLayout.LayoutParams(size, size, Gravity.TOP or Gravity.LEFT).apply {
                leftMargin = (width * 0.030f - size / 2f).toInt().coerceAtLeast(0)
                topMargin = (height * 0.218f - size / 2f).toInt().coerceAtLeast(0)
            }
        }

        internal fun styleDock(view: TextView, size: Int) {
            view.text = "BY"
            view.gravity = Gravity.CENTER
            view.setTextColor(Color.WHITE)
            view.typeface = Typeface.DEFAULT_BOLD
            view.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, size * 0.45f)
            view.background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = size * 0.35f
                setColor(0xFFE53935.toInt())
                setStroke((size * 0.070f).toInt().coerceAtLeast(1), 0xFF808080.toInt())
            }
        }
    }

    private val menu = FrameLayout(context)
    private val toggle = TextView(context)
    private val autoTile: View
    private val browserTile: View
    private val youtubeTile: View
    private val connectionStatus: TextView
    private var webPanel: BrowserPanel? = null
    private var webGesture = false
    private var webDownTime = 0L
    private val parkingWatchdog = object : Runnable {
        override fun run() {
            if (webPanel == null) return
            if (!parkedVerified()) closeWeb() else postDelayed(this, 100)
        }
    }
    var onPreviewClose: (() -> Unit)? = null
    private var available = false
    private var open = false
    private var pressedTarget: View? = null

    init {
        // The approved artwork covers only our projection, not the car's own sidebar.
        menu.setBackgroundColor(0xFF080F16.toInt())
        val artwork = ImageView(context).apply {
            setImageResource(R.drawable.belgee_mountain_menu)
            scaleType = ImageView.ScaleType.FIT_XY
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }
        menu.addView(artwork, LayoutParams(-1, -1))

        // The visible icons are part of the artwork. Independent hit targets follow
        // the same proportions on every projection size, including 1760 x 720.
        val hitLayout = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            layoutDirection = View.LAYOUT_DIRECTION_LTR
        }
        hitLayout.addView(View(context), LinearLayout.LayoutParams(-1, 0, 0.22f))
        val tiles = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutDirection = View.LAYOUT_DIRECTION_LTR
        }
        hitLayout.addView(tiles, LinearLayout.LayoutParams(-1, 0, 0.45f))
        hitLayout.addView(View(context), LinearLayout.LayoutParams(-1, 0, 0.33f))
        browserTile = tile(context.getString(R.string.ol_launcher_browser), false)
        youtubeTile = tile("YouTube", false)
        autoTile = tile("Android Auto", true)
        tiles.addView(View(context), LinearLayout.LayoutParams(0, -1, 0.08f))
        for (item in listOf(browserTile, youtubeTile, autoTile)) {
            tiles.addView(item, LinearLayout.LayoutParams(0, -1, 0.28f))
        }
        tiles.addView(View(context), LinearLayout.LayoutParams(0, -1, 0.08f))
        menu.addView(hitLayout, LayoutParams(-1, -1))

        // Keep the existing safety and connection messages readable without
        // introducing a toolbar or a frame around any of the icons.
        connectionStatus = label("", 12f, Color.WHITE)

        val clockRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }

        val clock = android.widget.TextClock(context).apply {
            format12Hour = "HH:mm"
            format24Hour = "HH:mm"
            setTextColor(Color.WHITE)
            typeface = Typeface.DEFAULT_BOLD
            includeFontPadding = false
            gravity = Gravity.CENTER
            setSingleLine(true)
        }

        val separator = View(context).apply {
            setBackgroundColor(0xFF00E85B.toInt())
        }

        val date = android.widget.TextClock(context).apply {
            format12Hour = "EEEE · dd MMMM yyyy"
            format24Hour = "EEEE · dd MMMM yyyy"
            setTextColor(Color.WHITE)
            typeface = Typeface.DEFAULT
            includeFontPadding = false
            gravity = Gravity.CENTER
            setSingleLine(true)
        }

        clockRow.addView(clock,
            LinearLayout.LayoutParams(0, -1, 0.40f))

        clockRow.addView(separator,
            LinearLayout.LayoutParams(dp(2), dp(40)))

        clockRow.addView(date,
            LinearLayout.LayoutParams(0, -1, 0.60f))

        menu.addView(clockRow, LayoutParams(0, 0))

        menu.addOnLayoutChangeListener { _, l, t, r, b,
                                         oldL, oldT, oldR, oldB ->

            val w = r - l
            val h = b - t

            if (w > 0 && h > 0 &&
                (w != oldR - oldL || h != oldB - oldT)) {

                clockRow.layoutParams = LayoutParams(
                    (w * 0.54f).toInt(),
                    (h * 0.17f).toInt(),
                    Gravity.TOP or Gravity.LEFT
                ).apply {
                    leftMargin = (w * 0.23f).toInt()
                    topMargin = (h * 0.753f).toInt()
                }

                clock.setTextSize(
                    android.util.TypedValue.COMPLEX_UNIT_PX,
                    h * 0.12f
                )

                date.setTextSize(
                    android.util.TypedValue.COMPLEX_UNIT_PX,
                    h * 0.047f
                )

                separator.layoutParams =
                    LinearLayout.LayoutParams(
                        dp(2), (h * 0.10f).toInt()
                    )
            }
        }
        addView(menu, LayoutParams(-1, -1))

        toggle.apply {
            text = "BY"
            gravity = Gravity.CENTER
            setTextColor(Color.WHITE)
            textSize = 16f
            typeface = Typeface.DEFAULT_BOLD
            contentDescription = context.getString(R.string.ol_launcher_open)
            background = rounded(0xF2222933.toInt(), 12, 0xFF36D381.toInt())
        }
        addView(toggle, LayoutParams(dp(56), dp(48), Gravity.TOP or Gravity.RIGHT).apply {
            topMargin = dp(8); rightMargin = dp(8)
        })
        setAvailable(false)
    }

    private fun dp(value: Int) = (value * resources.displayMetrics.density + 0.5f).toInt()

    private fun rounded(fill: Int, radius: Int, stroke: Int = Color.TRANSPARENT) = GradientDrawable().apply {
        setColor(fill)
        cornerRadius = dp(radius).toFloat()
        setStroke(dp(1), stroke)
    }

    private fun label(value: String, size: Float, color: Int, bold: Boolean = false) = TextView(context).apply {
        text = value
        textSize = size
        setTextColor(color)
        gravity = Gravity.CENTER
        if (bold) typeface = Typeface.DEFAULT_BOLD
    }

    private fun tile(name: String, enabled: Boolean) = View(context).apply {
        contentDescription = if (enabled) name else
            "$name — ${context.getString(R.string.ol_launcher_unavailable)}"
        isEnabled = enabled
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_YES
    }

    /** Called once when the private car display is ready, not when AA supplies its first frame. */
    fun startMenu() {
        available = true
        visibility = View.VISIBLE
        setOpen(true)
    }

    fun setStatus(text: String) {
        connectionStatus.text = text.replace('\n', ' ')
    }

    fun openMenu() {
        closeWeb()
        setOpen(true)
    }

    fun setAvailable(value: Boolean) {
        if (!value) {
            available = false
            closeWeb()
            setOpen(false)
            pressedTarget = null
            webGesture = false
        } else if (!available) {
            startMenu()
        }
        visibility = if (value) View.VISIBLE else View.GONE
    }

    private fun setOpen(value: Boolean) {
        open = value && available
        menu.visibility = if (open) View.VISIBLE else View.GONE
        toggle.visibility = if (webPanel == null) View.VISIBLE else View.GONE
        updateToggleLayout()
        toggle.contentDescription = context.getString(if (open) R.string.ol_launcher_close else R.string.ol_launcher_open)
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        updateToggleLayout()
    }

    private fun updateToggleLayout() {
        if (open) {
            toggle.text = "×"
            toggle.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 35f)
            toggle.background = rounded(0xF2222933.toInt(), 20)
            toggle.layoutParams = LayoutParams(dp(56), dp(48), Gravity.TOP or Gravity.RIGHT).apply {
                topMargin = dp(8); rightMargin = dp(8)
            }
        } else if (width > 0 && height > 0) {
            val lp = dockLayout(width, height)
            styleDock(toggle, lp.width)
            toggle.layoutParams = lp
        }
    }

    private fun showAuto() {
        closeWeb()
        setOpen(false)
        onAutoRequested()
    }

    private fun openWeb(youtube: Boolean) {
        // A verified vehicle parking signal is required. No signal = no WebView on the GU.
        if (!available || !parkedVerified()) return
        closeWeb()
        val panel = BrowserPanel(context, youtube, Runnable { closeWeb() })
        webPanel = panel
        addView(panel, LayoutParams(-1, -1))
        setOpen(false)
        post(parkingWatchdog)
    }

    private fun closeWeb() {
        removeCallbacks(parkingWatchdog)
        val panel = webPanel ?: return
        webPanel = null
        removeView(panel)
        panel.release()
        setOpen(available)
    }

    /** QDLink supplies raw touch frames, not Android window events. */
    private fun sendWebTouch(e: TouchPointers.Event) {
        if (!parkedVerified()) {
            closeWeb()
            return
        }
        val panel = webPanel ?: return
        if (e.pointers.isEmpty() || e.pointers.any { it.id !in 0..31 }) return
        val now = SystemClock.uptimeMillis()
        if (e.action == MotionEvent.ACTION_DOWN) webDownTime = now
        val properties = e.pointers.map { p -> MotionEvent.PointerProperties().apply {
            id = p.id
            toolType = MotionEvent.TOOL_TYPE_FINGER
        } }.toTypedArray()
        val coords = e.pointers.map { p -> MotionEvent.PointerCoords().apply {
            x = p.x
            y = p.y
            pressure = 1f
            size = 1f
        } }.toTypedArray()
        val action = if (e.action == MotionEvent.ACTION_POINTER_DOWN || e.action == MotionEvent.ACTION_POINTER_UP)
            e.action or (e.actionIndex shl MotionEvent.ACTION_POINTER_INDEX_SHIFT) else e.action
        val event = MotionEvent.obtain(webDownTime, now, action, properties.size, properties, coords,
            0, 0, 1f, 1f, 0, 0, InputDevice.SOURCE_TOUCHSCREEN, 0)
        try { panel.dispatchTouchEvent(event) } finally { event.recycle() }
    }

    private fun contains(target: View, p: TouchPointers.Pointer): Boolean {
        if (!available || !target.isShown || target.width <= 0 || target.height <= 0) return false
        val rect = Rect()
        target.getDrawingRect(rect)
        offsetDescendantRectToMyCoords(target, rect)
        return p.x >= rect.left && p.x < rect.right && p.y >= rect.top && p.y < rect.bottom
    }

    /** Only the initial DOWN chooses the recipient for the entire gesture. */
    fun ownsDown(p: TouchPointers.Pointer) = available && (open || webPanel != null || contains(toggle, p))

    fun handleTouch(e: TouchPointers.Event) {
        if (e.action == MotionEvent.ACTION_DOWN) webGesture = webPanel != null
        if (webGesture) {
            sendWebTouch(e)
            if (e.action == MotionEvent.ACTION_UP || e.action == MotionEvent.ACTION_CANCEL) webGesture = false
            return
        }
        val p = e.pointers.firstOrNull()
        when (e.action) {
            MotionEvent.ACTION_DOWN -> pressedTarget = when {
                p == null -> null
                contains(toggle, p) -> toggle
                open && contains(autoTile, p) -> autoTile
                open && contains(browserTile, p) -> browserTile
                open && contains(youtubeTile, p) -> youtubeTile
                else -> null
            }
            MotionEvent.ACTION_POINTER_DOWN, MotionEvent.ACTION_POINTER_UP, MotionEvent.ACTION_CANCEL -> pressedTarget = null
            MotionEvent.ACTION_MOVE -> if (p == null || pressedTarget?.let { contains(it, p) } != true) pressedTarget = null
            MotionEvent.ACTION_UP -> {
                val target = pressedTarget
                pressedTarget = null
                if (p != null && target != null && contains(target, p)) {
                    when (target) {
                        toggle -> if (open) {
                            val closePreview = onPreviewClose
                            if (closePreview != null) closePreview() else showAuto()
                        } else setOpen(true)
                        autoTile -> showAuto()
                        browserTile -> openWeb(false)
                        youtubeTile -> openWeb(true)
                        else -> Unit
                    }
                }
            }
        }
    }
}
