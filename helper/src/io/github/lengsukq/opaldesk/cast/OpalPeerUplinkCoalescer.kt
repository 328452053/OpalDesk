package io.github.lengsukq.opaldesk.cast

/** In-process provenance only: never serialize device identifiers or gesture timing on the wire. */
internal data class PeerPointerOrigin(val device: Int, val source: Int, val gestureMs: Long,
    val tool: Int, val viewWidth: Int, val viewHeight: Int)

/**
 * Pure-JVM frame record queued on the Android peer uplink sender channel.
 */
internal class OpalPeerUplinkFrame(
    val type: Int,
    val flags: Int,
    val tsUs: Long,
    val payload: ByteArray,
    val origin: PeerPointerOrigin? = null,
    val onFlushed: (() -> Unit)? = null,
)

/**
 * Pure-JVM uplink pointer/touch move coalescer for [OpalCastPeerClient].
 */
internal object OpalPeerUplinkCoalescer {
    const val TYPE_INPUT_MOUSE = 0x23
    const val TYPE_INPUT_TOUCH = 0x24
    const val MOUSE_MOVE_ABS = 0
    const val TOUCH_MOVE = 2

    /**
     * Collapses adjacent pure pointer-move frames in [raw] into [out] while strictly preserving
     * ordering and every discrete event (DOWN, UP, POINTER_DOWN/UP, button changes, scroll, key, control).
     */
    fun coalesceBatch(raw: List<OpalPeerUplinkFrame>, out: MutableList<OpalPeerUplinkFrame>) {
        for (pkt in raw) {
            if (out.isNotEmpty() && canReplacePreviousMove(out[out.lastIndex], pkt)) {
                out[out.lastIndex] = pkt
            } else {
                out.add(pkt)
            }
        }
    }

    fun canReplacePreviousMove(prev: OpalPeerUplinkFrame, next: OpalPeerUplinkFrame): Boolean {
        if (prev.origin == null || prev.origin != next.origin ||
            prev.type != next.type || prev.flags != next.flags ||
            prev.onFlushed != null || next.onFlushed != null) return false
        return when (prev.type) {
            TYPE_INPUT_TOUCH -> isSameTouchMoveShape(prev.payload, next.payload)
            TYPE_INPUT_MOUSE -> isSameMouseMoveButtons(prev.payload, next.payload)
            else -> false
        }
    }

    private fun isSameTouchMoveShape(prev: ByteArray, next: ByteArray): Boolean {
        if (prev.size < 3 || next.size < 3) return false
        val prevAction = prev[0].toInt() and 0xFF
        val nextAction = next[0].toInt() and 0xFF
        val count = prev[2].toInt() and 0xff
        if (prevAction != TOUCH_MOVE || nextAction != TOUCH_MOVE || prev[1] != next[1] ||
            prev[2] != next[2] || count !in 1..10 || prev.size != 3 + count * 16 ||
            next.size != prev.size) return false
        // On the wire each point starts with its 32-bit Android pointer ID. Same count
        // does not mean the same contact stream after a pointer change or recovery.
        for (point in 0 until count) {
            val start = 3 + point * 16
            for (offset in start until start + 4) if (prev[offset] != next[offset]) return false
        }
        return true
    }

    private fun isSameMouseMoveButtons(prev: ByteArray, next: ByteArray): Boolean {
        if (prev.size < 13 || next.size < 13) return false
        val prevAction = prev[0].toInt() and 0xFF
        val nextAction = next[0].toInt() and 0xFF
        if (prevAction != MOUSE_MOVE_ABS || nextAction != MOUSE_MOVE_ABS) return false
        // Mouse buttons bitmask lives at payload offset 9..12 (Big-Endian int32).
        return prev[9] == next[9] && prev[10] == next[10] && prev[11] == next[11] && prev[12] == next[12]
    }
}
