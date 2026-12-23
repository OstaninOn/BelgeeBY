package by.belgeeby.linkbridge.car

import android.widget.ScrollView
import android.widget.SeekBar
import android.graphics.PorterDuff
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
import by.belgeeby.linkbridge.BrowserPanel

/** Local overlay on the existing car display; never creates an Activity or a new display. */
internal class CarLauncherView(
    context: Context,
    private val onAutoRequested: () -> Unit,
    private val parkedVerified: () -> Boolean,
    private val atlasMenu: Boolean = false,
    private val phonePreview: Boolean = false,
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

        private fun dockLabel(): CharSequence = android.text.SpannableString("FT").apply {
            setSpan(android.text.style.ForegroundColorSpan(Color.WHITE),
                0, 1, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            setSpan(android.text.style.ForegroundColorSpan(0xFFFF4444.toInt()),
                1, 2, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }

        internal fun styleDock(view: TextView, size: Int) {
            view.text = dockLabel()
            view.gravity = Gravity.CENTER
            view.setTextColor(Color.WHITE)
            view.typeface = Typeface.DEFAULT_BOLD
            view.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, size * 0.45f)
            view.background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = size * 0.35f
                setColor(0xFF20242B.toInt())
                setStroke((size * 0.070f).toInt().coerceAtLeast(1), 0xFF808080.toInt())
            }
        }
    }

    // Paint only the two junctions, after the wallpaper and before the player.
    private val seamPaint=android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
        color=Color.BLACK
        style=android.graphics.Paint.Style.FILL
    }
    private val seamPath=android.graphics.Path()
    override fun drawChild(canvas:android.graphics.Canvas, child:View, drawingTime:Long):Boolean {
        val panel=musicPanel
        if(musicTransition==null && panel!=null && child===panel && webPanel===panel && panel.visibility==View.VISIBLE){
            val r=panel.musicSeamRadius()
            if(r>0f){
                val x=if(panel.musicDockLeft())panel.x+panel.width else panel.x
                val top=panel.y
                val bottom=top+panel.height
                val k=r*.55228475f
                seamPath.rewind()
                seamPath.moveTo(x-r,top)
                seamPath.cubicTo(x-r+k,top,x,top+r-k,x,top+r)
                seamPath.cubicTo(x,top+r-k,x+r-k,top,x+r,top)
                seamPath.close()
                seamPath.moveTo(x-r,bottom)
                seamPath.cubicTo(x-r+k,bottom,x,bottom-r+k,x,bottom-r)
                seamPath.cubicTo(x,bottom-r+k,x+r-k,bottom,x+r,bottom)
                seamPath.close()
                canvas.drawPath(seamPath,seamPaint)
            }
        }
        return super.drawChild(canvas,child,drawingTime)
    }
    private var useAutoPlayer = context.getSharedPreferences("belgee_menu_appearance", Context.MODE_PRIVATE)
        .getBoolean("ft_auto_player_v1", true)
    private val ftPlayer = FtPlayerView(context, { dismissFtPlayer() }, { showAuto() }, { ftCommand(it) })
    private val ftClock = object : Runnable {
        override fun run() {
            if (!isAttachedToWindow || !available || !open || !useAutoPlayer) return
            if (ftPlayer.visibility == View.VISIBLE && !parkedVerified()) hideFtPlayer()
            val reading = FtPlayback.snapshot()
            dashboardWidgets?.setMusic(reading)
            ftPlayer.update(reading)
            postDelayed(this, 500L)
        }
    }

    private fun ftCommand(action: MusicCommand) {
        if (!available || !open || !parkedVerified()) return
        if (!FtPlayback.command(context, action)) showAuto()
    }

    private fun hideFtPlayer() {
        ftPlayer.resetPanel()
        ftPlayer.visibility = View.GONE
    }

    private var ftFromWidget = false

    private fun dismissFtPlayer() {
        if (!available || !open || !parkedVerified()) {
            hideFtPlayer()
            return
        }
        ftPlayer.revealFrom(musicSourceBounds(ftFromWidget), false) { hideFtPlayer() }
    }

    private fun showFtPlayer(fromWidget: Boolean) {
        if (!available || !open || !parkedVerified()) return
        pressedTarget = null
        ftFromWidget = fromWidget
        ftPlayer.resetPanel(fromWidget)
        ftPlayer.visibility = View.VISIBLE
        ftPlayer.update(FtPlayback.snapshot())
        ftPlayer.bringToFront()
        ftPlayer.revealFrom(musicSourceBounds(ftFromWidget), true) {}
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        removeCallbacks(ftClock)
        post(ftClock)
    }

    private val menu = FrameLayout(context)
    private val toggle = TextView(context)
    private val autoTile: View
    private val browserTile: View
    private val youtubeTile: View
    private val musicTile: View
    private val settingsTile: View
    // BELGEE_GU_SETTINGS_SIZE_V1
    private val carSettingsContext = CarSettingsSizing.context(context, phonePreview)
    private var resetWallpaperControls: (() -> Unit)? = null
    private val settingsPanel = FrameLayout(carSettingsContext)
    private val settingsClose = TextView(context)
    private val artwork = ImageView(context)

    private val appearancePrefs = context.getSharedPreferences(
        "belgee_menu_appearance",
        Context.MODE_PRIVATE
    )

    private var settingsGesture = false
    private var settingsDownTime = 0L
    private val connectionStatus: TextView
    private var webPanel: BrowserPanel? = null
    private var musicPanel: BrowserPanel? = null
    private var musicExpanded = false
    private val musicMetadata = MusicMetadata {
        dashboardWidgets?.setMusic(it)
        musicPanel?.showMusicPlaying(it?.state=="playing")
    }
    private var webGesture = false
    private var webDownTime = 0L
    private val parkingWatchdog = object : Runnable {
        override fun run() {
            if (webPanel == null && musicPanel == null) return
            if (!available || !parkedVerified()) closeWeb() else postDelayed(this, 100)
        }
    }
    var onPreviewClose: (() -> Unit)? = null
    private var available = false
    private var open = false
    // Hide AA behind unused bands only while the launcher is open.
    internal var universalBackdrop: android.view.View? = null
    private var pressedTarget: View? = null
    // BELGEE_CLOCK_MOVE_V1
    private var deskEditor: FtDeskEditor? = null
    private var clockDragController: CarClockDragController? = null
    private var iconController: CarIconController? = null
    // BELGEE_WIDGETS_V1
    private var dashboardWidgets: CarDashboardWidgets? = null
    // BELGEE_SETTINGS_DROP_V1
    private var settingsMotion: CarSettingsMotion? = null
    private var settingsMotionGesture = false

    init {
        // The approved artwork covers only our projection, not the car's own sidebar.
        menu.setBackgroundColor(0xFF080F16.toInt())
        artwork.apply {
            setImageResource(if (atlasMenu) R.drawable.belgee_menu_wallpaper_clean_atlas
            else R.drawable.belgee_menu_wallpaper_clean)
            scaleType = ImageView.ScaleType.FIT_XY
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }
        menu.addView(artwork, LayoutParams(-1, -1))
        val dashboardLayer = FrameLayout(context).apply {
            clipChildren = true
            clipToPadding = true
        }
        menu.addView(dashboardLayer, LayoutParams(-1, -1))
        val menuLogo = ImageView(context).apply {
            setImageResource(R.drawable.belgee_menu_logo)
            scaleType = ImageView.ScaleType.FIT_CENTER
        }

        menu.addView(menuLogo, LayoutParams(0, 0))
        // The visible icons are part of the artwork. Independent hit targets follow
        // the same proportions on every projection size, including 1760 x 720.
        // BELGEE_ICONS_V1 — individual tiles, original app callbacks retained.
        val hitLayout = FrameLayout(context).apply {
            clipChildren = true
            clipToPadding = true
            layoutDirection = View.LAYOUT_DIRECTION_LTR
        }
        browserTile = tile(
                    context.getString(R.string.ol_launcher_browser),
                    false,
                    R.drawable.belgee_menu_browser
                )
        youtubeTile = tile(
                    "YouTube",
                    false,
                    R.drawable.belgee_menu_youtube
                )
        musicTile = tile("Яндекс Музыка", true, 0)
        autoTile = tile(
                    "Android Auto",
                    true,
                    R.drawable.belgee_menu_auto
                )
        settingsTile = tile(
                    "Настройки",
                    true,
                    R.drawable.belgee_menu_settings
                )
        menu.addView(hitLayout, LayoutParams(-1, -1))

        // Keep the existing safety and connection messages readable without
        // introducing a toolbar or a frame around any of the icons.
        connectionStatus = label("", 12f, Color.WHITE)

        val clockRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }

        val carClock = CarClockView(context).apply {
            clockStyle = CarClockStyle.fromId(appearancePrefs.getString("clockStyleId", null))
            customColor = appearancePrefs.getInt("clockCustomColor", 0)
        }
        clockRow.addView(carClock, LinearLayout.LayoutParams(-1, -1))

        menu.addView(clockRow, LayoutParams(0, 0))
        val dateTile = CarClockView(context).apply {
            dateOnly = true
            clockStyle = carClock.clockStyle
            customColor = carClock.customColor
        }
        menu.addView(dateTile, LayoutParams(0, 0))

        fun layoutClockRow(w: Int, h: Int) {
            if (w <= 0 || h <= 0) return
            val analog = carClock.clockStyle.isAnalog
            val classic = carClock.clockStyle == CarClockStyle.CLASSIC
            val ch = (h * if (analog) .27f else .17f).toInt().coerceAtLeast(1)
            val cw = if (analog) ch else (ch * 2.24f).toInt()
            val dh = (h * if (classic) .096f else .12f).toInt().coerceAtLeast(1)
            val dw = (w * if (classic) .30f else .18f).toInt()
            val beside = !appearancePrefs.contains("clockPositionX") &&
                appearancePrefs.getInt("widget_volume_style",-1) < 0
            val space = maxOf((h*.10f).toInt(), (cw+dw)/10+8)
            val centerY = (h*.838f).toInt()
            val left = if (beside) (w-cw-dw-space)/2 else (w*.36f-cw/2f).toInt()
            clockRow.layoutParams = LayoutParams(cw,ch,Gravity.TOP or Gravity.LEFT).apply {
                leftMargin = left
                topMargin = centerY-ch/2
            }
            dateTile.layoutParams = LayoutParams(dw,dh,Gravity.TOP or Gravity.LEFT).apply {
                leftMargin = if (beside) left+cw+space else (w-dw)/2
                topMargin = if (beside) centerY-dh/2 else (h*.235f).toInt()
            }
        }

        menu.addOnLayoutChangeListener { _, l, t, r, b,
                                         oldL, oldT, oldR, oldB ->

            val w = r - l
            val h = b - t

            if (w > 0 && h > 0 &&
                (w != oldR - oldL || h != oldB - oldT)) {
                menuLogo.layoutParams = LayoutParams(
                    (h * 568f / 720f).toInt(),
                    (h * 134f / 720f).toInt(),
                    Gravity.TOP or Gravity.CENTER_HORIZONTAL
                ).apply {
                    topMargin = (h * 8f / 720f).toInt()
                }

                layoutClockRow(w,h)
            }
        }

        settingsPanel.setBackgroundColor(0xB8000000.toInt())
        hideSettingsWithMotion()
        settingsPanel.isClickable = true

        val settingsCard = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL

            clipChildren = true
            clipToPadding = true
            clipToOutline = true

            background = rounded(
                0xFF101820.toInt(),
                18,
                0xFF00C853.toInt()
            )

            setPadding(dp(16), dp(8), dp(8), dp(8))
        }

        val previewInset = dp(8)
        val settingsBody = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutDirection = View.LAYOUT_DIRECTION_LTR
        }

