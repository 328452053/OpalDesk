package io.github.lengsukq.opaldesk.compositor

import io.github.lengsukq.opaldesk.protocol.BridgeProtocol
import io.github.lengsukq.opaldesk.protocol.CompositorScene
import io.github.lengsukq.opaldesk.protocol.CompositorWindow
import io.github.lengsukq.opaldesk.protocol.WindowRect
import org.junit.Assert.*
import org.junit.Test

class WorkspaceContinuityTest {
    private val area = WindowRect(11, 70, 912, 801)
    private val win = CompositorWindow(1, "sample", "", "", BridgeProtocol.WinState.LIVE,
        BridgeProtocol.Presentation.FLOATING, area, 901, 731, 280, 19, 23, 3, true, 0L, false,
        displayUniqueId = "panel", taskVerified = true)

    @Test fun freshTextureFramesOnlyReleaseTheirOwnCommittedResize() {
        val gate = ResizeReadiness()
        val texture = Any()
        gate.arm(5, StageFrameIdentity.active(win), texture, 22)
        gate.observe(texture, 22)
        gate.observe(Any(), 30)
        gate.observe(texture, 23)
        gate.observe(texture, 23)
        assertFalse(gate.ready(5))
        gate.observe(texture, 24)
        assertTrue(gate.ready(5) && gate.matches(win, texture))
        assertFalse(gate.matches(win.copy(contentWidth = 902), texture))
        assertFalse(gate.matches(win.copy(taskId = 27), texture))
        assertFalse(gate.matches(win, Any()))
        assertFalse(gate.ready(4))
        gate.arm(6, null, texture, 24)
        gate.observe(texture, 25)
        gate.observe(texture, 26)
        assertFalse(gate.ready(5) || gate.ready(6))
    }

    @Test fun ribbonAndPanoramaCoverExactlyTheAvailableArea() {
        for (ids in listOf(listOf(1, 2), listOf(1, 2, 3))) {
            for (focus in ids + listOf<Int?>(null)) {
                val frames = browseFrames(ids, area, focus, 48)!!
                assertEquals(ids.toSet(), frames.keys)
                assertEquals(area.width * area.height, frames.values.sumOf { it.width * it.height })
                frames.forEach { (id, r) ->
                    assertTrue(r.left >= area.left && r.top >= area.top && r.right <= area.right && r.bottom <= area.bottom)
                    assertFalse(r.isEmpty)
                    if (focus != null && id != focus) assertEquals(48, r.width)
                    frames.filterKeys { it != id }.values.forEach { other ->
                        assertTrue(r.right <= other.left || other.right <= r.left || r.bottom <= other.top || other.bottom <= r.top)
                    }
                }
            }
        }
        assertNull(browseFrames(listOf(1, 1), area, 1, 20))
        assertNull(browseFrames(listOf(1, 2), area, 3, 20))
    }

    @Test fun projectionsCannotSurviveTaskOrProfileReplacement() {
        val scope = MultitaskSlotScope(1, 2, 3, 4, 912, 801, 240)
        val members = listOf(win, win.copy(windowId = 2, focused = false))
        val scene = CompositorScene(windows = members)
        val layout = MultitaskLayout(WindowRect(0, 0, 912, 70), area, mapOf(1 to area), listOf(1, 2), 0, 1, false)
        val browse = PaneBrowse(scope, members.map(::MultitaskCellIdentity), true, null)
        assertNotNull(browse.project(scope, layout, scene, 1f))
        assertNull(browse.project(scope.copy(revision = 9), layout, scene, 1f))
        assertNull(browse.project(scope, layout, scene.copy(windows = listOf(win.copy(taskId = 77), members[1])), 1f))
        assertEquals(mapOf(1 to area), layout.slots)
    }

    @Test fun linksDefaultOffAndNeverTurnLongPressOrScrollIntoATap() {
        val policy = LinkPolicy()
        assertFalse(policy.acceptsTap(50, 1f, 8))
        assertEquals(0f, policy.scrollUnits(100f, 900))
        val scroll = policy.copy(scroll = true)
        assertEquals(scroll.scrollUnits(10f, 200), scroll.scrollUnits(50f, 1000))
        assertEquals(0f, scroll.scrollUnits(Float.NaN, 500))
        assertFalse(scroll.acceptsTap(50, 1f, 8))
        val taps = policy.copy(tap = true)
        assertTrue(taps.acceptsTap(90, 2f, 8))
        assertFalse(taps.acceptsTap(400, 0f, 8))
        assertFalse(taps.acceptsTap(50, 8f, 8))
    }

    @Test fun capsuleToleratesRemovedActionsAndLimitsShortcuts() {
        assertEquals(CapsuleAction.entries.take(4), CapsuleAction.decode(null))
        assertEquals(listOf(CapsuleAction.SEARCH), CapsuleAction.decode("UNKNOWN,SEARCH,SEARCH"))
        assertEquals(4, CapsuleAction.decode("APPS,PREVIOUS,CONTROLS,SEARCH,SHELF").size)
    }

    @Test fun canvasTraversalUsesLocationInsteadOfZOrder() {
        val tiles = listOf(CanvasTile("bottom", 1f, 2f, 50f, 50f), CanvasTile("left", 0f, 0f, 50f, 50f),
            CanvasTile("right", 1f, 0f, 50f, 50f))
        assertEquals("right", nextCanvasKey(tiles, "left"))
        assertEquals("bottom", nextCanvasKey(tiles.reversed(), "right"))
        assertEquals("left", nextCanvasKey(tiles, "bottom"))
        assertNull(nextCanvasKey(emptyList(), null))
    }

    @Test fun rapidStageNavigationKeepsOnlyFinalIntent() {
        val stage = StageSessionState()
        stage.groups = StageTaskGroups((1..4).map { StageTaskGroup(it, "G$it", setOf(it)) }, 1)
        stage.busy = true
        stage.transitioningTo = 2
        repeat(2) { stage.queueAdjacentGroup(1) }
        assertEquals(4, stage.switchRequest?.groupId)
        stage.queueAdjacentGroup(-1)
        assertEquals(3, stage.switchRequest?.groupId)
        stage.clearTransientRequests()
        assertNull(stage.switchRequest)
    }
}
