package io.github.lengsukq.opaldesk.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.unit.sp
import io.github.lengsukq.opaldesk.BridgeService
import io.github.lengsukq.opaldesk.R
import io.github.lengsukq.opaldesk.external.ModeRequestTargets
import io.github.lengsukq.opaldesk.input.DisplayModeOutcome

/** Never infer a physical mode from logical viewport dimensions or a requested preset. */
@Composable
internal fun WiredResolutionReadback(display: BridgeService.ExternalDisplayInfo) {
    val requests by ModeRequestTargets.readbacks.collectAsState()
    val request = requests[display.displayId]
    val physical = display.physicalMode
    OpalText(
        text = if (physical != null) packStringResource(R.string.res_actual_physical,
            physical.width, physical.height, physical.refreshRateHz)
        else packStringResource(R.string.res_actual_physical_unknown),
        fontSize = 11.sp, color = OpalPalette.TextPrimary,
    )
    if (display.logicalWidth > 0 && display.logicalHeight > 0) {
        OpalText(
            text = packStringResource(R.string.res_actual_logical, display.logicalWidth, display.logicalHeight),
            fontSize = 11.sp, color = OpalPalette.TextSecondary,
        )
    }
    if (request != null && request.mode.width > 0 && request.mode.height > 0) {
        val mode = request.mode
        val timing = if (mode.fps > 0f) "${mode.width}×${mode.height} @ ${mode.fps.toInt()}Hz"
        else "${mode.width}×${mode.height}"
        val state = when (request.outcome) {
            null -> R.string.res_request_pending
            DisplayModeOutcome.PHYSICAL_CONFIRMED -> R.string.res_request_physical_confirmed
            DisplayModeOutcome.LOGICAL_SIZE -> R.string.res_request_logical_applied
            DisplayModeOutcome.SETTINGS_APPLIED -> R.string.res_request_settings_sent
            else -> R.string.res_request_not_confirmed
        }
        OpalText(
            text = packStringResource(R.string.res_last_requested_mode, timing, packStringResource(state)),
            fontSize = 11.sp, color = if (request.outcome == DisplayModeOutcome.UNCONFIRMED ||
                request.outcome == DisplayModeOutcome.REJECTED) OpalPalette.AccentAmber else OpalPalette.TextSecondary,
        )
    }
}
