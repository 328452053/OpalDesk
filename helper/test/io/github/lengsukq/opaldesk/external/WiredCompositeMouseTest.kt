package io.github.lengsukq.opaldesk.external

import android.view.InputDevice
import android.view.MotionEvent
import io.github.lengsukq.opaldesk.input.BetaPeripheralLockClient
import io.github.lengsukq.opaldesk.prefs.AppPrefs
import io.github.lengsukq.opaldesk.protocol.BridgeProtocol
import io.github.lengsukq.opaldesk.protocol.DaemonStatus
import io.github.lengsukq.opaldesk.protocol.DaemonVersionState
import org.junit.Assert.*
import org.junit.Test

class WiredCompositeMouseTest {
    // The HID reported by FP (PKH110): keyboard, DPAD, joystick and mouse on one descriptor.
    private val reported = 0x01002313
    private val live = DaemonStatus(connected = true, versionState = DaemonVersionState.MATCH,
        mouseTargetMode = BridgeProtocol.MouseTarget.EXTERNAL, boundMouseCount = 1)
    private val global = BetaPeripheralLockClient.State(enabled = true, global = true,
        globalTarget = BetaPeripheralLockClient.GlobalTarget.ACTIVE, bound = 1)

    private fun route(status: DaemonStatus = live, binding: BetaPeripheralLockClient.State = global,
        target: Int = AppPrefs.MOUSE_TARGET_EXTERNAL, pinned: Boolean = false,
        rescue: Boolean = false, crossing: Boolean = false) =
        WiredCompositeMouse.enabled(status, binding, target, pinned, rescue, crossing)

    @Test fun keyboardBoundOnAnotherInterfaceDoesNotDisableTheFocusedPad() {
        assertFalse(PhysicalWorkspaceMousePolicy.needsFallback(live))
        assertTrue(route())
        assertFalse(WorkspacePeripheralAccess.externalSource(11, false, true, "external HID", reported))
        assertTrue(WiredCompositeMouse.eligibleDevice(11, false, true, "external HID", reported))
    }

    @Test fun theEventNotTheAggregateDescriptorDecidesWhatToForward() {
        fun sample(source: Int, tool: Int, count: Int = 1) = WiredCompositeMouse.mouseSample(source, count, tool)
        assertTrue(sample(InputDevice.SOURCE_MOUSE, MotionEvent.TOOL_TYPE_MOUSE))
        assertTrue(sample(reported, MotionEvent.TOOL_TYPE_MOUSE))
        assertFalse(sample(InputDevice.SOURCE_JOYSTICK, MotionEvent.TOOL_TYPE_UNKNOWN))
        assertFalse(sample(reported, MotionEvent.TOOL_TYPE_UNKNOWN))
        assertFalse(sample(reported, MotionEvent.TOOL_TYPE_FINGER))
        assertFalse(sample(InputDevice.SOURCE_TOUCHSCREEN, MotionEvent.TOOL_TYPE_MOUSE))
        assertFalse(sample(reported or InputDevice.SOURCE_STYLUS, MotionEvent.TOOL_TYPE_MOUSE))
        assertFalse(sample(InputDevice.SOURCE_MOUSE_RELATIVE, MotionEvent.TOOL_TYPE_MOUSE))
        assertFalse(sample(reported, MotionEvent.TOOL_TYPE_MOUSE, 2))
    }

    @Test fun pureControllerTouchPenAndVirtualDevicesCannotAcquireFallback() {
        fun device(sources: Int = reported, id: Int = 11, virtual: Boolean = false,
            external: Boolean = true, name: String = "external HID") =
            WiredCompositeMouse.eligibleDevice(id, virtual, external, name, sources)
        assertFalse(device(InputDevice.SOURCE_JOYSTICK or InputDevice.SOURCE_GAMEPAD))
        assertFalse(device(InputDevice.SOURCE_MOUSE))
        assertFalse(device(reported or InputDevice.SOURCE_TOUCHSCREEN))
        assertFalse(device(reported or InputDevice.SOURCE_STYLUS))
        assertFalse(device(id = -1)); assertFalse(device(virtual = true))
        assertFalse(device(external = false)); assertFalse(device(name = "OpalDesk Virtual Mouse"))
    }

    @Test fun manualPhoneAndRescueAlwaysWin() {
        assertFalse(route(target = AppPrefs.MOUSE_TARGET_LOCAL))
        assertFalse(route(status = live.copy(mouseTargetMode = BridgeProtocol.MouseTarget.LOCAL)))
        assertFalse(route(pinned = true)); assertFalse(route(rescue = true)); assertFalse(route(crossing = true))
    }

    @Test fun switchingDisconnectAndUnknownBindingLeaveEventsWithAndroid() {
        assertFalse(route(status = live.copy(connected = false)))
        assertFalse(route(status = live.copy(versionState = DaemonVersionState.UNKNOWN)))
        assertFalse(route(status = live.copy(hostScreenOff = true)))
        assertFalse(route(binding = global.copy(enabled = false)))
        assertFalse(route(binding = global.copy(global = false)))
        assertFalse(route(binding = global.copy(pending = true)))
        assertFalse(route(binding = global.copy(failed = true)))
        assertFalse(route(binding = global.copy(transitioning = 1)))
        assertFalse(route(binding = global.copy(recovery = 1)))
        for (target in BetaPeripheralLockClient.GlobalTarget.entries.filterNot { it == global.globalTarget })
            assertFalse(route(binding = global.copy(globalTarget = target)))
    }
}
