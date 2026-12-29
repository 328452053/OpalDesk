package io.github.lengsukq.opaldesk

import android.os.SystemClock
import android.view.Display
import io.github.lengsukq.opaldesk.external.ExternalDisplayPolicy
import io.github.lengsukq.opaldesk.external.WirelessDisplayHelper
import io.github.lengsukq.opaldesk.diagnostics.OpalLogStore
import io.github.lengsukq.opaldesk.diagnostics.WiredHotplugJournal
import io.github.lengsukq.opaldesk.external.ExternalTrackpadBridge

internal fun createWiredHotplugJournal() = WiredHotplugJournal(SystemClock::elapsedRealtime) { event ->
    val session = ExternalTrackpadBridge.sessionFlow.value
    OpalLogStore.i("DisplayDiag", "$event sessionAtObservation=${session.mode}:${session.displayId}")
}

internal fun BridgeService.rememberWiredMode(id: Int, mode: Display.Mode?) {
    // No logical size, curated mode or 60 Hz fallback: the attachment must reflect raw Display.mode.
    wiredHotplug.observeWired(id, mode?.physicalWidth ?: 0, mode?.physicalHeight ?: 0, mode?.refreshRate ?: 0f)
}

/** A rapid disconnect can precede the normal debounced scan. Only positively identified physical devices enter here. */
internal fun BridgeService.recordDisplayManagerAdd(id: Int, display: Display?) {
    wiredHotplug.systemAdded(id)
    val physical = runCatching {
        display?.takeIf {
            it.isValid && (it.flags and Display.FLAG_PRIVATE) == 0 && id != BridgeClient.remoteStatusFlow.value.desktopDisplayId &&
                WirelessDisplayHelper.queryDisplayTypeSafe(it) == ExternalDisplayPolicy.TYPE_EXTERNAL
        }
    }.getOrNull() ?: return
    rememberWiredMode(id, runCatching { physical.mode }.getOrNull())
}
