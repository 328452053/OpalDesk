package io.github.lengsukq.opaldesk.external

/** One opt-in per selected mouse. The two hover observers must never both own a dwell. */
internal class GlobalMouseCrossingSession(private val external: Int) {
    enum class Mode(val requested: Boolean, val windowHover: Boolean) {
        WINDOW(false, true), STARTING(true, false), ACTIVE(true, false),
        STOPPING(false, false), FALLBACK(false, true),
    }

    @Volatile var generation = 0L
        private set
    var mode = Mode.WINDOW
        private set

    fun begin(enable: Boolean): Long {
        mode = if (enable) Mode.STARTING else Mode.STOPPING
        return ++generation
    }

    /** A status response cannot revive an old selection or a superseded geometry. */
    fun acknowledge(token: Long, display: Int): Boolean {
        if (token != generation || !mode.requested) return false
        if (display != 0 && display != external) return false
        mode = Mode.ACTIVE
        return true
    }

    fun resumeWindow(token: Long, unavailable: Boolean): Boolean {
        if (token != generation) return false
        mode = if (unavailable) Mode.FALLBACK else Mode.WINDOW
        return true
    }
}
