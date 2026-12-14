package io.github.queryparams.overtakelink.car

/** Process-local preview ticket and ownership state. No vehicle or service access. */
internal class AndroidAutoPreviewSession(
    private val elapsedRealtime: () -> Long
) {
    private companion object {
        const val LAUNCH_TIMEOUT_MS = 120_000L
    }

    private var generation = 0L
    private var pendingUntil = 0L
    private var previewOwnsAuto = false

    @Synchronized fun request() {
        generation++
        previewOwnsAuto = true
        pendingUntil = elapsedRealtime() + LAUNCH_TIMEOUT_MS
    }

    @Synchronized fun take(): Long {
        if (pendingUntil == 0L || elapsedRealtime() > pendingUntil) {
            pendingUntil = 0L
            return 0L
        }
        pendingUntil = 0L
        return generation
    }

    @Synchronized fun isCurrent(ticket: Long): Boolean =
        ticket != 0L && ticket == generation

    @Synchronized fun cancel() {
        generation++
        pendingUntil = 0L
    }

    @Synchronized fun releaseOwnership(): Boolean {
        val owned = previewOwnsAuto
        previewOwnsAuto = false
        return owned
    }
}
