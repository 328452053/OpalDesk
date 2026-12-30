package io.github.lengsukq.opaldesk.compositor

import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import io.github.lengsukq.opaldesk.protocol.CompositorWindow
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.sync.Mutex

/** Session-owned, memory-only receipts. A caption may be removed and rebuilt during native surface resize. */
internal class DexResizeJournal {
    data class Session(val binding: WorkspaceBinding, val modeRevision: Long)
    class Entry {
        val queue = Mutex()
        var receipt: DexSizeReceipt? = null
    }

    private var session: Session? = null
    private var present: Set<CanvasResizeOwner> = emptySet()
    private val entries = mutableMapOf<CanvasResizeOwner, Entry>()

    @Synchronized fun sync(next: Session?, owners: Set<CanvasResizeOwner>) {
        if (next == null || next != session) entries.clear()
        else if (present != owners) entries.keys.retainAll(owners)
        session = next
        present = if (next == null) emptySet() else owners
    }

    @Synchronized fun entry(expected: Session, owner: CanvasResizeOwner): Entry? =
        if (session == expected && owner in present) entries.getOrPut(owner) { Entry() } else null

    companion object {
        // A Surface confirmation can temporarily lapse. Keep the same live lease but never expose
        // its receipt until DexSizeSample.from and Android's current profile both pass again.
        fun visibleOwners(windows: List<CompositorWindow>, unlocked: Set<Int>): Set<CanvasResizeOwner> =
            windows.mapNotNullTo(mutableSetOf()) { w ->
                if (!w.isLive || w.userId != 0 && w.userId !in unlocked || w.taskId <= 0 || w.displayId <= 0 || w.displayUniqueId.isBlank()) null
                else CanvasResizeOwner(WorkspaceSnapshotPolicy.key(w), w.windowId, w.taskId, w.displayId, w.displayUniqueId)
            }
    }
}

internal class DexResizeHost(private val journal: DexResizeJournal, private val session: DexResizeJournal.Session,
    val commands: CoroutineScope) {
    fun entry(owner: CanvasResizeOwner) = journal.entry(session, owner)
}

@Composable
internal fun rememberDexResizeHost(ui: WorkspaceUiState, windows: List<CompositorWindow>, connected: Boolean, commands: CoroutineScope): DexResizeHost? {
    val grant = LocalDesktopRenderGrant.current
    val binding = ui.memory.binding?.takeIf { connected && ui.workMode == WorkspaceMode.DESKTOP && it.grant == grant }
    val epoch = binding?.let { DexResizeJournal.Session(it, ui.workspaceModeRevision) }
    val candidates = remember(binding, windows) { if (binding == null) emptySet() else windows.mapNotNullTo(mutableSetOf()) { it.userId.takeIf { id -> id > 0 } } }
    val unlocked = visibleDesktopProfiles(LocalContext.current, candidates)
    val owners = remember(binding, windows, unlocked) { if (binding == null) emptySet() else DexResizeJournal.visibleOwners(windows, unlocked) }
    SideEffect { ui.dexSizes.sync(epoch, owners) }
    return remember(ui, epoch, commands) { epoch?.let { DexResizeHost(ui.dexSizes, it, commands) } }
}
