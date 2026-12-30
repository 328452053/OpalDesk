package io.github.lengsukq.opaldesk.input

import org.junit.Assert.*
import org.junit.Test

class PhoneFingerWheelTest {
    private class Hit(private val id: Int) : FingerWheelHit {
        var calls = 0
        var cancels = 0
        var tailV = 0f
        override fun same(other: FingerWheelHit) = other is Hit && other.id == id
        override fun tail(h: Float, v: Float, epoch: Long): (() -> Unit)? {
            if (epoch != FingerWheelProbe.epoch) return null
            calls++; tailV = v
            return { cancels++ }
        }
    }
    private fun stroke(w: PhoneFingerWheel, hit: Hit?, ambiguous: Boolean = false) {
        for (t in listOf(0L, 12L, 24L, 36L)) w.move(t, 0f, -1f) {
            hit?.let(FingerWheelProbe::report)
            if (ambiguous) hit?.let(FingerWheelProbe::report)
        }
    }

    @Test fun confirmedFingerHitProducesOneBoundedCancellableTail() {
        val w = PhoneFingerWheel(); val hit = Hit(1)
        stroke(w, hit)
        w.release(40); w.release(42)
        assertEquals(1, hit.calls)
        assertTrue(hit.tailV in -2.5f..-0.01f)
        w.cancel(); w.cancel()
        assertEquals(1, hit.cancels)
    }

    @Test fun asynchronousOrAmbiguousTargetsAndStaleReleaseHaveNoMomentum() {
        val w = PhoneFingerWheel(); val hit = Hit(1)
        stroke(w, null); w.release(39)
        stroke(w, hit, true); w.release(39)
        stroke(w, hit); w.release(150)
        stroke(w, hit); FingerWheelProbe.interrupt(); w.release(40)
        stroke(w, hit); w.cancel(); w.release(40)
        assertEquals(0, hit.calls)
        assertFalse(FingerWheelProbe.observing)
    }

    @Test fun lastMomentCrossWindowOrSessionSwitchNeverUsesPreviousVelocity() {
        val w = PhoneFingerWheel(); val a = Hit(1); val b = Hit(2)
        stroke(w, a); w.move(45L, 0f, 1f) { FingerWheelProbe.report(b) }
        w.release(50)
        assertEquals(0, a.calls + b.calls)
    }

    @Test fun captureAlwaysUnwindsIfOriginalDispatchFails() {
        try { FingerWheelProbe.capture { error("dispatch failed") } } catch (_: IllegalStateException) {}
        assertFalse(FingerWheelProbe.observing)
    }
}
