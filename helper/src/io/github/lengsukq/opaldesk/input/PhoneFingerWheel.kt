package io.github.lengsukq.opaldesk.input

import kotlin.math.abs
import kotlin.math.max

/** A synchronous hit in the real compositor, not a promise to resolve the current cursor later. */
internal interface FingerWheelHit {
    fun same(other: FingerWheelHit): Boolean
    fun tail(h: Float, v: Float, epoch: Long): (() -> Unit)?
}

/** UI thread only except for the input worker's final epoch check. Nothing remains stored after dispatch. */
internal object FingerWheelProbe {
    private var collecting: ((FingerWheelHit) -> Unit)? = null
    private var armed = false
    @Volatile var epoch: Long = 0L
        private set
    val observing get() = collecting != null

    fun capture(dispatch: () -> Unit): FingerWheelHit? {
        if (observing) { dispatch(); return null }
        armed = true
        var hit: FingerWheelHit? = null
        var hits = 0
        collecting = { hit = it; hits++ }
        return try { dispatch(); hit.takeIf { hits == 1 } } finally { collecting = null }
    }

    fun report(hit: FingerWheelHit) { collecting?.invoke(hit) }
    fun interrupt() {
        if (armed && !observing) { armed = false; epoch++ }
    }
}

/** Only wheel-mode two-finger contacts on the phone feed this estimator. No separate animation clock. */
internal class PhoneFingerWheel {
    private var hit: FingerWheelHit? = null
    private var lastMs = 0L
    private var epoch = 0L
    private var samples = 0
    private var vx = 0f
    private var vy = 0f
    private var cancelTail: (() -> Unit)? = null

    fun move(t: Long, h: Float, v: Float, dispatch: () -> Unit) {
        val next = FingerWheelProbe.capture(dispatch)
        val dt = t - lastMs
        val prior = hit
        if (prior == null || next == null || !prior.same(next) || epoch != FingerWheelProbe.epoch ||
            dt !in 1L..65L || !h.isFinite() || !v.isFinite()) {
            samples = 0; vx = 0f; vy = 0f
        } else {
            val weight = if (samples == 0) 1f else -Math.expm1(-dt / 22.0).toFloat()
            vx += (h / dt - vx) * weight
            vy += (v / dt - vy) * weight
            samples++
        }
        lastMs = t
        epoch = FingerWheelProbe.epoch
        hit = next
    }

    fun release(t: Long) {
        if (samples >= 2 && t - lastMs in 0L..55L && epoch == FingerWheelProbe.epoch) {
            val peak = max(abs(vx), abs(vy))
            if (peak >= 0.012f) {
                val scale = minOf(42f, 2.5f / peak) // Bounded extra wheel units; one decay only.
                cancelTail = hit?.tail(vx * scale, vy * scale, epoch)
            }
        }
        hit = null; samples = 0
    }

    fun cancel() {
        if ((hit != null || cancelTail != null) && epoch == FingerWheelProbe.epoch) FingerWheelProbe.interrupt()
        cancelTail?.invoke()
        cancelTail = null
        hit = null
        samples = 0
    }
}
