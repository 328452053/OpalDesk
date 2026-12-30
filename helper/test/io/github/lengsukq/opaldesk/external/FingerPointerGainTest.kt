package io.github.lengsukq.opaldesk.external

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.roundToLong

class FingerPointerGainTest {
    @Test fun cancelledPalmTerminalsNeverReleaseATapOrMomentum() {
        val flag = android.view.MotionEvent.FLAG_CANCELED
        assertTrue(isCancelledFingerTerminal(android.view.MotionEvent.ACTION_POINTER_UP, flag))
        assertTrue(isCancelledFingerTerminal(android.view.MotionEvent.ACTION_UP, flag))
        assertTrue(!isCancelledFingerTerminal(android.view.MotionEvent.ACTION_MOVE, flag))
        assertTrue(!isCancelledFingerTerminal(android.view.MotionEvent.ACTION_UP, 0))
    }
    @Test fun batchedHistoricalOppositeDirectionsMatchIndividualMovesWithMinimalOrderedEmissions() {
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
        var actualX = 0f; var actualY = 0f
        batch.sumBatched(0f, 0f, 1f, xs.size - 1, { xs[it+1] }, { ys[it+1] },
            { (it+1) * 7L }) { x,y ->
            called++; actualX += x; actualY += y
        }
        assertEquals(expectedX, actualX, 0.00001f); assertEquals(expectedY, actualY, 0.00001f)
        assertEquals(3, called)
    }
    @Test fun clippedEdgesAndCornersKeepTheirReturnMovementUnderAndroidBatching() {
        for (sx in listOf(-1,0,1)) for (sy in listOf(-1,0,1)) {
            if (sx == 0 && sy == 0) continue
            val startX = if (sx < 0) 0f else 99f; val startY = if (sy < 0) 0f else 99f
            fun replay(batched: Boolean): Pair<Float,Float> {
                var x = startX; var y = startY
                val gain = FingerPointerGain(1f).also { it.begin(0) }
                val send: (Float,Float)->Unit = { dx,dy ->
                    x = (x+dx).coerceIn(0f,99f); y = (y+dy).coerceIn(0f,99f)
                }
                val dx = sx*10f; val dy = sy*10f
                if (batched) gain.sumBatched(0f,0f,1f,2,{ if(it==0) dx else 0f },
                    { if(it==0) dy else 0f },{ (it+1)*10L },send)
                else {
                    val a = gain.sample(dx,dy,10); send(dx*a,dy*a)
                    val b = gain.sample(-dx,-dy,20); send(-dx*b,-dy*b)
                }
                return x to y
            }
            val result = replay(true)
            assertEquals(replay(false), result)
            if (sx == 1 && sy == 0) assertEquals(83f, result.first, .0001f)
        }
        var sends = 0
        val gain = FingerPointerGain(1f).also { it.begin(0) }
        gain.sumBatched(0f,0f,1f,20,{ (it+1)*2f },{ (it+1)*3f },{ (it+1)*5L }) { _,_-> sends++ }
        assertEquals(1, sends)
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
