package io.github.lengsukq.opaldesk.external

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.roundToLong

class FingerPointerGainTest {
    @Test fun batchedHistoricalOppositeDirectionsMatchIndividualMovesWithOneEmission() {
        val xs = listOf(0f, 1f, 5f, 13f, 6f, 2f, -3f)
        val ys = listOf(0f, 3f, 4f, 8f, -2f, -1f, 2f)
        val batch = FingerPointerGain(2f).also { it.begin(0L) }
        val steps = FingerPointerGain(2f).also { it.begin(0L) }
        var expectedX = 0f; var expectedY = 0f; var called = 0
        for (i in 1 until xs.size) {
            val dx = xs[i] - xs[i-1]; val dy = ys[i] - ys[i-1]
            val multiplier = steps.sample(dx, dy, (i * 7).toLong())
            expectedX += dx * multiplier; expectedY += dy * multiplier
        }
        batch.sumBatched(0f, 0f, 1f, xs.size - 1, { xs[it+1] }, { ys[it+1] },
            { (it+1) * 7L }) { x,y ->
            called++; assertEquals(expectedX, x, 0.00001f); assertEquals(expectedY, y, 0.00001f)
        }
        assertEquals(1, called)
    }
    private fun distance(hz: Int, density: Float, sensitivity: Float = 1f): Float {
        val gain = FingerPointerGain(density)
        gain.begin(0)
        var pos = 0f
        var last = 0f
        repeat(hz) { i ->
            val t = ((i + 1) * 1000.0 / hz).roundToLong()
            val x = ((i + 1) * 600f / hz) * density // independent continuous path; actual timestamps quantized to ms
            val dx = x - last
            pos += dx * gain.sample(dx, 0f, t) * sensitivity
            last = x
        }
        return pos / density
    }

    @Test fun sameDpPathRegardlessOfSampleRateDensityOrSensitivity() {
        val base = distance(60, 1f)
        println("Finger endpoint (dp): " + listOf(60, 120, 240, 500, 1000).associateWith { distance(it, 1f) })
        assertTrue(base > 600f)
        for (rate in listOf(60, 120, 240, 500, 1000)) for (density in listOf(1f, 2f, 3.5f)) {
            assertEquals(base, distance(rate, density), base * .005f)
            assertEquals(base * 2, distance(rate, density, 2f), base * .01f)
        }
    }

    @Test fun longIdleAndNewGestureDoNotInheritAnOldFling() {
        val gain = FingerPointerGain(1f)
        gain.begin(0)
        assertTrue(gain.sample(100f, 0f, 10) > 2f)
        assertEquals(1f, gain.sample(-1f, 0f, 120), 0f)
        gain.begin(125)
        assertEquals(1f, gain.sample(0f, 0f, 126), 0f)
        val immediate = -2 * gain.sample(-2f, 0f, 135)
        assertTrue(immediate < 0)
    }
}
