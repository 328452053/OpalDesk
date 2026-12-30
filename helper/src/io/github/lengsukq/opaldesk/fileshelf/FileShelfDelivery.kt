package io.github.lengsukq.opaldesk.fileshelf

import android.app.ActivityOptions
import android.app.ActivityManager
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.os.Process
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import io.github.lengsukq.opaldesk.BridgeClient
import io.github.lengsukq.opaldesk.DesktopSessionCoordinator
import io.github.lengsukq.opaldesk.WorkspaceReplay
import io.github.lengsukq.opaldesk.protocol.CompositorWindow

internal object FileShelfDelivery {
    enum class Result { REQUESTED, TARGET_CHANGED, NOT_ALLOWED, UNAVAILABLE, UNVERIFIED }

    fun isEligible(window: CompositorWindow): Boolean =
        FileShelfRecipientPolicy.eligible(window, Process.myUid() / 100000)

    fun isVerifiedTarget(window: CompositorWindow): Boolean =
        isEligible(window) && window.taskVerified && window.displayUniqueId.isNotBlank()

    private fun intent(items: List<ShelfFile>): Intent? {
        if (items.isNotEmpty() && items.all { it.text != null }) {
            val text = items.joinToString("\n") { requireNotNull(it.text) }
            if (text.length > 65536) return null
            return Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        if (items.isEmpty() || items.any { it.uri.scheme != "content" }) return null
        val uris = items.map { it.uri }
        return Intent(if (uris.size == 1) Intent.ACTION_SEND else Intent.ACTION_SEND_MULTIPLE).apply {
            type = FileShelfPolicy.shareMime(items.map { it.mime })
            if (uris.size == 1) putExtra(Intent.EXTRA_STREAM, uris.single())
            else putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(uris))
            clipData = ClipData.newRawUri(items.first().name, uris.first()).apply {
                uris.drop(1).forEach { addItem(ClipData.Item(it)) }
            }
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    }

    fun share(ctx: Context, items: List<ShelfFile>): Boolean {
        val request = intent(items) ?: return false
        return runCatching {
            ctx.startActivity(Intent.createChooser(request, null).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            true
        }.getOrDefault(false)
    }

    /** Verify the live identity again; never silently redirect a targeted drop to another display. */
    suspend fun readable(ctx: Context, items: List<ShelfFile>): Boolean = withContext(Dispatchers.IO) {
        items.isNotEmpty() && items.all { item ->
            item.text != null || runCatching { ctx.contentResolver.openFileDescriptor(item.uri, "r")?.use { true } ?: false }
                .getOrDefault(false)
        }
    }

    suspend fun shareTo(ctx: Context, target: CompositorWindow, items: List<ShelfFile>,
        requireVerifiedTarget: Boolean = false, stillRequested: () -> Boolean = { true }): Result {
        val grant = if (requireVerifiedTarget) DesktopSessionCoordinator.commandGrant() ?: return Result.TARGET_CHANGED else null
        val userId = Process.myUid() / 100000
        val opening = BridgeClient.sceneFlow.value
        fun sameTarget(live: CompositorWindow) =
            FileShelfRecipientPolicy.matches(live, target, userId, requireVerifiedTarget)
        fun current() = stillRequested() && BridgeClient.statusFlow.value.connected &&
            (grant == null || DesktopSessionCoordinator.isCurrent(grant))
        suspend fun snapshot() = withContext(Dispatchers.IO) {
            if (grant != null) WorkspaceReplay.fresh(grant, opening.canvasWidth, opening.canvasHeight)
            else BridgeClient.refreshSceneSnapshot()
        }
        if (!current()) return Result.TARGET_CHANGED
        withContext(Dispatchers.IO) { BridgeClient.holdResourceReclaim(20_000) }
        if (!readable(ctx, items)) return Result.UNAVAILABLE
        val live = snapshot()?.windows?.firstOrNull { it.windowId == target.windowId }
            ?: return Result.TARGET_CHANGED
        if (!current() || !sameTarget(live)) return Result.TARGET_CHANGED
        val request = intent(items)?.setPackage(live.pkg) ?: return Result.UNAVAILABLE
        val allowed = runCatching {
            val manager = ctx.getSystemService(ActivityManager::class.java) ?: return Result.NOT_ALLOWED
            manager.isActivityStartAllowedOnDisplay(ctx, live.displayId, request)
        }.getOrDefault(false)
        if (!allowed) return Result.NOT_ALLOWED
        // The permission query and file readability check may take time. Explicit selection
        // requires another fresh, owner-bound snapshot at the last possible point.
        if (requireVerifiedTarget && snapshot()?.windows?.any(::sameTarget) != true) return Result.TARGET_CHANGED
        if (!current() || BridgeClient.sceneFlow.value.windows.none(::sameTarget)) return Result.TARGET_CHANGED
        val dispatched = runCatching {
            ctx.startActivity(request, ActivityOptions.makeBasic().setLaunchDisplayId(live.displayId).toBundle())
            true
        }.getOrDefault(false)
        if (!dispatched) return Result.NOT_ALLOWED
        val after = snapshot()
        return if (BridgeClient.statusFlow.value.connected && after?.windows?.any(::sameTarget) == true)
            Result.REQUESTED else Result.UNVERIFIED
    }
}

/** Pure recipient predicate for tests and both dispatch paths. Legacy drops keep their prior policy. */
internal object FileShelfRecipientPolicy {
    fun eligible(window: CompositorWindow, userId: Int): Boolean = window.isLive && !window.isMinimized &&
        window.displayId > 0 && window.taskId > 0 && window.userId == userId

    fun matches(live: CompositorWindow, target: CompositorWindow, userId: Int, requireVerified: Boolean): Boolean =
        eligible(live, userId) && FileShelfDropGuard.sameWindow(live, target) &&
            (!requireVerified || live.taskVerified && target.taskVerified && live.displayUniqueId.isNotBlank() &&
                live.appKey == target.appKey)
}
