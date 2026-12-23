package by.belgeeby.linkbridge.car

import android.animation.ObjectAnimator
import android.animation.PropertyValuesHolder
import android.content.res.ColorStateList
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.graphics.drawable.RippleDrawable
import android.content.SharedPreferences
import android.content.res.Resources
import android.graphics.*
import android.view.View
import android.widget.*
import com.andrerinas.openheadunit.R

internal class FtWallpapers(
    private val prefs: SharedPreferences,
    private val atlas: Boolean,
    private val allowed: () -> Boolean
) {
    companion object {
        const val MODE = "ftWallpaperNight"
        const val SCENE = "ftWallpaperScene"
    }

    private val night get() = prefs.getBoolean(MODE, false)
    private val scenes = listOf("forest", "mountains")
    private val selected get() = prefs.getString(SCENE, null)
    private fun resource(scene: String) = when (scene) {
        "forest" -> if (night) R.drawable.ft_night_forest else R.drawable.ft_day_forest
        else -> if (night) R.drawable.ft_night_mountains else R.drawable.ft_day_mountains
    }

    fun load(resources: Resources): Bitmap? {
        val scene = selected ?: return null
        if (scene !in scenes) return null
        return decode(resources, scene, false)
    }

    private fun decode(res: Resources, scene: String, preview: Boolean): Bitmap? {
        val source = BitmapFactory.decodeResource(res, resource(scene), BitmapFactory.Options().apply {
            inScaled = false
            inSampleSize = if (preview) 4 else 1
        }) ?: return null
        val ratio = (if (atlas) 1920f else 1760f) / 720f
        val w = source.width
        val h = source.height
        // Preserve the sun and the low pine on wide car displays.
        val result = if (scene == "forest" && w < h * ratio) {
            val width = (h * ratio + .5f).toInt()
            val x = (width - w) / 2
            Bitmap.createBitmap(width, h, Bitmap.Config.ARGB_8888).also { target ->
                val canvas = Canvas(target)
                canvas.drawBitmap(source, Rect(0,0,1,h), Rect(0,0,x,h), null)
                canvas.drawBitmap(source, Rect(0,0,w,h), Rect(x,0,x+w,h), null)
                canvas.drawBitmap(source, Rect(w-1,0,w,h), Rect(x+w,0,width,h), null)
            }
        } else {
            val height = (w / ratio + .5f).toInt().coerceIn(1,h)
            Bitmap.createBitmap(source, 0, (h-height)/2, w, height)
        }
        if (source !== result) source.recycle()
        return result
    }

    fun attach(page: LinearLayout, adjustments: LinearLayout, button: TextView,
               custom: TextView, daySwitch: Switch, nightSwitch: Switch,
               dp: (Int) -> Int, resetScroll: () -> Unit,
               openGallery: () -> View?): () -> Unit {
        val ctx = page.context
        val choices = LinearLayout(ctx).apply { visibility = View.GONE }
        var syncing = false
        page.addView(choices, LinearLayout.LayoutParams(-1, dp(84)))
        fun revision() = prefs.getLong(WallpaperPickerActivity.KEY, 0L)
        val buttons = listOf(button, custom)
        val skins = buttons.associateWith { FtMenuGlass.glass(false,dp) to FtMenuGlass.glass(true,dp) }
        val pulses = buttons.associateWith { FtMenuGlass.pulse(it) }
        fun highlight(active: TextView?, animate: Boolean = false) {
            for (target in buttons) {
                val on = target === active
                val skin = skins.getValue(target)
                target.isSelected = on
                target.background = if (on) skin.second else skin.first
                target.setTextColor(if (on) 0xFFE0FFED.toInt() else Color.WHITE)
                if (animate) {
                    val pulse = pulses.getValue(target)
                    pulse.cancel()
                    target.scaleX = 1f
                    target.scaleY = 1f
                    if (on) pulse.start()
                }
            }
        }
        var activeSource: TextView? = null
        var browsing = false
        var waiting = false
        fun syncPanel() {
            choices.visibility = if (browsing && !waiting) View.VISIBLE else View.GONE
            adjustments.visibility = if (!browsing && !waiting &&
                (revision() != 0L || scenes.any { it == selected })) View.VISIBLE else View.GONE
            highlight(if (waiting) custom else activeSource)
            resetScroll()
        }
        val cards = scenes.mapIndexed { index, scene ->
            ImageView(ctx).apply {
                scaleType = ImageView.ScaleType.FIT_CENTER
                setPadding(dp(3),dp(3),dp(3),dp(3))
                setOnClickListener {
                    if (allowed()) {
                        prefs.edit().remove(WallpaperPickerActivity.KEY)
                            .putString(SCENE,scene).apply()
                        browsing = false
                        activeSource = null
                        syncPanel()
                    }
                }
                choices.addView(this, LinearLayout.LayoutParams(0,-1,1f).apply {
                    if (index == 0) rightMargin = dp(4) else leftMargin = dp(4)
                    bottomMargin = dp(6)
                })
            }
        }
        fun render() {
            syncing = true
            daySwitch.isChecked = !night
            nightSwitch.isChecked = night
            daySwitch.setTextColor(if (night) Color.LTGRAY else Color.WHITE)
            nightSwitch.setTextColor(if (night) Color.WHITE else Color.LTGRAY)
            syncing = false
            if (choices.visibility != View.VISIBLE) return
            cards.forEachIndexed { index, card ->
                val scene = scenes[index]
                val active = prefs.getLong(WallpaperPickerActivity.KEY,0L)==0L && selected==scene
                card.setBackgroundColor(if (active) 0xFF087B46.toInt() else 0xFF29343D.toInt())
                card.contentDescription = (if (index==0) "Лес" else "Горы") + (if (night) ", ночь" else ", день")
                card.setImageBitmap(decode(ctx.resources, scene, true))
            }
        }
        fun selectNight(value: Boolean) {
            if (syncing) return
            if (allowed() && night != value) prefs.edit().putBoolean(MODE, value).apply()
            render()
        }
        daySwitch.setOnCheckedChangeListener { _, checked -> selectNight(!checked) }
        nightSwitch.setOnCheckedChangeListener { _, checked -> selectNight(checked) }
        var pending: Runnable? = null
        fun cancelPending() {
            val request = pending ?: return
            custom.removeCallbacks(request)
            pending = null
            waiting = false
            syncPanel()
        }
        button.setOnClickListener {
            if (allowed()) {
                cancelPending()
                activeSource = button
                browsing = true
                syncPanel()
                highlight(button, true)
                render()
            }
        }
        custom.setOnClickListener {
            if (allowed() && !waiting) {
                val before = revision()
                waiting = true
                syncPanel()
                highlight(custom, true)
                fun complete() {
                    waiting = false
                    if (revision() != before) {
                        activeSource = custom
                        browsing = false
                    }
                    syncPanel()
                    render()
                }
                val request = Runnable {
                    pending = null
                    val gallery = if (custom.isShown && allowed()) openGallery() else null
                    if (gallery == null || !gallery.isAttachedToWindow) complete()
                    else gallery.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
                        override fun onViewAttachedToWindow(v: View) {}
                        override fun onViewDetachedFromWindow(v: View) {
                            v.removeOnAttachStateChangeListener(this)
                            complete()
                        }
                    })
                }
                pending = request
                custom.postDelayed(request, 340L)
            }
        }
        syncPanel()
        render()
        return {
            cancelPending()
            browsing = false
            waiting = false
            activeSource = null
            for (target in buttons) {
                pulses.getValue(target).cancel()
                target.scaleX = 1f
                target.scaleY = 1f
            }
            syncPanel()
        }
    }
}


