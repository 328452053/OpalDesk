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
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

@Composable
internal fun rememberDexResize(window: CompositorWindow, mode: WorkspaceMode, renderer: MinimalChromeRenderScope?): DexResizeCommands? {
    if (mode != WorkspaceMode.DESKTOP || renderer == null) return null
    val owner = DexSizeSample.from(window)?.owner ?: return null
    val grant = LocalDesktopRenderGrant.current ?: return null
    val scope = rememberDesktopCommandScope()
    val ctx = LocalContext.current.applicationContext
    return remember(owner, renderer, grant) { DexResizeCommands(owner, renderer, grant, scope, ctx) }
}

internal class DexResizeCommands(
    private val owner: CanvasResizeOwner, private val renderer: MinimalChromeRenderScope,
    private val grant: DesktopRenderGrant, private val scope: CoroutineScope, private val ctx: Context,
) {
    private val queue = Mutex()
    private var receipt: DexSizeReceipt? = null

    private fun current() = BridgeClient.sceneFlow.value.visibleWindows.singleOrNull {
        it.windowId == owner.window && DexSizeSample.from(it)?.owner == owner
    }?.takeIf { DesktopSessionCoordinator.isCurrent(grant) && renderer.isCurrent(owner.window) && desktopProfileAvailable(ctx, it.userId) }

    /** Returns true if this renderer owns dispatch, including when a stale appearance must be ignored. */
    fun submit(window: CompositorWindow, frame: WindowRect): Boolean {
        val source = DexSizeSample.from(window) ?: return true
        if (source.owner == owner && source.isCurrent(current())) scope.launch {
            queue.withLock {
                if (source.isCurrent(current()) && source.frame != frame) {
                    receipt = null
                    val after = apply(source, frame)
                    receipt = DexSizeReceipt.confirmed(source, frame, after, after != null)
                }
            }
        }
        return true
    }

    fun actions(label: String, layout: () -> WindowPresetLayout?): List<WindowHeaderAction> {
        val opened = receipt ?: return emptyList()
        val current = current()?.let(DexSizeSample::from) ?: return emptyList()
        if (layout()?.let { opened.restore(current, it.work) } == null) return emptyList()
        return listOf(WindowHeaderAction(label, icon = WindowMenuIcon.RESTORE) {
            scope.launch {
                queue.withLock {
                    if (receipt !== opened) return@withLock
                    val sample = current()?.let(DexSizeSample::from) ?: return@withLock
                    val frame = layout()?.let { opened.restore(sample, it.work) } ?: return@withLock
                    val restored = apply(sample, frame, opened.before)
                    if (restored != null && restored.sameNative(opened.before)) receipt = null
                }
            }
        })
    }

    private suspend fun apply(before: DexSizeSample, frame: WindowRect, restore: DexSizeSample? = null): DexSizeSample? {
        val ok = withContext(Dispatchers.IO) {
            val spec = restore?.let { listOf(it.width, it.height, it.dpi) }.orEmpty()
            val target = CanvasFrameTarget(owner.display, owner.task, owner.unique, before.wireSource, spec)
            if (!before.isCurrent(current())) return@withContext false // slot/mode/profile, task and frame may have changed in the IO queue
            val accepted = BridgeClient.updateWindowFrameSync(owner.window, frame.left, frame.top, frame.right,
                frame.bottom, WindowPresetSizing.OWNED_FLOATING, grant, canvasTarget = target)
            if (DesktopSessionCoordinator.isCurrent(grant)) BridgeClient.refreshSceneSnapshot()
            accepted
        }
        return if (ok) current()?.let(DexSizeSample::from)?.takeIf { it.frame == frame } else null
    }
}
