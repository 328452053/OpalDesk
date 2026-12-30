package io.github.lengsukq.opaldesk.compositor

import io.github.lengsukq.opaldesk.protocol.BridgeProtocol
import io.github.lengsukq.opaldesk.protocol.CompositorWindow
import io.github.lengsukq.opaldesk.protocol.WindowRect

/** Two verified samples from one live Android task. Never persisted in slot or app preferences. */
internal data class DexSizeSample(
    val owner: CanvasResizeOwner, val frame: WindowRect, val width: Int, val height: Int, val dpi: Int,
) {
    val wireSource get() = listOf(frame.left, frame.top, frame.right, frame.bottom, width, height, dpi)
    fun isCurrent(visibleOwner: CompositorWindow?): Boolean = visibleOwner != null && from(visibleOwner) == this
    fun sameNative(other: DexSizeSample) = width == other.width && height == other.height && dpi == other.dpi

    companion object {
        fun from(w: CompositorWindow): DexSizeSample? {
            if (!w.ownedDesktopResize || !w.canvasResizeAllowed || w.renderResolutionPinned || w.stageFrame ||
                w.canvasFrame != false || w.multitaskFrame != false || w.presentation != BridgeProtocol.Presentation.FLOATING ||
                w.frame.isEmpty || w.contentWidth <= 0 || w.contentHeight <= 0 || w.contentDpi <= 0) return null
            return CanvasResizeOwner.of(w)?.let { DexSizeSample(it, w.frame, w.contentWidth, w.contentHeight, w.contentDpi) }
        }
    }
}

internal data class DexSizeReceipt private constructor(val before: DexSizeSample, val after: DexSizeSample) {
    /** A later move is independent: keep its new origin. For north/west resize restore the old origin. */
    fun restore(current: DexSizeSample, work: WindowRect): WindowRect? {
        if (current.owner != after.owner || !current.sameNative(after) ||
            current.frame.width != after.frame.width || current.frame.height != after.frame.height ||
            before.frame.width > work.width || before.frame.height > work.height) return null
        val movedX = current.frame.left != after.frame.left
        val movedY = current.frame.top != after.frame.top
        val left = (if (movedX || movedY) current.frame.left else before.frame.left).coerceIn(work.left, work.right - before.frame.width)
        val top = (if (movedX || movedY) current.frame.top else before.frame.top).coerceIn(work.top, work.bottom - before.frame.height)
        return WindowRect(left, top, left + before.frame.width, top + before.frame.height)
    }

    companion object {
        fun confirmed(before: DexSizeSample, requested: WindowRect, after: DexSizeSample?, accepted: Boolean): DexSizeReceipt? {
            if (!accepted || after == null || after.owner != before.owner || after.frame != requested ||
                before.frame.width == requested.width && before.frame.height == requested.height ||
                before.sameNative(after) || before.dpi != after.dpi) return null
            return DexSizeReceipt(before, after)
        }
    }
}