// Левая панель разделов
        val sidebar = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.TOP
        }
        val sidebarScroll = ScrollView(context).apply {
            isFillViewport = true
            isVerticalScrollBarEnabled = false
            addView(sidebar, FrameLayout.LayoutParams(-1, -2))
        }
        val sidebarPanel = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            background = rounded(0xFF1C252D.toInt(), 12)
            setPadding(dp(5), dp(5), dp(5), dp(5))
            addView(sidebarScroll, LinearLayout.LayoutParams(-1, 0, 1f))
        }
        settingsBody.addView(sidebarPanel, LinearLayout.LayoutParams(0, -1, 0.28f))

// Правая часть с прокруткой
        val rightPanel = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
        }

        settingsBody.addView(
            rightPanel,
            LinearLayout.LayoutParams(0, -1, 0.72f)
        )

        val clockPreviewHost = FrameLayout(context).apply {
            visibility = View.GONE
            setPadding(dp(12), 0, 0, 0)
        }

        rightPanel.addView(
            clockPreviewHost,
            LinearLayout.LayoutParams(-1, -2)
        )
        val wallpaperPreviewHost = FrameLayout(context).apply {
            visibility = View.GONE
            setPadding(dp(12), 0, 0, 0)
        }

        rightPanel.addView(
            wallpaperPreviewHost,
            LinearLayout.LayoutParams(-1, -2)
        )
        val scroll = ScrollView(context).apply {
            isVerticalScrollBarEnabled = true
            overScrollMode = View.OVER_SCROLL_NEVER
            isFillViewport = true
            setPadding(dp(12), dp(4), 0, dp(4))
        }

        rightPanel.addView(
            scroll,
            LinearLayout.LayoutParams(-1, 0, 1f)
        )

        val pagesContainer = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
        }

        scroll.addView(
            pagesContainer,
            FrameLayout.LayoutParams(-1, -2)
        )

        fun createSettingsPage(title: String) =
            LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL

                val heading = label(
                    title,
                    16f,
                    Color.WHITE,
                    true
                ).apply {
                    gravity = Gravity.CENTER_VERTICAL or Gravity.LEFT
                }

                addView(
                    heading,
                    LinearLayout.LayoutParams(-1, dp(32))
                )
            }

