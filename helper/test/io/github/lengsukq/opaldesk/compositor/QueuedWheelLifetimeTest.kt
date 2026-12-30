package io.github.lengsukq.opaldesk.compositor

import org.junit.Assert.*
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

class QueuedWheelLifetimeTest {
    private class Rig {
        val owner = Any()
        val registry = WheelEndpointLifetimes<Any>()
        val executor = Executors.newSingleThreadExecutor()
        val gate = CountDownLatch(1)
        val accepted = AtomicInteger()
        var now = 0L
        var next: ((Long) -> Unit)? = null
        val frames = WindowWheelFrames<WheelEndpointLifetimes.Ticket>(
            { now }, { cb -> next = cb; { if (next === cb) next = null } },
            { a,b -> a === b }, { it.live() }, { _,_,_,_,_, admitted ->
                executor.execute { if (gate.await(3, TimeUnit.SECONDS) && admitted()) accepted.incrementAndGet() }
            })
        init { registry.attach(17, owner); registry.seed(intArrayOf(5)) }
        fun emit(mode: Int) {
            val token = checkNotNull(registry.ticket(17, owner, 5))
            when (mode) {
                0 -> frames.enqueue(17, token, 1f, 2f, 0f, 0.12f)
                1 -> frames.precise(17, token, 1f, 2f, 0f, 2f)
                else -> {
                    frames.enqueue(17, token, 1f, 2f, 0f, 2f)
                    repeat(100) { val cb = next ?: return@repeat; next = null; now += 16_000_000; cb(now) }
                }
            }
            assertEquals(0, frames.activeCount)
        }
        fun releasedCount(): Int {
            gate.countDown()
            executor.submit {}.get(3, TimeUnit.SECONDS)
            return accepted.get()
        }
    }

    @Test fun realWorkerRejectsMicroPreciseAndFinalFramesAfterOwnerDisposedDespiteUnchangedScene() {
        for (mode in 0..2) {
            val r = Rig()
            try {
                r.emit(mode)
                r.registry.dispose(r.owner)
                r.registry.attach(17, Any())
                assertEquals(0, r.releasedCount())
            } finally { r.gate.countDown(); r.executor.shutdownNow() }
        }
    }

    @Test fun naturalCompletionIsNotRevocationButNewContactOrReplugIs() {
        for (case in 0..3) {
            val r = Rig()
            try {
                r.emit(2)
                when (case) {
                    1 -> r.registry.interruptWindow(17)
                    2 -> {
                        r.registry.deviceChanged(5, false)
                        assertNull(r.registry.ticket(17, r.owner, 5))
                        r.registry.deviceChanged(5, true)
                        assertTrue(r.registry.ticket(17, r.owner, 5)!!.live())
                    }
                    3 -> {
                        r.registry.deviceChanged(7, true)
                        assertTrue(r.registry.ticket(17, r.owner, 7)!!.live())
                    }
                }
                if (case == 0) assertTrue(r.releasedCount() > 0) else assertEquals(0, r.releasedCount())
            } finally { r.gate.countDown(); r.executor.shutdownNow() }
        }
    }

    @Test fun pendingEnumerationCannotReviveRemovedDeviceOrRevokeUnrelatedMouse() {
        val r = WheelEndpointLifetimes<Any>()
        val owner = Any(); r.attach(1, owner)
        val first = r.ticket(1, owner, 5)!!
        val other = r.ticket(1, owner, 7)!!
        r.deviceChanged(5, false)
        r.seed(intArrayOf(5,7))
        assertFalse(first.live()); assertTrue(other.live())
        assertNull(r.ticket(1, owner, 5))
        r.deviceChanged(5, true)
        assertTrue(r.ticket(1, owner, 5)!!.live())
        r.dispose(owner); r.stopDevices()
        assertFalse(other.live()); assertEquals(0, r.ownerCount)
    }
    @Test fun failedOemMonitorKeepsOriginalWheelOnlyAndStillFencesHostOwner() {
        val book = WheelEndpointLifetimes<Any>(); val owner = Any()
        book.attach(1, owner)
        val monitored = book.ticket(1,owner,4)!!
        book.monitorUnavailable()
        assertFalse(monitored.live())
        val direct = book.ticket(1,owner,4)!!
        assertTrue(direct.live()); assertFalse(direct.smooth)
        book.dispose(owner); assertFalse(direct.live())
    }
}
