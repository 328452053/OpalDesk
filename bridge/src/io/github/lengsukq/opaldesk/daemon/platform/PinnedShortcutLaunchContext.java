package io.github.lengsukq.opaldesk.daemon.platform;

import android.os.Binder;
import android.os.IBinder;
import android.os.Parcel;
import android.os.RemoteException;
import java.util.function.Supplier;

/** Temporarily carries the foreground launcher's one-shot capability for this Binder call only. */
public final class PinnedShortcutLaunchContext {
    private static final String DESCRIPTOR = "io.github.lengsukq.opaldesk.PinnedShortcutLaunch";
    private static final ThreadLocal<IBinder> CURRENT = new ThreadLocal<>();
    private PinnedShortcutLaunchContext() {}

    public static <T> T withCallback(IBinder callback, Supplier<T> operation) {
        if (callback == null) CURRENT.remove();
        else CURRENT.set(callback);
        try {
            return operation.get();
        } finally {
            CURRENT.remove();
        }
    }

    public static boolean available() {
        IBinder callback = CURRENT.get();
        return callback != null && callback.isBinderAlive();
    }

    static boolean launch(String pkg, String shortcutId, int userId, int displayId) {
        IBinder callback = CURRENT.get();
        CURRENT.remove();
        if (callback == null || !callback.isBinderAlive()) return false;
        Parcel request = Parcel.obtain();
        Parcel response = Parcel.obtain();
        long identity = Binder.clearCallingIdentity();
        try {
            request.writeInterfaceToken(DESCRIPTOR);
            request.writeString(pkg);
            request.writeString(shortcutId);
            request.writeInt(userId);
            request.writeInt(displayId);
            return callback.transact(IBinder.FIRST_CALL_TRANSACTION, request, response, 0)
                    && response.dataAvail() == 4 && response.readInt() == 1;
        } catch (RemoteException | RuntimeException failure) {
            System.err.println("OPALDESK_SHORTCUT_FOREGROUND_CALLBACK_FAILED");
            return false;
        } finally {
            Binder.restoreCallingIdentity(identity);
            request.recycle();
            response.recycle();
        }
    }
}
