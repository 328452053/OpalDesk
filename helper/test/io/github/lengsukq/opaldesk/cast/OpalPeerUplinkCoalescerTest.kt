package io.github.lengsukq.opaldesk.cast

import org.junit.Assert.assertEquals
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder

class OpalPeerUplinkCoalescerTest {
    private val origin = PeerPointerOrigin(4, 0x1002, 55L, 1, 640, 480)
    @Test fun pressureIgnoresHeartbeatAndMediaAndTimesOldestInputNotOldestPacket() {
        var calls = 0; var t = 0L; val reports = mutableListOf<String>()
        val meter = io.github.lengsukq.opaldesk.input.InputQueuePressure("test", { calls++; t }, reports::add)
        val media = OpalPeerUplinkFrame(0x30, 0, 1L, byteArrayOf())
        val ping = OpalPeerUplinkFrame(0x2f, 0, 2L, byteArrayOf())
        val mouse = OpalPeerUplinkFrame(0x23, 0, 50_000L, byteArrayOf())
        recordUplinkPressure(listOf(media,ping), listOf(media,ping), 12, meter) { 70_000L }
        assertEquals(0, calls)
        recordUplinkPressure(listOf(media,mouse,mouse), listOf(media,mouse), 12, meter) { 70_000L }
        t = 30_001L
        recordUplinkPressure(listOf(ping, mouse), listOf(ping,mouse), 0, meter) { 60_000L }
        assertEquals(2, calls)
        org.junit.Assert.assertTrue(reports.single().contains("in=3 kept=2 merged=1"))
        org.junit.Assert.assertTrue(reports.single().contains("waitMaxMs=20"))
    }

    private fun makeTouch(action: Int, pointerCount: Int, marker: Byte): OpalPeerUplinkFrame {
        val payload = ByteArray(3 + 16 * pointerCount)
        payload[0] = (action and 0xFF).toByte()
        payload[1] = 0
        payload[2] = (pointerCount and 0xFF).toByte()
        for (p in 0 until pointerCount) payload[6 + 16 * p] = p.toByte()
        payload[payload.lastIndex] = marker
        return OpalPeerUplinkFrame(OpalPeerUplinkCoalescer.TYPE_INPUT_TOUCH, 0, 1L, payload, origin)
    }

    private fun makeMouse(action: Int, buttons: Int, x: Float): OpalPeerUplinkFrame {
        val bb = ByteBuffer.allocate(17).order(ByteOrder.BIG_ENDIAN)
        bb.put((action and 0xFF).toByte())
        bb.putFloat(x)
        bb.putFloat(0.5f)
        bb.putInt(buttons)
        bb.putFloat(0f)
        return OpalPeerUplinkFrame(OpalPeerUplinkCoalescer.TYPE_INPUT_MOUSE, 0, 2L, bb.array(), origin)
    }

    @Test
    fun coalescesAdjacentTouchMovesWithMatchingPointerCountOnly() {
        val down = makeTouch(action = 0, pointerCount = 1, marker = 1)
        val move1 = makeTouch(action = OpalPeerUplinkCoalescer.TOUCH_MOVE, pointerCount = 1, marker = 2)
        val move2 = makeTouch(action = OpalPeerUplinkCoalescer.TOUCH_MOVE, pointerCount = 1, marker = 3)
        val move2FingerA = makeTouch(action = OpalPeerUplinkCoalescer.TOUCH_MOVE, pointerCount = 2, marker = 4)
        val move2FingerB = makeTouch(action = OpalPeerUplinkCoalescer.TOUCH_MOVE, pointerCount = 2, marker = 5)
        val up = makeTouch(action = 1, pointerCount = 1, marker = 6)

        val out = ArrayList<OpalPeerUplinkFrame>()
        OpalPeerUplinkCoalescer.coalesceBatch(
            listOf(down, move1, move2, move2FingerA, move2FingerB, up),
            out,
        )

        assertEquals(4, out.size)
        assertEquals(1.toByte(), out[0].payload.last()) // DOWN preserved
        assertEquals(3.toByte(), out[1].payload.last()) // latest 1-finger MOVE kept
        assertEquals(5.toByte(), out[2].payload.last()) // latest 2-finger MOVE kept
        assertEquals(6.toByte(), out[3].payload.last()) // UP preserved
    }

    @Test fun equalCountDifferentPointerIdAndFlushBarriersAreNotReplaceable() {
        val a = makeTouch(2, 2, 0)
        val b = makeTouch(2, 2, 0).also { it.payload[22] = 2 }
        val ack = OpalPeerUplinkFrame(a.type, a.flags, a.tsUs, a.payload, origin) {}
        val flagged = OpalPeerUplinkFrame(a.type, 1, a.tsUs, a.payload, origin)
        val truncated = OpalPeerUplinkFrame(a.type, a.flags, a.tsUs, a.payload.copyOf(4), origin)
        val input = listOf(a, b, ack, a, flagged, truncated)
        val out = arrayListOf<OpalPeerUplinkFrame>()
        OpalPeerUplinkCoalescer.coalesceBatch(input, out)
        assertEquals(input, out)
    }

    @Test fun evenIdenticalPayloadCannotCrossADeviceGestureOrUnknownProducer() {
        for (a in listOf(makeTouch(2, 1, 0), makeMouse(0, 0, 0.3f))) {
            fun sample(o: PeerPointerOrigin?) = OpalPeerUplinkFrame(a.type, a.flags, a.tsUs, a.payload.copyOf(), o)
            val old = sample(origin); val other = sample(origin.copy(device=17))
            val freshGesture = sample(origin.copy(gestureMs=65)); val noIdentity = sample(null)
            val stream = listOf(old, other, freshGesture, noIdentity, sample(null), old)
            val out = arrayListOf<OpalPeerUplinkFrame>()
            OpalPeerUplinkCoalescer.coalesceBatch(stream, out)
            assertEquals(stream, out)
        }
    }

    @Test
    fun coalescesAdjacentMouseMovesWithMatchingButtonsAndPreservesDiscreteEvents() {
        val m1 = makeMouse(OpalPeerUplinkCoalescer.MOUSE_MOVE_ABS, buttons = 0, x = 0.1f)
        val m2 = makeMouse(OpalPeerUplinkCoalescer.MOUSE_MOVE_ABS, buttons = 0, x = 0.2f)
        val drag1 = makeMouse(OpalPeerUplinkCoalescer.MOUSE_MOVE_ABS, buttons = 1, x = 0.3f)
        val drag2 = makeMouse(OpalPeerUplinkCoalescer.MOUSE_MOVE_ABS, buttons = 1, x = 0.4f)
        val scroll1 = makeMouse(action = 4, buttons = 0, x = 0.4f)
        val scroll2 = makeMouse(action = 4, buttons = 0, x = 0.4f)
        val key = OpalPeerUplinkFrame(0x22, 0, 3L, byteArrayOf(1, 2, 3))

        val out = ArrayList<OpalPeerUplinkFrame>()
        OpalPeerUplinkCoalescer.coalesceBatch(
            listOf(m1, m2, drag1, drag2, scroll1, scroll2, key),
            out,
        )

        assertEquals(5, out.size)
        assertEquals(m2, out[0])      // hover move coalesced to latest
        assertEquals(drag2, out[1])   // drag move (button=1) separated & coalesced
        assertEquals(scroll1, out[2]) // discrete scroll never dropped
        assertEquals(scroll2, out[3])
        assertEquals(key, out[4])     // key event never dropped
    }
}
