package io.github.lengsukq.opaldesk.daemon.ipc;

import android.os.Binder;
import android.os.Parcel;

/**
 * Binder dispatcher for standard Android system pinned shortcuts ({@code TX_PINNED_SHORTCUTS}
 * and {@code TX_OPEN_PINNED_SHORTCUT}). Clears calling identity around {@code LauncherApps}
 * operations so queries/icons execute as {@code com.android.shell} ({@code uid=2000}).
 */
final class PinnedShortcutTransactions {
    private PinnedShortcutTransactions() {}

    static boolean dispatch(BridgeBinderService host, int code, Parcel data, Parcel reply) {
        if (code == BridgeProtocol.TX_PINNED_SHORTCUTS) {
            if (reply == null || data.dataAvail() < 4) return false;
            int op = data.readInt();
            if (op == BridgeProtocol.PINNED_SHORTCUTS_OP_LIST) {
                if (data.dataAvail() != 0) return false;
                long identity = Binder.clearCallingIdentity();
                try {
                    String json = (host.services != null) ? host.services.queryPinnedShortcutsJson() : "[]";
                    reply.writeString(json != null ? json : "[]");
                } finally {
                    Binder.restoreCallingIdentity(identity);
                }
                return true;
            }
            if (op == BridgeProtocol.PINNED_SHORTCUTS_OP_ICON) {
                String pkg = data.readString();
                String shortcutId = data.readString();
                if (data.dataAvail() != 4) return false;
                int userId = data.readInt();
                if (userId < 0) return false;
                long identity = Binder.clearCallingIdentity();
                try {
                    byte[] png = (host.services != null)
                            ? host.services.loadPinnedShortcutIconPng(pkg, shortcutId, userId)
                            : null;
                    reply.writeByteArray(png != null ? png : new byte[0]);
                } finally {
                    Binder.restoreCallingIdentity(identity);
                }
                return true;
            }
            return false;
        }
        if (code == BridgeProtocol.TX_OPEN_PINNED_SHORTCUT) {
            String pkg = data.readString();
            String shortcutId = data.readString();
            String label = data.readString();
            if (data.dataAvail() != 20) return false;
            int left = data.readInt();
            int top = data.readInt();
            int right = data.readInt();
            int bottom = data.readInt();
            int userId = data.readInt();
            if (userId < 0) return false;
            int winId = host.compositor.openPinnedShortcutWindow(
                    pkg, shortcutId, label, userId, left, top, right, bottom);
            if (reply != null) reply.writeInt(winId);
            return true;
        }
        return false;
    }
}
