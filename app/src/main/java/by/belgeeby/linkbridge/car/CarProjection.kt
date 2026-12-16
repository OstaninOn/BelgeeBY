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
    private val huWidth: Int, private val huHeight: Int
) :
    Presentation(context, display), IProjectionView.Callbacks, VideoDimensionsListener {

    private val app = App.provide(context)
    private val commManager get() = app.commManager
    private val videoDecoder get() = app.videoDecoder
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private lateinit var view: ProjectionView
    private lateinit var splash: TextView
    private lateinit var launcher: CarLauncherView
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
        root.addView(launcher, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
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
        // QDLink coordinates are in the HU projection area; the Atlas canvas may differ.
        val frame = if (atlasMenu && huWidth > 0 && huHeight > 0 &&
            launcher.width > 0 && launcher.height > 0 &&
            (launcher.width != huWidth || launcher.height != huHeight)) {
            TouchPointers.Frame(f.action, f.id, f.pointers.map {
                it.copy(x = it.x * launcher.width / huWidth,
                    y = it.y * launcher.height / huHeight)
            })
        } else f
        for (e in pointers.apply(frame)) {
            if (e.action == MotionEvent.ACTION_DOWN) {
                launcherGesture = e.pointers.firstOrNull()?.let { launcher.ownsDown(it) } == true
                autoGesture = !launcherGesture && canSendAuto
            }
            if (launcherGesture) {
                launcher.handleTouch(e)
            } else if (autoGesture && canSendAuto) {
                val mapped = e.pointers.map {
                    val p = TouchCoordinateMapper.map(
                        rawX = it.x,
                        rawY = it.y,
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
                 huWidth: Int, huHeight: Int) = main.post {
            // Показ привязан к своему экрану: если до исполнения кабель переподключили и экран сменился,
            // старая презентация не создаётся и не перепишет настройки нового показа.
            if (CarScreen.current() !== screen) return@post
            val display = screen.display() ?: return@post
            if (current != null) return@post
            try {
                current = CarProjection(context.applicationContext, display, atlasMenu, huWidth, huHeight).also { it.show() }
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
