package io.github.lengsukq.opaldesk.compositor

import io.github.lengsukq.opaldesk.protocol.*
import org.junit.Assert.*
import org.junit.Test

class DockInstanceSetTest {
    private fun window(n: Int) = CompositorWindow(windowId = n, pkg = "org.example.notes", title = "Notes",
        activityClass = ".Activity", state = BridgeProtocol.WinState.LIVE, presentation = BridgeProtocol.Presentation.FLOATING,
        frame = WindowRect(0, 0, 500, 400), contentWidth = 500, contentHeight = 400, contentDpi = 160,
        displayId = n + 1, taskId = n + 7, zOrder = n, focused = n == 2, snapshotVersion = 0, hasSnapshot = false,
        geometryInstanceSlot = n, displayUniqueId = "vd:$n")

    @Test fun choosingAnInstanceCannotSelectAnotherProfileShortcutOrNewTaskReusingItsId() {
        val first = window(1)
        val second = window(2)
        val foreign = window(3).copy(userId = 10)
        val shortcut = window(4).copy(shortcutId = "person")
        val scene = listOf(second, foreign, shortcut, first)
        val menu = DockInstanceSet.capture(scene, first.appKey)
        assertEquals(listOf(first, second), menu.windows)
        assertEquals(first, menu.current(first, scene))
        assertNull(menu.current(foreign, scene))
        for (replacement in listOf(first.copy(taskId = 99), first.copy(displayUniqueId = "new"), first.copy(displayId = 77),
            first.copy(userId = 10), first.copy(geometryInstanceSlot = 90), first.copy(taskVerified = false))) {
            assertNull(menu.current(first, listOf(replacement, second)))
        }
        assertNull(menu.current(first, listOf(second)))
    }

    @Test fun parkedAndMinimizedKeepExactIdentityButSleepingAndOldDaemonCannotRelaunchAReplacement() {
        val original = window(1)
        val menu = DockInstanceSet.capture(listOf(original), original.appKey)
        for (candidate in listOf(original.copy(stageParked = true),
            original.copy(state = BridgeProtocol.WinState.MINIMIZED))) {
            assertEquals(candidate, menu.current(original, listOf(candidate)))
        }
        assertNull(menu.current(original, listOf(original.copy(state = BridgeProtocol.WinState.HIBERNATED))))
        val legacy = original.copy(displayUniqueId = "")
        assertNull(DockInstanceSet.capture(listOf(legacy), legacy.appKey).current(legacy, listOf(legacy)))
    }
}