// Отдельные страницы настроек
        val settingsContent = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
        }
        val clockPage = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
        }
        val iconsPage = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
        }
        val widgetsPage = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        val generalPage = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }

        val pages = listOf(
            settingsContent,
            clockPage,
            iconsPage,
            widgetsPage,
            generalPage
        )
        val clockPreview = object : View(context) {

            private val previewLayers = listOf(
                artwork, dashboardLayer,
                menuLogo,
                hitLayout,
                clockRow, dateTile
            )

            override fun onDraw(canvas: android.graphics.Canvas) {
                super.onDraw(canvas)

                if (menu.width <= 0 || menu.height <= 0) {
                    postInvalidateDelayed(200)
                    return
                }

                val scale = minOf(
                    width.toFloat() / menu.width,
                    height.toFloat() / menu.height
                )

                val offsetX =
                    (width - menu.width * scale) / 2f

                val offsetY =
                    (height - menu.height * scale) / 2f

                val saved = canvas.save()

                canvas.translate(offsetX, offsetY)
                canvas.scale(scale, scale)

                canvas.clipRect(
                    0f,
                    0f,
                    menu.width.toFloat(),
                    menu.height.toFloat()
                )

                canvas.drawColor(0xFF080F16.toInt())

                previewLayers.forEach { layer ->
                    if (layer.visibility == View.VISIBLE) {

                        val layerSaved = canvas.save()

                        canvas.translate(
                            layer.left.toFloat(),
                            layer.top.toFloat()
                        )

                        canvas.concat(layer.matrix)
                        layer.draw(canvas)

                        canvas.restoreToCount(layerSaved)
                    }
                }

                canvas.restoreToCount(saved)

                if (isShown) {
                    postInvalidateDelayed(1000)
                }
            }
        }

        clockPreviewHost.addView(
            clockPreview,
            FrameLayout.LayoutParams(-1, dp(160)).apply {
                topMargin = 0
                bottomMargin = dp(4)
            }
        )

        val clockControls = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
        }
        clockPreviewHost.addView(clockControls,
            FrameLayout.LayoutParams(1, 1, Gravity.TOP or Gravity.LEFT))
        val clockSizes = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL; isBaselineAligned = false }
        clockPage.addView(clockSizes, LinearLayout.LayoutParams(-1, -2))

        // Before separate scaling, the date used the clock's saved zoom.
        if (!appearancePrefs.contains("dateSize")) {
            val previous = appearancePrefs.getInt("clockSize", 100).coerceIn(50, 120)
            appearancePrefs.edit().putInt("dateSize", previous).apply()
        }

        fun updateClockVisibility() {
            clockDragController?.refresh()
            clockPreview.invalidate()
        }

        fun addClockControl(title: String, sizeTitle: String, visibilityKey: String,
                            sizeKey: String, target: View) {
            val saved = appearancePrefs.getInt(sizeKey, 100).coerceIn(50, 150)
            val group = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
            clockSizes.addView(group, LinearLayout.LayoutParams(0, -2, 1f))
            val caption = label("", 12f, Color.WHITE).apply {
                gravity = Gravity.CENTER
                includeFontPadding = false
                maxLines = 1
            }
            group.addView(caption, LinearLayout.LayoutParams(-1, dp(21)))
            fun setSize(percent: Int) {
                val factor = percent / 100f
                target.scaleX = factor
                target.scaleY = factor
                caption.text = "$sizeTitle: $percent%"
                updateClockVisibility()
            }
            val slider = SeekBar(carSettingsContext).apply {
                max = 100
                progress = saved - 50
                contentDescription = sizeTitle
                progressTintList = android.content.res.ColorStateList.valueOf(0xFF00C853.toInt())
                thumbTintList = progressTintList
                setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                    override fun onProgressChanged(bar: SeekBar?, value: Int, fromUser: Boolean) {
                        setSize(50 + value)
                        if (fromUser) appearancePrefs.edit().putInt(sizeKey, 50 + value).apply()
                    }
                    override fun onStartTrackingTouch(bar: SeekBar?) = Unit
                    override fun onStopTrackingTouch(bar: SeekBar?) = Unit
                })
            }
            group.addView(slider, LinearLayout.LayoutParams(-1, dp(32)))
            fun showPart(enabled: Boolean) {
                val state = if (enabled) View.VISIBLE else View.GONE
                target.visibility = state
                group.visibility = state
                updateClockVisibility()
            }
            val control = android.widget.Switch(carSettingsContext).apply {
                text = title
                textSize = 14f
                setTextColor(Color.WHITE)
                setPadding(dp(6), 0, dp(4), 0)
                maxLines = 2
                isChecked = appearancePrefs.getBoolean(visibilityKey, true)
                setOnCheckedChangeListener { _, checked ->
                    appearancePrefs.edit().putBoolean(visibilityKey, checked).apply()
                    showPart(checked)
                }
            }
            clockControls.addView(control, LinearLayout.LayoutParams(-1, 0, 1f))
            setSize(saved)
            showPart(control.isChecked)
        }

        menuLogo.pivotY = 0f
        addClockControl("Показать часы", "Размер часов", "showClock", "clockSize", clockRow)
        addClockControl("Показать дату", "Размер даты", "showClockDate", "dateSize", dateTile)
        addClockControl("Показать логотип", "Размер логотипа", "showMenuLogo", "logoSize", menuLogo)

        val clockStylePicker = CarClockStylePicker(
            carSettingsContext,
            carClock.clockStyle,
            carClock.customColor,
            onStyle = { style ->
                appearancePrefs.edit().putString("clockStyleId", style.id).apply()
                carClock.clockStyle = style
                dateTile.clockStyle = style
                layoutClockRow(menu.width, menu.height)
                updateClockVisibility()
                clockPreview.postInvalidate()
            },
            onColor = { color ->
                appearancePrefs.edit().putInt("clockCustomColor", color).apply()
                carClock.customColor = color
                dateTile.customColor = color
                clockPreview.invalidate()
            }
        )
        clockPage.addView(clockStylePicker, LinearLayout.LayoutParams(-1, -2))
        val iconsController = CarIconController(
            hitLayout, appearancePrefs,
            listOf(browserTile, youtubeTile, autoTile, settingsTile, musicTile),
            canEdit = {
                available && open && webPanel == null &&
                    settingsPanel.visibility != View.VISIBLE && parkedVerified()
            },
            onActivated = { pressedTarget = null },
            onChanged = { clockPreview.invalidate() }
        )
        iconController = iconsController
        val namesControl = android.widget.Switch(carSettingsContext).apply {
            text = "Показать названия"
            setTextColor(Color.WHITE)
            isChecked = iconsController.showNames
            setOnCheckedChangeListener { _, checked ->
                iconsController.setShowNames(checked)
                clockPreview.invalidate()
            }
        }
        clockControls.addView(namesControl, 2, LinearLayout.LayoutParams(-1, 0, 1f))
        for (i in 0 until clockControls.childCount) {
            val control = clockControls.getChildAt(i) as android.widget.Switch
            control.textSize = 12f
            control.includeFontPadding = false
            control.maxLines = 2
            control.minimumHeight = 0
            control.setPadding(dp(3), 0, dp(3), 0)
            control.switchPadding = dp(3)
            if (android.os.Build.VERSION.SDK_INT >= 26) {
                control.setAutoSizeTextTypeUniformWithConfiguration(
                    8, 12, 1, android.util.TypedValue.COMPLEX_UNIT_SP)
            }
        }
        val iconSettings = CarIconSettings(carSettingsContext, iconsController)
        clockPreviewHost.addView(iconSettings.sideGrid,
            FrameLayout.LayoutParams(1,1, Gravity.TOP or Gravity.LEFT))
        iconsPage.addView(iconSettings, LinearLayout.LayoutParams(-1, -2))
        val widgets = CarDashboardWidgets(
            menu, dashboardLayer, appearancePrefs,
            canEdit = {
                available && open && (webPanel == null || (webPanel === musicPanel && !musicExpanded)) &&
                    settingsPanel.visibility != View.VISIBLE && parkedVerified()
            },
            onChanged = { clockPreview.invalidate() },
            onMusicTap = { if (useAutoPlayer) showFtPlayer(true) else openMusic(fromWidget = true) },
            onMusicCommand = { command ->
                if (useAutoPlayer) ftCommand(command)
                else if (available && parkedVerified()) {
                    val panel = musicPanel
                    if (panel == null) openMusic(fromWidget = true)
                    else panel.controlMusic(command.name) { result ->
                        if (result != "true") android.widget.Toast.makeText(context,
                            "Команда недоступна в веб-плеере", android.widget.Toast.LENGTH_SHORT).show()
                    }
                }
            }
        )
        dashboardWidgets = widgets
        val widgetSettings = widgets.settingsView(carSettingsContext)
        clockPreviewHost.addView(widgetSettings.levelControls,
            FrameLayout.LayoutParams(1, 1, Gravity.TOP or Gravity.LEFT))
        widgetsPage.addView(widgetSettings, 0, LinearLayout.LayoutParams(-1, -2))
        val autoMusicSwitch = android.widget.Switch(carSettingsContext).apply {
            text = "Музыка из Android Auto"
            textSize = 17f
            setTextColor(Color.WHITE)
            setPadding(dp(12), dp(10), dp(12), dp(10))
            isChecked = useAutoPlayer
            setOnCheckedChangeListener { _, enabled ->
                useAutoPlayer = enabled
                appearancePrefs.edit().putBoolean("ft_auto_player_v1", enabled).apply()
                if (musicPanel != null) closeWeb()
                hideFtPlayer()
                widgets.setMusic(null)
                this@CarLauncherView.removeCallbacks(ftClock)
                if (enabled) this@CarLauncherView.post(ftClock)
            }
        }
        generalPage.addView(autoMusicSwitch, 0, LinearLayout.LayoutParams(-1, -2))
        val allMenuSwitches = mutableListOf<android.widget.Switch>(autoMusicSwitch)

        fun collectMenuSwitches(view: View) {
            if (view is android.widget.Switch) {
                allMenuSwitches.add(view)
            }

            if (view is android.view.ViewGroup) {
                for (i in 0 until view.childCount) {
                    collectMenuSwitches(view.getChildAt(i))
                }
            }
        }

        collectMenuSwitches(clockControls)
        collectMenuSwitches(clockPage)
        collectMenuSwitches(iconsPage)
        collectMenuSwitches(widgetsPage)

        val menuSwitchColors = android.content.res.ColorStateList(
            arrayOf(
                intArrayOf(android.R.attr.state_checked),
                intArrayOf(-android.R.attr.state_checked)
            ),
            intArrayOf(
                0xFF00C853.toInt(),
                0xFFFFB020.toInt()
            )
        )

        allMenuSwitches.forEach {
            it.thumbTintList = menuSwitchColors
        }

        fun leftInRightPanel(view: View): Int {
            var position = 0
            var current: View? = view

            while (current != null && current !== rightPanel) {
                position += current.left
                current = current.parent as? View
            }

            return position
        }

        rightPanel.viewTreeObserver.addOnGlobalLayoutListener {
            if (clockPreview.isShown &&
                clockPreview.width > 0 &&
                clockPreview.height > 0 &&
                menu.width > 0 &&
                menu.height > 0
            ) {
                val scale = minOf(
                    clockPreview.width.toFloat() / menu.width,
                    clockPreview.height.toFloat() / menu.height
                )

                val imageWidth = menu.width * scale

                val previewRight = leftInRightPanel(clockPreview) +
                    ((clockPreview.width + imageWidth) / 2f).toInt()

                allMenuSwitches.forEach { toggle ->
                    if (toggle.isShown && toggle.width > 0) {
                        val rightPadding = (
                            leftInRightPanel(toggle) +
                                toggle.width -
                                previewRight
                            ).coerceIn(0, toggle.width / 2)

                        if (toggle.paddingRight != rightPadding) {
                            toggle.setPadding(
                                toggle.paddingLeft,
                                toggle.paddingTop,
                                rightPadding,
                                toggle.paddingBottom
                            )
                        }
                    }
                }
            }
        }
        clockDragController = CarClockDragController(
            menu, appearancePrefs, clockRow, dateTile, menuLogo,
            canEdit = {
                available && open && webPanel == null &&
                    settingsPanel.visibility != View.VISIBLE && parkedVerified()
            },
            onActivated = { pressedTarget = null },
            onChanged = { clockPreview.invalidate() }
        )



        val editor = FtDeskEditor(
            menu, appearancePrefs, widgets.movableTiles(), clockRow, dateTile, iconsController,
            allowed = {
                available && open && settingsPanel.visibility != View.VISIBLE && parkedVerified() &&
                    (webPanel == null || (webPanel === musicPanel && !musicExpanded))
            },
            activate = {
                pressedTarget = null
                widgets.cancel()
                clockDragController?.cancel()
            },
            changed = { clockPreview.invalidate() }
        )
        deskEditor = editor
        iconsController.blockedAreas = { editor.obstacles() }
        iconsController.onGridChanged = { editor.refresh() }
        clockDragController?.deskActive = { editor.editing }
        clockDragController?.onRestored = { editor.refresh() }
        widgets.onTilesPlaced = { editor.refresh() }

        pages.forEach { page ->
            pagesContainer.addView(
                page,
                LinearLayout.LayoutParams(-1, -2)
            )
        }

