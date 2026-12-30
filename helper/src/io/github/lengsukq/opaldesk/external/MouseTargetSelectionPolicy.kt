package io.github.lengsukq.opaldesk.external

import io.github.lengsukq.opaldesk.protocol.DaemonStatus
import io.github.lengsukq.opaldesk.protocol.DaemonVersionPolicy
import io.github.lengsukq.opaldesk.protocol.DaemonVersionState
import kotlin.math.roundToInt

/** Index 2 is a UI choice. Sending 2 to SET_MOUSE_TARGET would pin the local desktop. */
internal object MouseTargetSelectionPolicy {
    const val AUTO = 2
    fun index(automatic: Boolean, manual: Int) = if (automatic) AUTO else manual.coerceIn(0, 1)

    /** Keep a verified choice, but never guess which of several mice should be monitored. */
    fun choose(eligible: List<Int>, selected: Int?): Int? =
        selected?.takeIf { it in eligible } ?: eligible.singleOrNull()

    /** No probe until this exact grant is acknowledged on the active physical display. */
    fun <T : Any> rendererMatches(current: T, display: Int, acknowledged: T?, actual: Int?) =
        display > 0 && current === acknowledged && actual == display

    /** The daemon requires exactly one physical external display, including during hotplug. */
    fun otherWiredMonitor(active: Int, id: Int, valid: Boolean, name: String?, flags: Int, type: Int): Boolean {
        if (id == active) return false
        val transport = ExternalDisplayPolicy.classifyExternalDisplay(id, valid, name, flags, displayType = type)
            ?: return false
        return ExternalDisplayPolicy.canShowWiredSingleApp(transport, type)
    }

    enum class Failure { VERIFY, NEEDS_EXTERNAL }

    fun verificationFailure(firstProbe: Boolean, auxiliaryAxis: Boolean, localTarget: Boolean) =
        if (firstProbe && auxiliaryAxis && localTarget) Failure.NEEDS_EXTERNAL else Failure.VERIFY

    /** Bluetooth and display associations may finish asynchronously after the wired session starts. */
    fun verifyDelayMs(automatic: Boolean, attempt: Int): Long? = if (!automatic) null else when (attempt) {
        0 -> 250L
        1 -> 500L
        2 -> 1_000L
        else -> null
    }
}

/** Presets stay semantic. A dragged offset scales with the panel on which its overlap starts. */
internal data class SavedDisplayPair(val layout: DisplayPairLayout, val span: Int) {
    fun serialize() = "${layout.serialize()};$span"

    fun restore(hostW: Int, hostH: Int, extW: Int, extH: Int): DisplayPairLayout {
        val offset = layout.offsetPx ?: return layout
        val current = referenceSpan(layout, hostW, hostH, extW, extH)
        val scaled = if (span > 0) (offset.toDouble() * current / span).roundToInt() else offset
        val position = layout.copy(offsetPx = scaled)
        val geometry = DisplayPairLayoutPolicy.resolve(hostW, hostH, extW, extH, position)
        return position.copy(offsetPx = geometry.effectiveOffsetPx)
    }

    companion object {
        fun parse(raw: String?) = SavedDisplayPair(
            DisplayPairLayout.parse(raw?.substringBefore(';')),
            raw?.substringAfter(';', "")?.toIntOrNull() ?: 0,
        )

        fun capture(layout: DisplayPairLayout, hostW: Int, hostH: Int, extW: Int, extH: Int) =
            SavedDisplayPair(layout, referenceSpan(layout, hostW, hostH, extW, extH))

        private fun referenceSpan(layout: DisplayPairLayout, hostW: Int, hostH: Int, extW: Int, extH: Int): Int {
            val vertical = layout.side == MonitorSide.LEFT || layout.side == MonitorSide.RIGHT
            val offset = layout.offsetPx ?: return 0
            return if (offset < 0) (if (vertical) extH else extW) else (if (vertical) hostH else hostW)
        }
    }
}

/** One opt-in per selected mouse. The two hover observers must never both own a dwell. */
internal class GlobalMouseCrossingSession(private val external: Int) {
    companion object {
        // An appended optional transaction must not be guessed from the protocol alone.
        fun canProbe(sameBinder: Boolean, status: DaemonStatus, bundledSha: String): Boolean =
            sameBinder && status.versionState == DaemonVersionState.MATCH &&
                DaemonVersionPolicy.evaluate(status.connected, status.protocolVersion,
                    bundledSha, status.daemonJarSha256) == DaemonVersionState.MATCH

        // A lost reply may hide an active daemon reader. Let its six-second
        // heartbeat lease expire before allowing concurrent window observation.
        fun fallbackDelayMs(now: Long, lastProbe: Long?, stopConfirmed: Boolean): Long =
            if (stopConfirmed || lastProbe == null) 260L
            else maxOf(260L, lastProbe + 6_200L - now)
    }

    enum class Mode(val requested: Boolean, val windowHover: Boolean) {
        WINDOW(false, true), STARTING(true, false), ACTIVE(true, false),
        FALLBACK(false, true),
    }

    @Volatile var generation = 0L
        private set
    var mode = Mode.WINDOW
        private set

    fun begin(): Long {
        mode = Mode.STARTING
        return ++generation
    }

    /** A status response cannot revive an old selection or a superseded geometry. */
    fun acknowledge(token: Long, display: Int): Boolean {
        if (token != generation || !mode.requested) return false
        if (display != 0 && display != external) return false
        mode = Mode.ACTIVE
        return true
    }

    fun resumeWindow(token: Long): Boolean {
        if (token != generation) return false
        mode = Mode.FALLBACK
        return true
    }
}
