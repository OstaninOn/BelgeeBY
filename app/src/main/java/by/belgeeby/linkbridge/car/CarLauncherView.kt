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
    private val settingsTile: View
    // BELGEE_GU_SETTINGS_SIZE_V1
    private val carSettingsContext = CarSettingsSizing.context(context, phonePreview)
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
    // BELGEE_CLOCK_MOVE_V1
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

        val clockFrame = ImageView(context).apply {
            setImageResource(R.drawable.belgee_menu_clock_frame)
            scaleType = ImageView.ScaleType.FIT_CENTER
        }

        menu.addView(menuLogo, LayoutParams(0, 0))
        menu.addView(clockFrame, LayoutParams(0, 0))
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

        // BELGEE_CLOCKS_V1 — one renderer, original row remains the scale/position target.
        val carClock = CarClockView(context).apply {
            clockStyle = CarClockStyle.fromId(appearancePrefs.getString("clockStyleId", null))
            showDate = appearancePrefs.getBoolean("showClockDate", true)
            showFrame = appearancePrefs.getBoolean("showClockFrame", true)
            customColor = appearancePrefs.getInt("clockCustomColor", 0)
        }
        clockRow.addView(carClock, LinearLayout.LayoutParams(-1, -1))

        menu.addView(clockRow, LayoutParams(0, 0))

        fun layoutClockRow(w: Int, h: Int) {
            if (w <= 0 || h <= 0) return
            val analog = carClock.clockStyle.isAnalog
            val rowHeight = if (analog) 0.27f else 0.17f
            val top = if (analog) 0.703f else 0.753f
            clockRow.layoutParams = LayoutParams(
                (w * 0.54f).toInt(),
                (h * rowHeight).toInt(),
                Gravity.TOP or Gravity.LEFT
            ).apply {
                leftMargin = (w * 0.23f).toInt()
                topMargin = (h * top).toInt()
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

                clockFrame.layoutParams = LayoutParams(
                    (h * 1060f / 720f).toInt(),
                    (h * 180f / 720f).toInt(),
                    Gravity.TOP or Gravity.CENTER_HORIZONTAL
                ).apply {
                    topMargin = (h * 510f / 720f).toInt()
                }
                layoutClockRow(w, h)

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

            setPadding(dp(16), dp(8), dp(16), dp(8))
        }

        val settingsTitle = label(
            "Настройки меню",
            18f,
            Color.WHITE,
            true
        )
        settingsTitle.visibility = View.INVISIBLE
        val settingsHeader = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val settingsBody = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutDirection = View.LAYOUT_DIRECTION_LTR
        }