// Кнопки боковой панели
        val sectionNames = listOf(
            "Оформление",
            "Часы",
            "Иконки",
            "Виджеты",
            "Общее"
        )

        val sectionButtons = sectionNames.map { name ->
            label(name, 14f, Color.WHITE).apply {
                gravity = Gravity.CENTER
                setPadding(dp(8), 0, dp(8), 0)
                maxLines = 2

                sidebar.addView(
                    this,
                    LinearLayout.LayoutParams(-1, dp(40)).apply {
                        bottomMargin = dp(4)
                    }
                )
            }
        }

        val navSkins = sectionButtons.map {
            FtMenuGlass.glass(false, { dp(it) }, true) to FtMenuGlass.glass(true, { dp(it) }, true)
        }
        val navPulses = sectionButtons.map { FtMenuGlass.pulse(it) }
        fun selectSection(index: Int) {
            if (index != 0) resetWallpaperControls?.invoke()

            val isClockSection = index == 1
            clockControls.visibility = if (isClockSection) View.VISIBLE else View.GONE
            val isWallpaperSection = index == 0
            val isIconsSection = index == 2
            iconSettings.sideGrid.visibility = if (isIconsSection) View.VISIBLE else View.GONE
            val isWidgetsSection = index == 3
            widgetSettings.levelControls.visibility = if (isWidgetsSection) View.VISIBLE else View.GONE
            val isGeneralSection = index == 4
            settingsCard.setPadding(dp(16), previewInset, previewInset, dp(8))

            clockPreviewHost.visibility =
                if (isClockSection || isIconsSection || isWidgetsSection || isGeneralSection) View.VISIBLE else View.GONE

            wallpaperPreviewHost.visibility =
                if (isWallpaperSection) View.VISIBLE else View.GONE

            clockPreviewHost.invalidate()
            wallpaperPreviewHost.invalidate()
            pages.forEachIndexed { i, page ->
                page.visibility =
                    if (i == index) View.VISIBLE else View.GONE
            }

            sectionButtons.forEachIndexed { i, button ->
                navPulses[i].cancel()
                button.scaleX = 1f
                button.scaleY = 1f
                button.isSelected = i == index
                button.background = if (i == index) navSkins[i].second else navSkins[i].first
                button.setTextColor(if (i == index) 0xFF322000.toInt() else Color.WHITE)
                button.typeface = if (i == index) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
            }

            scroll.scrollTo(0, 0)
        }

        sectionButtons.forEachIndexed { index, button ->
            button.setOnClickListener {
                selectSection(index)
                navPulses[index].start()
            }
        }

        selectSection(0)

        settingsCard.addView(
            settingsBody,
            LinearLayout.LayoutParams(-1, 0, 1f)
        )


// Затемнение фона
        val savedDim = appearancePrefs.getInt("wallpaperDim", 0).coerceIn(0, 70)
        var blurPercent = appearancePrefs.getInt("wallpaperBlur", 0).coerceIn(0, 100)
        var wallpaperBlur: MenuWallpaperBlur? = null

// Закреплённая картинка над прокручиваемыми настройками
        val wallpaperPreview = ImageView(context).apply {
            scaleType = ImageView.ScaleType.FIT_XY
        }

        wallpaperPreviewHost.addView(
            wallpaperPreview,
            FrameLayout.LayoutParams(-1, dp(160)).apply {
                bottomMargin = dp(4)
            }
        )

