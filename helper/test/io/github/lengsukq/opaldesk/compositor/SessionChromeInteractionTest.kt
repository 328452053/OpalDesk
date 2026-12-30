package io.github.lengsukq.opaldesk.compositor

import androidx.compose.runtime.BroadcastFrameClock
import io.github.lengsukq.opaldesk.prefs.DesktopChromeAppearance
import io.github.lengsukq.opaldesk.ui.ControlContact
import io.github.lengsukq.opaldesk.ui.controlContact
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import org.junit.Assert.*
import org.junit.Test

class SessionChromeInteractionTest {
    @Test fun selectingFourLiveModesUsesOneTransitionAndNeverReappliesTheCurrentOne() {
        val ui = WorkspaceUiState(0L)
        for (next in listOf(WorkspaceMode.STAGE, WorkspaceMode.CANVAS, WorkspaceMode.MULTITASK, WorkspaceMode.DESKTOP)) {
            val rev = ui.workspaceModeRevision
            ui.showControlCenter = true
            assertTrue(ui.requestSessionMode(next, connected = true))
            assertEquals(next, ui.workMode)
            assertEquals(rev + 1, ui.workspaceModeRevision)
            assertFalse(ui.showControlCenter)
            assertFalse(ui.requestSessionMode(next, connected = true))
            assertEquals(rev + 1, ui.workspaceModeRevision)
        }
    }

    @Test fun disconnectedBusyAndExitingDisableCommandsWithoutChangingTheWorkspace() {
        val ui = WorkspaceUiState(0L)
        assertFalse(ui.requestSessionMode(WorkspaceMode.CANVAS, connected = false))
        ui.canvasFrameBusy = true
        assertFalse(ui.requestSessionMode(WorkspaceMode.STAGE, connected = true))
        ui.canvasFrameBusy = false
        ui.memory.exiting = true
        assertFalse(ui.requestSessionMode(WorkspaceMode.MULTITASK, connected = true))
        assertEquals(0L, ui.workspaceModeRevision)
    }

    @Test fun aRetiringMenuRetargetsFromItsCurrentOpacityAndZeroMotionFinishesImmediately() {
        val clock = BroadcastFrameClock()
        runBlocking(clock) {
            val motion = ChromePresenceMotion()
            val normal = DesktopChromeAppearance()
            val entering = launch(start = CoroutineStart.UNDISPATCHED) { motion.settle(true, normal) }
            clock.sendFrame(1_000_000L); yield()
            clock.sendFrame(61_000_000L); yield()
            val first = motion.progress
            assertTrue(first > 0f && first < 1f)
            entering.cancelAndJoin()
            val leaving = launch(start = CoroutineStart.UNDISPATCHED) { motion.settle(false, normal) }
            assertEquals(first, motion.progress, 0f)
            clock.sendFrame(65_000_000L); yield()
            clock.sendFrame(105_000_000L); yield()
            val second = motion.progress
            assertTrue(second > 0f && second < first)
            leaving.cancelAndJoin()
            motion.settle(true, normal.copy(speed = 0))
            assertEquals(1f, motion.progress, 0f)
            motion.settle(false, normal.copy(speed = 0))
            assertEquals(0f, motion.progress, 0f)
        }
    }

    @Test fun staleHoverAndPressCannotOverrideDisabledOrRealKeyFocus() {
        assertEquals(ControlContact.DISABLED, controlContact(false, true, true, true))
        assertEquals(ControlContact.DOWN, controlContact(true, true, true, true))
        assertEquals(ControlContact.HOVER, controlContact(true, false, false, true))
        assertEquals(ControlContact.REST, controlContact(true, false, false, false))
    }
}
