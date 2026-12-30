package io.github.lengsukq.opaldesk.compositor

import android.view.MotionEvent
import androidx.compose.ui.input.pointer.PointerEventType
import io.github.lengsukq.opaldesk.ui.confirmsChromePointerRelease
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WindowGripContactTest {
    @Test fun onlyTheScopedDesktopModesWaitForRendererOwnership() {
        for (mode in WorkspaceMode.entries) {
            assertTrue(canOfferWindowGrip(mode, true))
            org.junit.Assert.assertEquals(mode == WorkspaceMode.MULTITASK || mode == WorkspaceMode.CANVAS,
                canOfferWindowGrip(mode, false))
        }
    }

    private fun released(same: Boolean = true, count: Int = 1, consumed: Boolean = false,
                         action: Int? = MotionEvent.ACTION_UP, flags: Int = 0,
                         type: PointerEventType = PointerEventType.Release, previous: Boolean = true): Boolean =
        ownsResizeGripContact(same, count, consumed, action, flags) &&
            confirmsChromePointerRelease(type, false, previous, action, flags)

    @Test fun onlyTheOriginalSingleContactCanFinishOrForwardATap() {
        assertTrue(released())
        assertTrue(released(action = MotionEvent.ACTION_BUTTON_RELEASE))
        assertTrue(released(action = null)) // actual Compose release without a platform packet
        assertFalse(released(same = false))
        assertFalse(released(count = 2))
        assertFalse(released(consumed = true))
    }

    @Test fun cancellationOrLostContactCannotCommitAResize() {
        assertFalse(released(action = MotionEvent.ACTION_CANCEL))
        assertFalse(released(action = MotionEvent.ACTION_UP, flags = MotionEvent.FLAG_CANCELED))
        assertFalse(released(action = MotionEvent.ACTION_POINTER_UP))
        assertFalse(released(action = null, type = PointerEventType.Unknown))
        assertFalse(released(action = null, previous = false))
        assertFalse(ownsResizeGripContact(true, 1, false, MotionEvent.ACTION_MOVE, MotionEvent.FLAG_CANCELED))
    }
}
