package io.github.lengsukq.opaldesk.external

import android.view.MotionEvent
import kotlin.math.hypot

/** Changes gain, not position. The phone finger path is separate from native mouse routing. */
internal class FingerPointerGain(private val density: Float) {
    private var lastTime = 0L
    private var gain = 1f
    private var sampling = false

    fun begin(timeMs: Long) {
        lastTime = timeMs
        gain = 1f
        sampling = false
    }

    fun sample(dx: Float, dy: Float, timeMs: Long): Float {
        val dt = timeMs - lastTime
        if (dt <= 0) return gain
        lastTime = timeMs
        if (dt > 100L) {
            gain = 1f
            sampling = false
            return gain
        }
        val speed = hypot(dx, dy) / (density.coerceAtLeast(0.1f) * dt)
        val target = 1f + (speed * 0.60f).coerceIn(0f, 1.35f)
        val alpha = if (sampling) -Math.expm1(-dt / 20.0).toFloat() else 1f
        gain += alpha * (target - gain)
        sampling = true
        return gain
    }
}

/** Preserve each historical direction but publish only once per Android MOVE. */
internal fun FingerPointerGain.deliverMove(
    ev: MotionEvent, fromX: Float, fromY: Float, sensitivity: Float,
    send: (Float, Float) -> Unit,
) {
    var x = fromX
    var y = fromY
    var totalX = 0f
    var totalY = 0f
    for (i in 0..ev.historySize) {
        val current = i == ev.historySize
        val nx = if (current) ev.x else ev.getHistoricalX(0, i)
        val ny = if (current) ev.y else ev.getHistoricalY(0, i)
        val time = if (current) ev.eventTime else ev.getHistoricalEventTime(i)
        val multiplier = sample(nx - x, ny - y, time)
        totalX += (nx - x) * multiplier
        totalY += (ny - y) * multiplier
        x = nx
        y = ny
    }
    send(totalX * sensitivity, totalY * sensitivity)
}