// Левая панель разделов
        val sidebar = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.TOP
            background = rounded(0xFF1C252D.toInt(), 12)
            setPadding(dp(5), dp(5), dp(5), dp(5))
        }

        settingsBody.addView(
            sidebar,
            LinearLayout.LayoutParams(0, -1, 0.28f)
        )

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
            setPadding(dp(12), 0, dp(4), 0)
        }

        rightPanel.addView(
            clockPreviewHost,
            LinearLayout.LayoutParams(-1, -2)
        )
        val wallpaperPreviewHost = FrameLayout(context).apply {
            visibility = View.GONE
            setPadding(dp(12), 0, dp(4), 0)
        }

        rightPanel.addView(
            wallpaperPreviewHost,
            LinearLayout.LayoutParams(-1, -2)
        )
        val scroll = ScrollView(context).apply {
            isVerticalScrollBarEnabled = true
            overScrollMode = View.OVER_SCROLL_NEVER
            isFillViewport = true
            setPadding(dp(12), dp(4), dp(4), dp(4))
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
        val generalPage = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }

        val pages = listOf(
            settingsContent,
            clockPage,
            iconsPage,
            generalPage
        )
        val clockPreview = object : View(context) {

            private val previewLayers = listOf(
                artwork, dashboardLayer,
                menuLogo,
                clockFrame,
                hitLayout,
                clockRow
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

        val clockPreviewClose = TextView(context).apply {
            text = "×"
            gravity = Gravity.CENTER
            setTextColor(Color.WHITE)
            textSize = 26f
            background = rounded(0xFF29343D.toInt(), 20)
            contentDescription = "Закрыть настройки"

            setOnClickListener {
                hideSettingsWithMotion()
            }
        }

        clockPreviewHost.addView(
            clockPreviewClose,
            FrameLayout.LayoutParams(
                dp(36),
                dp(36),
                Gravity.TOP or Gravity.RIGHT
            )
        )
        fun updateClockVisibility() {
            val showClock = appearancePrefs
                .getBoolean("showClock", true)

            val showFrame = appearancePrefs
                .getBoolean("showClockFrame", true)

            clockRow.visibility =
                if (showClock) View.VISIBLE else View.GONE

            clockFrame.visibility =
                if (showClock && showFrame)
                    View.VISIBLE
                else
                    View.GONE

            // Analog styles have a circular frame drawn inside the dial.
            carClock.showFrame = appearancePrefs.getBoolean("showClockFrame", true)
            carClock.showDate = appearancePrefs.getBoolean("showClockDate", true)
            if (carClock.clockStyle.isAnalog) clockFrame.visibility = View.GONE
            clockDragController?.refresh(); clockPreview.invalidate()
        }

        fun addVisibilitySwitch(
            title: String,
            key: String,
            target: View
        ) {
            val saved = appearancePrefs.getBoolean(key, true)

            target.visibility =
                if (saved) View.VISIBLE else View.GONE

            val toggle = android.widget.Switch(carSettingsContext).apply {
                text = title
                textSize = 14f
                setTextColor(Color.WHITE)

                isChecked = saved

                thumbTintList =
                    android.content.res.ColorStateList.valueOf(
                        0xFF00C853.toInt()
                    )

                setOnCheckedChangeListener { _, checked ->

                    appearancePrefs.edit()
                        .putBoolean(key, checked)
                        .apply()

                    target.visibility =
                        if (checked) View.VISIBLE else View.GONE

                    updateClockVisibility()
                    clockPreview.invalidate()
                }
            }

            clockPage.addView(
                toggle,
                LinearLayout.LayoutParams(-1, dp(36))
            )
        }

        addVisibilitySwitch(
            "Показывать часы",
            "showClock",
            clockRow
        )
        // BELGEE_CLOCK_COLOR_V2 — дата рядом с основным переключателем часов.
        val clockDateSwitch = android.widget.Switch(carSettingsContext).apply {
            text = "Показывать дату"
            textSize = 14f
            setTextColor(Color.WHITE)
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
            isChecked = appearancePrefs.getBoolean("showClockDate", true)
            setOnCheckedChangeListener { _, checked ->
                appearancePrefs.edit().putBoolean("showClockDate", checked).apply()
                updateClockVisibility()
                clockPreview.invalidate()
            }
        }
        clockPage.addView(clockDateSwitch, LinearLayout.LayoutParams(-1, dp(36)))

        addVisibilitySwitch(
            "Показывать рамку часов",
            "showClockFrame",
            clockFrame
        )

        addVisibilitySwitch(
            "Показывать логотип AA-FreeTUGA",
            "showMenuLogo",
            menuLogo
        )

        updateClockVisibility()

        fun addSizeSlider(
            title: String,
            key: String,
            minSize: Int,
            maxSize: Int,
            targets: List<View>
        ) {
            val savedSize = appearancePrefs
                .getInt(key, 100)
                .coerceIn(minSize, maxSize)

            val sizeLabel = label(
                "$title: $savedSize%",
                14f,
                Color.WHITE
            ).apply {
                gravity = Gravity.CENTER_VERTICAL or Gravity.LEFT
            }

            clockPage.addView(
                sizeLabel,
                LinearLayout.LayoutParams(-1, dp(28))
            )

            fun applySize(value: Int) {
                val scale = value / 100f

                targets.forEach { target ->
                    target.scaleX = scale
                    target.scaleY = scale
                }

                sizeLabel.text = "$title: $value%"
                clockDragController?.refresh(); clockPreview.invalidate()
            }

            val sizeSlider = SeekBar(carSettingsContext).apply {
                max = (maxSize - minSize) / 5
                progress = (savedSize - minSize) / 5

                progressTintList =
                    android.content.res.ColorStateList.valueOf(
                        0xFF00C853.toInt()
                    )

                thumbTintList = progressTintList

                setOnSeekBarChangeListener(
                    object : SeekBar.OnSeekBarChangeListener {

                        override fun onProgressChanged(
                            seekBar: SeekBar?,
                            progress: Int,
                            fromUser: Boolean
                        ) {
                            applySize(minSize + progress * 5)
                        }

                        override fun onStartTrackingTouch(
                            seekBar: SeekBar?
                        ) = Unit

                        override fun onStopTrackingTouch(
                            seekBar: SeekBar?
                        ) {
                            appearancePrefs.edit()
                                .putInt(
                                    key,
                                    minSize + progress * 5
                                )
                                .apply()
                        }
                    }
                )
            }

            clockPage.addView(
                sizeSlider,
                LinearLayout.LayoutParams(-1, dp(40))
            )

            applySize(savedSize)
        }

        addSizeSlider(
            "Размер часов",
            "clockSize",
            50,
            120,
            listOf(clockFrame, clockRow)
        )

        menuLogo.pivotY = 0f

        addSizeSlider(
            "Размер логотипа",
            "logoSize",
            50,
            110,
            listOf(menuLogo)
        )

        val clockStylePicker = CarClockStylePicker(
            carSettingsContext,
            carClock.clockStyle,
            carClock.customColor,
            onStyle = { style ->
                appearancePrefs.edit().putString("clockStyleId", style.id).apply()
                carClock.clockStyle = style
                layoutClockRow(menu.width, menu.height)
                updateClockVisibility()
                clockPreview.postInvalidate()
            },
            onColor = { color ->
                appearancePrefs.edit().putInt("clockCustomColor", color).apply()
                carClock.customColor = color
                clockPreview.invalidate()
            }
        )
        clockPage.addView(clockStylePicker, LinearLayout.LayoutParams(-1, -2))
        val iconsController = CarIconController(
            hitLayout, appearancePrefs,
            listOf(browserTile, youtubeTile, autoTile, settingsTile),
            canEdit = {
                available && open && webPanel == null &&
                    settingsPanel.visibility != View.VISIBLE && parkedVerified()
            },
            onActivated = { pressedTarget = null },
            onChanged = { clockPreview.invalidate() }
        )
        iconController = iconsController
        iconsPage.addView(CarIconSettings(carSettingsContext, iconsController), LinearLayout.LayoutParams(-1, -2))
        val widgets = CarDashboardWidgets(
            menu, dashboardLayer, appearancePrefs,
            canEdit = {
                available && open && webPanel == null &&
                    settingsPanel.visibility != View.VISIBLE && parkedVerified()
            },
            onChanged = { clockPreview.invalidate() }
        )
        dashboardWidgets = widgets
        generalPage.addView(widgets.settingsView(carSettingsContext), 0, LinearLayout.LayoutParams(-1, -2))
        val allMenuSwitches = mutableListOf<android.widget.Switch>()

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

        collectMenuSwitches(clockPage)
        collectMenuSwitches(iconsPage)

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
            menu, appearancePrefs, clockRow, clockFrame, carClock, menuLogo,
            canEdit = {
                available && open && webPanel == null &&
                    settingsPanel.visibility != View.VISIBLE && parkedVerified()
            },
            onActivated = { pressedTarget = null },
            onChanged = { clockPreview.invalidate() }
        )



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
            "Общие"
        )

        val sectionButtons = sectionNames.map { name ->
            label(name, 14f, Color.WHITE).apply {
                gravity = Gravity.CENTER_VERTICAL or Gravity.LEFT
                setPadding(dp(10), 0, dp(4), 0)

                sidebar.addView(
                    this,
                    LinearLayout.LayoutParams(-1, dp(40)).apply {
                        bottomMargin = dp(4)
                    }
                )
            }
        }

        fun selectSection(index: Int) {

            val isClockSection = index == 1
            val isWallpaperSection = index == 0
            val isIconsSection = index == 2
            val isGeneralSection = index == 3
            val hasFixedPreview =
                isClockSection || isWallpaperSection || isIconsSection || isGeneralSection

            settingsHeader.visibility =
                if (hasFixedPreview) View.GONE else View.VISIBLE

            settingsCard.setPadding(
                dp(16),
                dp(6),
                dp(16),
                dp(8)
            )

            clockPreviewHost.visibility =
                if (isClockSection || isIconsSection || isGeneralSection) View.VISIBLE else View.GONE

            wallpaperPreviewHost.visibility =
                if (isWallpaperSection) View.VISIBLE else View.GONE

            clockPreviewHost.invalidate()
            wallpaperPreviewHost.invalidate()
            pages.forEachIndexed { i, page ->
                page.visibility =
                    if (i == index) View.VISIBLE else View.GONE
            }

            sectionButtons.forEachIndexed { i, button ->
                button.background = rounded(
                    if (i == index) 0xFF087B46.toInt()
                    else Color.TRANSPARENT,
                    8
                )

                button.typeface = if (i == index)
                    Typeface.DEFAULT_BOLD
                else
                    Typeface.DEFAULT
            }

            scroll.scrollTo(0, 0)
        }

        sectionButtons.forEachIndexed { index, button ->
            button.setOnClickListener {
                selectSection(index)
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
            scaleType = ImageView.ScaleType.FIT_CENTER
        }

        wallpaperPreviewHost.addView(
            wallpaperPreview,
            FrameLayout.LayoutParams(-1, dp(160)).apply {
                bottomMargin = dp(4)
            }
        )

        val wallpaperPreviewClose = TextView(context).apply {
            text = "×"
            gravity = Gravity.CENTER
            setTextColor(Color.WHITE)
            textSize = 26f
            background = rounded(0xFF29343D.toInt(), 20)
            contentDescription = "Закрыть настройки"
            setOnClickListener {
                hideSettingsWithMotion()
            }
        }

        wallpaperPreviewHost.addView(
            wallpaperPreviewClose,
            FrameLayout.LayoutParams(dp(36), dp(36), Gravity.TOP or Gravity.RIGHT)
        )

// Кнопки выбора обоев — первые в прокручиваемой области
        val wallpaperButtons = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
        }

        val chooseWallpaper = label("Выбрать своё фото", 14f, Color.WHITE, true).apply {
            background = rounded(0xFF087B46.toInt(), 10)
            setOnClickListener {
                if (parkedVerified()) {
                    try {
                        CarWallpaperGallery.show(settingsPanel, settingsCard) {
                        open && available && settingsPanel.visibility == View.VISIBLE && parkedVerified()
                    }
                    } catch (_: Exception) {
                        android.widget.Toast.makeText(
                            context, "Не удалось открыть галерею",
                            android.widget.Toast.LENGTH_SHORT
                        ).show()
                    }
                }
            }
        }

        val resetWallpaper = label("Стандартные обои", 14f, Color.WHITE).apply {
            background = rounded(0xFF29343D.toInt(), 10)
            setOnClickListener { WallpaperPickerActivity.reset(context) }
        }

        wallpaperButtons.addView(
            chooseWallpaper,
            LinearLayout.LayoutParams(0, dp(36), 1f).apply { rightMargin = dp(4) }
        )
        wallpaperButtons.addView(
            resetWallpaper,
            LinearLayout.LayoutParams(0, dp(36), 1f).apply { leftMargin = dp(4) }
        )
        settingsContent.addView(
            wallpaperButtons,
            LinearLayout.LayoutParams(-1, -2).apply {
                topMargin = dp(4)
                bottomMargin = dp(8)
            }
        )

        // Затемнение и размытие: одинаковый компактный вид ползунков
        fun addWallpaperSlider(
            title: String,
            key: String,
            maximum: Int,
            initial: Int,
            onValue: (Int) -> Unit
        ) {
            val valueLabel = label("$title: $initial%", 14f, Color.WHITE).apply {
                gravity = Gravity.CENTER_VERTICAL or Gravity.LEFT
            }
            settingsContent.addView(valueLabel, LinearLayout.LayoutParams(-1, dp(28)))

            val slider = SeekBar(carSettingsContext).apply {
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
            settingsContent.addView(slider, LinearLayout.LayoutParams(-1, dp(40)))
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
                ?: android.graphics.BitmapFactory.decodeResource(resources, standardWallpaper)
                ?: return

            wallpaperBlur = MenuWallpaperBlur(original)
            applyBlur(blurPercent)
            applyDim(appearancePrefs.getInt("wallpaperDim", 0).coerceIn(0, 70))
        }

        val wallpaperListener = android.content.SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            if (key == WallpaperPickerActivity.KEY) refreshWallpaper()
        }

        addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) {
                appearancePrefs.registerOnSharedPreferenceChangeListener(wallpaperListener)
                refreshWallpaper()
            }
            override fun onViewDetachedFromWindow(v: View) {
                appearancePrefs.unregisterOnSharedPreferenceChangeListener(wallpaperListener)
            }
        })

        refreshWallpaper()
        applyDim(savedDim)

        settingsTitle.gravity = Gravity.CENTER_VERTICAL or Gravity.LEFT

        settingsHeader.addView(
            settingsTitle,
            LinearLayout.LayoutParams(0, -1, 1f)
        )

        settingsClose.apply {
            text = "×"
            gravity = Gravity.CENTER
            setTextColor(Color.WHITE)
            textSize = 26f
            background = rounded(0xFF29343D.toInt(), 20)
            contentDescription = "Закрыть настройки"

            setOnClickListener {
                hideSettingsWithMotion()
            }
        }

        settingsHeader.addView(
            settingsClose,
            LinearLayout.LayoutParams(dp(36), dp(36))
        )

        settingsCard.addView(
            settingsHeader,
            0,
            LinearLayout.LayoutParams(-1, dp(36))
        )

        settingsPanel.addView(
            settingsCard,
            LayoutParams(0, 0, Gravity.CENTER)
        )

        menu.addOnLayoutChangeListener { _, l, t, r, b,
                                         _, _, _, _ ->

            val w = r - l
            val h = b - t

            if (w > 0 && h > 0) {
                settingsCard.layoutParams = LayoutParams(
                    (w * 0.85f).toInt(),
                    h,
                    Gravity.CENTER
                )
            }
        }

        menu.addView(settingsPanel, LayoutParams(-1, -1))
        CarSettingsSizing.apply(
            settingsCard, sidebar, rightPanel, clockPreview, wallpaperPreview,
            carSettingsContext, phonePreview
        )
        settingsMotion = CarSettingsMotion(settingsPanel, settingsTile)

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

    private fun tile(
        name: String,
        enabled: Boolean,
        imageRes: Int
    ) = ImageView(context).apply {
        setImageResource(imageRes)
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
        val motion = settingsMotion
        if (motion != null) motion.open()
        else settingsPanel.visibility = View.VISIBLE
    }

    private fun hideSettingsWithMotion() {
        CarWallpaperGallery.dismiss(settingsPanel)
        val motion = settingsMotion
        if (motion == null) settingsPanel.visibility = View.GONE
        else if (!open || !available) motion.hideImmediately()
        else motion.close()
    }

    private fun setOpen(value: Boolean) {
        open = value && available
        if (!open) CarWallpaperGallery.dismiss(settingsPanel)
        if (!open) settingsMotion?.hideImmediately()
        if (!open) clockDragController?.cancel() else clockDragController?.refresh()
        if (!open) iconController?.cancel() else iconController?.refresh()
        if (!open) dashboardWidgets?.stop() else menu.post { dashboardWidgets?.sync() }
        if (!open) hideSettingsWithMotion()
        menu.visibility = if (open) View.VISIBLE else View.GONE
        toggle.visibility = if (webPanel == null && (!open || phonePreview)) View.VISIBLE else View.GONE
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
        if (e.action == MotionEvent.ACTION_DOWN) webGesture = webPanel != null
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
                        settingsTile -> showSettingsWithMotion()
                        settingsClose -> hideSettingsWithMotion()
                        else -> Unit
                    }
                }
            }
        }
    }
}
