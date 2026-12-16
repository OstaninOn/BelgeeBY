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
    private lateinit var colorSample: View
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
            text = title; textSize = 14f; setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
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
        colorSample = View(context).apply { importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO }
        palette = CarClockColorPalette(context, lastCustomColor) { color ->
            applyColor(color)
        }
        paletteColumn.addView(palette, LayoutParams(-1, dp(95)).apply { bottomMargin = dp(6) })
        //paletteColumn.addView(colorSample, LayoutParams(-1, dp(12)).apply { bottomMargin = dp(8) })
        standardButton.setOnClickListener { applyColor(0) }
        customButton.setOnClickListener {
            if (selectedColor == 0) applyColor(lastCustomColor)
        }
        updateSelection()
    }
    private fun addGroup(styles: List<CarClockStyle>, onStyle: (CarClockStyle) -> Unit) {
        styles.chunked(3).forEach { group ->
            val row = LinearLayout(context).apply { orientation = HORIZONTAL }
            group.forEach { style ->
                val tile = LinearLayout(context).apply {
                    orientation = VERTICAL; gravity = Gravity.CENTER; setPadding(dp(3),dp(3),dp(3),dp(3))
                    contentDescription = style.title
                }
                val preview = CarClockView(context, thumbnail = true).apply {
                    clockStyle = style; showDate = false; showFrame = true; customColor = selectedColor
                }
                val caption = TextView(context).apply {
                    text = style.title; textSize = 11f; setTextColor(Color.WHITE)
                    gravity = Gravity.CENTER; maxLines = 1
                    ellipsize = android.text.TextUtils.TruncateAt.END
                }
                tile.addView(preview,LayoutParams(-1,dp(if(style.isAnalog) 88 else 58)))
                tile.addView(caption,LayoutParams(-1,dp(23)))
                tile.setOnClickListener { selected = style; updateSelection(); onStyle(style) }
                previews.add(preview); tiles.add(style to tile)
                row.addView(tile,LayoutParams(0,-2,1f).apply { leftMargin=dp(2);rightMargin=dp(2) })
            }
            addView(row,LayoutParams(-1,-2).apply { bottomMargin=dp(5) })
        }
    }
    private fun updateSelection() {
        tiles.forEach { (style,tile) -> tile.background = backgroundFor(style == selected); tile.isSelected = style == selected }
        updateColorSelection()
    }
    private fun updateColorSelection() {
        standardButton.background = backgroundFor(selectedColor == 0)
        standardButton.isSelected = selectedColor == 0
        customButton.background = backgroundFor(selectedColor != 0)
        customButton.isSelected = selectedColor != 0
        palette.visibility = if (selectedColor != 0) View.VISIBLE else View.GONE
        colorSample.visibility = palette.visibility
        colorSample.background = backgroundFor(false, lastCustomColor)
    }
}
