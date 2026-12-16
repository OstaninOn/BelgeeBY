package by.belgeeby.linkbridge.car

import android.content.SharedPreferences
import android.graphics.RectF
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.widget.FrameLayout
import kotlin.math.*

/** Moves existing clock layers together and the logo independently. No projection changes. */
internal class CarClockDragController(
    private val host: FrameLayout,
    private val prefs: SharedPreferences,
    private val row: View,
    private val frame: View,
    private val clock: CarClockView,
    logoView: View,
    private val canEdit: () -> Boolean,
    private val onActivated: () -> Unit,
    private val onChanged: () -> Unit
) {
    private class Group(val key: String, val views: List<View>) {
        var dx = 0f
        var dy = 0f
    }
    private val clocks = Group("clockPosition", listOf(row, frame))
    private val logo = Group("logoPosition", listOf(logoView))
    private val groups = listOf(clocks, logo)
    private val slop = ViewConfiguration.get(host.context).scaledTouchSlop.toFloat()
    private val amplitude = 2.5f * host.resources.displayMetrics.density
    private var candidate: Group? = null
    private var active = false
    private var consumeGesture = false
    private var pointerId = -1
    private var downX = 0f
    private var downY = 0f
    private var startX = 0f
    private var startY = 0f
    private var wiggleStart = 0L

    // Bounds of the visible analogue dial/date, not the large transparent clock row.
    private fun localBounds(view: View): RectF {
        val w = view.width.toFloat()
        val h = view.height.toFloat()
        if (view !== row) return RectF(0f, 0f, w, h)
        if (clock.clockStyle.isAnalog) {
            val dial = min(h * .97f, w * (if (clock.showDate) .48f else .97f))
            val dateWidth = if (clock.showDate) min(w * .50f, dial * 1.65f) else 0f
            val gap = if (clock.showDate) min(h * .11f, w * .035f) else 0f
            val total = dial + gap + dateWidth
            return RectF((w-total)/2f, (h-dial)/2f, (w+total)/2f, (h+dial)/2f)
        }
        if (!clock.showDate) {
            // Conservative content box for the time-only digital styles.
            val content = min(w, h * 2.8f)
            return RectF((w-content)/2f, 0f, (w+content)/2f, h)
        }
        return RectF(0f, 0f, w, h)
    }

    private fun bounds(group: Group): RectF? {
        var union: RectF? = null
        for (view in group.views) {
            if (view.visibility != View.VISIBLE || view.width <= 0 || view.height <= 0) continue
            val rect = localBounds(view)
            view.matrix.mapRect(rect)
            // Remove the previous translation, but keep the existing scale and pivot.
            rect.offset(view.left - view.translationX, view.top - view.translationY)
            val old = union
            if (old == null) union = rect else old.union(rect)
        }
        return union
    }

    private fun clamp(value: Float, low: Float, high: Float): Float =
        if (low <= high) value.coerceIn(low, high) else (low + high) / 2f

    private fun place(group: Group, x: Float, y: Float, wiggle: Float = 0f) {
        val b = bounds(group) ?: return
        if (host.width <= 0 || host.height <= 0) return
        group.dx = clamp(x, -b.left, host.width - b.right)
        group.dy = clamp(y, -b.top, host.height - b.bottom)
        val actualX = clamp(group.dx + wiggle, -b.left, host.width - b.right)
        group.views.forEach { view ->
            view.translationX = actualX
            view.translationY = group.dy
        }
        onChanged()
    }

    private fun restore(group: Group) {
        val b = bounds(group) ?: return
        if (host.width <= 0 || host.height <= 0) return
        val xKey = "${group.key}X"
        val yKey = "${group.key}Y"
        if (prefs.contains(xKey) && prefs.contains(yKey)) {
            val x = prefs.getFloat(xKey, .5f).coerceIn(0f, 1f) * host.width - b.centerX()
            val y = prefs.getFloat(yKey, .5f).coerceIn(0f, 1f) * host.height - b.centerY()
            place(group, x, y)
        } else {
            // Keep the original position until the user moves an element.
            place(group, 0f, 0f)
        }
    }

    private val refreshTask = Runnable {
        if (!active && host.isAttachedToWindow && host.width > 0 && host.height > 0) {
            groups.forEach { restore(it) }
        }
    }

    /** Called after changes of style, date, frame, scale and layout. */
    fun refresh() {
        host.removeCallbacks(refreshTask)
        host.post(refreshTask)
    }

    private val wiggleTask = object : Runnable {
        override fun run() {
            val g = candidate ?: return
            if (!active) return
            if (!canEdit() || !host.isShown) {
                end(false)
                return
            }
            val phase = (SystemClock.uptimeMillis() - wiggleStart) / 1000.0 * 2.0 * PI * 3.5
            place(g, g.dx, g.dy, amplitude * sin(phase).toFloat())
            host.postDelayed(this, 32L)
        }
    }

    private val holdTask = Runnable {
        val g = candidate
        if (g != null && !active && canEdit() && host.isShown && bounds(g) != null) {
            active = true
            consumeGesture = true
            startX = g.dx
            startY = g.dy
            onActivated() // cancel the old tile click, if one was pending
            wiggleStart = SystemClock.uptimeMillis()
            host.post(wiggleTask)
        } else {
            candidate = null
        }
    }

    init {
        val listener = View.OnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> refresh() }
        host.addOnLayoutChangeListener(listener)
        groups.flatMap { it.views }.forEach { it.addOnLayoutChangeListener(listener) }
        host.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) { refresh() }
            override fun onViewDetachedFromWindow(v: View) {
                cancel()
                host.removeCallbacks(refreshTask)
            }
        })
        refresh()
    }

    private fun hit(group: Group, x: Float, y: Float): Boolean {
        val b = bounds(group) ?: return false
        b.offset(group.dx, group.dy)
        return b.contains(x, y)
    }

    private fun end(commit: Boolean) {
        host.removeCallbacks(holdTask)
        host.removeCallbacks(wiggleTask)
        val g = candidate
        if (active && g != null) {
            if (commit && host.width > 0 && host.height > 0 && canEdit()) {
                place(g, g.dx, g.dy)
                val b = bounds(g)
                if (b != null) {
                    prefs.edit()
                        .putFloat("${g.key}X", ((b.centerX() + g.dx) / host.width).coerceIn(0f, 1f))
                        .putFloat("${g.key}Y", ((b.centerY() + g.dy) / host.height).coerceIn(0f, 1f))
                        .apply()
                }
            } else {
                place(g, startX, startY)
            }
        }
        active = false
        candidate = null
        pointerId = -1
    }

    fun cancel() {
        end(false)
        consumeGesture = false
    }

    /** Coordinates come from the existing launcher touch router, in its own pixels. */
    fun handle(e: TouchPointers.Event, allowStart: Boolean): Boolean {
        if (e.action == MotionEvent.ACTION_DOWN) {
            cancel()
            if (!allowStart || !canEdit() || !host.isShown) return false
            val p = e.pointers.firstOrNull() ?: return false
            val x = p.x - host.left
            val y = p.y - host.top
            val g = groups.firstOrNull { hit(it, x, y) } ?: return false
            candidate = g
            pointerId = p.id
            downX = x
            downY = y
            host.postDelayed(holdTask, 1000L)
            // A short tap still goes through the original menu/tile logic.
            return false
        }
        val consumed = consumeGesture
        if (!canEdit() || !host.isShown) {
            end(false)
            if (e.action == MotionEvent.ACTION_UP || e.action == MotionEvent.ACTION_CANCEL) consumeGesture = false
            return consumed
        }
        val p = e.pointers.firstOrNull { it.id == pointerId }
        when (e.action) {
            MotionEvent.ACTION_MOVE -> {
                if (p == null) end(false)
                else {
                    val dx = p.x - host.left - downX
                    val dy = p.y - host.top - downY
                    val g = candidate
                    if (active && g != null) place(g, startX + dx, startY + dy)
                    else if (dx * dx + dy * dy > slop * slop) end(false)
                }
            }
            MotionEvent.ACTION_UP -> {
                val g = candidate
                if (active && p != null && g != null) {
                    place(g, startX + p.x - host.left - downX, startY + p.y - host.top - downY)
                }
                end(p != null)
                consumeGesture = false
            }
            MotionEvent.ACTION_CANCEL -> { end(false); consumeGesture = false }
            MotionEvent.ACTION_POINTER_DOWN, MotionEvent.ACTION_POINTER_UP -> end(false)
        }
        return consumed
    }
}
