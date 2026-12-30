package io.github.lengsukq.opaldesk.compositor

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import io.github.lengsukq.opaldesk.BridgeClient
import io.github.lengsukq.opaldesk.CanvasFrameTarget
import io.github.lengsukq.opaldesk.DesktopRenderGrant
import io.github.lengsukq.opaldesk.DesktopSessionCoordinator
import io.github.lengsukq.opaldesk.input.WindowPresetSizing
import io.github.lengsukq.opaldesk.protocol.CompositorWindow
import io.github.lengsukq.opaldesk.protocol.WindowRect
import io.github.lengsukq.opaldesk.updateWindowFrameSync
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

@Composable
internal fun rememberDexResize(window: CompositorWindow, host: DexResizeHost?, renderer: MinimalChromeRenderScope?): DexResizeCommands? {
    if (host == null || renderer == null) return null
    val owner = DexSizeSample.from(window)?.owner ?: return null
    val grant = LocalDesktopRenderGrant.current ?: return null
    val ctx = LocalContext.current.applicationContext
    return remember(owner, renderer, grant, host) { DexResizeCommands(owner, renderer, grant, host, ctx) }
}

internal class DexResizeCommands(
    private val owner: CanvasResizeOwner, private val renderer: MinimalChromeRenderScope,
    private val grant: DesktopRenderGrant, private val host: DexResizeHost, private val ctx: Context,
) {
    private fun current(entry: DexResizeJournal.Entry) = BridgeClient.sceneFlow.value.visibleWindows.singleOrNull {
        it.windowId == owner.window && DexSizeSample.from(it)?.owner == owner
    }?.takeIf { host.entry(owner) === entry && DesktopSessionCoordinator.isCurrent(grant) && renderer.isCurrent(owner.window) && desktopProfileAvailable(ctx, it.userId) }

    /** Returns true if this renderer owns dispatch, including when a stale appearance must be ignored. */
    fun submit(window: CompositorWindow, frame: WindowRect): Boolean {
        val source = DexSizeSample.from(window) ?: return true
        val entry = host.entry(owner) ?: return true
        if (source.owner == owner && source.isCurrent(current(entry))) host.commands.launch {
            entry.queue.withLock {
                if (source.isCurrent(current(entry)) && source.frame != frame) {
                    entry.receipt = null
                    val after = apply(entry, source, frame)
                    if (host.entry(owner) === entry)
                        entry.receipt = DexSizeReceipt.confirmed(source, frame, after, after != null)
                }
            }
        }
        return true
    }

    fun actions(label: String, layout: () -> WindowPresetLayout?): List<WindowHeaderAction> {
        val entry = host.entry(owner) ?: return emptyList()
        val opened = entry.receipt ?: return emptyList()
        val current = current(entry)?.let(DexSizeSample::from) ?: return emptyList()
        if (layout()?.let { opened.restore(current, it.work) } == null) return emptyList()
        return listOf(WindowHeaderAction(label, icon = WindowMenuIcon.RESTORE) {
            host.commands.launch {
                entry.queue.withLock {
                    if (entry.receipt !== opened) return@withLock
                    val sample = current(entry)?.let(DexSizeSample::from) ?: return@withLock
                    val frame = layout()?.let { opened.restore(sample, it.work) } ?: return@withLock
                    val restored = apply(entry, sample, frame, opened.before)
                    if (restored != null && restored.sameNative(opened.before)) entry.receipt = null
                }
            }
        })
    }

    private suspend fun apply(entry: DexResizeJournal.Entry, before: DexSizeSample, frame: WindowRect, restore: DexSizeSample? = null): DexSizeSample? {
        val ok = withContext(Dispatchers.IO) {
            val spec = restore?.let { listOf(it.width, it.height, it.dpi) }.orEmpty()
            val target = CanvasFrameTarget(owner.display, owner.task, owner.unique, before.wireSource, spec)
            if (!before.isCurrent(current(entry))) return@withContext false // slot/mode/profile, task and frame may have changed in the IO queue
            val accepted = BridgeClient.updateWindowFrameSync(owner.window, frame.left, frame.top, frame.right,
                frame.bottom, WindowPresetSizing.OWNED_FLOATING, grant, canvasTarget = target)
            if (DesktopSessionCoordinator.isCurrent(grant)) BridgeClient.refreshSceneSnapshot()
            accepted
        }
        return if (ok) current(entry)?.let(DexSizeSample::from)?.takeIf { it.frame == frame } else null
    }
}
