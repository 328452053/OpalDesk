package io.github.lengsukq.opaldesk.external

import android.view.InputDevice
import android.view.MotionEvent
import io.github.lengsukq.opaldesk.BridgeClient
import io.github.lengsukq.opaldesk.input.BetaPeripheralLockClient
import io.github.lengsukq.opaldesk.prefs.AppPrefs
import io.github.lengsukq.opaldesk.protocol.DaemonStatus
import io.github.lengsukq.opaldesk.protocol.DaemonVersionState

/** The descriptor stays System-owned: only mouse samples Android delivered to our phone pad qualify. */
internal object WiredCompositeMouse {
    fun enabled(
        status: DaemonStatus = BridgeClient.statusFlow.value,
        binding: BetaPeripheralLockClient.State = BetaPeripheralLockClient.state.value,
        target: Int = AppPrefs.mouseTargetFlow.value,
        pinned: Boolean = BridgeClient.isLocalDesktopPinned(),
        rescue: Boolean = ExternalInputRescue.session.value != null,
        crossing: Boolean = MouseCrossingController.state.value.selectedId != null,
    ): Boolean = status.connected && !status.hostScreenOff && status.versionState == DaemonVersionState.MATCH &&
        status.mouseTargetMode == AppPrefs.MOUSE_TARGET_EXTERNAL && target == AppPrefs.MOUSE_TARGET_EXTERNAL &&
        !pinned && !rescue && !crossing && binding.enabled && binding.global && !binding.pending &&
        !binding.failed && binding.recovery == 0 && binding.transitioning == 0 &&
        binding.globalTarget == BetaPeripheralLockClient.GlobalTarget.ACTIVE

    fun accepts(event: MotionEvent): Boolean {
        val device = event.device ?: return false
        return event.deviceId == device.id && eligibleDevice(device.id, device.isVirtual, device.isExternal,
            device.name, device.sources) && mouseSample(event.source, event.pointerCount,
            if (event.pointerCount == 1) event.getToolType(0) else MotionEvent.TOOL_TYPE_UNKNOWN)
    }

    fun eligibleDevice(id: Int, virtual: Boolean, external: Boolean, name: String?, sources: Int): Boolean =
        id > 0 && external && !virtual && !name.orEmpty().startsWith("OpalDesk", ignoreCase = true) &&
            has(sources, InputDevice.SOURCE_MOUSE) &&
            (has(sources, InputDevice.SOURCE_GAMEPAD) || has(sources, InputDevice.SOURCE_JOYSTICK)) &&
            !has(sources, InputDevice.SOURCE_TOUCHSCREEN) && !has(sources, InputDevice.SOURCE_STYLUS)

    fun mouseSample(source: Int, pointers: Int, tool: Int): Boolean = pointers == 1 &&
        tool == MotionEvent.TOOL_TYPE_MOUSE && has(source, InputDevice.SOURCE_MOUSE) &&
        !has(source, InputDevice.SOURCE_TOUCHSCREEN) && !has(source, InputDevice.SOURCE_STYLUS) &&
        !has(source, InputDevice.SOURCE_MOUSE_RELATIVE)

    private fun has(mask: Int, source: Int) = mask and source == source
}
