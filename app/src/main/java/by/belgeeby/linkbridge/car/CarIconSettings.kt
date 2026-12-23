package by.belgeeby.linkbridge.car

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView

/** Fixed side grid and scrollable style strip share one selection. */
internal class CarIconSettings(context: Context, private val controller: CarIconController) : LinearLayout(context) {
    private fun dp(value: Int) = (value*resources.displayMetrics.density+.5f).toInt()
    private fun label(value: String, size: Float=14f, bold: Boolean=false) = TextView(context).apply {
        text=value; textSize=size; setTextColor(Color.WHITE)
        gravity=Gravity.CENTER_VERTICAL or Gravity.LEFT
        if (bold) typeface=Typeface.DEFAULT_BOLD
    }
    private fun card(selected: Boolean) = GradientDrawable().apply {
        setColor(if(selected) 0xFF17432E.toInt() else 0xFF202B34.toInt())
        cornerRadius=dp(8).toFloat()
        setStroke(dp(if(selected) 2 else 1), if(selected) 0xFF00C853.toInt() else 0xFF42505A.toInt())
    }
    private val sliderRow = LinearLayout(context).apply {
        orientation = HORIZONTAL
        isBaselineAligned = false
    }
    private fun slider(title: String,minimum: Int,maximum: Int,value: Int,onValue:(Int)->Unit) {
        val group = LinearLayout(context).apply { orientation = VERTICAL }
        sliderRow.addView(group,LayoutParams(0,-2,1f))
        val caption=label("$title: $value%",12f).apply {
            gravity = Gravity.CENTER
            maxLines = 1
            includeFontPadding = false
            if (android.os.Build.VERSION.SDK_INT >= 26) {
                setAutoSizeTextTypeUniformWithConfiguration(8,12,1,android.util.TypedValue.COMPLEX_UNIT_SP)
            }
        }
        group.addView(caption,LayoutParams(-1,dp(21)))
        val bar=SeekBar(context).apply {
            contentDescription = title
            this.max=maximum-minimum; progress=value-minimum
            progressTintList=ColorStateList.valueOf(0xFF00C853.toInt()); thumbTintList=progressTintList
            setOnSeekBarChangeListener(object:SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(seekBar:SeekBar?,progress:Int,fromUser:Boolean) {
                    val actual=minimum+progress; caption.text="$title: $actual%"; if(fromUser) onValue(actual)
                }
                override fun onStartTrackingTouch(seekBar:SeekBar?)=Unit
                override fun onStopTrackingTouch(seekBar:SeekBar?)=Unit
            })
        }
        group.addView(bar,LayoutParams(-1,dp(32)))
    }
    val sideGrid = LinearLayout(context).apply {
        orientation = VERTICAL
        visibility = android.view.View.GONE
    }
    private val buttons = mutableListOf<Pair<CarIconStyle,LinearLayout>>()

    private fun tile(style: CarIconStyle): LinearLayout {
        val tile = LinearLayout(context).apply {
            orientation = VERTICAL
            gravity = Gravity.CENTER
            setPadding(dp(2),dp(2),dp(2),dp(2))
            background = card(controller.style == style)
            isSelected = controller.style == style
            contentDescription = style.title
        }
        val sample = ImageView(context).apply {
            scaleType = ImageView.ScaleType.FIT_CENTER
            setImageDrawable(controller.thumbnail(CarIconKind.BROWSER, style))
        }
        val title = label(style.title,11f).apply {
            gravity = Gravity.CENTER
            includeFontPadding = false
            maxLines = 2
            if (android.os.Build.VERSION.SDK_INT >= 26) {
                setAutoSizeTextTypeUniformWithConfiguration(7,11,1,android.util.TypedValue.COMPLEX_UNIT_SP)
            }
        }
        tile.addView(sample,LayoutParams(-1,0, .66f))
        tile.addView(title,LayoutParams(-1,0, .34f))
        buttons.add(style to tile)
        tile.setOnClickListener {
            controller.setStyle(style)
            buttons.forEach { (value,button) ->
                button.isSelected = value == style
                button.background = card(value == style)
            }
        }
        return tile
    }

    private fun styleRow(styles: List<CarIconStyle>): LinearLayout {
        val row = LinearLayout(context).apply { orientation = HORIZONTAL }
        styles.forEachIndexed { index, style ->
            row.addView(tile(style),LayoutParams(0,-1,1f).apply {
                if (index > 0) leftMargin = dp(3)
            })
        }
        return row
    }

    init {
        orientation = VERTICAL
        val top = listOf(CarIconStyle.FT_SQUARE, CarIconStyle.FT_WHITE,
            CarIconStyle.FT_GLOSS, CarIconStyle.PLAIN)
        top.chunked(2).forEachIndexed { index, pair ->
            sideGrid.addView(styleRow(pair), LayoutParams(-1,0,1f).apply {
                if(index > 0) topMargin = dp(3)
            })
        }
        val strip = listOf(CarIconStyle.STANDARD, CarIconStyle.ROUNDED,
            CarIconStyle.CIRCLE, CarIconStyle.GLASS, CarIconStyle.NEON)
        addView(styleRow(strip),LayoutParams(-1,dp(68)).apply { bottomMargin = dp(4) })
        addView(sliderRow, LayoutParams(-1,-2))
        slider("Размер иконок",50,150,controller.sizePercent,controller::setSize)
        slider("Прозрачность иконок",0,80,controller.transparency,controller::setTransparency)
        addView(label("Чтобы переместить иконку, удерживай её одну секунду на рабочем столе.",12f).apply {
            setTextColor(0xFFB5BFC7.toInt())
        },LayoutParams(-1,-2).apply { topMargin=dp(6);bottomMargin=dp(8) })
    }
}
