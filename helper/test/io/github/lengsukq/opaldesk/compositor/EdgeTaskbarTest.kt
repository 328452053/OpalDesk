package io.github.lengsukq.opaldesk.compositor

import io.github.lengsukq.opaldesk.bar.BarComponentId
import io.github.lengsukq.opaldesk.bar.DockLayoutEntry
import io.github.lengsukq.opaldesk.prefs.*
import org.junit.Assert.*
import org.junit.Test

class EdgeTaskbarTest {
    @Test fun setupIsSlotLocalAndStandardRestoresSharedOrbAndEdge() {
        val profile = ProfileStoreState(loadRevision = 11)
        val layout = TaskbarLayout(TaskbarAlignment.RIGHT, TaskbarWidgetSide.LEFT)
        val chosen = profile.withSlotAppearance(0, 11, true) {
            it.copy(windowChrome = WindowChromeStyle.STANDARD, taskbarStyle = true, taskbarLayout = layout)
        }!!
        val loaded = ProfileConfigStore.fromJson(ProfileConfigStore.toJson(chosen))!!
        val shared = DockCustomizationConfig(position = DockPosition.LEFT, orbMode = true, floatingStyle = true)
        val style = WorkspaceBarsStore.resolveDock(shared, loaded.slots[0].appearance)
        assertEquals(DockPosition.BOTTOM, style.position)
        assertFalse(style.floatingStyle || style.orbMode)
        assertTrue(style.taskbarStyle)
        assertEquals(layout, style.taskbarLayout)
        assertEquals(TaskbarLayout(), loaded.slots[1].appearance.taskbarLayout)
        assertEquals(shared, WorkspaceBarsStore.resolveDock(shared, loaded.slots[1].appearance))
        assertEquals(shared, WorkspaceBarsStore.resolveDock(shared, loaded.slots[0].appearance.copy(taskbarStyle = false)))
        assertNull(chosen.withSlotAppearance(0, 10, false) { it.copy(taskbarStyle = false) })
    }

    @Test fun legacyProfileKeepsDockAndHorizontalPositionIsHonored() {
        val legacy = ProfileConfigStore.fromJson("""{"version":4,"profiles":[{"id":0,"name":"Old"}]}""")!!
        assertFalse(legacy.workingConfig.appearance.taskbarStyle)
        val style = WorkspaceSlotAppearance(taskbarStyle = true, bars = WorkspaceBars(DockPosition.TOP, false))
        assertEquals(DockPosition.TOP, WorkspaceBarsStore.resolveDock(DockCustomizationConfig(), style).position)
    }

    @Test fun applicationsStayTogetherAndCustomToolsKeepTheirOrder() {
        fun item(id: String) = DockLayoutEntry(id, 40f)
        val a = DockLayoutEntry(BarComponentId.PINNED, 40f, "a")
        val b = DockLayoutEntry(BarComponentId.PINNED, 40f, "b")
        val start = item(BarComponentId.APPS)
        val search = item(BarComponentId.SEARCH)
        val clock = item(BarComponentId.WIDGETS)
        val settings = item(BarComponentId.SETTINGS)
        val groups = taskbarGroups(listOf(listOf(start, a), listOf(search, clock), listOf(b, settings)))
        assertEquals(listOf(listOf(start, search, clock), listOf(a, b), listOf(settings)), groups)
    }

    @Test fun widgetAutoHonorsEdgesAndAvoidsAlignedApps() {
        val stack = DockLayoutEntry(BarComponentId.WIDGETS, 144f)
        for (alignment in TaskbarAlignment.entries) {
            val layout = TaskbarLayout(alignment)
            assertTrue(layout.widgetsOnLeft(0))
            assertFalse(layout.widgetsOnLeft(2))
            assertEquals(alignment != TaskbarAlignment.LEFT, layout.widgetsOnLeft(1))
            for (side in TaskbarWidgetSide.entries) {
                val override = layout.copy(widgets = side)
                val groups = taskbarGroups(listOf(emptyList(), listOf(stack), emptyList()), override)
                assertEquals(listOf(stack), groups.flatten())
                assertTrue(groups[1].isEmpty())
                assertEquals(side == TaskbarWidgetSide.LEFT || side == TaskbarWidgetSide.AUTO &&
                    alignment != TaskbarAlignment.LEFT, groups[0].isNotEmpty())
            }
        }
        assertEquals(TaskbarLayout(), TaskbarLayout.fromSaved("missing", false))
    }

    @Test fun widgetFootprintAndTrayAreProtectedDuringOverflow() {
        for (alignment in TaskbarAlignment.entries) for (left in listOf(true, false)) {
            val start = if (left) 156f else 0f
            val end = if (left) 52f else 208f
            for (width in 200..1600 step 7) {
                val zones = taskbarWidths(width.toFloat(), 52f, 156f + start, 680f, 364f + end, alignment, start, end)
                if (width < 364) assertTrue(zones.isEmpty())
                else {
                    assertEquals(width.toFloat(), zones.sum(), .01f)
                    assertTrue(zones.first() >= start + 52f && zones.last() >= end + 52f)
                    assertTrue(zones[1] >= 52f)
                    if (alignment == TaskbarAlignment.CENTER && width >= 572) assertEquals(zones.first(), zones.last())
                }
            }
        }
        for (side in listOf(TaskbarAlignment.LEFT, TaskbarAlignment.RIGHT)) {
            assertEquals(listOf(156f, 940f, 504f), taskbarWidths(1600f, 52f, 156f, 180f, 504f, side))
        }
    }

    @Test fun asymmetricToolsNeverShiftTheAppCenterOrOverflow() {
        for (width in listOf(240f, 600f, 1280f, 2600f)) {
            val zones = taskbarWidths(width, 52f, 156f, 320f, 535f)
            assertEquals(width, zones.sum(), .01f)
            assertEquals(width / 2, zones[0] + zones[1] / 2, .01f)
            assertTrue(zones.all { it >= 52f })
        }
        assertEquals(listOf(104f, 92f, 104f), taskbarWidths(300f, 52f, 156f, 480f, 535f, rightFixed = 52f))
        assertTrue(taskbarWidths(135f, 52f, 156f, 320f, 535f).isEmpty())
    }
}
