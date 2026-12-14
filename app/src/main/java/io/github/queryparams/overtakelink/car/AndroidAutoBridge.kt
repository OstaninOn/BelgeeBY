package io.github.queryparams.overtakelink.car

import android.app.Activity
import android.content.Intent
import com.andrerinas.openheadunit.App
import com.andrerinas.openheadunit.aap.AapProjectionActivity
import com.andrerinas.openheadunit.aap.AapService
import com.andrerinas.openheadunit.main.MainActivity

internal object AndroidAutoBridge {

    fun openPreview(
        activity: Activity,
        isLocal: () -> Boolean,
        requestPreview: () -> Unit,
        onBusy: () -> Unit
    ) {
        if (!isLocal()) return

        val commManager = App.provide(activity).commManager

        when {
            commManager.isConnected &&
                commManager.isLoopbackSession -> {

                if (!isLocal()) return

                requestPreview()

                activity.startActivity(
                    AapProjectionActivity.intent(activity).apply {
                        putExtra(
                            AapProjectionActivity.EXTRA_FOCUS,
                            true
                        )

                        addFlags(
                            Intent.FLAG_ACTIVITY_REORDER_TO_FRONT or
                                Intent.FLAG_ACTIVITY_SINGLE_TOP
                        )
                    }
                )
            }

            commManager.isBusy -> {
                onBusy()
            }

            else -> {
                requestPreview()

                activity.startActivity(
                    Intent(
                        activity,
                        MainActivity::class.java
                    ).setAction(
                        AapService.ACTION_START_SELF_MODE
                    )
                )
            }
        }
    }
}
