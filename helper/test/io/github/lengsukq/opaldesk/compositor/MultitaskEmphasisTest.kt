package io.github.lengsukq.opaldesk.compositor

import io.github.lengsukq.opaldesk.protocol.BridgeProtocol
import io.github.lengsukq.opaldesk.protocol.CompositorScene
import io.github.lengsukq.opaldesk.protocol.CompositorWindow
import io.github.lengsukq.opaldesk.protocol.WindowRect
import org.junit.Assert.*
import org.junit.Test

class MultitaskEmphasisTest {
    private val ids = listOf(11, 12, 13)
    private val scope = MultitaskSlotScope(24, 1, 2, 3, 1920, 1080, 160)
    private val base = requireNotNull(MultitaskLayoutPolicy.plan(1920, 1080, 1f, 0f, ids, 0,
        MultitaskPreset.MIXED4_LEFT, focusedMainId = ids.first()))
    private fun window(id: Int) = CompositorWindow(id, "p$id", "", "", BridgeProtocol.WinState.LIVE,
        BridgeProtocol.Presentation.FLOATING, WindowRect(0, 0, 480, 680), 480, 680, 160,
        id + 10, id + 20, id, id == 11, 1, true, displayUniqueId = "d$id", multitaskFrame = true)
    private val scene = CompositorScene(windows = ids.map(::window), activeVdCount = ids.size)

    @Test fun magnifyingKeepsAuthorityOrderFocusAndTasksWhileSidePanesAndDividerAreDisjoint() {
        val baseline = multitaskFitTargets(scene, base, scope.generation)
        val copy = base.copy()
        val request = requireNotNull(MultitaskEmphasis.capture(scope, base, scene, 11, 1f))
        val enlarged = requireNotNull(request.render(scope, base, scene))
        assertEquals(11, enlarged.primary)
        assertEquals(ids, enlarged.order)
        assertEquals(ids.toSet(), enlarged.slots.keys)
        assertTrue(enlarged.slots.getValue(11).width > base.slots.getValue(11).width)
        assertTrue(StageVacancyPolicy.disjoint(enlarged.slots.values + requireNotNull(enlarged.temporaryDivider)))
        assertEquals(base.nativeSlotFrames, enlarged.nativeSlotFrames)
        assertEquals(copy, base)
        assertEquals(baseline, multitaskFitTargets(scene, base, scope.generation))
    }

    @Test fun changingFocusIdentityViewportPresetOrSourceRevokesWithoutRestoringOverNewState() {
        val request = requireNotNull(MultitaskEmphasis.capture(scope, base, scene, 11, 1f))
        assertNull(request.render(scope.copy(width = 1080), base, scene))
        assertNull(request.render(scope.copy(renderer = 4), base, scene))
        assertNull(request.render(scope, base.copy(splitPermille = 100), scene))
        assertNull(request.render(scope, base, scene.copy(windows = scene.windows.map { it.copy(focused = it.windowId == 13) })))
        assertNull(request.render(scope, base, scene.copy(windows = listOf(window(11), window(12), window(13).copy(taskId = 994)))))
        assertNull(request.render(scope, null, scene))
        assertNull(MultitaskEmphasis.capture(scope, base, scene, 13, 1f))
    }
}
