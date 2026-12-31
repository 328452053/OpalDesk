package io.github.lengsukq.opaldesk.compositor

import io.github.lengsukq.opaldesk.protocol.*
import org.junit.Assert.*
import org.junit.Test

class WorkspaceInteractionTest {
    private val area = WindowRect(0, 52, 900, 852)
    private val scope = MultitaskSlotScope(2, 3, 4, 5, 900, 852, 240)
    private val windows = (1..6).map { id ->
        CompositorWindow(id, "app$id", "", "Test", BridgeProtocol.WinState.LIVE, BridgeProtocol.Presentation.FLOATING,
            area, 900, 1600, 240, id + 12, id + 21, id, id == 1, 0L, false, displayUniqueId = "VD$id")
    }
    private val scene = CompositorScene(windows = windows)
    private val ids = windows.map { it.windowId }
    private val base = MultitaskLayout(WindowRect(0, 0, 900, 52), area, mapOf(1 to area), ids, 0, 1, false)

    @Test fun ribbonIsContinuousInBothDirectionsWithIndependentWidths() {
        for (vertical in listOf(false, true)) {
            val slots = ribbonSlots(ids, area, 3, mapOf(2 to 20, 4 to 150), vertical)
            assertEquals(ids, slots.keys.toList())
            val span = if (vertical) area.height else area.width
            fun size(id: Int) = slots.getValue(id).let { if (vertical) it.height else it.width }
            assertEquals(span * 35 / 100, size(2))
            assertEquals(span * 94 / 100, size(4))
            val middle = slots.getValue(3)
            if (vertical) assertEquals(area.top + area.bottom, middle.top + middle.bottom)
            else assertEquals(area.left + area.right, middle.left + middle.right)
            ids.zipWithNext().forEach { (a, b) ->
                if (vertical) assertEquals(slots.getValue(a).bottom, slots.getValue(b).top)
                else assertEquals(slots.getValue(a).right, slots.getValue(b).left)
            }
            assertEquals(3, ribbonSnap(slots, 3, vertical, 5f, 0f, span.toFloat()))
            assertEquals(4, ribbonSnap(slots, 3, vertical, -80f, -10000f, span.toFloat()))
            assertEquals(6, ribbonSnap(slots, 3, vertical, -8000f, -90f, span.toFloat()))
        }
    }

    @Test fun fixedAreaKeepsOnlyTwoInteractiveSourcesAndRejectsRecycledWindows() {
        val pinned = fixedBrowse(scope, base, scene, windows[1])!!
        val projection = pinned.project(scope, base, scene, 1f)!!
        assertEquals(listOf(1, 2), projection.mainIds)
        assertEquals(setOf(1, 2), projection.slots.keys)
        assertEquals(32, projection.main.top - projection.slots.getValue(2).bottom)
        val switched = pinned.copy(enlarged = 5).project(scope, base, scene, 1f)!!
        assertEquals(projection.slots[2], switched.slots[2])
        assertEquals(listOf(5, 2), switched.mainIds)
        assertNull(pinned.copy(enlarged = 2).project(scope, base, scene, 1f))
        assertNull(pinned.project(scope.copy(renderer = 9), base, scene, 1f))
        val changed = windows.map { if (it.windowId == 2) it.copy(displayUniqueId = "replacement") else it }
        assertNull(pinned.project(scope, base, scene.copy(windows = changed), 1f))
        assertNull(fixedBrowse(scope, base, scene, windows[1].copy(taskVerified = false)))
        assertEquals(1, base.slots.size)
        assertEquals(.31640625f, pinned.pin!!.crop.bottom, .001f)
        assertEquals(1f, defaultFixedCrop(2300, 900).bottom, 0f)
    }

    @Test fun panoramaSwapsOnePositionAndKeepsHiddenTasksInBaseOrder() {
        val initial = PaneBrowse(scope, windows.map(::MultitaskCellIdentity), true, null, ratio = 52)
        val first = initial.project(scope, base, scene, 1f)!!
        assertEquals(468, first.main.width)
        val other = initial.members.toMutableList().apply { java.util.Collections.swap(this, 0, 4) }
        val next = initial.copy(members = other).project(scope, base, scene, 1f)!!
        assertEquals(first.main, next.slots[5])
        assertEquals(first.slots[2], next.slots[2])
        assertEquals(first.slots[3], next.slots[3])
        assertEquals(ids, base.order)
    }

    @Test fun capsuleCycleSkipsMissingModesAndTrayYieldsToApps() {
        val modes = capsuleModes("STAGE,UNKNOWN,STAGE,CANVAS")
        assertEquals(listOf(WorkspaceMode.STAGE, WorkspaceMode.CANVAS), modes)
        assertEquals(WorkspaceMode.STAGE, nextCapsuleMode(modes, WorkspaceMode.CANVAS))
        assertEquals(WorkspaceMode.STAGE, nextCapsuleMode(modes, WorkspaceMode.DESKTOP))
        assertEquals(0, trayCapacity(320f, 410f, 44f))
        assertEquals(2, trayCapacity(516f, 410f, 44f))
        assertEquals(TrayItem.entries.size, trayCapacity(1280f, 410f, 44f))
    }

    @Test fun userBoundaryAndTiltDeadZone() {
        assertTrue(samePaneUser(listOf(10, 10)))
        assertFalse(samePaneUser(listOf(0, 10)))
        assertFalse(samePaneUser(listOf(-1, -1)))
        assertFalse(samePaneUser(listOf(0)))
        assertEquals(0f, tiltSpeed(.4f), 0f)
        assertEquals(0f, tiltSpeed(Float.NaN), 0f)
        assertEquals(-1f, tiltSpeed(-6f), 0f)
        assertEquals(1f, tiltSpeed(6f), 0f)
    }
}
