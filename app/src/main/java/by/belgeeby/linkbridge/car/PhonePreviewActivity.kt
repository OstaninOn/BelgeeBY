package by.belgeeby.linkbridge.car

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.Display
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.Toast
import com.andrerinas.openheadunit.App
import com.andrerinas.openheadunit.aap.AapService
import com.andrerinas.openheadunit.main.HomeFragment
import com.andrerinas.openheadunit.utils.ToastUtils
import by.belgeeby.linkbridge.BelgeeLinkService
import by.belgeeby.linkbridge.BelgeeMainActivity
import by.belgeeby.linkbridge.LinkPreferences
import by.belgeeby.linkbridge.gap.GapService

/** Interactive handset-only preview. Never attaches to or changes a car projection. */
class PhonePreviewActivity : Activity() {
    private lateinit var launcher: CarLauncherView
    private val handler = Handler(Looper.getMainLooper())
    private var foreground = false
    private val localWatchdog = object : Runnable {
        override fun run() {
            if (!foreground || isFinishing) return
            if (!localOnly()) {
                cancelAndroidAutoPreview()
                launcher.setAvailable(false)
                ToastUtils.showToast(this@PhonePreviewActivity, "Предпросмотр доступен только без подключения к автомобилю", Toast.LENGTH_SHORT, force = true)
                finish()
            } else {
                handler.postDelayed(this, 250L)
            }
        }
    }

    private fun localOnly(): Boolean = isPhoneOnly(this)

