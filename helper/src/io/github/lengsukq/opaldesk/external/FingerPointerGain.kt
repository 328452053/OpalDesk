package io.github.lengsukq.opaldesk.external

import android.view.MotionEvent
import kotlin.math.hypot

internal fun isCancelledFingerTerminal(action: Int, flags: Int): Boolean =
    (flags and MotionEvent.FLAG_CANCELED != 0) &&
        (action == MotionEvent.ACTION_POINTER_UP || action == MotionEvent.ACTION_UP)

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

/** One delivery per monotonic segment. A reversal after a clamped position cannot be netted away. */
internal fun FingerPointerGain.deliverMove(
    ev: MotionEvent, fromX: Float, fromY: Float, sensitivity: Float,
    send: (Float, Float) -> Unit,
) {
    sumBatched(fromX, fromY, sensitivity, ev.historySize + 1,
        { if (it == ev.historySize) ev.x else ev.getHistoricalX(0, it) },
        { if (it == ev.historySize) ev.y else ev.getHistoricalY(0, it) },
        { if (it == ev.historySize) ev.eventTime else ev.getHistoricalEventTime(it) }, send)
}

internal inline fun FingerPointerGain.sumBatched(
    fromX: Float, fromY: Float, sensitivity: Float, size: Int,
    xAt: (Int) -> Float, yAt: (Int) -> Float, timeAt: (Int) -> Long,
    send: (Float, Float) -> Unit,
) {
    var x = fromX
    var y = fromY
    var totalX = 0f
    var totalY = 0f
    for (i in 0 until size) {
        val nx = xAt(i)
        val ny = yAt(i)
        val time = timeAt(i)
        val dx = nx - x; val dy = ny - y
        if (dx * totalX < 0f || dy * totalY < 0f) {
            send(totalX * sensitivity, totalY * sensitivity)
            totalX = 0f; totalY = 0f
        }
        val multiplier = sample(dx, dy, time)
        totalX += dx * multiplier
        totalY += dy * multiplier
        x = nx
        y = ny
    }
    if (totalX != 0f || totalY != 0f) send(totalX * sensitivity, totalY * sensitivity)
}
