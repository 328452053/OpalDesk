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

    private fun withContent(w: Int, h: Int) = scene.copy(windows = scene.windows.map {
        if (it.windowId == 11) it.copy(contentWidth = w, contentHeight = h) else it
    })

    @Test fun fullHeightPortraitCannotBeEnlargedByAddingOnlyLetterboxBars() {
        val cell = base.slots.getValue(11)
        assertNull(MultitaskEmphasis.capture(scope, base, withContent(cell.width, cell.height), 11, 1f))
        assertNull(MultitaskEmphasis.capture(scope, base, withContent(0, cell.height), 11, 1f))
    }

    @Test fun widthConstrainedLandscapeReallyGainsContentAndLaterAspectChangeRevokesPreview() {
        val landscape = withContent(1920, 1080)
        val request = requireNotNull(MultitaskEmphasis.capture(scope, base, landscape, 11, 1f))
        val before = base.slots.getValue(11)
        val after = requireNotNull(request.render(scope, base, landscape)).slots.getValue(11)
        val (oldW, oldH) = MultitaskLayoutPolicy.contentFit(1920, 1080, before.width, before.height)
        val (newW, newH) = MultitaskLayoutPolicy.contentFit(1920, 1080, after.width, after.height)
        assertTrue(newW > oldW && newH > oldH)
        assertNull(request.render(scope, base, withContent(before.width, before.height)))
    }

    @Test fun onlyTheActuallyEnlargedAppGetsInputEvenIfTheLayoutWasHoldingAnOlderPrimary() {
        val held = base.copy(focusedMainId = 12)
        val request = requireNotNull(MultitaskEmphasis.capture(scope, held, scene, 11, 1f))
        assertEquals(11, requireNotNull(request.render(scope, held, scene)).primary)
        assertEquals(12, held.primary)
        val unclear = scene.copy(windows = scene.windows.map { it.copy(focused = it.windowId != 13) })
        assertNull(MultitaskEmphasis.capture(scope, held, unclear, 11, 1f))
        assertNull(request.render(scope, held, unclear))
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
