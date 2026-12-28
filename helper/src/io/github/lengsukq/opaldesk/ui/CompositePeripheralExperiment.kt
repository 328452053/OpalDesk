package io.github.lengsukq.opaldesk.ui

import android.content.Context
import android.hardware.input.InputManager
import android.os.Handler
import android.os.Looper
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.sp
import io.github.lengsukq.opaldesk.BridgeClient
import io.github.lengsukq.opaldesk.R
import io.github.lengsukq.opaldesk.external.ExternalTrackpadBridge
import io.github.lengsukq.opaldesk.external.WiredCompositeMouse
import io.github.lengsukq.opaldesk.input.BetaPeripheralLockClient
import io.github.lengsukq.opaldesk.prefs.AppPrefs
import io.github.lengsukq.opaldesk.ui.packStringResource as stringResource

private data class CompositeChoice(val id: Int, val descriptor: String, val name: String)

@Composable
internal fun CompositePeripheralExperiment(state: BetaPeripheralLockClient.State) {
    val context = LocalContext.current
    val session by ExternalTrackpadBridge.sessionFlow.collectAsState()
    val status by BridgeClient.statusFlow.collectAsState()
    val target by AppPrefs.mouseTargetFlow.collectAsState()
    val choices = observeCompositeChoices(context)
    val selected = choices.firstOrNull { it.id == state.compositeId }
    val selectable = session.isPhysicalActive && status.connected &&
        target == AppPrefs.MOUSE_TARGET_EXTERNAL && BetaPeripheralLockClient.canSelectComposite()
    OpalText(stringResource(R.string.labs_composite_mouse), fontSize = 14.sp)
    LabNote(R.string.labs_composite_mouse_hint)
    when {
        state.compositeId > 0 -> {
            val label = selected?.name ?: stringResource(R.string.labs_composite_mouse_unknown)
            OpalText(stringResource(if (state.compositeBound) R.string.labs_composite_mouse_bound
                else R.string.labs_composite_mouse_unverified, label), fontSize = 12.sp)
            OpalButton(label = stringResource(R.string.labs_composite_mouse_release),
                compact = true, filled = false, enabled = !state.pending,
                onClick = { BetaPeripheralLockClient.clearComposite() })
        }
        !state.compositeSupported -> LabNote(R.string.labs_composite_mouse_engine)
        !selectable -> LabNote(R.string.labs_composite_mouse_prerequisite)
        choices.isEmpty() -> LabNote(R.string.labs_composite_mouse_empty)
        else -> choices.forEach { choice ->
            OpalButton(label = stringResource(R.string.labs_composite_mouse_bind, choice.name, choice.id),
                modifier = Modifier.fillMaxWidth(), compact = true, filled = false,
                onClick = { BetaPeripheralLockClient.selectComposite(choice.id, choice.descriptor) })
        }
    }
    if (state.failed) LabNote(R.string.labs_composite_mouse_failed)
}

@Composable
private fun observeCompositeChoices(context: Context): List<CompositeChoice> {
    val manager = remember(context) { context.getSystemService(InputManager::class.java) }
    var choices by remember(manager) { mutableStateOf(readChoices(manager)) }
    DisposableEffect(manager) {
        val listener = object : InputManager.InputDeviceListener {
            override fun onInputDeviceAdded(deviceId: Int) { choices = readChoices(manager) }
            override fun onInputDeviceRemoved(deviceId: Int) { choices = readChoices(manager) }
            override fun onInputDeviceChanged(deviceId: Int) { choices = readChoices(manager) }
        }
        manager?.registerInputDeviceListener(listener, Handler(Looper.getMainLooper()))
        onDispose { manager?.unregisterInputDeviceListener(listener) }
    }
    return choices
}

private fun readChoices(manager: InputManager?): List<CompositeChoice> {
    if (manager == null) return emptyList()
    val devices = manager.inputDeviceIds.asIterable().mapNotNull { manager.getInputDevice(it) }
    val counts = devices.groupingBy { it.descriptor }.eachCount()
    return devices.filter { device ->
        counts[device.descriptor] == 1 && device.descriptor.isNotBlank() &&
            WiredCompositeMouse.eligibleDevice(device.id, device.isVirtual, device.isExternal, device.name, device.sources)
    }.map { CompositeChoice(it.id, it.descriptor, it.name) }
}
