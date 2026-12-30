package io.github.lengsukq.opaldesk

import android.os.IBinder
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
    if (!pinnedShortcutWireAllowed(svc)) return -1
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
