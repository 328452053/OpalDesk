package io.github.lengsukq.opaldesk.compositor

import androidx.compose.ui.geometry.Offset
import io.github.lengsukq.opaldesk.protocol.BridgeProtocol
import io.github.lengsukq.opaldesk.protocol.CompositorScene
import io.github.lengsukq.opaldesk.protocol.CompositorWindow
import io.github.lengsukq.opaldesk.protocol.WindowRect
import org.junit.Assert.*
import org.junit.Test

class MultitaskWorkspaceTest {
    private fun window(id: Int, focus: Boolean = false, minimized: Boolean = false, z: Int = id) =
        CompositorWindow(id, "same.pkg", "Activity", "App", if (minimized) BridgeProtocol.WinState.MINIMIZED
            else BridgeProtocol.WinState.LIVE, BridgeProtocol.Presentation.FLOATING,
            WindowRect(16, 32, 610, 700), 594, 632, 160, id, id, z, focus, 0L, false)
    private fun scene(vararg windows: CompositorWindow) = CompositorScene(windows = windows.toList())
    private fun plan(w: Int = 390, h: Int = 820, count: Int = 4, page: Int = 0, d: Float = 1f) =
        MultitaskLayoutPolicy.plan(w, h, d, 28f, (1..count).toList(), page)!!
    private fun WindowRect.center() = Offset((left + right) / 2f, (top + bottom) / 2f)

    @Test fun modeEntryClearsTransientUiAndKeepsWorkspaceIndependent() {
        val ui = WorkspaceUiState(0)
        assertEquals(WorkspaceMode.DESKTOP, ui.workMode)
        ui.showControlCenter = true
        ui.isWidgetEditMode = true
        ui.showWidgetStore = true
        ui.multitaskRequested = true
        assertEquals(WorkspaceMode.MULTITASK, ui.workMode)
        assertFalse(ui.stageRequested || ui.showControlCenter || ui.isWidgetEditMode || ui.showWidgetStore)
        assertNull(ui.stage.groups)
        ui.toggleAppPicker()
        assertTrue(ui.showAppDrawer)
        assertFalse(ui.stage.addAppPicker)
        ui.multitask.order = listOf(1, 3, 2)
        ui.multitask.drag = MultitaskDrag(plan(), 1, Offset.Zero)
        ui.stageRequested = true
        assertFalse(ui.multitaskRequested || ui.showAppDrawer)
        assertNull(ui.multitask.drag)
        assertEquals(WorkspaceMode.STAGE, ui.workMode)
        ui.multitaskRequested = true
        assertEquals(listOf(1, 3, 2), ui.multitask.order)
        ui.multitaskRequested = false
        assertEquals(WorkspaceMode.DESKTOP, ui.workMode)
    }

    @Test fun overviewAndSnapNeverSendDesktopTilingWhileManaged() {
        val ui = WorkspaceUiState(0)
        ui.multitaskRequested = true
        assertTrue(WorkspaceWindowActions.requestSnap(ui, 1, BridgeProtocol.Presentation.MAXIMIZED))
        assertTrue(WorkspaceWindowActions.requestTiling(ui, io.github.lengsukq.opaldesk.protocol.WindowTilingLayout.SPLIT_2_COLS))
        assertNull(ui.stage.snapRequest)
        assertNull(ui.stage.tilingRequest)
        ui.multitask.drag = MultitaskDrag(plan(), 1, Offset.Zero)
        assertTrue(ui.localOverlayNeedsFocus(false))
        assertTrue(ui.dismissAnyOpenOverlay())
        assertNull(ui.multitask.drag)
        ui.multitaskRequested = false
        assertFalse(WorkspaceWindowActions.requestSnap(ui, 1, BridgeProtocol.Presentation.MAXIMIZED))
    }

    @Test fun distinctInstancesSwapOnlyOnceAfterFocusConfirmation() {
        val first = listOf(1, 2, 3, 4)
        val switched = scene(window(1), window(2), window(3, focus = true), window(4))
        val update = MultitaskLayoutPolicy.reconcile(first, switched)
        assertEquals(listOf(3, 2, 1, 4), update)
        assertEquals(update, MultitaskLayoutPolicy.reconcile(update, switched.copy(windows = switched.windows.reversed())))
        val launch = scene(window(1), window(2), window(3), window(4), window(5, focus = true))
        assertEquals(listOf(5, 3, 2, 1, 4), MultitaskLayoutPolicy.reconcile(update, launch))
    }

    @Test fun closedMinimizedOrParkedWindowsCannotSurviveAsPrimaryOrDropTargets() {
        val initial = listOf(1, 2, 3, 4)
        val next = scene(window(2, minimized = true), window(3, true), window(4).copy(stageParked = true))
        assertEquals(listOf(3), MultitaskLayoutPolicy.reconcile(initial, next))
        assertTrue(MultitaskLayoutPolicy.reconcile(initial, scene()).isEmpty())
        assertTrue(plan(count = 0).slots.isEmpty())
        assertEquals(plan(count = 1).main, plan(count = 1).slots.getValue(1))
    }

    @Test fun dragMainToPreviewAndPreviewToMainProduceOneFocusIntent() {
        val layout = plan()
        assertEquals(MultitaskDrop.Activate(3), layout.drop(1, layout.slots.getValue(3).center()))
        assertEquals(MultitaskDrop.Activate(3), layout.drop(3, layout.main.center()))
        assertEquals(listOf(1,2,3,4), layout.order)
    }

