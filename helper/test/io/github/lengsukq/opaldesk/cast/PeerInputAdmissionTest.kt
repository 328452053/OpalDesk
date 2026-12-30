package io.github.lengsukq.opaldesk.cast

import org.junit.Assert.*
import org.junit.Test
import java.util.concurrent.LinkedBlockingQueue

class PeerInputAdmissionTest {
    private fun frame(type: Int, action: Int, hook: (() -> Unit)? = null) =
        OpalPeerUplinkFrame(type,0,7,ByteArray(13).also { it[0] = action.toByte() }, onFlushed=hook)
    private val edges = listOf(0 to 0x24,1 to 0x24,3 to 0x24,5 to 0x24,6 to 0x24,
        0 to 0x25,1 to 0x25,2 to 0x23)

    @Test fun fullRealQueuePrefersEachTopologyEdgeWithoutDroppingKeysControlsOrReceipts() {
        for ((act,type) in edges) {
            val q = LinkedBlockingQueue<OpalPeerUplinkFrame>(3)
            val control = frame(0x27,1); val pinned = frame(0x23,0) {}
            q.add(control); q.add(pinned); q.add(frame(0x24,2))
            val edge = frame(type,act)
            assertTrue(PeerInputAdmission.offer(q,edge) { fail("had discardable motion") })
            assertEquals(listOf(control,pinned,edge),q.toList())
        }
    }
    @Test fun pressureCountsOnlyMovesActuallyEvictedAndIncomingInputActuallyRejected() {
        val q = LinkedBlockingQueue<OpalPeerUplinkFrame>(1)
        val evicted = frame(0x24,2); val edge = frame(0x25,1); val rejected = frame(0x23,0)
        val losses = mutableListOf<OpalPeerUplinkFrame>()
        q.add(evicted)
        assertTrue(PeerInputAdmission.offer(q,edge,losses::add) { fail() })
        assertFalse(PeerInputAdmission.offer(q,rejected,losses::add) { fail() })
        assertFalse(PeerInputAdmission.offer(q,frame(0x30,0),losses::add) { fail() })
        assertEquals(listOf(evicted,rejected),losses)
    }
    @Test fun saturatedReliableQueueTearsDownOnlyTheOldOwnerAndNeverReplaysOnSuccessor() {
        val fresh = LinkedBlockingQueue<OpalPeerUplinkFrame>(2)
        for ((act,type) in edges) {
            val q = LinkedBlockingQueue<OpalPeerUplinkFrame>(2)
            val a = frame(0x25,0); val b = frame(0x24,5)
            q.add(a); q.add(b)
            var closed = 0
            assertFalse(PeerInputAdmission.offer(q,frame(type,act)) { closed++ })
            assertEquals(1,closed); assertEquals(listOf(a,b),q.toList()); assertTrue(fresh.isEmpty())
        }
    }
    @Test fun fullQueueDoesNotDisconnectForMotionOrKeyRepeat() {
        val q = LinkedBlockingQueue<OpalPeerUplinkFrame>(1).also { it.add(frame(0x24,0)) }
        val repeat = frame(0x25,0).also { it.payload[12] = 1 }
        for (frame in listOf(frame(0x24,2),frame(0x23,0),repeat)) {
            assertFalse(PeerInputAdmission.offer(q,frame) { fail("lossy move/repeat is not a lifecycle edge") })
        }
    }
}
