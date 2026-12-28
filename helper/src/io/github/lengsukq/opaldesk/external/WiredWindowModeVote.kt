package io.github.lengsukq.opaldesk.external

import android.view.Display
import android.view.Window
import io.github.lengsukq.opaldesk.input.DisplayModeOutcome
import io.github.lengsukq.opaldesk.protocol.BridgeProtocol
import java.util.WeakHashMap
import kotlin.math.abs

/** One transaction at a time per Window; late replies cannot roll back a newer selection. */
internal class WindowModeSelection {
    private var committed: ExternalDisplayPolicy.WindowRefreshVote? = null
    private var generation = 0L
    var current: ExternalDisplayPolicy.WindowRefreshVote? = null
        private set

    fun begin(id: Long, vote: ExternalDisplayPolicy.WindowRefreshVote?) {
        generation = id
        current = vote
    }

    fun finish(id: Long, outcome: Int): Boolean {
        if (id != generation) return false
        generation = 0L
        committed = when (outcome) {
            DisplayModeOutcome.PHYSICAL_CONFIRMED -> current
            DisplayModeOutcome.SETTINGS_APPLIED, DisplayModeOutcome.LOGICAL_SIZE -> null
            else -> committed
        }
        current = committed
        return true
    }
}

/** Main-thread-only votes on owned, attached wired desktop windows. No display-global or persistent setting. */
internal object WiredWindowModeVote {
    private data class Owner(val display: Display, val refresh: ExternalDisplayPolicy.WindowRefreshVote,
                             val selection: WindowModeSelection = WindowModeSelection())
    private val owners = WeakHashMap<Window, Owner>()
    private var nextId = 0L

    fun bind(window: Window, display: Display, fallback: ExternalDisplayPolicy.WindowRefreshVote): ExternalDisplayPolicy.WindowRefreshVote {
        if (display.displayId <= 0 || (display.flags and Display.FLAG_PRIVATE) != 0 ||
            WirelessDisplayHelper.queryDisplayTypeSafe(display) != ExternalDisplayPolicy.TYPE_EXTERNAL) {
            owners.remove(window)
            return fallback
        }
        // DisplayManager may return another wrapper on a mode-change callback. Anchor this vote to
        // the display of the actual window; replacing its ViewRoot must drop the old vote.
        val ownerDisplay = window.peekDecorView()?.display?.takeIf { it.displayId == display.displayId } ?: display
        val previous = owners[window]
        val owner = if (previous != null && previous.display === ownerDisplay && previous.refresh == fallback)
            previous else Owner(ownerDisplay, fallback)
        owners[window] = owner
        return owner.selection.current ?: fallback
    }

    fun begin(displayId: Int, width: Int, height: Int, fps: Float, scaling: Int): Long {
        val id = ++nextId
        if (displayId <= 0) return id
        owners.entries.toList().forEach { (window, owner) ->
            if (owner.display.displayId != displayId || !attachedTo(window, owner)) return@forEach
            val candidate = if (scaling == BridgeProtocol.ExternalScaling.NATIVE_1TO1 || width <= 0 || height <= 0)
                null else owner.display.supportedModes.asSequence()
                    .filter { (it.physicalWidth == width && it.physicalHeight == height) ||
                            (it.physicalWidth == height && it.physicalHeight == width) }
                    .filterNot(WirelessDisplayHelper::isModeSyntheticOrAnisotropy)
                    .filter { DisplayModeOutcome.supportsRequestedRate(fps, it.refreshRate) }
                    .sortedWith(compareBy<Display.Mode> { it.physicalWidth != width }
                        .thenBy { if (fps == 0f) -it.refreshRate else abs(it.refreshRate - fps) })
                    .firstOrNull()
            owner.selection.begin(id, candidate?.let { ExternalDisplayPolicy.WindowRefreshVote(it.modeId, it.refreshRate) })
            update(window, owner)
        }
        return id
    }

    fun finish(id: Long, outcome: Int) {
        owners.entries.toList().forEach { (window, owner) ->
            if (!attachedTo(window, owner)) return@forEach
            if (owner.selection.finish(id, outcome)) update(window, owner)
        }
    }

    private fun attachedTo(window: Window, owner: Owner): Boolean {
        val decor = window.peekDecorView() ?: return false
        return decor.isAttachedToWindow && owner.display.isValid && decor.display?.displayId == owner.display.displayId
    }

    private fun update(window: Window, owner: Owner) {
        val vote = owner.selection.current ?: owner.refresh
        val params = window.attributes
        if (params.preferredDisplayModeId == vote.modeId && abs(params.preferredRefreshRate - vote.refreshRate) <= 0.5f) return
        params.preferredDisplayModeId = vote.modeId
        params.preferredRefreshRate = vote.refreshRate
        window.attributes = params
    }
}