    companion object {
        const val PREVIEW_WIDTH = 1760
        const val ATLAS_PREVIEW_WIDTH = 1920
        const val PREVIEW_HEIGHT = 720

        fun isAtlasPreview(context: Context): Boolean =
            LinkPreferences.get(context).getString(
                BelgeeLinkService.PREF_VIDEO_MODE, BelgeeLinkService.VIDEO_DEFAULT
            ) == BelgeeLinkService.VIDEO_DIRECT

        fun previewWidth(context: Context): Int =
            if (isAtlasPreview(context)) ATLAS_PREVIEW_WIDTH else PREVIEW_WIDTH

        // Process-local state is retained across Activity recreation and the BY round-trip.
        private val previewSession = AndroidAutoPreviewSession(SystemClock::elapsedRealtime)

        private fun requestAndroidAutoPreview(width: Int) = previewSession.request(width)

        fun takeAndroidAutoPreviewRequest(): Long = previewSession.take()

        fun isAndroidAutoPreviewCurrent(ticket: Long): Boolean = previewSession.isCurrent(ticket)

        fun currentAndroidAutoPreviewTicket(): Long = previewSession.activeTicket()

        // Also called during service discovery, which has an application context, not an Activity.
        // Never substitute preview geometry for a real QDLink/GAP or external AA session.
        fun activePreviewWidth(context: Context): Int {
            val width = previewSession.activeWidth()
            if (width <= 0 || !localProjectionAvailable()) return 0
            return if (App.provide(context).commManager.isLoopbackSession) width else 0
        }

        fun endAndroidAutoPreview(ticket: Long) {
            if (previewSession.isCurrent(ticket)) previewSession.cancel()
        }

        private fun cancelAndroidAutoPreview() = previewSession.cancel()

        private fun releasePreviewOwnership(): Boolean = previewSession.releaseOwnership()

        fun isPhoneOnly(activity: Activity): Boolean =
            activity.display?.displayId == Display.DEFAULT_DISPLAY && localProjectionAvailable()

        private fun localProjectionAvailable(): Boolean =
                CarScreen.current() == null &&
                BelgeeLinkService.state() == BelgeeLinkService.State.WAITING &&
                GapService.state() == BelgeeLinkService.State.WAITING &&
                !GapService.clientConnected()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Do not allow this test window to be projected or recorded on non-secure displays.
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        window.setDecorFitsSystemWindows(false)
        window.decorView.setBackgroundColor(Color.BLACK)
        if (!localOnly()) {
            ToastUtils.showToast(this, "Отключите автомобиль перед предпросмотром", Toast.LENGTH_SHORT, force = true)
            finish()
            return
        }

        // The parking callback is local to this phone-only instance. CarProjection and
        // its own parking policy remain untouched. Reuse the actual launcher/browser UI.
        val atlasMenu = isAtlasPreview(this)
        val selectedWidth = if (atlasMenu) ATLAS_PREVIEW_WIDTH else PREVIEW_WIDTH
        launcher = CarLauncherView(this, ::openAndroidAuto, { foreground && localOnly() }, atlasMenu, phonePreview = true)
        launcher.onPreviewClose = ::exitPreview
        val viewport = object : FrameLayout(this) {
            override fun dispatchTouchEvent(event: MotionEvent): Boolean {
                if (!this@PhonePreviewActivity.foreground || !localOnly()) return true
                val pointers = (0 until event.pointerCount).map { index ->
                    TouchPointers.Pointer(event.getPointerId(index), event.getX(index), event.getY(index))
                }
                launcher.handleTouch(TouchPointers.Event(event.actionMasked, event.actionIndex, pointers))
                return true
            }
        }
        viewport.addView(launcher, FrameLayout.LayoutParams(-1, -1))
        // Preserve the selected car projection aspect ratio on smaller phone screens.
        val root = object : FrameLayout(this) {
            override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
                val w = View.MeasureSpec.getSize(widthMeasureSpec)
                val h = View.MeasureSpec.getSize(heightMeasureSpec)
                val width = minOf(w, (h.toLong() * selectedWidth / PREVIEW_HEIGHT).toInt())
                val height = minOf(h, (w.toLong() * PREVIEW_HEIGHT / selectedWidth).toInt())
                viewport.layoutParams.width = width
                viewport.layoutParams.height = height
                super.onMeasure(widthMeasureSpec, heightMeasureSpec)
            }
        }
        root.setBackgroundColor(Color.BLACK)
        root.addView(viewport, FrameLayout.LayoutParams(-1, -1, Gravity.CENTER))
        setContentView(root)
    }

    override fun onResume() {
        super.onResume()
        if (!::launcher.isInitialized || isFinishing) return
        if (!localOnly()) {
            finish()
            return
        }
        foreground = true
        window.insetsController?.apply {
            hide(WindowInsets.Type.systemBars())
            systemBarsBehavior = WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }
        launcher.startMenu()
        launcher.setStatus("Предпросмотр на телефоне · без автомобиля")
        handler.removeCallbacks(localWatchdog)
        handler.post(localWatchdog)
    }

    private fun openAndroidAuto() {
        if (!foreground || !localOnly()) return

        try {
            AndroidAutoBridge.openPreview(
                activity = this,
                isLocal = { foreground && localOnly() },
                requestPreview = {
                    requestAndroidAutoPreview(previewWidth(this))
                },
                onBusy = {
                    launcher.openMenu()

                    ToastUtils.showToast(
                        this,
                        "Android Auto подключается или занят другим сеансом",
                        Toast.LENGTH_SHORT,
                        force = true
                    )
                }
            )
        } catch (_: Exception) {
            cancelAndroidAutoPreview()
            launcher.openMenu()

            ToastUtils.showToast(
                this,
                "Не удалось открыть локальный Android Auto",
                Toast.LENGTH_LONG,
                force = true
            )
        }
    }

    private fun exitPreview() {
        if (isFinishing) return
        // The BY button in the AA projection can bring this Activity to the top
        // of a task with AapProjectionActivity immediately below it. A plain
        // finish() would uncover AA again after invalidating its preview ticket.
        // Return to the original BelgeeBY settings Activity and remove the
        // intervening preview screens. Only the local session owned by this preview
        // is stopped; do not touch a real vehicle connection or its settings.
        val owned = releasePreviewOwnership()
        cancelAndroidAutoPreview()
        if (owned && localOnly()) {
            HomeFragment.forceSelfModeLaunch = false
            AapService.instance?.stopPhonePreviewSession()
        }
        startActivity(Intent(this, BelgeeMainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        })
        finish()
    }

    override fun onBackPressed() {
        exitPreview()
    }

    override fun onPause() {
        foreground = false
        handler.removeCallbacks(localWatchdog)
        if (::launcher.isInitialized) launcher.setAvailable(false)
        super.onPause()
    }

    override fun onDestroy() {
        handler.removeCallbacks(localWatchdog)
        if (::launcher.isInitialized) launcher.setAvailable(false)
        super.onDestroy()
    }
}
