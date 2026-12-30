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
        assertFalse(request.canOpen(InstalledAppEntry("app1", "", "alternate", shortcutId = "pinned"), scene))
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
