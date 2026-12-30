package io.github.lengsukq.opaldesk.daemon.ipc;

import android.os.Binder;
import android.os.IBinder;
import android.view.Surface;
import io.github.lengsukq.opaldesk.daemon.compositor.WindowSession;
import io.github.lengsukq.opaldesk.daemon.platform.PinnedShortcutLaunchContext;
import android.os.Parcel;

/**
 * Binder dispatcher for standard Android system pinned shortcuts ({@code TX_PINNED_SHORTCUTS}
 * and {@code TX_OPEN_PINNED_SHORTCUT}). Clears calling identity around {@code LauncherApps}
 * operations so queries/icons execute as {@code com.android.shell} ({@code uid=2000}).
 */
final class PinnedShortcutTransactions {
    private PinnedShortcutTransactions() {}

    static boolean attachSurface(BridgeBinderService host, Parcel data, Parcel reply) {
        int winId = data.readInt();
        int cw = data.readInt(), ch = data.readInt(), dpi = data.readInt(), fpsX100 = data.readInt();
        Surface surf = data.readInt() != 0 ? Surface.CREATOR.createFromParcel(data) : null;
        float fps = fpsX100 > 0 ? fpsX100 / 100.0f : 60.0f;
        WindowSession ws = host.compositor.getWindowSnapshot(winId);
        IBinder callback = readShortcutCallback(data, ws);
        if (data.dataAvail() != 0) {
            if (surf != null) surf.release();
            return false;
        }
        int id = PinnedShortcutLaunchContext.withCallback(callback,
                () -> host.compositor.attachWindowSurface(winId, surf, cw, ch, dpi, fps));
        if (reply != null) reply.writeInt(id);
        return true;
    }

    static boolean performWindowAction(BridgeBinderService host, Parcel data, Parcel reply,
            WindowSession ws, int winId, int action, byte[] snapshot) {
        IBinder callback = action == BridgeProtocol.WIN_ACTION_RELOAD_APP ? readShortcutCallback(data, ws) : null;
        if (data.dataAvail() != 0) return false;
        boolean ok = PinnedShortcutLaunchContext.withCallback(callback,
                () -> host.compositor.performWindowAction(winId, action, snapshot));
        if (reply != null) reply.writeInt(ok ? 1 : 0);
        return true;
    }

    private static IBinder readShortcutCallback(Parcel data, WindowSession ws) {
        if (data.dataAvail() == 0 || ws == null || !ws.isPinnedShortcut()) return null;
        return data.readStrongBinder();
    }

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