internal object FtMenuGlass {
    fun glass(active: Boolean, dp: (Int) -> Int, gold: Boolean = false): RippleDrawable {
        val rim = if (active && gold)
            intArrayOf(0xFFFFFFDC.toInt(),0xFFFFDA42.toInt(),0xDEC78506.toInt(),0xFFFFF3A0.toInt())
            else if (active) intArrayOf(0xFFDDFFED.toInt(),0xBE56F99F.toInt(),0x666BFFA6,0xE2B1FFD8.toInt())
            else intArrayOf(0xAADEEAF5.toInt(),0x5559778A,0x33536A7A,0x8895ABBF.toInt())
        val fill = if (active && gold)
            intArrayOf(0xFFFFF59A.toInt(),0xFFFFD83D.toInt(),0xFFF4AE11.toInt(),0xFFFFD956.toInt())
            else if (active) intArrayOf(0xFB258B5A.toInt(),0xFB14613C.toInt(),0xFC0F4931.toInt(),0xFB1B764A.toInt())
            else intArrayOf(0xFF394954.toInt(),0xFF23313C.toInt(),0xFF192630.toInt(),0xFF283742.toInt())
        val edge = GradientDrawable(GradientDrawable.Orientation.TL_BR, rim).apply {
            cornerRadius = dp(40).toFloat()
        }
        val lens = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, fill).apply {
            cornerRadius = dp(39).toFloat()
        }
        val shell = LayerDrawable(arrayOf(edge, lens))
        val border = dp(1).coerceAtLeast(1)
        shell.setLayerInset(1, border, border, border, border)
        val mask = GradientDrawable().apply { setColor(Color.WHITE); cornerRadius = dp(40).toFloat() }
        return RippleDrawable(ColorStateList.valueOf(if (gold) 0x55FFFBE0 else 0x55EDFFF4), shell, mask)
    }

    fun pulse(target: TextView): ObjectAnimator =
            ObjectAnimator.ofPropertyValuesHolder(target,
                PropertyValuesHolder.ofFloat("scaleX",1f,.95f,1.016f,.992f,1.003f,1f),
                PropertyValuesHolder.ofFloat("scaleY",1f,.87f,1.065f,.975f,1.009f,1f)
            ).apply {
                duration = 740L
                interpolator = android.view.animation.LinearInterpolator()
            }
}
