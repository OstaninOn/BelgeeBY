package by.belgeeby.linkbridge.car

import android.content.Context
import android.content.res.Configuration
import android.util.TypedValue
import android.view.ContextThemeWrapper
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import kotlin.math.roundToInt

/** Enlarges only the settings UI, not the car projection or desktop. */
internal object CarSettingsSizing {
    private const val SCALE = 1.8f
    private const val PREVIEW_SCALE = 1.35f

    fun context(base: Context, phonePreview: Boolean): Context {
        if (phonePreview) return base
        // Keep the original display and theme; change density only for controls.
        val config = Configuration().apply {
            densityDpi = (base.resources.displayMetrics.densityDpi * SCALE).roundToInt()
        }
        return ContextThemeWrapper(base, 0).apply { applyOverrideConfiguration(config) }
    }

    /** Call once after constructing the complete settings card. Native Switch/SeekBar
     * views already use the larger theme; legacy explicit pixel heights still need scaling.
     * Self-contained pickers already use the new density for their whole subtree. */
    fun apply(
        card: ViewGroup,
        sidebar: View,
        rightPanel: View,
        clockPreview: View,
        wallpaperPreview: View,
        enlargedContext: Context,
        phonePreview: Boolean
    ) {
        if (phonePreview) return
        fun scaled(value: Int, factor: Float = SCALE): Int =
            if (value > 0) (value * factor).roundToInt().coerceAtLeast(1) else value

        fun resize(view: View) {
            val preview = view === clockPreview || view === wallpaperPreview
            val factor = if (preview) PREVIEW_SCALE else SCALE
            val nativeSized = view.context === enlargedContext
            val lp = view.layoutParams
            if (lp != null) {
                // Preserve weights, match-parent and wrap-content. Horizontal flexible
                // space remains available for long captions and the scrollbar.
                lp.height = scaled(lp.height, factor)
                lp.width = scaled(lp.width, if (preview) PREVIEW_SCALE else 1.5f)
                if (lp is ViewGroup.MarginLayoutParams) {
                    lp.topMargin = scaled(lp.topMargin, 1.35f)
                    lp.bottomMargin = scaled(lp.bottomMargin, 1.35f)
                }
                view.layoutParams = lp
            }
            // Picker roots own their layout and all children in the enlarged context.
            if (nativeSized && view is ViewGroup) return
            if (!nativeSized && view is TextView) {
                view.setTextSize(TypedValue.COMPLEX_UNIT_PX, view.textSize * SCALE)
            }
            if (!nativeSized && !preview) {
                view.minimumHeight = scaled(view.minimumHeight)
                view.minimumWidth = scaled(view.minimumWidth, 1.5f)
                view.setPadding(view.paddingLeft, scaled(view.paddingTop, 1.35f),
                    view.paddingRight, scaled(view.paddingBottom, 1.35f))
            }
            if (view is ViewGroup) {
                for (i in 0 until view.childCount) resize(view.getChildAt(i))
            }
        }
        // Do not resize the card: the existing 85%-width geometry, clipping and
        // iPhone-style animation remain responsible for its position and size.
        for (i in 0 until card.childCount) resize(card.getChildAt(i))
        (sidebar.layoutParams as? LinearLayout.LayoutParams)?.let {
            it.weight = .33f
            sidebar.layoutParams = it
        }
        (rightPanel.layoutParams as? LinearLayout.LayoutParams)?.let {
            it.weight = .67f
            rightPanel.layoutParams = it
        }
        card.requestLayout()
    }
}
