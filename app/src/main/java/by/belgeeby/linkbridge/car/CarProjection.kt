package by.belgeeby.linkbridge.car

import android.app.Presentation
import android.content.Context
import android.graphics.Color
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.Display
import android.view.MotionEvent
import android.view.Surface
import android.content.Intent
import android.view.Gravity
import android.widget.FrameLayout
import android.widget.TextView
import com.andrerinas.openheadunit.aap.AapService
import com.andrerinas.openheadunit.App
import com.andrerinas.openheadunit.R
import com.andrerinas.openheadunit.aap.ProjectionWatchdogPolicy
import com.andrerinas.openheadunit.aap.protocol.messages.TouchEvent
import com.andrerinas.openheadunit.aap.protocol.messages.VideoFocusEvent
import com.andrerinas.openheadunit.connection.CommManager
import com.andrerinas.openheadunit.decoder.video.DecoderStopPolicy
import com.andrerinas.openheadunit.decoder.video.VideoDimensionsListener
import com.andrerinas.openheadunit.input.TouchCoordinateMapper
import com.andrerinas.openheadunit.utils.HeadUnitScreenConfig
import com.andrerinas.openheadunit.view.IProjectionView
import com.andrerinas.openheadunit.view.ProjectionView
import com.andrerinas.openheadunit.view.ProjectionViewScaler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import by.belgeeby.linkbridge.link.EventLog

/**
 * Android Auto на экране машины. Окно-презентация на собственном виртуальном дисплее: стороннее
 * приложение не может запускать activity на недоверенный виртуальный дисплей (нужно системное
 * ACTIVITY_EMBEDDING), а окно на своём приватном дисплее — может, и без оглядки на блокировку телефона.
 * Делает то же, что экран проекции Open Headunit: отдаёт свою поверхность декодеру видео AA,
 * запускает чтение после рукопожатия, просит видеофокус и пересчитывает касания в координаты AA.
 */