    @Test fun draggingBetweenCardsReordersWithoutFocusing() {
        val layout = plan()
        assertEquals(MultitaskDrop.Reorder(listOf(1,3,4,2)), layout.drop(2, layout.slots.getValue(4).center()))
        assertEquals(MultitaskDrop.Reorder(listOf(1,4,2,3)), layout.drop(4, layout.slots.getValue(2).center()))
    }

    @Test fun invalidDropsGapsAndMissingSourcesAreNoOps() {
        val layout = plan()
        for (p in listOf(Offset(-1f,-1f), Offset(Float.NaN, 0f), layout.toolbar.center(), layout.main.center(),
            Offset(layout.slots.getValue(2).right.toFloat(), layout.slots.getValue(2).top.toFloat()))) {
            assertNull(layout.drop(1, p))
        }
        assertNull(layout.drop(99, layout.main.center()))
        assertNull(MultitaskLayoutPolicy.plan(0, 100, 1f, 0f, listOf(1), 0))
    }

    @Test fun railAndOrderSurvivePortraitLandscapeTinyAndPageChanges() {
        val portrait = plan()
        assertFalse(portrait.horizontalRail)
        assertEquals(.25f, portrait.slots.getValue(2).width / portrait.toolbar.width.toFloat(), .01f)
        val landscape = plan(1100, 600)
        assertEquals(portrait.order, landscape.order)
        assertFalse(landscape.horizontalRail)
        assertTrue(plan(320, 640).horizontalRail)
        assertEquals(1, plan(280, 200).slots.size)
        val overflow = plan(count = 6, page = 8)
        assertEquals(1, overflow.page)
        assertEquals(setOf(1, 5, 6), overflow.slots.keys)
        assertEquals(0, plan(count = 3, page = overflow.page).page)
    }

    @Test fun everyPlanKeepsAllVisibleCardsInsideSafeBoundsAndDisjoint() {
        for (w in listOf(280,320,360,390,500,800,1280,1680)) for (h in listOf(200,320,420,650,1080,1280))
            for (d in listOf(.75f, 1f, 1.5f, 2.75f)) for (count in 1..7) {
                val layout = plan((w*d).toInt(), (h*d).toInt(), count, 0, d)
                assertTrue(layout.slots.size in 1..4)
                assertEquals(1, layout.primary)
                val bounds = layout.slots.values + layout.toolbar
                assertTrue(StageVacancyPolicy.disjoint(bounds))
                assertTrue(bounds.all { !it.isEmpty && it.top >= 28*d && it.left >= 0 && it.bottom <= h*d && it.right <= w*d })
            }
    }

    @Test fun newGenerationMustNotInheritSameApplicationAndWindowId() {
        val task = window(1)
        val fit = MultitaskFit(task.windowId, task.appKey, plan().main, generation = 7)
        assertTrue(fit.ownedBy(task, 7))
        assertFalse(fit.ownedBy(task, 8))
        assertFalse(fit.ownedBy(task, null))
        assertFalse(fit.ownedBy(task.copy(userId = 12), 7))
        assertNull(task.multitaskFrame) // legacy daemon does not advertise this operation
    }

    @Test fun motionOnlyUpdatesProxyAndReleaseIsAtomic() {
        val layout = plan()
        val drag = MultitaskDrag(layout, 2, layout.slots.getValue(2).center())
        assertNull(drag.target)
        drag.move(layout.slots.getValue(3).center())
        assertEquals(3, drag.target)
        assertEquals(listOf(1, 2, 3, 4), layout.order)
        drag.move(layout.main.center())
        assertFalse(drag.committed)
        assertEquals(MultitaskDrop.Activate(2), drag.release())
        assertTrue(drag.committed)
        assertNull(drag.release())
    }

    @Test fun invalidDragReturnsHomeAndCannotCommitAfterEscape() {
        val ui = WorkspaceUiState(0)
        ui.multitaskRequested = true
        val layout = plan()
        val drag = MultitaskDrag(layout, 1, layout.main.center())
        ui.multitask.drag = drag
        drag.move(layout.slots.getValue(2).center())
        assertTrue(ui.dismissAnyOpenOverlay())
        assertNull(ui.multitask.drag)
        assertFalse(drag.committed)
        drag.move(Offset(-100f, 2000f))
        assertNull(drag.release())
        val start = drag.badgeOrigin(120f, 48f, 52f, 0f)
        assertTrue(start.x >= 0f && start.y + 48f <= layout.main.bottom)
        assertEquals(layout.main.center() - Offset(60f, 24f), drag.badgeOrigin(120f, 48f, 52f, 1f))
    }

    @Test fun hiddenCardsStartOutsideTheCorrectRailEdge() {
        val normal = plan(count = 6)
        val narrow = plan(320, 650, count = 6)
        assertEquals(0, normal.parkedOrigin().right)
        assertEquals(0, narrow.parkedOrigin().bottom)
        assertEquals(normal.slots.getValue(2).width, normal.parkedOrigin().width)
        assertEquals(narrow.slots.getValue(2).height, narrow.parkedOrigin().height)
    }

    @Test fun transientLayoutNeverPollutesSlotOrAnotherProfile() {
        val state = MultitaskState()
        val original = window(3)
        val fitted = original.copy(frame = plan().main)
        state.original = MultitaskOriginal(MultitaskFit(3, original.appKey, fitted.frame, generation = 17), original.frame, original.presentation)
        val otherProfile = fitted.copy(userId = 12)
        assertEquals(original, state.desktopScene(scene(fitted)).windows.single())
        assertEquals(otherProfile, state.desktopScene(scene(otherProfile)).windows.single())
    }
}
