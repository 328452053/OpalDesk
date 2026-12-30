package io.github.lengsukq.opaldesk.compositor

import io.github.lengsukq.opaldesk.protocol.CompositorWindow
import io.github.lengsukq.opaldesk.protocol.WindowRect
import org.junit.Assert.*
import org.junit.Test

class DexSizeReceiptTest {
    private val work = WindowRect(20, 30, 1900, 1100)
    private val initial = CompositorWindow(5, "test.editor", ".Main", "Editor", "LIVE", "FLOATING",
        WindowRect(80, 90, 880, 690), 800, 560, 240, 12, 103, 1, true, 0, false, displayUniqueId = "vd-test",
        multitaskFrame = false, canvasFrame = false, canvasResizeAllowed = true, ownedDesktopResize = true)
    private val after = initial.copy(frame = WindowRect(180, 140, 880, 690), contentWidth = 700, contentHeight = 510)
    private fun sample(w: CompositorWindow): DexSizeSample = requireNotNull(DexSizeSample.from(w))
    private val source: DexSizeSample = sample(initial)
    private val to: DexSizeSample = sample(after)
    private val receipt = requireNotNull(DexSizeReceipt.confirmed(source, after.frame, to, true))

    @Test fun nativeConfirmedGripRestoresOriginalOriginAndDimensions() {
        assertEquals(initial.frame, receipt.restore(to, work))
        assertEquals(listOf(80, 90, 880, 690, 800, 560, 240), source.wireSource)
        assertNull(DexSizeReceipt.confirmed(source, after.frame, to, false))
        assertNull(DexSizeReceipt.confirmed(source, after.frame, null, true))
        assertNull(DexSizeReceipt.confirmed(source, after.frame, to.copy(width = source.width, height = source.height), true))
        assertNull(DexSizeReceipt.confirmed(source, after.frame, to.copy(dpi = 300), true))
        assertNull(DexSizeReceipt.confirmed(source, initial.frame, to, true))
    }

    @Test fun independentMovePreservesCurrentTopLeftEvenForEarlierNorthWestResize() {
        val moved = to.copy(frame = WindowRect(500, 360, 1200, 910))
        assertEquals(WindowRect(500, 360, 1300, 960), receipt.restore(moved, work))
        assertNull(receipt.restore(to, WindowRect(0, 0, 480, 440)))
        assertNull(receipt.restore(to.copy(width = to.width + 1), work))
        assertNull(receipt.restore(to.copy(frame = to.frame.copy(right = 1000)), work))
    }

    @Test fun staleWindowTaskDisplayProfileSlotOrShortcutCannotUndo() {
        listOf(after.copy(windowId = 31), after.copy(taskId = 21), after.copy(displayId = 30),
            after.copy(displayUniqueId = "other"), after.copy(userId = 10), after.copy(geometryInstanceSlot = 3),
            after.copy(shortcutId = "other")).forEach {
            assertNull(receipt.restore(sample(it), work))
            assertNull(DexSizeReceipt.confirmed(source, it.frame, sample(it), true))
        }
    }

    @Test fun deferredDispatchRejectsLostVisibilityChangedRendererOrConcurrentGeometry() {
        assertTrue(source.isCurrent(initial))
        assertFalse(source.isCurrent(null)) // renderer, slot or profile no longer visible
        assertFalse(source.isCurrent(initial.copy(frame = initial.frame.copy(left = 120, right = 920))))
        assertFalse(source.isCurrent(initial.copy(contentWidth = 790)))
        assertFalse(source.isCurrent(initial.copy(taskId = 111)))
    }

    @Test fun legacyPinnedProtectedOrNonfloatingIsNeverEligible() {
        listOf(initial.copy(ownedDesktopResize = false), initial.copy(canvasFrame = null), initial.copy(canvasFrame = true),
            initial.copy(stageFrame = true), initial.copy(multitaskFrame = true), initial.copy(renderResolutionPinned = true),
            initial.copy(canvasResizeAllowed = false), initial.copy(presentation = "FULLSCREEN"), initial.copy(state = "MINIMIZED"),
            initial.copy(taskVerified = false), initial.copy(displayUniqueId = "")).forEach { assertNull(DexSizeSample.from(it)) }
    }
}
