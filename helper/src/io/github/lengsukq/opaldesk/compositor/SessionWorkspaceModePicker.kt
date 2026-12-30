package io.github.lengsukq.opaldesk.compositor

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.lengsukq.opaldesk.BridgeClient
import io.github.lengsukq.opaldesk.R
import io.github.lengsukq.opaldesk.protocol.BridgeProtocol
import io.github.lengsukq.opaldesk.ui.*

/** Only the live workspace changes; the profile's startup selection is owned by its settings. */
internal fun WorkspaceUiState.canSelectSessionMode(connected: Boolean): Boolean =
    connected && !stage.busy && !memory.exiting && !memory.busy && !multitask.busy && !multitask.launchInProgress && !canvasFrameBusy

internal fun WorkspaceUiState.requestSessionMode(mode: WorkspaceMode, connected: Boolean): Boolean {
    if (mode == workMode || !canSelectSessionMode(connected)) return false
    switchWorkspace(mode)
    return true
}

internal fun WorkspaceUiState.selectSessionMode(mode: WorkspaceMode) {
    if (!requestSessionMode(mode, BridgeClient.statusFlow.value.connected)) return
    if (mode == WorkspaceMode.MULTITASK) {
        BridgeClient.sceneFlow.value.visibleWindows.firstOrNull { it.isFullscreen }?.let {
            BridgeClient.sendWindowActionAsync(it.windowId, BridgeProtocol.WinAction.TOGGLE_FULLSCREEN)
        }
    }
}

@Composable
internal fun SessionWorkspaceModePicker(
    mode: WorkspaceMode, enabled: Boolean, onSelect: (WorkspaceMode) -> Unit,
) {
    val entries = HostWorkspaceEntry.entries
    val selected = entries.indexOfFirst { it.mode.name == mode.name }
    val disabled = if (enabled) emptySet() else entries.indices.filter { it != selected }.toSet()
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        OpalText(packStringResource(R.string.session_workspace_mode), fontSize = 12.sp,
            color = OpalPalette.TextPrimary)
        OpalSegmentedRow(entries.map { packStringResource(it.shortTitle) }, selected,
            onSelect = { index -> if (enabled && index != selected) onSelect(WorkspaceMode.valueOf(entries[index].mode.name)) },
            disabledIndices = disabled)
        OpalText(packStringResource(R.string.host_mode_one_shot), fontSize = 10.sp, color = OpalPalette.TextSecondary)
    }
}
