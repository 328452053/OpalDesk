package io.github.lengsukq.opaldesk

import android.os.IBinder
import android.os.Binder
import android.os.Parcel
import android.app.ActivityOptions
import android.app.ActivityManager
import android.content.pm.LauncherApps
import android.hardware.display.DisplayManager
import io.github.lengsukq.opaldesk.compositor.findOwnedPinnedShortcut
import java.util.concurrent.atomic.AtomicBoolean
import io.github.lengsukq.opaldesk.diagnostics.OpalLogStore
import io.github.lengsukq.opaldesk.l10n.packString
import io.github.lengsukq.opaldesk.protocol.BridgeProtocol
import io.github.lengsukq.opaldesk.protocol.DaemonStatus

@Volatile private var shortcutVerifiedDaemon: IBinder? = null

internal fun rememberPinnedShortcutDaemon(svc: IBinder, status: DaemonStatus) {
    shortcutVerifiedDaemon = svc.takeIf { status.supportsPinnedShortcuts }
}

private fun BridgeClient.pinnedShortcutWireAllowed(svc: IBinder): Boolean =
    svc === shortcutVerifiedDaemon && svc === currentBinderIdentity() && statusFlow.value.supportsPinnedShortcuts

internal fun BridgeClient.notifyPinnedShortcutLaunchFailed() {
    val ctx = appContext ?: return
    android.os.Handler(android.os.Looper.getMainLooper()).post {
        android.widget.Toast.makeText(ctx,
            ctx.packString(R.string.pin_shortcut_launch_failed), android.widget.Toast.LENGTH_LONG).show()
    }
}
internal fun BridgeClient.fetchPinnedShortcutsJsonImpl(): String {
    val svc = getService()?.takeIf { pinnedShortcutWireAllowed(it) } ?: return "[]"
    return transact(
        svc,
        BridgeProtocol.Tx.PINNED_SHORTCUTS,
        oneway = false,
        writeArgs = { d -> d.writeInt(BridgeProtocol.PinnedShortcutsOp.LIST) },
    ) { reply ->
        reply.readString().orEmpty()
    }?.takeIf { it.isNotBlank() } ?: "[]"
}

internal fun BridgeClient.fetchPinnedShortcutIconPngImpl(
    pkg: String,
    shortcutId: String,
    userId: Int,
): ByteArray? {
    if (userId < 0) return null
    val svc = getService()?.takeIf { pinnedShortcutWireAllowed(it) } ?: return null
    return transact(
        svc,
        BridgeProtocol.Tx.PINNED_SHORTCUTS,
        oneway = false,
        writeArgs = { d ->
            d.writeInt(BridgeProtocol.PinnedShortcutsOp.ICON)
            d.writeString(pkg)
            d.writeString(shortcutId)
            d.writeInt(userId)
        },
    ) { reply ->
        reply.createByteArray()
    }?.takeIf { it.isNotEmpty() }
}

internal fun BridgeClient.openPinnedShortcutImpl(
    pkg: String,
    shortcutId: String,
    label: String,
    left: Int,
    top: Int,
    right: Int,
    bottom: Int,
    userId: Int,
    grant: DesktopRenderGrant? = DesktopSessionCoordinator.commandGrant(),
    idle: IdleMaintenance? = null,
): Int {
    if (userId < 0) return -1
    val safeUserId = userId
    val svc = grant?.takeIf { DesktopSessionCoordinator.isCurrent(it) }?.daemon ?: idle?.service() ?: run {
        OpalLogStore.w("IPC", "openPinnedShortcut($pkg, u=$safeUserId) aborted: daemon not connected")
        return -1
    }
    if (!pinnedShortcutWireAllowed(svc) || appContext?.let {
            findOwnedPinnedShortcut(it, pkg, shortcutId, userId)
        } == null) return -1
    val winId = transact(
        svc,
        BridgeProtocol.Tx.OPEN_PINNED_SHORTCUT,
        oneway = false,
        writeArgs = { d ->
            d.writeDesktopGrant(grant)
            d.writeString(pkg)
            d.writeString(shortcutId)
            d.writeString(label)
            d.writeInt(left)
            d.writeInt(top)
            d.writeInt(right)
            d.writeInt(bottom)
            d.writeInt(safeUserId)
        },
    ) { it.readInt() } ?: -1
    if (winId > 0) {
        OpalLogStore.i("Window", "openPinnedShortcut($pkg, u=$safeUserId) -> wid=$winId")
        scheduleWindowLifecycleLogSync(delaysMs = longArrayOf(400L), minIntervalMs = 2000L)
    } else {
        OpalLogStore.w("Window", "openPinnedShortcut($pkg, u=$safeUserId) failed (wid=$winId)")
    }
    return winId
}


internal fun BridgeClient.pinnedShortcutLaunchCallback(windowId: Int, grant: DesktopRenderGrant): IBinder? {
    if (!pinnedShortcutWireAllowed(grant.daemon) || !DesktopSessionCoordinator.isCurrent(grant)) return null
    val window = sceneFlow.value.windows.firstOrNull { it.windowId == windowId && it.isPinnedShortcut } ?: return null
    val ctx = appContext ?: return null
    val info = findOwnedPinnedShortcut(ctx, window.pkg, window.shortcutId, window.userId) ?: return null
    val used = AtomicBoolean(false)
    return object : Binder() {
        override fun onTransact(code: Int, data: Parcel, reply: Parcel?, flags: Int): Boolean {
            if (code != FIRST_CALL_TRANSACTION || reply == null || Binder.getCallingUid() != 2000 ||
                !used.compareAndSet(false, true)) return false
            data.enforceInterface("io.github.lengsukq.opaldesk.PinnedShortcutLaunch")
            val pkg = data.readString()
            val id = data.readString()
            val user = data.readInt()
            val displayId = data.readInt()
            if (data.dataAvail() != 0 || pkg != window.pkg || id != window.shortcutId ||
                user != window.userId || displayId <= 0 || !DesktopSessionCoordinator.isCurrent(grant)) return false
            val identity = Binder.clearCallingIdentity()
            try {
                val launcher = ctx.getSystemService(LauncherApps::class.java) ?: return false
                val display = ctx.getSystemService(DisplayManager::class.java)?.getDisplay(displayId) ?: return false
                val process = ActivityManager.RunningAppProcessInfo().also { ActivityManager.getMyMemoryState(it) }
                if (!display.isValid || display.name != "OpalWin-$windowId" ||
                    process.importance != ActivityManager.RunningAppProcessInfo.IMPORTANCE_FOREGROUND ||
                    findOwnedPinnedShortcut(ctx, window.pkg, window.shortcutId, window.userId) == null) return false
                launcher.startShortcut(window.pkg, window.shortcutId, null,
                    ActivityOptions.makeBasic().setLaunchDisplayId(displayId).toBundle(), info.userHandle)
                reply.writeInt(1)
                return true
            } catch (failure: RuntimeException) {
                OpalLogStore.w("Window", "Pinned shortcut launch denied by Android: ${failure.javaClass.simpleName}")
                return false
            } finally {
                Binder.restoreCallingIdentity(identity)
            }
        }
    }
}
