package io.github.lengsukq.opaldesk.compositor

import android.os.SystemClock
import android.view.TextureView
import io.github.lengsukq.opaldesk.diagnostics.OpalLogStore
import io.github.lengsukq.opaldesk.protocol.CompositorWindow
import kotlinx.coroutines.delay
import java.lang.ref.WeakReference

/** Only arm after a scene size change and buffer sync. TextureView has no producer-size
 * query, so require two distinct post-sync frames on the same verified task and texture. */
internal class ResizeReadiness {
    private var identity: StageFrameIdentity? = null
    private var mount = WeakReference<Any>(null)
    private var revision = 0L
    private var last = 0L
    private var count = 0

    fun arm(token: Long, target: StageFrameIdentity?, texture: Any, baseline: Long) {
        revision = token
        identity = target
        mount = WeakReference(texture)
        last = baseline
        count = 0
    }

    fun observe(texture: Any, timestamp: Long) {
        if (count < 2 && texture === mount.get() && timestamp > last && timestamp > 0) {
            last = timestamp
            count++
        }
    }

    fun matches(window: CompositorWindow, tv: FixedBufferTextureView) =
        tv.syncedSize(window.contentWidth, window.contentHeight) && matches(window, tv.surfaceTexture)

    fun matches(window: CompositorWindow, texture: Any?) =
        texture != null && mount.get() === texture && identity != null && identity == StageFrameIdentity.active(window)

    fun ready(token: Long) = token > 0 && revision == token && identity != null && count >= 2

    suspend fun await(token: Long, timeout: Long, valid: () -> Boolean): Boolean {
        val end = SystemClock.uptimeMillis() + timeout
        if (token != revision || identity == null) {
            delay(timeout)
            return false
        }
        while (SystemClock.uptimeMillis() < end) {
            if (ready(token) && valid()) return true
            delay(8)
        }
        return false
    }
}

internal fun logResizeHandoff(tv: TextureView, currentWin: CompositorWindow, resizeBridgeGen: Long,
    cw: Int, ch: Int, currentCropTopPx: Int, first: Long, startMs: Long, framesAtStart: Long,
    framesAtSettle: Long, frames: Long) {
    val matrix = android.graphics.Matrix()
    tv.getTransform(matrix)
    val values = FloatArray(9)
    matrix.getValues(values)
    OpalLogStore.i("DisplayDiag", "resize_bridge wid=${currentWin.windowId} tid=${currentWin.taskId} display=${currentWin.displayId} " +
        "generation=$resizeBridgeGen content=${cw}x${ch}@${currentWin.contentDpi}dpi " +
        "view=${tv.width}x${tv.height} requestedBuffer=${cw}x${ch} actualProducerBuffer=unavailable " +
        "transformScale=${values[0]},${values[4]} transformTranslate=${values[2]},${values[5]} cropPx=$currentCropTopPx " +
        "framesDuringSettle=${framesAtSettle - framesAtStart} framesAfterSettle=${frames - framesAtSettle} " +
        "firstCallbackMs=${if (first > 0L) first - startMs else -1L} totalMs=${SystemClock.uptimeMillis() - startMs}")
}
