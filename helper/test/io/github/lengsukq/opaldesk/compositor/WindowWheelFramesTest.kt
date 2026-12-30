package io.github.lengsukq.opaldesk.compositor

import org.junit.Assert.*
import org.junit.Test

class WindowWheelFramesTest {
    @Test fun preciseFingerContactCancelsAnOlderDetentInsteadOfStackingInertias() {
        val r = Rig()
        r.wheel()
        val old = r.frames.single()
        val before = r.sum
        r.owner.precise(7, r.target, 3f, 4f, 0f, -2f)
        assertEquals(before - 1.1f, r.sum, 0.0001f)
        assertEquals(0, r.owner.activeCount)
        old(30_000_000L)
        assertEquals(before - 1.1f, r.sum, 0.0001f)
    }
    private class Rig {
        var now = 0L
        var target = 1
        val frames = mutableListOf<(Long) -> Unit>()
        val sent = mutableListOf<Int>()
        val queued = mutableListOf<() -> Boolean>()
        var sum = 0f
        val owner = WindowWheelFrames<Int>({ now }, { call ->
            frames.add(call)
            val cancel: () -> Unit = { frames.remove(call) }
            cancel
        }, { a,b -> a == b }, { it == target }, { dest,_,_,_,v,check ->
            sent += dest
            queued += check
            sum += v
        })
        fun wheel(id: Int = 7, amount: Float = 1f) = owner.enqueue(id, target, 1f, 2f, 0f, amount)
        fun pulse(ms: Long = 16L) {
            now += ms * 1_000_000L
            frames.toList().forEach { frames.remove(it); it(now) }
        }
    }

    @Test fun finiteDetentNaturallyReleasesAndPrecisionTicksAllocateNoRetainedSession() {
        val r = Rig()
        r.wheel(amount = 0.1f)
        assertEquals(0, r.owner.activeCount)
        assertEquals(0.055f, r.sum, 0.00001f)
        r.wheel()
        repeat(90) { r.pulse() }
        assertEquals(0.605f, r.sum, 0.0001f)
        assertEquals(0, r.owner.activeCount)
        assertTrue(r.frames.isEmpty())
    }

    @Test fun closeReopenFiveHundredTimesRejectsAlreadyDequeuedCallbacks() {
        val r = Rig()
        repeat(500) { index ->
            r.wheel(index)
            val old = r.frames.single()
            val before = r.queued.last()
            r.owner.cancel(index)
            assertFalse(before())
            r.target++
            r.wheel(index)
            val count = r.sent.size
            old(r.now + 16_000_000)
            assertEquals(count, r.sent.size)
            assertEquals(1, r.frames.size)
            r.owner.cancel(index)
        }
        assertEquals(0, r.owner.activeCount)
        assertTrue(r.frames.isEmpty())
    }

    @Test fun stallsChangesAndWrongOwnersCannotDrainIntoReplacement() {
        val r = Rig()
        r.wheel()
        r.owner.cancelIf(7) { it == 999 }
        assertEquals(1, r.owner.activeCount)
        r.target = 2
        r.pulse()
        assertFalse(r.queued.first()())
        assertEquals(listOf(1), r.sent)
        r.wheel()
        r.pulse(300)
        assertEquals(0, r.owner.activeCount)
        assertEquals(listOf(1,2), r.sent)
        assertFalse(r.queued.last()())
    }

    @Test fun fifteenHundredRacesAcrossThreeInputRatesNeverDeliverRevokedWork() {
        for (hz in listOf(125,500,1000)) {
            val r = Rig()
            repeat(500) {
                r.wheel()
                val oldCallback = r.frames.single()
                val queuedBeforeFocusChange = r.queued.last()
                r.target++
                r.now += 1_000_000_000L / hz
                r.wheel()
                val after = r.sent.size
                oldCallback(r.now)
                assertEquals(after, r.sent.size)
                assertFalse(queuedBeforeFocusChange())
                assertTrue(r.queued.last()())
                r.owner.cancel(7)
            }
            assertEquals(0, r.owner.activeCount)
        }
    }
}
