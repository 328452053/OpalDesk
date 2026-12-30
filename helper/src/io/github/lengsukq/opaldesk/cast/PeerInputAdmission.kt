package io.github.lengsukq.opaldesk.cast

import io.github.lengsukq.opaldesk.input.CastUplinkQueue
import java.util.concurrent.BlockingQueue

/** This client owns exactly one authenticated uplink. Never replay a missing release on a new session. */
internal object PeerInputAdmission {
    fun offer(queue: BlockingQueue<OpalPeerUplinkFrame>, frame: OpalPeerUplinkFrame,
              lost: ((OpalPeerUplinkFrame) -> Unit)? = null, disconnect: () -> Unit): Boolean {
        if (queue.offer(frame)) return true // The hot path neither inspects nor walks the queue.
        val edge = reliableEdge(frame.type, frame.payload)
        val ok = CastUplinkQueue.offer(queue, frame, edge, {
            it.onFlushed == null && CastUplinkQueue.isDiscardableMove(it.type, it.payload)
        }, lost?.let { observer -> CastUplinkQueue.Removed(observer) })
        if (!ok && frame.type in 0x23..0x26) lost?.invoke(frame)
        // All remaining messages may be reliable. Release the peer's input ownership using the
        // same bounded disconnect used for a mouse UP, rather than evict one or block the UI.
        if (!ok && edge) disconnect()
        return ok
    }

    internal fun reliableEdge(type: Int, data: ByteArray): Boolean {
        val action = data.firstOrNull()?.toInt()?.and(0xff) ?: return false
        return when (type) {
            0x23 -> CastUplinkQueue.isMouseRelease(type, data)
            0x24 -> action == 0 || action == 1 || action == 3 || action == 5 || action == 6
            // A repeat carries no new held-key state; the first DOWN and every UP do.
            0x25 -> action == 1 || (action == 0 && data.size == 13 &&
                data[9] == 0.toByte() && data[10] == 0.toByte() && data[11] == 0.toByte() && data[12] == 0.toByte())
            else -> false
        }
    }
}
