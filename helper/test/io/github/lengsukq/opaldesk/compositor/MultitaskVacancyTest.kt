package io.github.lengsukq.opaldesk.compositor

import io.github.lengsukq.opaldesk.protocol.BridgeProtocol
import io.github.lengsukq.opaldesk.protocol.CompositorScene
import io.github.lengsukq.opaldesk.protocol.CompositorWindow
import io.github.lengsukq.opaldesk.protocol.WindowRect
import org.junit.Assert.*
import org.junit.Test

class MultitaskVacancyTest {
    private val scope = MultitaskSlotScope(1L, 3, 2L, 24L, 1920, 1080, 160)
    private fun window(id: Int) = CompositorWindow(id, "app$id", "", "", BridgeProtocol.WinState.LIVE,
        BridgeProtocol.Presentation.FLOATING, WindowRect(2, 2, 400, 400), 398, 398, 160,
        id + 100, id + 200, id, id == 1, 1L, true, displayUniqueId = "display$id")
    private val scene = CompositorScene(windows = listOf(window(1)), activeVdCount = 1, maxVdCount = 6)
    private fun layout(preset: MultitaskPreset, n: Int = 1, order: MixedCellOrder? = null) =
        requireNotNull(MultitaskLayoutPolicy.plan(1920, 1080, 1f, 0f, (1..n).toList(), 0, preset, mixedOrder = order))

    @Test fun eachRenderedVacancyResolvesToTheTappedCellWithoutMovingAnExistingWindow() {
        for (preset in listOf(MultitaskPreset.MIXED4_LEFT, MultitaskPreset.MIXED4_RIGHT,
            MultitaskPreset.MIXED5_LEFT, MultitaskPreset.MIXED5_RIGHT)) {
            val initial = layout(preset)
            for (cell in initial.emptyMains) {
                val capture = requireNotNull(MultitaskVacancy.capture(scope, initial, cell, scene))
                val permutation = requireNotNull(capture.orderAfter(null))
                val after = layout(preset, 2, permutation)
                assertEquals(initial.slots.getValue(1), after.slots.getValue(1))
                assertEquals(cell, after.slots.getValue(2))
                assertEquals(cell, after.nativeSlotFrames.getValue(2))
                assertEquals(initial.emptyMains.toSet() - cell, after.emptyMains.toSet())
                assertTrue(capture.acceptsLaunch(scope, after, scene.copy(windows = scene.windows + window(2), activeVdCount = 2), 2))
            }
        }
    }

    @Test fun firstAppCanTakeAnyRealOrientedCellButAdaptiveEmptyDesktopStaysUnchanged() {
        val empty = scene.copy(windows = emptyList(), activeVdCount = 0)
        for (preset in MultitaskPreset.entries.filter { it.isMixed }) {
            val zero = layout(preset, 0)
            assertEquals(zero.mainCells, zero.emptyMains)
            for (target in zero.mainCells) {
                val choice = requireNotNull(MultitaskVacancy.capture(scope, zero, target, empty))
                val first = layout(preset, 1, choice.orderAfter(null))
                assertEquals(target, first.slots[1])
                assertTrue(choice.acceptsReceipt(scope, first, listOf(1), 0, scene, window(1)))
            }
        }
        assertTrue(layout(MultitaskPreset.AUTO, 0).emptyMains.isEmpty())
    }

    @Test fun fullQuotaRotationsTabChangesOrReusedTaskIdsRevokeThePicker() {
        val layout = layout(MultitaskPreset.MIXED4_LEFT)
        val request = requireNotNull(MultitaskVacancy.capture(scope, layout, layout.emptyMains.last(), scene))
        assertFalse(request.permits(scope.copy(slot = 2), layout, scene))
        assertFalse(request.permits(scope.copy(generation = 2L), layout, scene))
        assertFalse(request.permits(scope.copy(renderer = 25L), layout, scene))
        assertFalse(request.permits(scope.copy(width = scope.height), layout, scene))
        assertFalse(request.permits(scope, layout.copy(page = 1), scene))
        assertFalse(request.permits(scope, layout, scene.copy(activeVdCount = scene.maxVdCount)))
        assertFalse(request.permits(scope, layout, scene.copy(windows = listOf(window(1).copy(taskId = 999)))))
        assertNull(MultitaskVacancy.capture(scope, layout, layout.slots.getValue(1), scene))
        assertNull(MultitaskVacancy.capture(scope, layout, layout.emptyMains.last(),
            scene.copy(windows = scene.windows.map { it.copy(displayUniqueId = "") })))
        assertFalse(request.canOpen(InstalledAppEntry("app1", "", "alternate", shortcutId = "pinned"), scene))
    }

