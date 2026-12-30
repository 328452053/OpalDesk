package io.github.lengsukq.opaldesk.compositor

import androidx.compose.ui.geometry.Offset
import io.github.lengsukq.opaldesk.protocol.*
import org.junit.Assert.*
import org.junit.Test

class StageRailSplitTest {
    private val frame = WindowRect(20, 60, 1020, 800)
    private fun win(id: Int, parked: Boolean, bounds: WindowRect = frame) = CompositorWindow(id, "pkg$id", "", "",
        BridgeProtocol.WinState.LIVE, BridgeProtocol.Presentation.FLOATING, bounds, 300, 300, 240,
        id + 100, id + 200, id, !parked, 1L, true, stageParked = parked, stageFrame = true)
    private val group = StageTaskGroups(listOf(StageTaskGroup(1, "active", setOf(1)),
        StageTaskGroup(2, "inactive", setOf(2))), 1, hiddenByStage = setOf(2))
    private val scene = CompositorScene(windows = listOf(win(1, false), win(2, true)))

    @Test fun cornerAndCenterHysteresisIsSymmetricAndBounded() {
        assertEquals(StageSplitEdge.LEFT, StageRailSplit.direction(.20f, .50f, null))
        assertEquals(StageSplitEdge.LEFT, StageRailSplit.direction(.30f, .50f, StageSplitEdge.LEFT))
        assertNull(StageRailSplit.direction(.40f, .50f, StageSplitEdge.LEFT))
        assertNull(StageRailSplit.direction(Float.NaN, .1f, null))
        assertEquals(StageSplitEdge.TOP, StageRailSplit.direction(.22f, .12f, StageSplitEdge.LEFT))
        assertEquals(StageSplitEdge.TOP, StageRailSplit.direction(.18f, .19f, StageSplitEdge.TOP))
    }

    @Test fun fourDirectionsProduceDisjointMinimumPanesInTheTargetOnly() {
        StageSplitEdge.entries.forEach { edge ->
            val pair = requireNotNull(StageRailSplit.halves(frame, 8, edge))
            assertTrue(StageVacancyPolicy.disjoint(listOf(pair.first, pair.second)))
            for (r in listOf(pair.first, pair.second)) {
                assertTrue(r.width >= 260 && r.height >= 260)
                assertTrue(r.left >= frame.left && r.top >= frame.top && r.right <= frame.right && r.bottom <= frame.bottom)
            }
        }
        assertNull(StageRailSplit.halves(WindowRect(0, 0, 500, 700), 8, StageSplitEdge.LEFT))
    }

    @Test fun releaseRevalidatesSourceOwnerAndAnchorGeometry() {
        val split = requireNotNull(StageRailSplit.resolve(2, group, scene, frame, Offset(999f, 430f), 8, null))
        assertEquals(StageSplitEdge.RIGHT, split.edge)
        assertEquals(split.incoming, split.frames(group, scene)?.get(2))
        assertNull(split.frames(group.copy(hiddenByStage = emptySet()), scene))
        assertNull(split.frames(group, scene.copy(windows = listOf(win(1, false, frame.copy(left = 120)), win(2, true)))))
        assertNull(StageRailSplit.resolve(2, group, scene, frame, Offset(520f, 430f), 8, split))
        val multi = group.copy(groups = listOf(group.active, StageTaskGroup(2, "pair", setOf(2, 3))))
        assertNull(StageRailSplit.resolve(2, multi, scene, frame, Offset(999f, 430f), 8, null))
    }
}
