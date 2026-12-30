package io.github.lengsukq.opaldesk.daemon.ipc;

import android.os.IBinder;
import android.view.Surface;
import io.github.lengsukq.opaldesk.daemon.compositor.WindowSession;
import io.github.lengsukq.opaldesk.daemon.platform.PinnedShortcutLaunchContext;
import android.os.Parcel;

/**
 * Surface/action launch capability routing and the shortcut-window entry point.
 * Catalog reads belong to the authorized foreground launcher, not the shell daemon.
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
            // The old read-only wire number is reserved; never enumerate another Home's pins.
            if (op == BridgeProtocol.PINNED_SHORTCUTS_OP_LIST) {
                if (data.dataAvail() != 0) return false;
                reply.writeString("[]");
                return true;
            }
            if (op == BridgeProtocol.PINNED_SHORTCUTS_OP_ICON) {
                data.readString();
                data.readString();
                if (data.dataAvail() != 4 || data.readInt() < 0) return false;
                reply.writeByteArray(new byte[0]);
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
