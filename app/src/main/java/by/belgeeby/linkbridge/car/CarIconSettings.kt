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
import android.widget.Switch
import android.widget.TextView

/** Scrollable controls only; the fixed preview is shared with the clocks page. */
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
    private fun slider(title: String,minimum: Int,maximum: Int,value: Int,onValue:(Int)->Unit) {
        val caption=label("$title: $value%")
        addView(caption,LayoutParams(-1,dp(26)))
        val bar=SeekBar(context).apply {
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
        addView(bar,LayoutParams(-1,dp(36)))
    }
    init {
        orientation=VERTICAL

        val names=Switch(context).apply {
            text="Показывать названия"; textSize=14f; setTextColor(Color.WHITE); isChecked=controller.showNames
            thumbTintList = android.content.res.ColorStateList(
                arrayOf(
                    intArrayOf(android.R.attr.state_checked),
                    intArrayOf(-android.R.attr.state_checked)
                ),
                intArrayOf(
                    0xFF3DDC97.toInt(),
                    0xFFFFB020.toInt()
                )
            )
            setOnCheckedChangeListener { _,checked -> controller.setShowNames(checked) }
        }
        addView(names,LayoutParams(-1,dp(36)))
        slider("Размер иконок",50,150,controller.sizePercent,controller::setSize)
        slider("Прозрачность иконок",0,80,controller.transparency,controller::setTransparency)
        addView(label("Стиль иконок",14f,true),LayoutParams(-1,dp(30)))
        val buttons=mutableListOf<Pair<CarIconStyle,LinearLayout>>()
        CarIconStyle.values().toList().chunked(3).forEach { styles ->
            val row=LinearLayout(context).apply { orientation=HORIZONTAL }
            styles.forEach { style ->
                val tile=LinearLayout(context).apply {
                    orientation=VERTICAL; gravity=Gravity.CENTER
                    setPadding(dp(4),dp(5),dp(4),dp(5)); background=card(controller.style==style)
                    contentDescription=style.title
                }
                val examples=LinearLayout(context).apply { orientation=HORIZONTAL; gravity=Gravity.CENTER }
                listOf(CarIconKind.BROWSER,CarIconKind.YOUTUBE,CarIconKind.AUTO,CarIconKind.SETTINGS).forEach { kind ->
                    val example=ImageView(context).apply {
                        scaleType=ImageView.ScaleType.FIT_CENTER; setImageDrawable(controller.thumbnail(kind,style))
                    }
                    examples.addView(example,LayoutParams(0,dp(36),1f).apply { leftMargin=dp(1);rightMargin=dp(1) })
                }
                tile.addView(examples,LayoutParams(-1,dp(36)))
                tile.addView(label(style.title,12f).apply { gravity=Gravity.CENTER },LayoutParams(-1,dp(32)))
                buttons.add(style to tile)
                tile.setOnClickListener {
                    controller.setStyle(style)
                    buttons.forEach { (value,button) -> button.background=card(value==style) }
                }
                row.addView(tile,LayoutParams(0,-2,1f).apply { leftMargin=dp(3);rightMargin=dp(3);bottomMargin=dp(6) })
            }
            addView(row,LayoutParams(-1,-2))
        }
        addView(label("Чтобы переместить иконку, удерживай её одну секунду на рабочем столе.",12f).apply {
            setTextColor(0xFFB5BFC7.toInt())
        },LayoutParams(-1,-2).apply { topMargin=dp(6);bottomMargin=dp(8) })
    }
}
