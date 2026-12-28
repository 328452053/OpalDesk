package io.github.lengsukq.opaldesk.diagnostics

/** Evidence only. System callbacks identify a transient display ID, not a monitor or a reason for disconnect. */
internal class WiredHotplugJournal(private val now: () -> Long, private val emit: (String) -> Unit) {
    private data class Seen(val width: Int, val height: Int, val hz: Float, val callbackAt: Long?) {
        fun modeText(): String = if (width > 0 && height > 0 && hz.isFinite() && hz > 0f) "${width}x${height}@${hz}" else "unknown"
    }
    private data class Removal(val id: Int, val at: Long)
    private class Budget(var window: Long = -1, var used: Int = 0, var omitted: Int = 0)

    private val pendingAdds = LinkedHashMap<Int, Long>()
    private val wired = LinkedHashMap<Int, Seen>()
    private var previousRemoval: Removal? = null
    private val addBudget = Budget()
    private val removeBudget = Budget()

    fun systemAdded(id: Int) {
        if (id <= 0) return
        pendingAdds[id] = now()
        pendingAdds.trim()
    }

    /** An empty scan is not a removal. A scan alone must not be reported as a system ADDED callback. */
    fun observeWired(id: Int, width: Int, height: Int, hz: Float) {
        if (id <= 0) return
        val callback = pendingAdds.remove(id)
        val old = wired[id]
        if (callback == null && old != null && old.width == width && old.height == height && old.hz == hz) return
        val time = now()
        val addedAt = callback?.takeIf { time - it in 0..PENDING_MS }
        val seen = Seen(width, height, hz, addedAt ?: old?.callbackAt)
        wired[id] = seen
        wired.trim()
        if (addedAt == null) return
        val omitted = permit(addBudget, time) ?: return
        val previous = previousRemoval?.takeIf { it.at <= addedAt }
        val gap = previous?.let { addedAt - it.at } ?: -1
        emit("WIRED_HOTPLUG source=DisplayManager event=ADDED id=$id observedMode=${seen.modeText()} " +
            "enumerationDelayMs=${time - addedAt} prevRemovedId=${previous?.id ?: -1} sinceRemovalMs=$gap omitted=$omitted")
    }

    fun systemRemoved(id: Int) {
        pendingAdds.remove(id)
        val seen = wired.remove(id) ?: return
        val time = now()
        previousRemoval = Removal(id, time)
        val omitted = permit(removeBudget, time) ?: return
        val duration = seen.callbackAt?.let { (time - it).coerceAtLeast(0) } ?: -1
        emit("WIRED_HOTPLUG source=DisplayManager event=REMOVED id=$id " +
            "lastObservedMode=${seen.modeText()} sinceAddMs=$duration omitted=$omitted")
    }

    private fun permit(budget: Budget, time: Long): Int? {
        val window = time / WINDOW_MS
        if (budget.window != window) {
            budget.window = window
            budget.used = 0
        }
        if (budget.used >= BURST) {
            budget.omitted = (budget.omitted + 1).coerceAtMost(1_000_000)
            return null
        }
        budget.used++
        return budget.omitted.also { budget.omitted = 0 }
    }

    private fun <T> LinkedHashMap<Int, T>.trim() {
        if (size > MAX_DISPLAYS) remove(keys.first())
    }

    private companion object {
        const val MAX_DISPLAYS = 12
        const val PENDING_MS = 5_000L
        const val WINDOW_MS = 5_000L
        const val BURST = 3
    }
}