// Панель выбора обоев слева от предпросмотра
        val wallpaperButtons = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
        }

        val chooseWallpaper = label("Выбрать свою картинку", 13f, Color.WHITE, true)
        val resetWallpaper = label("Выбрать стандартные обои", 13f, Color.WHITE, true)
        val ftWallpapers = FtWallpapers(appearancePrefs, atlasMenu) {
            open && available && settingsPanel.visibility == View.VISIBLE && parkedVerified()
        }

        wallpaperPreviewHost.addView(wallpaperButtons,
            FrameLayout.LayoutParams(1, 1, Gravity.TOP or Gravity.LEFT))
        for (button in listOf(resetWallpaper, chooseWallpaper)) {
            button.maxLines = 2
            button.setPadding(dp(10), 0, dp(10), 0)
            wallpaperButtons.addView(button, LinearLayout.LayoutParams(-1, 0, 1.15f).apply {
                bottomMargin = dp(4)
            })
        }
        fun themeSwitch(title: String) = android.widget.Switch(carSettingsContext).apply {
            text = title
            textSize = 14f
            thumbTintList = menuSwitchColors
            setPadding(dp(6), 0, dp(4), 0)
        }
        val daySwitch = themeSwitch("День")
        val nightSwitch = themeSwitch("Ночь")
        wallpaperButtons.addView(daySwitch, LinearLayout.LayoutParams(-1, 0, 1f))
        wallpaperButtons.addView(nightSwitch, LinearLayout.LayoutParams(-1, 0, 1f))
        val adjustments = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL; isBaselineAligned = false }
        val wallpaperChoices = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        settingsContent.addView(wallpaperChoices, LinearLayout.LayoutParams(-1, -2))
        resetWallpaperControls = ftWallpapers.attach(
            wallpaperChoices, adjustments, resetWallpaper, chooseWallpaper,
            daySwitch, nightSwitch, { dp(it) }, { scroll.scrollTo(0, 0) }
        ) {
            try {
                CarWallpaperGallery.show(settingsPanel, settingsCard) {
                    open && available && settingsPanel.visibility == View.VISIBLE && parkedVerified()
                }
                settingsPanel.getChildAt(settingsPanel.childCount - 1) as? CarWallpaperGallery
            } catch (_: Exception) {
                CarWallpaperGallery.dismiss(settingsPanel)
                android.widget.Toast.makeText(context, "Не удалось открыть галерею",
                    android.widget.Toast.LENGTH_SHORT).show()
                null
            }
        }
        settingsContent.addView(adjustments, LinearLayout.LayoutParams(-1, -2))

        fun addWallpaperSlider(
            title: String,
            key: String,
            maximum: Int,
            initial: Int,
            onValue: (Int) -> Unit
        ) {
            val group = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
            adjustments.addView(group, LinearLayout.LayoutParams(0, -2, 1f))
            val valueLabel = label("$title: $initial%", 12f, Color.WHITE).apply {
                gravity = Gravity.CENTER
                includeFontPadding = false
                maxLines = 1
            }
            group.addView(valueLabel, LinearLayout.LayoutParams(-1, dp(21)))

            val slider = SeekBar(carSettingsContext).apply {
                contentDescription = title
                max = maximum
                progress = initial
                progressTintList = android.content.res.ColorStateList.valueOf(0xFF00C853.toInt())
                thumbTintList = progressTintList
                setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                    override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                        valueLabel.text = "$title: $progress%"
                        onValue(progress)
                        if (fromUser) {
                            appearancePrefs.edit().putInt(key, progress).apply()
                        }
                    }
                    override fun onStartTrackingTouch(seekBar: SeekBar?) = Unit
                    override fun onStopTrackingTouch(seekBar: SeekBar?) = Unit
                })
            }
            group.addView(slider, LinearLayout.LayoutParams(-1, dp(32)))
            onValue(initial)
        }

        fun applyDim(value: Int) {
            val dimColor = Color.argb(255 * value / 100, 0, 0, 0)
            artwork.setColorFilter(dimColor, PorterDuff.Mode.SRC_ATOP)
            wallpaperPreview.setColorFilter(dimColor, PorterDuff.Mode.SRC_ATOP)
        }

        fun applyBlur(value: Int) {
            blurPercent = value
            val bitmap = wallpaperBlur?.render(value) ?: return
            artwork.setImageBitmap(bitmap)
            wallpaperPreview.setImageBitmap(bitmap)
        }

        addWallpaperSlider("Затемнение фона", "wallpaperDim", 70, savedDim, ::applyDim)
        addWallpaperSlider("Размытие фона", "wallpaperBlur", 100, blurPercent, ::applyBlur)

        fun refreshWallpaper() {
            val revision = appearancePrefs.getLong(WallpaperPickerActivity.KEY, 0L)
            val customBitmap = if (revision != 0L)
                WallpaperPickerActivity.load(context, atlasMenu)
            else null

            val standardWallpaper = if (atlasMenu)
                R.drawable.belgee_menu_wallpaper_clean_atlas
            else
                R.drawable.belgee_menu_wallpaper_clean

            val original = customBitmap
                ?: ftWallpapers.load(resources)
                ?: android.graphics.BitmapFactory.decodeResource(resources, standardWallpaper)
                ?: return

            wallpaperBlur = MenuWallpaperBlur(original)
            applyBlur(blurPercent)
            applyDim(appearancePrefs.getInt("wallpaperDim", 0).coerceIn(0, 70))
        }

        val refreshFtWallpaper = Runnable { refreshWallpaper() }
        val wallpaperListener = android.content.SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            if (key == WallpaperPickerActivity.KEY ||
                ((key == FtWallpapers.MODE || key == FtWallpapers.SCENE) &&
                    appearancePrefs.getLong(WallpaperPickerActivity.KEY, 0L) == 0L)) {
                removeCallbacks(refreshFtWallpaper)
                post(refreshFtWallpaper)
            }
        }

        addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) {
                appearancePrefs.registerOnSharedPreferenceChangeListener(wallpaperListener)
                refreshWallpaper()
            }
            override fun onViewDetachedFromWindow(v: View) {
                resetWallpaperControls?.invoke()
                removeCallbacks(refreshFtWallpaper)
                appearancePrefs.unregisterOnSharedPreferenceChangeListener(wallpaperListener)
            }
        })

        refreshWallpaper()
        applyDim(savedDim)

        settingsClose.apply {
            text = "×"
            contentDescription = "Закрыть настройки"
            gravity = Gravity.CENTER
            includeFontPadding = false
            setTextColor(Color.WHITE)
            textSize = 26f
            background = FtMenuGlass.glass(false, { dp(it) }, true)
            setPadding(0, 0, 0, 0)
            setOnClickListener { hideSettingsWithMotion() }
        }
        // Only the section buttons scroll. Keep Close at the bottom of the column.
        sidebarPanel.addView(settingsClose, LinearLayout.LayoutParams(-1, dp(40)).apply {
            topMargin = dp(4)
        })

        settingsPanel.addView(
            settingsCard,
            LayoutParams(0, 0, Gravity.CENTER)
        )

        menu.addOnLayoutChangeListener { _, l, t, r, b,
                                         _, _, _, _ ->

            val w = r - l
            val h = b - t

            if (w > 0 && h > 0) {
                val cardWidth = (w * .85f).toInt()
                settingsCard.layoutParams = LayoutParams(cardWidth, h, Gravity.CENTER)
            }
        }

        menu.addView(settingsPanel, LayoutParams(-1, -1))
        CarSettingsSizing.apply(
            settingsCard, sidebarPanel, rightPanel, clockPreview, wallpaperPreview,
            carSettingsContext, phonePreview
        )
        // Apply after the car-specific text and preview scaling.
        (sidebarPanel.layoutParams as LinearLayout.LayoutParams).weight = .205f
        (rightPanel.layoutParams as LinearLayout.LayoutParams).weight = .795f
        if (android.os.Build.VERSION.SDK_INT >= 26) {
            for (row in listOf(clockSizes, adjustments)) {
                for (idx in 0 until row.childCount) {
                    val cell = row.getChildAt(idx) as LinearLayout
                    val caption = cell.getChildAt(0) as TextView
                    val upper = caption.textSize.toInt().coerceAtLeast(2)
                    caption.setAutoSizeTextTypeUniformWithConfiguration(
                        (upper * .62f).toInt().coerceAtLeast(1), upper, 1,
                        android.util.TypedValue.COMPLEX_UNIT_PX)
                }
            }
            for (title in sectionButtons + listOf(resetWallpaper, chooseWallpaper)) {
                val upper = title.textSize.toInt().coerceAtLeast(2)
                title.setAutoSizeTextTypeUniformWithConfiguration(
                    (upper * .68f).toInt().coerceAtLeast(1), upper, 1,
                    android.util.TypedValue.COMPLEX_UNIT_PX)
            }
        }
        val baseHeight = wallpaperPreview.layoutParams.height
        fun alignSettingsPreview() {
            val availableWidth = rightPanel.width - wallpaperPreviewHost.paddingLeft -
                wallpaperPreviewHost.paddingRight
            val gutter = dp(8)
            if (availableWidth <= gutter + 2 || menu.height <= 0 || menu.width <= 0) return
            val usable = availableWidth - gutter
            val aspect = menu.width.toFloat() / menu.height
            val limit = (menu.height * .62f).toInt().coerceAtLeast(1)
            val imageWidth = minOf((usable * .65f).toInt(), (limit * aspect).toInt()).coerceAtLeast(1)
            val previewHeight = (imageWidth / aspect + .5f).toInt().coerceAtLeast(1)
            val column = usable - imageWidth
            val controlsHeight = maxOf(previewHeight, minOf(baseHeight, limit))
            fun position(v: View, left: Int, w: Int, targetHeight: Int = previewHeight) {
                val lp = v.layoutParams as FrameLayout.LayoutParams
                if (lp.leftMargin == left && lp.width == w && lp.height == targetHeight) return
                lp.leftMargin = left
                lp.width = w
                lp.height = targetHeight
                lp.gravity = Gravity.TOP or Gravity.LEFT
                v.layoutParams = lp
            }
            position(wallpaperButtons, 0, column, controlsHeight)
            position(clockControls, 0, column)
            position(iconSettings.sideGrid, 0, column)
            position(widgetSettings.levelControls, 0, column)
            position(wallpaperPreview, column + gutter, imageWidth)
            position(clockPreview, column + gutter, imageWidth)
            // The scroll area has the same side insets as the preview host.
            wallpaperChoices.setPadding(column + gutter, 0, 0, 0)
        }
        rightPanel.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> alignSettingsPreview() }
        menu.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> alignSettingsPreview() }
        settingsCard.requestLayout()
        settingsMotion = CarSettingsMotion(settingsPanel, settingsTile)

        addView(menu, LayoutParams(-1, -1))

        toggle.apply {
            text = dockLabel()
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
        ftPlayer.visibility = View.GONE
        addView(ftPlayer, LayoutParams(-1, -1))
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

    private fun tile(
        name: String,
        enabled: Boolean,
        imageRes: Int
    ) = ImageView(context).apply {
        if (imageRes != 0) setImageResource(imageRes)
        scaleType = ImageView.ScaleType.FIT_CENTER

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

    private fun showSettingsWithMotion() {
        resetWallpaperControls?.invoke()
        hideFtPlayer()
        if (webPanel === musicPanel && musicPanel != null) minimizeMusic()
        val motion = settingsMotion
        if (phonePreview) toggle.visibility = View.GONE
        if (motion != null) motion.open()
        else settingsPanel.visibility = View.VISIBLE
    }

    private fun hideSettingsWithMotion() {
        resetWallpaperControls?.invoke()
        CarWallpaperGallery.dismiss(settingsPanel)
        val motion = settingsMotion
        if (motion == null) settingsPanel.visibility = View.GONE
        else if (!open || !available) motion.hideImmediately()
        else motion.close()
        if (phonePreview && open && webPanel == null) toggle.visibility = View.VISIBLE
    }

    private fun setOpen(value: Boolean) {
        open = value && available
        universalBackdrop?.visibility = if (open) View.VISIBLE else View.GONE
        hideFtPlayer()
        removeCallbacks(ftClock)
        if (open && isAttachedToWindow) post(ftClock)
        if (!open) CarWallpaperGallery.dismiss(settingsPanel)
        if (!open) settingsMotion?.hideImmediately()
        if (!open) deskEditor?.cancel() else deskEditor?.refresh()
        if (!open) clockDragController?.cancel() else clockDragController?.refresh()
        if (!open) iconController?.cancel() else iconController?.refresh()
        if (!open) dashboardWidgets?.stop() else menu.post { dashboardWidgets?.sync() }
        if (!open) hideSettingsWithMotion()
        menu.visibility = if (open) View.VISIBLE else View.GONE
        toggle.visibility = if (webPanel == null && (!open || (phonePreview && settingsPanel.visibility != View.VISIBLE))) View.VISIBLE else View.GONE
        updateToggleLayout()
        toggle.contentDescription = context.getString(if (open) R.string.ol_launcher_close else R.string.ol_launcher_open)
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        updateToggleLayout()
        updateMusicLayout()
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

    private fun openMusic(fromWidget: Boolean) {
        if (!available || !parkedVerified()) return
        if (webPanel != null && webPanel !== musicPanel) closeWeb()
        val panel=musicPanel ?: BrowserPanel(context, false, true,
            Runnable { minimizeMusic() }, Runnable { toggleMusicSize() }).also {
                musicPanel=it
                val source=it
                source.setWidthListener(Runnable {
                    if(musicPanel===source && webPanel===source && !musicExpanded && !gripGesture && musicMotion==null && musicTransition==null && !waitingForSizeTap)
                        updateMusicLayout(true)
                })
                addView(it, LayoutParams(0,-1,Gravity.RIGHT))
                musicMetadata.start(it)
            }
        cancelSizeTap();resetMusicTransition()
        stopGrip()
        webPanel=panel
        musicExpanded=true
        musicFromWidget=fromWidget
        panel.visibility=View.VISIBLE
        panel.bringToFront()
        updateMusicLayout()
        setOpen(true)
        runMusicTransition(panel, true)
        removeCallbacks(parkingWatchdog)
        post(parkingWatchdog)
    }

    private fun musicGap()=0
    private fun smallMusicWidth()=musicPanel?.compactMusicWidth(width,musicGap())?:width/2
    private var musicLeft=appearancePrefs.getBoolean("music_left_v3",false)
    private var musicPosition=if(musicLeft)0f else 1f
    private var sizeGrip=false
    private var fromFull=false
    private var musicMotion: android.animation.ValueAnimator?=null
    private var gripGesture=false
    private var gripReady=false
    private var gripCancelled=false
    private var gripX=0f
    private var gripY=0f
    private var gripStart=0f
    private var gripDownTime=0L
    private val holdGrip=Runnable {
        if(gripGesture&&!gripCancelled&&(!musicExpanded||sizeGrip)&&musicPanel!=null){
            if(!available||!parkedVerified()){closeWeb();return@Runnable}
            if(musicExpanded){
                fromFull=true
                musicExpanded=false
                gripStart=(width-smallMusicWidth()-musicGap()).toFloat()
                updateMusicLayout(false)
                musicPanel?.translationX=gripStart
                musicPanel?.setDockLeft(false)
            }
            gripReady=true
            musicPanel?.alpha=.85f
        }
    }

    private var waitingForSizeTap=false
    private var secondSizeTap=false
    private var musicTransition:android.animation.ValueAnimator?=null
    private val resizeOnce=Runnable {
        waitingForSizeTap=false
        if(webPanel===musicPanel && musicPanel!=null && !gripGesture && musicTransition==null)toggleMusicSize()
    }

    private fun cancelSizeTap(){
        removeCallbacks(resizeOnce)
        waitingForSizeTap=false
        secondSizeTap=false
    }

    private fun resetMusicTransition(){
        val old=musicTransition
        musicTransition=null
        old?.cancel()
        if(old!=null)musicPanel?.let { panel ->
            panel.scaleX=1f
            panel.scaleY=1f
            panel.alpha=1f
            panel.translationY=0f
        }
        invalidate()
    }

    private var musicFromWidget = false

    private fun musicSourceBounds(fromWidget: Boolean = musicFromWidget): android.graphics.RectF {
        val widget = if (fromWidget) dashboardWidgets?.musicAnchor() else null
        val source = widget?.takeIf { it.isShown && it.width > 0 && it.height > 0 } ?: musicTile
        val frame = android.graphics.RectF(0f, 0f, source.width.toFloat(), source.height.toFloat())
        var node: View? = source
        while (node != null && node !== this) {
            val child = node
            val parent = child.parent as? View ?: break
            child.matrix.mapRect(frame)
            frame.offset((child.left - parent.scrollX).toFloat(), (child.top - parent.scrollY).toFloat())
            node = parent
        }
        if (node !== this || frame.isEmpty || !source.isShown) {
            frame.set(width*.45f,height*.85f,width*.55f,height*.95f)
        }
        return frame
    }

    private fun hideMusicAnimated(){
        val panel=musicPanel?:return
        if(webPanel!==panel||musicTransition!=null)return
        if(!available||!parkedVerified()){closeWeb();return}
        cancelSizeTap()
        musicMotion?.cancel()
        panel.minimizeMusic()
        runMusicTransition(panel, false)
    }

    private fun runMusicTransition(panel: BrowserPanel, opening: Boolean) {
        val bounds = musicSourceBounds()
        val w = (if (opening) width else panel.width).coerceAtLeast(1)
        val h = (if (opening) height else panel.height).coerceAtLeast(1)
        val x = panel.translationX
        val y = panel.translationY
        val dx = bounds.centerX() - x - w * .5f
        val dy = bounds.centerY() - y - h * .5f
        val small = minOf(bounds.width()/w, bounds.height()/h).coerceIn(.02f, 1f)
        val anim = android.animation.ValueAnimator.ofFloat(0f,1f)
        musicTransition = anim
        anim.duration = 300L
        anim.interpolator = android.view.animation.AccelerateDecelerateInterpolator()
        fun render(t: Float) {
            panel.translationX = x + dx*t
            panel.translationY = y + dy*t
            panel.scaleX = 1f - (1f-small)*t
            panel.scaleY = panel.scaleX
            panel.alpha = 1f-t*t
            invalidate()
        }
        render(if (opening) 1f else 0f)
        anim.addUpdateListener { frame ->
            val t = frame.animatedValue as Float
            render(if (opening) 1f-t else t)
        }
        anim.addListener(object:android.animation.AnimatorListenerAdapter(){
            override fun onAnimationEnd(animation:android.animation.Animator){
                if(musicTransition!==animation)return
                musicTransition=null
                render(0f)
                if(webPanel===panel) {
                    if(opening) updateMusicLayout() else minimizeMusic()
                }
            }
        })
        anim.start()
    }

    private fun stopGrip(){
        removeCallbacks(holdGrip)
        musicPanel?.pressSizeKey(false)
        sizeGrip=false
        fromFull=false
        musicPanel?.alpha=1f
        gripReady=false
        gripGesture=false
        gripCancelled=false
    }

    private fun musicDrag(e:TouchPointers.Event):Boolean {
        val panel=musicPanel?:return false
        if(webPanel!==panel)return false
        val point=e.pointers.firstOrNull()
        if(e.action==MotionEvent.ACTION_DOWN){
            stopGrip()
            if(point!=null&&musicMotion==null&&panel.hitsSizeKey(point.x-panel.x,point.y-panel.y)){
                gripGesture=true
                secondSizeTap=waitingForSizeTap
                removeCallbacks(resizeOnce)
                waitingForSizeTap=false
                sizeGrip=true
                gripX=point.x;gripY=point.y;gripStart=panel.x
                gripDownTime=SystemClock.uptimeMillis()
                panel.pressSizeKey(true)
                postDelayed(holdGrip,500L)
                return true
            }
            cancelSizeTap()
            return false
        }
        if(!gripGesture)return false
        if(!parkedVerified()){closeWeb();return true}
        if(e.action==MotionEvent.ACTION_CANCEL || e.action==MotionEvent.ACTION_POINTER_DOWN ||
            e.action==MotionEvent.ACTION_POINTER_UP || point==null){
            if(fromFull)musicExpanded=true
            stopGrip();updateMusicLayout(true);return true
        }
        val dx=point.x-gripX
        if(sizeGrip&&!gripReady&&e.action==MotionEvent.ACTION_UP){
            val click=!gripCancelled&&SystemClock.uptimeMillis()-gripDownTime<500L&&
                kotlin.math.hypot(dx,point.y-gripY)<=dp(14)
            stopGrip()
            val doubleClick=secondSizeTap
            cancelSizeTap()
            if(click&&doubleClick)hideMusicAnimated()
            else if(click){
                waitingForSizeTap=true
                postDelayed(resizeOnce,280L)
            }
            return true
        }
        if(!gripReady && kotlin.math.hypot(dx,point.y-gripY)>dp(14)){
            gripCancelled=true;removeCallbacks(holdGrip)
        }
        val edge=musicGap().toFloat()
        val travel=(width-smallMusicWidth()-2*musicGap()).coerceAtLeast(1).toFloat()
        if(gripReady){
            panel.translationX=(gripStart+dx).coerceIn(edge,edge+travel)
            panel.setDockLeft(panel.translationX<edge+travel/2f)
            invalidate()
        }
        if(e.action==MotionEvent.ACTION_UP && gripReady){
                musicLeft=panel.translationX<edge+travel/2f
                musicPosition=if(musicLeft)0f else 1f
                appearancePrefs.edit().putBoolean("music_left_v3",musicLeft)
                    .putFloat("music_position_v11",musicPosition).apply()
                stopGrip();updateMusicLayout(true)
        }
        return true
    }

    private fun updateMusicLayout(animate:Boolean=false) {
        if(musicTransition!=null)return
        val panel=musicPanel ?: return
        musicMotion?.cancel();musicMotion=null
        val gap=if(musicExpanded)0 else musicGap()
        val targetWidth=(if(musicExpanded)width else smallMusicWidth()).coerceAtLeast(1)
        val targetX=gap+(width-targetWidth-2*gap).coerceAtLeast(0)*musicPosition
        val initialWidth=panel.width
        val initialX=panel.x
        val initialGap=panel.translationY.toInt()
        fun place(w:Int,x:Float,inset:Int){
            val lp=panel.layoutParams as LayoutParams
            val gravity=Gravity.LEFT or Gravity.TOP
            val h=(height-2*inset).coerceAtLeast(1)
            if(lp.width!=w||lp.gravity!=gravity||lp.height!=h){
                lp.width=w;lp.height=h;lp.gravity=gravity;panel.layoutParams=lp
            }
            panel.translationX=x
            panel.translationY=inset.toFloat()
            invalidate()
        }
        panel.setDockLeft(if(fromFull&&gripReady)false else musicLeft)
        panel.setMusicExpanded(musicExpanded)
        if(!animate||initialWidth<=0||(initialWidth==targetWidth&&initialX==targetX&&gap==initialGap)){
            place(targetWidth,targetX,gap);return
        }
        val motion=android.animation.ValueAnimator.ofFloat(0f,1f)
        musicMotion=motion
        motion.duration=if(initialWidth==targetWidth)240L else 320L
        motion.interpolator=android.view.animation.AccelerateDecelerateInterpolator()
        motion.addUpdateListener{
            val f=it.animatedValue as Float
            place((initialWidth+(targetWidth-initialWidth)*f+.5f).toInt(),initialX+(targetX-initialX)*f,(initialGap+(gap-initialGap)*f+.5f).toInt())
        }
        motion.addListener(object:android.animation.AnimatorListenerAdapter(){
            override fun onAnimationEnd(animation:android.animation.Animator){
                if(musicMotion===animation){
                    musicMotion=null
                    if(!musicExpanded && musicPanel===panel && !gripGesture && smallMusicWidth()!=targetWidth)
                        panel.post { if(musicPanel===panel&&!musicExpanded&&!gripGesture&&musicMotion==null)updateMusicLayout() }
                }
            }
        })
        motion.start()
    }

    private fun toggleMusicSize() {
        if (webPanel !== musicPanel || musicPanel == null) return
        if (!available || !parkedVerified()) { closeWeb(); return }
        musicExpanded=!musicExpanded
        setOpen(true)
        updateMusicLayout(true)
    }

    private fun minimizeMusic() {
        val panel=musicPanel ?: return
        if (webPanel !== panel) return
        if (!available || !parkedVerified()) { closeWeb(); return }
        cancelSizeTap();resetMusicTransition()
        stopGrip()
        musicMotion?.cancel()
        panel.minimizeMusic()
        panel.visibility=View.GONE
        invalidate()
        webPanel=null
        musicExpanded=false
        setOpen(true)
    }

    private fun closeWeb() {
        removeCallbacks(parkingWatchdog)
        cancelSizeTap();resetMusicTransition()
        stopGrip();musicMotion?.cancel()
        val panels=listOfNotNull(webPanel,musicPanel).distinct()
        if(panels.isEmpty())return
        webPanel=null
        musicPanel=null
        musicExpanded=false
        musicMetadata.stop()
        panels.forEach { removeView(it);it.release() }
        setOpen(available)
    }

    override fun onDetachedFromWindow() {
        closeWeb()
        removeCallbacks(ftClock)
        hideFtPlayer()
        ftPlayer.update(null)
        dashboardWidgets?.setMusic(null)
        super.onDetachedFromWindow()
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
            x = p.x - panel.x
            y = p.y - panel.y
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
        val icons = iconController
        if (icons != null && icons.owns(target)) return icons.contains(target, p)
        val rect = Rect()
        target.getDrawingRect(rect)
        offsetDescendantRectToMyCoords(target, rect)
        return p.x >= rect.left && p.x < rect.right && p.y >= rect.top && p.y < rect.bottom
    }

    /** Only the initial DOWN chooses the recipient for the entire gesture. */
    fun ownsDown(p: TouchPointers.Pointer) = available && (open || webPanel != null || contains(toggle, p))

    private fun sendSettingsTouch(e: TouchPointers.Event) {
        val now = SystemClock.uptimeMillis()

        if (e.action == MotionEvent.ACTION_DOWN) {
            settingsDownTime = now
        }

        if (e.pointers.isEmpty()) {
            val event = MotionEvent.obtain(
                settingsDownTime, now,
                MotionEvent.ACTION_CANCEL, 0f, 0f, 0
            )
            try {
                settingsPanel.dispatchTouchEvent(event)
            } finally {
                event.recycle()
            }
            return
        }

        val properties = e.pointers.map { p ->
            MotionEvent.PointerProperties().apply {
                id = p.id
                toolType = MotionEvent.TOOL_TYPE_FINGER
            }
        }.toTypedArray()

        val coords = e.pointers.map { p ->
            MotionEvent.PointerCoords().apply {
                x = p.x
                y = p.y
                pressure = 1f
                size = 1f
            }
        }.toTypedArray()

        val action = if (
            e.action == MotionEvent.ACTION_POINTER_DOWN ||
            e.action == MotionEvent.ACTION_POINTER_UP
        ) {
            e.action or (
                e.actionIndex shl
                    MotionEvent.ACTION_POINTER_INDEX_SHIFT
                )
        } else {
            e.action
        }

        val event = MotionEvent.obtain(
            settingsDownTime, now, action,
            properties.size, properties, coords,
            0, 0, 1f, 1f, 0, 0,
            InputDevice.SOURCE_TOUCHSCREEN, 0
        )

        try {
            settingsPanel.dispatchTouchEvent(event)
        } finally {
            event.recycle()
        }
    }

    fun handleTouch(e: TouchPointers.Event) {
        if (ftPlayer.visibility == View.VISIBLE) {
            if (!available || !open || !parkedVerified()) {
                hideFtPlayer()
                return
            }
            if (ftPlayer.consume(e)) return
        }
        if(musicTransition!=null)return
        if (e.action == MotionEvent.ACTION_DOWN) {
            settingsMotionGesture = settingsMotion?.isAnimating == true
        }
        if (settingsMotionGesture || settingsMotion?.isAnimating == true) {
            pressedTarget = null
            if (e.action == MotionEvent.ACTION_UP || e.action == MotionEvent.ACTION_CANCEL) {
                settingsMotionGesture = false
                settingsGesture = false
            }
            return
        }
        val desk = deskEditor
        if (desk != null && desk.editing) {
            pressedTarget = null
            desk.handle(e, e.pointers.firstOrNull()?.let { contains(toggle,it) } == true)
            return
        }
        if(musicDrag(e)){webGesture=false;return}
        if (e.action == MotionEvent.ACTION_DOWN) {
            val panel=webPanel
            val point=e.pointers.firstOrNull()
            webGesture=panel!=null && (panel!==musicPanel || musicExpanded ||
                point?.let { it.x>=panel.x && it.x<panel.x+panel.width && it.y>=panel.y && it.y<panel.y+panel.height }==true)
        }
        if (webGesture) {
            sendWebTouch(e)
            if (e.action == MotionEvent.ACTION_UP || e.action == MotionEvent.ACTION_CANCEL) webGesture = false
            return
        }
        if (e.action == MotionEvent.ACTION_DOWN) {
            settingsGesture =
                open && settingsPanel.visibility == View.VISIBLE
        }

        if (settingsGesture) {
            sendSettingsTouch(e)

            if (
                e.action == MotionEvent.ACTION_UP ||
                e.action == MotionEvent.ACTION_CANCEL
            ) {
                settingsGesture = false
            }

            return
        }
        if (desk?.handle(e, e.pointers.firstOrNull()?.let { contains(toggle,it) } == true) == true) {
            pressedTarget = null
            return
        }
        if(dashboardWidgets?.handleMusicFirst(e)==true){
            pressedTarget=null
            return
        }
        if (iconController?.handle(
                e,
                allowStart = e.pointers.firstOrNull()?.let { !contains(toggle, it) } == true
            ) == true) {
            pressedTarget = null
            return
        }
        if (dashboardWidgets?.handle(
                e,
                allowStart = e.pointers.firstOrNull()?.let {
                    !contains(toggle, it) && iconController?.hasIconAt(it) != true
                } == true
            ) == true) {
            pressedTarget = null
            return
        }
        if (clockDragController?.handle(
                e,
                allowStart = e.pointers.firstOrNull()?.let { !contains(toggle, it) && iconController?.hasIconAt(it) != true } == true
            ) == true) {
            pressedTarget = null
            return
        }
        val p = e.pointers.firstOrNull()
        when (e.action) {
            MotionEvent.ACTION_DOWN -> pressedTarget = when {
                p == null -> null

                open && settingsPanel.visibility == View.VISIBLE ->
                    if (contains(settingsClose, p)) settingsClose else null

                contains(toggle, p) -> toggle
                open && contains(settingsTile, p) -> settingsTile
                open && contains(autoTile, p) -> autoTile
                open && contains(browserTile, p) -> browserTile
                open && contains(youtubeTile, p) -> youtubeTile
                open && contains(musicTile, p) -> musicTile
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
                        musicTile -> if (useAutoPlayer) showFtPlayer(false) else openMusic(fromWidget = false)
                        settingsTile -> showSettingsWithMotion()
                        settingsClose -> hideSettingsWithMotion()
                        else -> Unit
                    }
                }
            }
        }
    }
}
