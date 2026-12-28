package io.github.lengsukq.opaldesk.external

import io.github.lengsukq.opaldesk.prefs.ProfileStoreState

/** A profile revision and its resolution settings, not transient display geometry or a label. */
internal data class SlotModeVersion(
    val slotId: Int,
    val revision: Long,
    val autoCustom: Boolean,
    val customWidth: Int?,
    val customHeight: Int?,
    val customFps: Int?,
    val native1To1: Boolean,
) {
    companion object {
        fun from(state: ProfileStoreState): SlotModeVersion {
            val slot = state.workingConfig
            return SlotModeVersion(slot.id, state.loadRevision, slot.autoCustomResolutionEnabled,
                slot.customResolution?.width, slot.customResolution?.height, slot.customResolution?.fps,
                slot.externalNative1To1)
        }
    }
}

internal data class OutputModeTarget(val width: Int, val height: Int, val fps: Float, val scalingMode: Int)

/**
 * A physical connection may emit arbitrarily many route/change callbacks without disconnecting.
 * Admit each automatic target at most once until a new profile version or attachment is observed.
 * A deliberate manual selection always takes precedence over replay of the current slot.
 *
 * Failed and pending requests are both remembered. A stale completion cannot grant another
 * request or contaminate a later attachment. No timeout or success flag can unlock a replay loop.
 */
internal class SlotModeReplayGate {
    class Ticket internal constructor(val displayId: Int, val generation: Long, val request: Long)
    private class Attachment(val generation: Long) {
        var slot: SlotModeVersion? = null
        var manual = false
        val attempted = HashSet<OutputModeTarget>()
        var latestRequest = 0L
    }
    private val attachments = HashMap<Int, Attachment>()
    private var next = 0L

    @Synchronized
    fun begin(displayId: Int, version: SlotModeVersion, target: OutputModeTarget, automatic: Boolean): Ticket? {
        require(displayId > 0)
        val attached = attachments.getOrPut(displayId) { Attachment(++next) }
        if (attached.slot != version) {
            attached.slot = version
            attached.attempted.clear()
            attached.manual = false
        }
        if (automatic && (attached.manual || !attached.attempted.add(target))) return null
        if (!automatic) attached.manual = true
        attached.latestRequest = ++next
        return Ticket(displayId, attached.generation, attached.latestRequest)
    }

    @Synchronized
    fun current(ticket: Ticket): Boolean = attachments[ticket.displayId]?.let {
        it.generation == ticket.generation && it.latestRequest == ticket.request
    } == true

    @Synchronized
    fun invalidate(displayId: Int) { attachments.remove(displayId) }
}
