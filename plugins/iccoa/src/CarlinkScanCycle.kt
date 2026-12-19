package io.github.lengsukq.opaldesk.extensions.iccoa

/** Keep exactly one active scan. Older receivers may only be visible during a legacy-only scan. */
internal class CarlinkScanCycle(
    private val supportsExtended: Boolean,
    private val schedule: (Long, () -> Unit) -> Unit,
    private val startScan: (Mode) -> Unit,
    private val stopScan: (Mode) -> Unit,
) : AutoCloseable {
    enum class Mode { LEGACY, EXTENDED }

    private var active: Mode? = null
    private var closed = false

    @Synchronized fun start() {
        if (closed || active != null) return
        begin(Mode.LEGACY)
        if (supportsExtended && active == Mode.LEGACY) schedule(LEGACY_SCAN_MS, ::switchToExtended)
    }

    @Synchronized private fun switchToExtended() {
        if (active != Mode.LEGACY) return
        stopCurrent()
        begin(Mode.EXTENDED)
    }

    @Synchronized fun accepts(mode: Mode): Boolean = active == mode

    @Synchronized fun stopIfCurrent(mode: Mode): Boolean {
        if (active != mode) return false
        close()
        return true
    }

    @Synchronized override fun close() {
        closed = true
        stopCurrent()
    }

    private fun begin(mode: Mode) {
        active = mode
        startScan(mode)
    }

    private fun stopCurrent() {
        val mode = active ?: return
        active = null
        stopScan(mode)
    }

    companion object {
        const val LEGACY_SCAN_MS = 5_000L
    }
}
