package by.belgeeby.linkbridge.car

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.graphics.drawable.GradientDrawable
import android.view.View
import android.view.animation.LinearInterpolator
import android.widget.FrameLayout
import kotlin.math.min
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.sin

/** Animates only the existing settings card, never the launcher or its icon controller. */
internal class CarSettingsMotion(
    private val panel: FrameLayout,
    private val icon: View
) {
    private var animator: ValueAnimator? = null
    private var pendingCard: View? = null
    private var pendingLayout: View.OnLayoutChangeListener? = null
    private var pendingTimeout: Runnable? = null
    private var activeCard: View? = null
    private var originalRadius: Float? = null
    private var originalBackground: GradientDrawable? = null
    private var originalPivotX = 0f
    private var originalPivotY = 0f
    private var savedTransform = false
    var isAnimating = false
        private set

    init {
        panel.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) = Unit
            override fun onViewDetachedFromWindow(v: View) { hideImmediately() }
        })
    }

    fun open() {
        if (isAnimating || panel.visibility == View.VISIBLE) return
        val card = panel.getChildAt(0)
        panel.visibility = View.VISIBLE
        if (card == null) return
        isAnimating = true
        panel.alpha = 0f
        if (ready(card)) {
            animate(card, true)
        } else {
            // First opening: GONE children may have no measured dimensions yet.
            pendingCard = card
            val listener = View.OnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
                if (pendingCard === card && ready(card)) {
                    clearPending()
                    animate(card, true)
                }
            }
            pendingLayout = listener
            card.addOnLayoutChangeListener(listener)
            val timeout = Runnable {
                if (pendingCard === card) {
                    clearPending()
                    if (ready(card)) animate(card, true) else finish(true)
                }
            }
            pendingTimeout = timeout
            panel.postDelayed(timeout, 160L)
        }
    }

    fun close() {
        if (panel.visibility != View.VISIBLE) return
        if (isAnimating) return
        val card = panel.getChildAt(0)
        if (card == null || !ready(card)) { hideImmediately(); return }
        isAnimating = true
        animate(card, false)
    }

    /** Disconnect, switching to AA, detach: close immediately, not via a delayed animation. */
    fun hideImmediately() {
        clearPending()
        val running = animator
        animator = null
        running?.cancel()
        finish(false)
    }

    private fun clearPending() {
        val card = pendingCard
        val listener = pendingLayout
        if (card != null && listener != null) card.removeOnLayoutChangeListener(listener)
        pendingTimeout?.let { panel.removeCallbacks(it) }
        pendingCard = null
        pendingLayout = null
        pendingTimeout = null
    }

    private fun ready(card: View) = card.width > 0 && card.height > 0 &&
        panel.width > 0 && panel.height > 0

    // Both views have the same window/root, including in the car Presentation.
    // Use real translations so the origin follows a moved Settings icon.
    private fun location(view: View): Pair<Float, Float> {
        var x = 0f
        var y = 0f
        var current: View? = view
        while (current != null) {
            x += current.left + current.translationX
            y += current.top + current.translationY
            val parent = current.parent as? View
            if (parent != null) { x -= parent.scrollX; y -= parent.scrollY }
            current = parent
        }
        return x to y
    }

    private fun animate(card: View, opening: Boolean) {
        activeCard = card
        originalPivotX = card.pivotX
        originalPivotY = card.pivotY
        savedTransform = true
        val (cardX, cardY) = location(card)
        val (iconX, iconY) = location(icon)
        val hasIcon = icon.width > 0 && icon.height > 0
        val dx = if (hasIcon) iconX + icon.width / 2f - (cardX + card.width / 2f) else 0f
        val dy = if (hasIcon) iconY + icon.height / 2f - (cardY + card.height / 2f) else 0f
        val sx = if (hasIcon) (icon.width * abs(icon.scaleX) / card.width).coerceIn(.045f, 1f) else .08f
        val sy = if (hasIcon) (icon.height * abs(icon.scaleY) / card.height).coerceIn(.06f, 1f) else .13f
        card.pivotX = card.width / 2f
        card.pivotY = card.height / 2f
        val background = card.background as? GradientDrawable
        originalBackground = background
        originalRadius = background?.cornerRadius
        val largeRadius = min(card.width, card.height) * .20f

        fun draw(fraction: Float) {
            // iOS-inspired icon-to-window transition: a shared spring progress
            // keeps both axes synchronized, without the previous drop stretch.
            val t = fraction.coerceIn(0f, 1f)
            val g = if (opening) spring(t) else 1f - smooth(t)
            val p = g.coerceIn(0f, 1f)
            // A tiny overshoot is allowed only within the available panel.
            val maxX = (panel.width.toFloat() / card.width).coerceAtLeast(1f)
            val maxY = (panel.height.toFloat() / card.height).coerceAtLeast(1f)
            card.scaleX = (sx + (1f - sx) * g).coerceAtMost(maxX)
            card.scaleY = (sy + (1f - sy) * g).coerceAtMost(maxY)
            card.translationX = dx * (1f - p)
            card.translationY = dy * (1f - p)
            panel.alpha = smooth((p / .38f).coerceIn(0f, 1f))
            val radius = originalRadius
            if (background != null && radius != null) {
                background.cornerRadius = radius + (maxOf(radius, largeRadius) - radius) * (1f - p)
                card.invalidateOutline()
            }
            panel.invalidate()
        }

        draw(0f)
        val next = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = if (opening) 420L else 320L
            interpolator = LinearInterpolator()
            addUpdateListener { draw(it.animatedValue as Float) }
            addListener(object : AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: Animator) {
                    if (animator === animation) {
                        animator = null
                        finish(opening)
                    }
                }
            })
        }
        animator = next
        next.start()
    }

    private fun finish(show: Boolean) {
        // Hide before restoring the normal transform, so closing never flashes full size.
        if (!show) panel.visibility = View.GONE
        activeCard?.let { card ->
            if (savedTransform) {
                card.scaleX = 1f; card.scaleY = 1f
                card.translationX = 0f; card.translationY = 0f
                card.pivotX = originalPivotX; card.pivotY = originalPivotY
                originalRadius?.let { originalBackground?.cornerRadius = it }
                card.invalidateOutline()
            }
        }
        activeCard = null
        originalBackground = null
        originalRadius = null
        savedTransform = false
        panel.alpha = 1f
        isAnimating = false
        if (show) panel.visibility = View.VISIBLE
        panel.invalidate()
    }

    private fun smooth(t: Float) = t * t * (3f - 2f * t)
    private fun spring(t: Float): Float {
        if (t <= 0f) return 0f
        if (t >= 1f) return 1f
        val u = t.toDouble()
        val raw = 1.0 - exp(-7.5 * u) * (cos(5.0 * u) + 1.5 * sin(5.0 * u))
        // Settle exactly at rest in the final fifth (no end-frame jump).
        val settle = smooth(((t - .8f) / .2f).coerceIn(0f, 1f))
        return (raw + (1.0 - raw) * settle).toFloat().coerceIn(0f, 1.01f)
    }
}
