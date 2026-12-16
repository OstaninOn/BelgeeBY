package by.belgeeby.linkbridge.car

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
    private var requestedWidth = 0
    private var taken = false

    @Synchronized fun request(width: Int = 0) {
        generation++
        previewOwnsAuto = true
        requestedWidth = width
        taken = false
        pendingUntil = elapsedRealtime() + LAUNCH_TIMEOUT_MS
    }

    @Synchronized fun take(): Long {
        if (pendingUntil == 0L || elapsedRealtime() > pendingUntil) {
            pendingUntil = 0L
            return 0L
        }
        pendingUntil = 0L
        taken = true
        return generation
    }

    @Synchronized fun isCurrent(ticket: Long): Boolean =
        ticket != 0L && ticket == generation

    // Keep the selected canvas through BY and Activity recreation, but not after exit.
    @Synchronized fun activeWidth(): Int =
        if (previewOwnsAuto && (taken || (pendingUntil != 0L && elapsedRealtime() <= pendingUntil)))
            requestedWidth else 0

    @Synchronized fun activeTicket(): Long =
        if (activeWidth() > 0) generation else 0L

    @Synchronized fun cancel() {
        generation++
        pendingUntil = 0L
        requestedWidth = 0
        taken = false
    }

    @Synchronized fun releaseOwnership(): Boolean {
        val owned = previewOwnsAuto
        previewOwnsAuto = false
        return owned
    }
}
