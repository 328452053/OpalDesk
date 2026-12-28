package io.github.lengsukq.opaldesk

import io.github.lengsukq.opaldesk.external.OutputModeTarget
import io.github.lengsukq.opaldesk.external.SlotModeReplayGate
import io.github.lengsukq.opaldesk.external.SlotModeVersion
import org.junit.Assert.*
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors

class SlotModeReplayGateTest {
    private val gate = SlotModeReplayGate()
    private val version = SlotModeVersion(1, 20, true, 1920, 1080, 60, false)
    private val hd = OutputModeTarget(1920, 1080, 60f, 0)
    private val uhd = OutputModeTarget(3840, 2160, 30f, 0)

    @Test fun repeatedScansDoNotReplayPendingOrRejectedMode() {
        val first = gate.begin(29, version, hd, true)!!
        repeat(38) { assertNull(gate.begin(29, version, hd, true)) }
        // A failed completion must not release admission; the target remains attempted.
        assertTrue(gate.current(first))
        repeat(38) { assertNull(gate.begin(29, version, hd, true)) }
    }

    @Test fun newTargetAndSlotRevisionAreAdmittedWithoutReplayingOldTarget() {
        val first = gate.begin(29, version, hd, true)!!
        val second = gate.begin(29, version, uhd, true)!!
        assertFalse(gate.current(first))
        assertTrue(gate.current(second))
        assertNull(gate.begin(29, version, hd, true))
        assertNotNull(gate.begin(29, version.copy(revision = 21), hd, true))
        assertNotNull(gate.begin(29, version.copy(revision = 21, customFps = 30), hd.copy(fps = 30f), true))
    }

    @Test fun manualSelectionSupersedesAutoAndMayRetryWithoutUnblockingReplay() {
        val auto = gate.begin(29, version, hd, true)!!
        val manual = gate.begin(29, version, hd, false)!!
        assertFalse(gate.current(auto))
        assertTrue(gate.current(manual))
        assertNull(gate.begin(29, version, hd, true))
        assertNull(gate.begin(29, version, uhd, true))
        val retry = gate.begin(29, version, hd, false)!!
        assertFalse(gate.current(manual))
        assertTrue(gate.current(retry))
        assertNotNull(gate.begin(29, version.copy(slotId = 2, revision = 21), hd, true))
    }

    @Test fun removalAndSameNumericIdReconnectionDoNotInheritOldFailure() {
        val old = gate.begin(29, version, hd, true)!!
        gate.invalidate(29)
        assertFalse(gate.current(old))
        val fresh = gate.begin(29, version, hd, true)!!
        assertFalse(gate.current(old))
        assertTrue(gate.current(fresh))
        assertNull(gate.begin(29, version, hd, true))
    }

    @Test fun separateDisplaysNeverShareAttempts() {
        val a = gate.begin(29, version, hd, true)!!
        val b = gate.begin(30, version, hd, true)!!
        gate.invalidate(29)
        assertFalse(gate.current(a))
        assertTrue(gate.current(b))
        assertNull(gate.begin(30, version, hd, true))
    }

    @Test fun concurrentAdmissionHasExactlyOneWinner() {
        val start = CountDownLatch(1)
        val pool = Executors.newFixedThreadPool(8)
        try {
            val calls = (1..38).map {
                pool.submit<Boolean> { start.await(); gate.begin(29, version, hd, true) != null }
            }
            start.countDown()
            assertEquals(1, calls.count { it.get() })
        } finally { pool.shutdownNow() }
    }
}