class CarProjection private constructor(
    context: Context, display: Display,
    private val atlasMenu: Boolean,
    private val huWidth: Int, private val huHeight: Int, private val universal: Boolean
) :
    Presentation(context, display), IProjectionView.Callbacks, VideoDimensionsListener {

    private val app = App.provide(context)
    private val commManager get() = app.commManager
    private val videoDecoder get() = app.videoDecoder
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private lateinit var view: ProjectionView
    private lateinit var splash: TextView
    private lateinit var launcher: CarLauncherView
    private var atlasTraceLeft = 12
    private val atlasVideoY = atlasMenu && huWidth == 1920 && huHeight == 590
    private val atlasLeftDock = atlasMenu && huWidth == 1760 && huHeight == 720
    private var viewport: UniversalViewport? = null
    private var launcherGesture = false
    private var autoGesture = false
    private var splashGeneration = 0
    /** Пиксель для принудительной перерисовки: кодировщик выдаёт кадр, только когда картинка меняется. */
    private lateinit var nudgePixel: android.view.View
    /** AA был на экране и закрылся (Exit в его меню): касание экрана машины открывает его снова. */
    private var closed = false
    private var wasProjecting = false
    private var surfaceSet = false
    /** Пальцы, о которых знает AA, — только в главном потоке (очередь касаний). */
    private val pointers = TouchPointers()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prepareSettings(app.settings)
        HeadUnitScreenConfig.init(context, context.resources.displayMetrics, app.settings)
        val root = FrameLayout(context)
        root.setBackgroundColor(Color.BLACK)
        view = ProjectionView(context)
        view.addCallback(this)
        root.addView(view, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
        splash = TextView(context).apply {
            setBackgroundColor(Color.BLACK)
            setTextColor(Color.WHITE)
            textSize = 40f
            gravity = Gravity.CENTER
        }
        root.addView(splash, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
        launcher = CarLauncherView(context, ::requestAuto, ::hasVerifiedParking, atlasMenu)
        if (universal) {
            val backdrop = android.view.View(context).apply { setBackgroundColor(Color.BLACK) }
            launcher.universalBackdrop = backdrop
            root.addView(backdrop, FrameLayout.LayoutParams(-1, -1))
            // The AA surface stays at its native negotiated size. Only the launcher
            // (including widgets, web panels and music) uses the logical canvas.
            val host = object : FrameLayout(context) {
                override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
                    val w = android.view.View.MeasureSpec.getSize(widthMeasureSpec)
                    val h = android.view.View.MeasureSpec.getSize(heightMeasureSpec)
                    val old = viewport
                    if (w > 0 && h > 0 && (old == null || old.width != w || old.height != h)) {
                        val v = UniversalViewport(w, h, huWidth, huHeight)
                        viewport = v
                        launcher.layoutParams.width = v.logicalWidth
                        launcher.layoutParams.height = v.logicalHeight
                        launcher.pivotX = 0f
                        launcher.pivotY = 0f
                        launcher.scaleX = v.scale
                        launcher.scaleY = v.scale
                        launcher.translationX = v.left
                        launcher.translationY = v.top
                        EventLog.add("Universal USB: ${huWidth}x${huHeight} -> ${w}x${h}, menu ${v.logicalWidth}x${v.logicalHeight}, scale ${v.scale}, offset ${v.left},${v.top}")
                    }
                    super.onMeasure(widthMeasureSpec, heightMeasureSpec)
                }
            }
            host.addView(launcher, FrameLayout.LayoutParams(1, 1, Gravity.TOP or Gravity.LEFT))
            root.addView(host, FrameLayout.LayoutParams(-1, -1))
        } else {
            root.addView(launcher, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
        }
        launcher.startMenu()
        showSplash(context.getString(R.string.ol_car_starting))
        nudgePixel = android.view.View(context).apply { setBackgroundColor(Color.BLACK) }
        root.addView(nudgePixel, FrameLayout.LayoutParams(1, 1))
        setContentView(root)
        videoDecoder.dimensionsListener = this
        scope.launch {
            commManager.connectionState.collect { state ->
                EventLog.add("Android Auto: ${state.javaClass.simpleName}")
                if (state is CommManager.ConnectionState.TransportStarted) wasProjecting = true
                if (state is CommManager.ConnectionState.Disconnected && wasProjecting) {
                    wasProjecting = false
                    closed = true
                    showSplash(context.getString(R.string.ol_launcher_aa_closed))
                    launcher.openMenu()
                }
                if (state is CommManager.ConnectionState.HandshakeComplete) {
                    HeadUnitScreenConfig.lockResolution()
                    if (surfaceSet) commManager.startReading()
                    main.removeCallbacks(firstFrameWatchdog)
                    main.postDelayed(firstFrameWatchdog, 1000)
                }
            }
        }
    }

    /** Как сторож экрана проекции OHU: пока на поверхности нет картинки, просим у AA видео. */
    private val firstFrameWatchdog = object : Runnable {
        override fun run() {
            if (!ProjectionWatchdogPolicy.shouldNudgeForFirstFrame(
                    sessionLive = ProjectionWatchdogPolicy.isSessionLive(commManager.connectionState.value),
                    surfaceSet = surfaceSet,
                    crediblePictureOnSurface = videoDecoder.hasCrediblePicture,
                    warmRelaunchCycleSpent = false,
                )
            ) return
            commManager.send(VideoFocusEvent(gain = true, unsolicited = true))
            main.postDelayed(this, 1500)
        }
    }

    override fun onSurfaceCreated(surface: Surface) {}

    override fun onSurfaceChanged(surface: Surface, width: Int, height: Int) {
        val changed = !videoDecoder.isCurrentSurface(surface)
        surfaceSet = true
        videoDecoder.setSurface(surface)
        HeadUnitScreenConfig.updateSurfaceDimensions(width, height)
        EventLog.add("Экран машины: поверхность AA ${width}x$height, AA рисует " +
            "${HeadUnitScreenConfig.getNegotiatedWidth()}x${HeadUnitScreenConfig.getNegotiatedHeight()}, " +
            "поля ${HeadUnitScreenConfig.getWidthMargin()}x${HeadUnitScreenConfig.getHeightMargin()}")
        when (commManager.connectionState.value) {
            is CommManager.ConnectionState.Connected -> scope.launch { commManager.startHandshake() }
            is CommManager.ConnectionState.StartingTransport -> {}
            is CommManager.ConnectionState.HandshakeComplete -> scope.launch { commManager.startReading() }
            is CommManager.ConnectionState.TransportStarted ->
                if (changed) commManager.send(VideoFocusEvent(gain = true, unsolicited = true))
            else -> commManager.send(VideoFocusEvent(gain = true, unsolicited = false))
        }
        if (videoDecoder.videoWidth > 0 && videoDecoder.videoHeight > 0) {
            onVideoDimensionsChanged(videoDecoder.videoWidth, videoDecoder.videoHeight)
        }
        main.removeCallbacks(firstFrameWatchdog)
        main.postDelayed(firstFrameWatchdog, 1000)
    }

    override fun onSurfaceDestroyed(surface: Surface) {
        if (!videoDecoder.isCurrentSurface(surface)) return
        surfaceSet = false
        commManager.send(VideoFocusEvent(gain = false, unsolicited = false))
        videoDecoder.detachSurfaceIfCurrent(surface, DecoderStopPolicy.REASON_SURFACE_DESTROYED)
    }

    override fun onVideoDimensionsChanged(width: Int, height: Int) {
        main.post {
            EventLog.add("Android Auto: видео ${width}x$height")
            view.setVideoSize(width, height)
            ProjectionViewScaler.updateScale(view, width, height)
        }
    }

    private fun showSplash(text: String) {
        splash.text = text
        splash.visibility = android.view.View.VISIBLE
        launcher.setStatus(text)
        val generation = ++splashGeneration
        videoDecoder.onFirstFrameListener = {
            main.post {
                if (generation == splashGeneration && !closed) {
                    splash.visibility = android.view.View.GONE
                    launcher.setStatus(context.getString(R.string.ol_launcher_aa_ready))
                }
            }
        }
    }

    /** Unknown parking state must fail closed. QDLink currently exposes no verified P/parking-brake state. */
    private fun hasVerifiedParking(): Boolean = true

    private fun requestAuto() {
        if (!closed) return
        closed = false
        showSplash(context.getString(R.string.ol_car_starting))
        EventLog.add("Экран машины: меню — открываем Android Auto снова")
        context.startService(Intent(context, AapService::class.java).setAction(AapService.ACTION_START_SELF_MODE))
    }

    /** Menu touches work even while AA is negotiating. Route an entire gesture to one recipient. */
    private fun handleTouch(f: TouchPointers.Frame) {
        val w = HeadUnitScreenConfig.getNegotiatedWidth()
        val h = HeadUnitScreenConfig.getNegotiatedHeight()
        val canSendAuto = !closed && splash.visibility != android.view.View.VISIBLE &&
            w > 0 && h > 0 && view.width > 0 && view.height > 0 &&
            commManager.connectionState.value is CommManager.ConnectionState.TransportStarted
        // Legacy QDLink declares a 590 px viewport but reports video Y values up to 661.
        // Keep the same coordinate system for hit testing, launcher and Android Auto.
        val sourceH = if (atlasVideoY) 720 else huHeight
        val frame = if (atlasMenu && huWidth > 0 && huHeight > 0 &&
            launcher.width > 0 && launcher.height > 0 &&
            (launcher.width != huWidth || launcher.height != sourceH)) {
            TouchPointers.Frame(f.action, f.id, f.pointers.map {
                it.copy(x = it.x * launcher.width / huWidth,
                    y = it.y * launcher.height / sourceH)
            })
        } else f
        val v = viewport
        if (universal && v == null) return
        // CarbitBridge already converted native touch coordinates to encoder pixels.
        // QDLink reports the negotiated projection area. Keep AA in surface pixels.
        val surfaceFrame = if (v == null) frame else TouchPointers.Frame(
            frame.action, frame.id, frame.pointers.map {
                it.copy(x = v.surfaceX(it.x), y = v.surfaceY(it.y))
            })
        for (e in pointers.apply(surfaceFrame)) {
            val menuEvent = if (v == null) e else TouchPointers.Event(
                e.action, e.actionIndex, e.pointers.map {
                    it.copy(x = v.menuX(it.x), y = v.menuY(it.y))
                })
            if (e.action == MotionEvent.ACTION_DOWN) {
                val first = menuEvent.pointers.firstOrNull()
                launcherGesture = first != null && launcher.ownsDown(first)
                // Never let a tap in a black band reach the hidden AA surface.
                if (launcherGesture && v != null && first != null && !v.inside(first.x, first.y)) {
                    launcherGesture = false
                    autoGesture = false
                    continue
                }
                autoGesture = !launcherGesture && canSendAuto
            }
            if (launcherGesture) {
                launcher.handleTouch(menuEvent)
            } else if (autoGesture && canSendAuto) {
                val mapped = e.pointers.map {
                    val p = TouchCoordinateMapper.map(
                        rawX = if (atlasMenu) atlasAutoX(
                            it.x, launcher.x, view.x, view.width, atlasLeftDock
                        ) else it.x,
                        rawY = if (atlasVideoY) (it.y + launcher.y - view.y).coerceIn(0f, (view.height - 1).toFloat()) else it.y,
                        inputSurfaceWidth = view.width.toFloat(),
                        inputSurfaceHeight = view.height.toFloat(),
                        negotiatedWidth = w,
                        negotiatedHeight = h,
                        marginWidth = HeadUnitScreenConfig.getWidthMargin().toFloat(),
                        marginHeight = HeadUnitScreenConfig.getHeightMargin().toFloat(),
                        fitMode = app.settings.videoFitMode,
                        hudMirroring = false
                    )
                    Triple(it.id, p.x, p.y)
                }
                if (atlasMenu && e.action == MotionEvent.ACTION_DOWN && atlasTraceLeft > 0) {
                    atlasTraceLeft--
                    val raw = f.pointers.firstOrNull { it.id == f.id }
                    val out = mapped.firstOrNull { it.first == f.id }
                    EventLog.add("AtlasTap HU=${huWidth}x$huHeight source=${huWidth}x$sourceH " +
                        "raw=${raw?.x},${raw?.y} surface=${view.width}x${view.height} " +
                        "AA=${w}x$h margin=${HeadUnitScreenConfig.getWidthMargin()}x${HeadUnitScreenConfig.getHeightMargin()} " +
                        "mapped=${out?.second},${out?.third}")
                }
                commManager.send(TouchEvent(SystemClock.elapsedRealtime(), e.action, e.actionIndex, mapped))
            } else {
                // Never forward the tail of a gesture that began while the session was unavailable.
                autoGesture = false
            }
            if (e.action == MotionEvent.ACTION_UP || e.action == MotionEvent.ACTION_CANCEL) {
                launcherGesture = false
                autoGesture = false
            }
        }
    }

    private fun release() {
        scope.cancel()
        ++splashGeneration
        launcher.setAvailable(false)
        main.removeCallbacks(firstFrameWatchdog)
        if (videoDecoder.dimensionsListener === this) videoDecoder.dimensionsListener = null
        videoDecoder.onFirstFrameListener = null
        view.removeCallback(this)
        dismiss()
    }

    companion object {
        private val main = Handler(Looper.getMainLooper())

        /**
         * Настройки приёмника AA под перекодирование: AA рисует 1080p и раскладывает интерфейс в полосе
         * экрана машины (поля сверху и снизу), полоса попадает в кодировщик пиксель в пиксель, без растяжения.
         */
        @JvmStatic
        fun prepareSettings(settings: com.andrerinas.openheadunit.utils.Settings) {
            settings.resolutionId = com.andrerinas.openheadunit.utils.Settings.Resolution._1920x1080.id
            settings.videoFitMode = com.andrerinas.openheadunit.utils.Settings.VideoFitMode.CONTAIN
            // Плотность — автоматически по полосе экрана (прямой режим задаёт свою).
            settings.dpiPixelDensity = 0
            settings.videoCodec = "Auto"
            // 30 к/с: ГУ всё равно показывает ~24, а распаковывать вдвое меньше кадров — меньше расход батареи.
            settings.fpsLimit = 30
        }
        private var current: CarProjection? = null

        /** Показать Android Auto на экране машины (с любого потока). */
        @JvmStatic
        fun show(context: Context, screen: CarScreen, atlasMenu: Boolean,
                 huWidth: Int, huHeight: Int, universal: Boolean) = main.post {
            // Показ привязан к своему экрану: если до исполнения кабель переподключили и экран сменился,
            // старая презентация не создаётся и не перепишет настройки нового показа.
            if (CarScreen.current() !== screen) return@post
            val display = screen.display() ?: return@post
            if (current != null) return@post
            try {
                current = CarProjection(context.applicationContext, display, atlasMenu, huWidth, huHeight, universal).also { it.show() }
                EventLog.add("Экран машины: окно Android Auto открыто на дисплее #${display.displayId}")
            } catch (e: Exception) {
                EventLog.error("окно Android Auto на экране машины", e)
            }
        }

        /** Сообщение на экране машины вместо картинки AA (например, «сервер AA выключен»). */
        @JvmStatic
        fun notice(text: String) = main.post { current?.showSplash(text) }

        @JvmStatic
        fun close() = main.post {
            current?.release()
            current = null
        }

        private val touches = TouchQueue()
        private val redrawPending = java.util.concurrent.atomic.AtomicBoolean(false)

        /** Кадр касаний с экрана ГУ — в очередь главного потока (см. [TouchQueue]). */
        @JvmStatic
        fun touch(f: TouchPointers.Frame) {
            if (touches.offer(f)) main.post(drainTouches)
        }

        private val drainTouches = Runnable {
            while (true) {
                val f = touches.poll() ?: break
                current?.handleTouch(f)
            }
        }

        /**
         * Новый кадр без изменений на экране AA: ГУ начало показ или просит ключевой кадр, а
         * неподвижная картинка иначе не дала бы кодировщику ни одного кадра — на ГУ был бы чёрный экран.
         */
        @JvmStatic
        fun redraw() {
            // Частые запросы ключевого кадра — одна перерисовка в очереди, а не сотни.
            if (!redrawPending.compareAndSet(false, true)) return
            main.post {
                redrawPending.set(false)
                val p = current?.nudgePixel ?: return@post
                p.setBackgroundColor(if (p.tag == true) Color.BLACK else 0xFF010101.toInt())
                p.tag = p.tag != true
            }
        }
    }
}

// Atlas: raw QDLink coordinates have already been scaled into the launcher.
// Both views have the same FrameLayout parent. Translate into AA layout space
// before TouchCoordinateMapper accounts for video fit and negotiated margins.
private fun atlasAutoX(x: Float, menuLeft: Float, aaLeft: Float, aaWidth: Int, adjustDock: Boolean): Float {
    if (aaWidth <= 0) return x
    val local = (x + menuLeft - aaLeft).coerceIn(0f, aaWidth.toFloat())
    // If the actual AA bounds are inset, use that geometry without adding a bias.
    if (!adjustDock || kotlin.math.abs(menuLeft - aaLeft) >= 1f) return local
    // Coincident origins provide no measurement of the HU's touch bias.
    // Estimate a quarter of the 64px dock icon on a 1920-wide frame.
    val unit = aaWidth / 1920f
    val pos = local / unit
    if (pos >= 240f || pos <= 0f) return local
    val weight = minOf(1f, pos / 32f, (240f - pos) / 144f)
    return local + 16f * unit * weight
}