    @Test fun aSuccessfulLaunchReceiptCannotOverwriteNewFocusIdentityPageOrOrderWhileUiWasQueued() {
        val initial = layout(MultitaskPreset.MIXED4_LEFT)
        val request = requireNotNull(MultitaskVacancy.capture(scope, initial, initial.emptyMains.last(), scene))
        val first = window(1).copy(focused = false)
        val receipt = window(2).copy(focused = true)
        val current = scene.copy(windows = listOf(first, receipt), activeVdCount = 2)
        fun accepts(live: CompositorScene = current, order: List<Int> = listOf(1), page: Int = 0) =
            request.acceptsReceipt(scope, initial, order, page, live, receipt)
        assertTrue(accepts())
        assertFalse(accepts(current.copy(windows = listOf(first.copy(focused = true), receipt))))
        val noUnique = receipt.copy(displayUniqueId = "")
        val oldDaemon = current.copy(windows = listOf(first, noUnique))
        assertFalse(request.acceptsReceipt(scope, initial, listOf(1), 0, oldDaemon, noUnique))
        assertEquals(MultitaskOpening.Status.PENDING, MultitaskOpening(noUnique).observe(oldDaemon))
        assertEquals(MultitaskOpening.Status.REVOKED, MultitaskOpening(receipt).observe(
            current.copy(windows = listOf(first.copy(focused = true), receipt))))
        assertTrue(accepts(order = listOf(1, 2))) // ordinary rendering has appended it
        assertFalse(accepts(order = listOf(2, 1)))
        assertFalse(accepts(page = 1))
        assertFalse(accepts(current.copy(windows = listOf(first.copy(focused = true), receipt.copy(focused = false)))))
        assertFalse(accepts(current.copy(windows = listOf(first, receipt.copy(focused = false)))))
        assertFalse(accepts(current.copy(windows = listOf(first, receipt.copy(taskId = 777)))))
        assertFalse(accepts(current.copy(windows = listOf(first, receipt.copy(displayUniqueId = "reused")))))
        assertFalse(accepts(current.copy(windows = listOf(first.copy(taskId = 999), receipt))))
        assertFalse(accepts(current.copy(resourceProtected = true)))
    }

    @Test fun newSessionMayGainItsFirstNativeIdentityButCannotLoseOrReplaceOneItAlreadyGained() {
        val allocated = window(2).copy(focused = true, taskId = -1, displayId = -1, taskVerified = false,
            displayUniqueId = "")
        val first = window(1).copy(focused = false)
        val display = allocated.copy(displayId = 12, displayUniqueId = "display12")
        val task = display.copy(taskId = 21, taskVerified = true)
        fun observe(opening: MultitaskOpening, w: CompositorWindow) = opening.observe(scene.copy(windows = listOf(first, w)))
        val ok = MultitaskOpening(allocated)
        assertEquals(MultitaskOpening.Status.PENDING, observe(ok, allocated))
        assertEquals(MultitaskOpening.Status.PENDING, observe(ok, display))
        assertEquals(MultitaskOpening.Status.READY, observe(ok, task))
        assertEquals(task, ok.confirmed)
        val replaced = MultitaskOpening(allocated)
        assertEquals(MultitaskOpening.Status.PENDING, observe(replaced, display))
        assertEquals(MultitaskOpening.Status.REVOKED, observe(replaced, task.copy(displayUniqueId = "other")))
        assertEquals(MultitaskOpening.Status.REVOKED, observe(replaced, task))
        assertNull(replaced.confirmed)
    }

    @Test fun aColdAppIsShownInTheSelectedCellDuringAttachButNoPeerOrPermanentOrderIsChanged() {
        val initial = layout(MultitaskPreset.MIXED4_LEFT)
        val cell = initial.emptyMains.last()
        val request = requireNotNull(MultitaskVacancy.capture(scope, initial, cell, scene))
        val fresh = window(2).copy(focused = true, taskId = -1, displayId = -1, taskVerified = false)
        val allocated = scene.copy(windows = listOf(window(1).copy(focused = false), fresh))
        val pending = PendingVacancyPane(request, fresh)
        val native = layout(initial.preset, 2)
        val cells = requireNotNull(pending.preview(scope, native, listOf(1), 0, allocated, null))
        val preview = layout(initial.preset, 2, cells)
        assertEquals(cell, preview.slots[2])
        assertEquals(native.slots[1], preview.slots[1])
        assertNotEquals(cell, native.slots[2])
        assertNull(pending.preview(scope, native, listOf(2, 1), 0, allocated, null))
        assertNull(pending.preview(scope, native, listOf(1), 0, allocated.copy(windows = listOf(window(1), window(3))), null))
    }

    @Test fun staleCompletionAndOccupiedCellCannotReassignSurvivingTasks() {
        val initial = layout(MultitaskPreset.MIXED4_LEFT)
        val selected = requireNotNull(MultitaskVacancy.capture(scope, initial, initial.emptyMains.last(), scene))
        val opened = scene.copy(windows = scene.windows + window(2), activeVdCount = 2)
        assertFalse(selected.acceptsLaunch(scope, initial.copy(page = 1), opened, 2))
        assertFalse(selected.acceptsLaunch(scope, initial, opened.copy(windows = opened.windows + window(3)), 2))
        assertFalse(selected.acceptsLaunch(scope, initial, opened, 1))
        assertFalse(selected.acceptsLaunch(scope, initial, scene, 2))
        assertFalse(selected.acceptsLaunch(scope, initial.copy(slots = mapOf(1 to selected.cell)), opened, 2))
        assertNull(MixedCellOrder.natural(initial.preset).place(1, 0))
        assertNull(MixedCellOrder.natural(initial.preset).place(1, -1))
    }
}
