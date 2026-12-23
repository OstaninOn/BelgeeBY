package by.belgeeby.linkbridge.car

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.widget.LinearLayout
import android.widget.TextView
import android.view.View

/** Gallery and custom color selector. The existing screen owns persistence. */
internal class CarClockStylePicker(
    context: Context,
    initialStyle: CarClockStyle,
    initialColor: Int,
    onStyle: (CarClockStyle) -> Unit,
    onColor: (Int) -> Unit
) : LinearLayout(context) {
    private val green = 0xFF00C853.toInt()
    private val tiles = mutableListOf<Pair<CarClockStyle, LinearLayout>>()
    private val previews = mutableListOf<CarClockView>()
    private var selected = initialStyle
    private var selectedColor = initialColor
    private var lastCustomColor = if (initialColor == 0) Color.WHITE else initialColor
    private lateinit var standardButton: TextView
    private lateinit var customButton: TextView
    private lateinit var palette: CarClockColorPalette
    private var clearFeedback: (() -> Unit)? = null
    private fun dp(value: Int) = (value * resources.displayMetrics.density + .5f).toInt()
    private fun backgroundFor(active: Boolean, fill: Int = 0xFF172127.toInt()) = GradientDrawable().apply {
        setColor(fill); cornerRadius = dp(8).toFloat()
        setStroke(dp(if (active) 2 else 1), if (active) green else 0xFF36434D.toInt())
    }
    private fun heading(title: String) = TextView(context).apply {
        text = title; textSize = 14f; setTextColor(Color.WHITE)
        typeface = Typeface.DEFAULT_BOLD; gravity = Gravity.CENTER_VERTICAL
    }
    init {
        orientation = VERTICAL
        layoutDirection = LAYOUT_DIRECTION_LTR
        addView(heading("Цифровые часы"), LayoutParams(-1,dp(32)))
        addGroup(CarClockStyle.values().filter { !it.isAnalog }, onStyle)
        addView(heading("Аналоговые часы"), LayoutParams(-1,dp(32)))
        addGroup(CarClockStyle.values().filter { it.isAnalog }, onStyle)
        addView(heading("Цвет часов"), LayoutParams(-1,dp(32)))
        val colorRow = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val colorButtons = LinearLayout(context).apply {
            orientation = VERTICAL
        }
        val paletteColumn = LinearLayout(context).apply {
            orientation = VERTICAL
        }
        colorRow.addView(colorButtons, LayoutParams(0, -2, 0.38f).apply {
            rightMargin = dp(6)
        })
        colorRow.addView(paletteColumn, LayoutParams(0, -2, 0.62f))
        fun modeButton(title: String) = TextView(context).apply {
            text = title
            textSize = 13f
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            setPadding(dp(7), 0, dp(7), 0)
            maxLines = 2
            includeFontPadding = false
            if (android.os.Build.VERSION.SDK_INT >= 26) {
                setAutoSizeTextTypeUniformWithConfiguration(9,13,1,android.util.TypedValue.COMPLEX_UNIT_SP)
            }
        }
        standardButton = modeButton("Стандарт")
        customButton = modeButton("Выбрать цвет")
        colorButtons.addView(standardButton, LayoutParams(-1, dp(40)).apply {
            bottomMargin = dp(6)
        })
        colorButtons.addView(customButton, LayoutParams(-1, dp(40)))
        addView(colorRow, LayoutParams(-1, -2).apply { bottomMargin = dp(6) })

        fun applyColor(color: Int) {
            if (selectedColor == color) return
            selectedColor = color
            if (color != 0) lastCustomColor = color
            previews.forEach { it.customColor = color }
            updateColorSelection()
            onColor(color)
        }
        val buttons = listOf(standardButton, customButton)
        val skins = buttons.associateWith { FtMenuGlass.glass(false, ::dp) to FtMenuGlass.glass(true, ::dp) }
        val pulses = buttons.associateWith { FtMenuGlass.pulse(it) }
        var lit: TextView? = null
        fun highlight(active: TextView?) {
            lit = active
            for (target in buttons) {
                val skin = skins.getValue(target)
                target.background = if (target === active) skin.second else skin.first
                target.setTextColor(if (target === active) 0xFFE0FFED.toInt() else Color.WHITE)
            }
        }
        fun resetFeedback() {
            for (target in buttons) {
                pulses.getValue(target).cancel()
                target.scaleX = 1f
                target.scaleY = 1f
            }
            highlight(null)
        }
        clearFeedback = { resetFeedback() }
        highlight(null)
        pulses.getValue(standardButton).addListener(object : android.animation.AnimatorListenerAdapter() {
            override fun onAnimationEnd(animation: android.animation.Animator) {
                if (lit === standardButton) highlight(null)
            }
        })
        fun press(target: TextView) {
            resetFeedback()
            highlight(target)
            pulses.getValue(target).start()
        }
        palette = CarClockColorPalette(context, lastCustomColor) { color ->
            if (lit != null) highlight(null)
            applyColor(color)
        }
        paletteColumn.addView(palette, LayoutParams(-1, dp(95)).apply { bottomMargin = dp(6) })
        standardButton.setOnClickListener {
            press(standardButton)
            applyColor(0)
        }
        customButton.setOnClickListener {
            press(customButton)
            if (selectedColor == 0) applyColor(lastCustomColor)
        }
        updateSelection()
    }
    override fun onVisibilityChanged(changedView: View, visibility: Int) {
        super.onVisibilityChanged(changedView, visibility)
        if (visibility != View.VISIBLE) clearFeedback?.invoke()
    }

    private fun addGroup(styles: List<CarClockStyle>, onStyle: (CarClockStyle) -> Unit) {
        val row = LinearLayout(context).apply { orientation = HORIZONTAL }
        styles.forEach { style ->
            val tile = LinearLayout(context).apply {
                orientation = VERTICAL; gravity = Gravity.CENTER; setPadding(dp(3),dp(3),dp(3),dp(3))
                contentDescription = style.title
            }
            val preview = CarClockView(context, thumbnail = true).apply {
                clockStyle = style; customColor = selectedColor
            }
            val caption = TextView(context).apply {
                text = style.title; textSize = 11f; setTextColor(Color.WHITE)
                gravity = Gravity.CENTER
                includeFontPadding = false
                maxLines = 2
                if (android.os.Build.VERSION.SDK_INT >= 26) {
                    setAutoSizeTextTypeUniformWithConfiguration(7,11,1,android.util.TypedValue.COMPLEX_UNIT_SP)
                }
                ellipsize = android.text.TextUtils.TruncateAt.END
            }
            tile.addView(preview,LayoutParams(-1,dp(if(style.isAnalog) 76 else 46)))
            tile.addView(caption,LayoutParams(-1,dp(26)))
            tile.setOnClickListener { selected = style; updateSelection(); onStyle(style) }
            previews.add(preview); tiles.add(style to tile)
            row.addView(tile,LayoutParams(0,-2,1f).apply { leftMargin=dp(1);rightMargin=dp(1) })
        }
        addView(row,LayoutParams(-1,-2).apply { bottomMargin=dp(5) })
    }
    private fun updateSelection() {
        tiles.forEach { (style,tile) -> tile.background = backgroundFor(style == selected); tile.isSelected = style == selected }
        updateColorSelection()
    }
    private fun updateColorSelection() {
        standardButton.isSelected = selectedColor == 0
        customButton.isSelected = selectedColor != 0
        palette.visibility = if (selectedColor != 0) View.VISIBLE else View.GONE
    }
}
