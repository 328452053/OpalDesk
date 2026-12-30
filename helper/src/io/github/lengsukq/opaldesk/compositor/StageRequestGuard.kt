package io.github.lengsukq.opaldesk.compositor

import io.github.lengsukq.opaldesk.BridgeClient
import io.github.lengsukq.opaldesk.protocol.BridgeProtocol
import io.github.lengsukq.opaldesk.protocol.WindowRect
import io.github.lengsukq.opaldesk.updateWindowFrameSync

internal fun stageMoveSource(request: Pair<Int, Int>, guard: Pair<Pair<Int, Int>, () -> Boolean>?): (() -> Boolean)? = when {
    guard == null || guard.first != request -> null
    guard.first === request -> guard.second
    else -> ({ false }) // Structurally equal is not the same user action.
}

internal fun applyStageFrameWithRetry(id: Int, frame: WindowRect, source: (() -> Boolean)? = null): Boolean {
    fun send() = source?.invoke() != false && BridgeClient.updateWindowFrameSync(
        id, frame.left, frame.top, frame.right, frame.bottom, BridgeProtocol.Presentation.STAGE_AREA)
    return send() || send()
}
