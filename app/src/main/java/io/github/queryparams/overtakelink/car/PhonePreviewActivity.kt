package io.github.queryparams.overtakelink.car

import com.andrerinas.openheadunit.utils.ToastUtils
import android.app.Activity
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
import com.andrerinas.openheadunit.aap.AapProjectionActivity
import com.andrerinas.openheadunit.aap.AapService
import com.andrerinas.openheadunit.main.MainActivity
import com.andrerinas.openheadunit.main.HomeFragment
import io.github.queryparams.overtakelink.OvertakeLinkService
import io.github.queryparams.overtakelink.OvertakeLinkActivity
import io.github.queryparams.overtakelink.gap.GapService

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
        const val PREVIEW_HEIGHT = 720
        private const val LAUNCH_TIMEOUT_MS = 120_000L
        private var generation = 0L
        private var pendingUntil = 0L
        // Retained across the BY round-trip and Activity recreation.
        private var previewOwnsAuto = false

        // The first Self Mode launch goes through MainActivity and AapService. Use a short-lived,
        // process-local ticket; do not write receiver settings or persist a preview preference.
        @Synchronized private fun requestAndroidAutoPreview() {
            generation++
            previewOwnsAuto = true
            pendingUntil = SystemClock.elapsedRealtime() + LAUNCH_TIMEOUT_MS
        }

        @Synchronized fun takeAndroidAutoPreviewRequest(): Long {
            if (pendingUntil == 0L || SystemClock.elapsedRealtime() > pendingUntil) {
                pendingUntil = 0L
                return 0L
            }
            pendingUntil = 0L
            return generation
        }

        @Synchronized fun isAndroidAutoPreviewCurrent(ticket: Long): Boolean =
            ticket != 0L && ticket == generation

        @Synchronized private fun cancelAndroidAutoPreview() {
            generation++
            pendingUntil = 0L
        }

        @Synchronized private fun releasePreviewOwnership(): Boolean {
            val owned = previewOwnsAuto
            previewOwnsAuto = false
            return owned
        }

        fun isPhoneOnly(activity: Activity): Boolean =
            activity.display?.displayId == Display.DEFAULT_DISPLAY &&
                CarScreen.current() == null &&
                OvertakeLinkService.state() == OvertakeLinkService.State.WAITING &&
                GapService.state() == OvertakeLinkService.State.WAITING &&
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
        launcher = CarLauncherView(this, ::openAndroidAuto, { foreground && localOnly() })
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
        // Preserve the known 1760 x 720 projection aspect ratio on smaller phone screens.
        val root = object : FrameLayout(this) {
            override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
                val w = View.MeasureSpec.getSize(widthMeasureSpec)
                val h = View.MeasureSpec.getSize(heightMeasureSpec)
                val width = minOf(w, (h.toLong() * PREVIEW_WIDTH / PREVIEW_HEIGHT).toInt())
                val height = minOf(h, (w.toLong() * PREVIEW_HEIGHT / PREVIEW_WIDTH).toInt())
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
        val commManager = App.provide(this).commManager
        try {
            when {
                // Returning to the phone preview does not necessarily end Self Mode.
                // Reopen only a verified local session using the same intent as MainActivity.
                commManager.isConnected && commManager.isLoopbackSession -> {
                    if (!localOnly()) return
                    requestAndroidAutoPreview()
                    startActivity(AapProjectionActivity.intent(this).apply {
                        putExtra(AapProjectionActivity.EXTRA_FOCUS, true)
                        addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                    })
                }
                commManager.isBusy -> {
                    // Never restart or disconnect an unknown or external session.
                    launcher.openMenu()
                    ToastUtils.showToast(this, "Android Auto подключается или занят другим сеансом", Toast.LENGTH_SHORT, force = true)
                }
                else -> {
                    // A finished session can be started again through the normal Self Mode flow.
                    requestAndroidAutoPreview()
                    startActivity(Intent(this, MainActivity::class.java).setAction(AapService.ACTION_START_SELF_MODE))
                }
            }
        } catch (_: Exception) {
            cancelAndroidAutoPreview()
            launcher.openMenu()
            ToastUtils.showToast(this, "Не удалось открыть локальный Android Auto", Toast.LENGTH_LONG, force = true)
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
        startActivity(Intent(this, OvertakeLinkActivity::class.java).apply {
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
