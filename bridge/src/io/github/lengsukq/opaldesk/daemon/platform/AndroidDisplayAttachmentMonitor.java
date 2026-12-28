package io.github.lengsukq.opaldesk.daemon.platform;

import android.hardware.display.DisplayManager;
import android.os.Handler;
import android.os.Looper;
import java.util.function.IntConsumer;

/** Lazy Android adapter: headless policy, recovery and unrelated power paths need no display listener. */
final class AndroidDisplayAttachmentMonitor {
    static Runnable start(AndroidServices services, IntConsumer added, IntConsumer removed) {
        DisplayManager manager = services.displayManager;
        if (manager == null) return null;
        DisplayManager.DisplayListener listener = new DisplayManager.DisplayListener() {
            @Override public void onDisplayAdded(int id) { added.accept(id); }
            @Override public void onDisplayRemoved(int id) { removed.accept(id); }
            @Override public void onDisplayChanged(int id) { }
        };
        try {
            manager.registerDisplayListener(listener, new Handler(Looper.getMainLooper()));
        } catch (RuntimeException unavailable) { return null; }
        return () -> {
            try { manager.unregisterDisplayListener(listener); }
            catch (RuntimeException detached) { /* Already stopped. */ }
        };
    }

    private AndroidDisplayAttachmentMonitor() {}
}
