package io.github.lengsukq.opaldesk.daemon.platform;

import android.graphics.Point;
import android.hardware.display.DisplayManager;
import android.os.Handler;
import android.os.Looper;
import android.view.Display;
import io.github.lengsukq.opaldesk.input.DisplayModeOutcome;
import io.github.lengsukq.opaldesk.daemon.geometry.DisplayGeometryUtil;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

/** Owns manual logical previews independently of Activities, slots and connection callbacks. */
final class ExternalModeSession {
    static final int PARTIAL_PREVIEW = -1; // daemon-internal: never reported as success on the wire
    private final AndroidDisplayPowerHelper host;
    private final DisplayConnectionEpoch epoch = new DisplayConnectionEpoch();
    private boolean watching, stopped;
    private final DisplayManager.DisplayListener events = new DisplayManager.DisplayListener() {
        public void onDisplayAdded(int id) { epoch.invalidate(id); }
        public void onDisplayRemoved(int id) {
            epoch.invalidate(id);
            // Only forget bookkeeping for a port Android removed; never reset the new owner by numeric ID.
            if (id > 0) {
                host.overrideJournal.markSize(id, false);
                host.overrideJournal.markScaling(id, false);
                host.overrideJournal.markPreferredMode(id, false);
            }
        }
        public void onDisplayChanged(int id) { }
    };
    private final Map<Integer, Preview> pending = new HashMap<>();
    private final ScheduledExecutorService clock = Executors.newSingleThreadScheduledExecutor(runnable -> {
        Thread thread = new Thread(runnable, "OpalModePreview"); thread.setDaemon(true); return thread;
    });

    ExternalModeSession(AndroidDisplayPowerHelper host) { this.host = host; }

    String identity(int id) {
        if (id <= 0 || host.services.displayManager == null) return null;
        synchronized (epoch) {
            if (stopped) return null;
            if (!watching) {
                try {
                    host.services.displayManager.registerDisplayListener(events, new Handler(Looper.getMainLooper()));
                    watching = true;
                } catch (RuntimeException unavailable) { return null; }
            }
            return epoch.token(id, host.services.getDisplayUniqueId(id));
        }
    }

    synchronized void shutdown() {
        // Settle our previews while connection checks still work. A mismatch means global cleanup
        // must not use this trial's old numeric ID to reset someone else's viewport.
        for (Integer id : new java.util.ArrayList<>(pending.keySet())) {
            if (!finish(id, pending.get(id).ticket, false)) {
                host.overrideJournal.markSize(id, false);
                host.overrideJournal.markScaling(id, false);
            }
        }
        synchronized (epoch) {
            stopped = true;
            if (watching) {
                try { host.services.displayManager.unregisterDisplayListener(events); }
                catch (RuntimeException alreadyDetached) { /* No more mode requests on shutdown. */ }
            }
            watching = false;
        }
        pending.clear();
        clock.shutdownNow();
    }

    synchronized int apply(int id, int w, int h, float hz, int scale, String expected, long ticket, boolean physicalOnly) {
        if (id <= 0 || (expected != null && !expected.equals(identity(id)))) return DisplayModeOutcome.REJECTED;
        Preview old = pending.get(id);
        if (old != null) {
            if (ticket == 0 && w > 0 && h > 0) return DisplayModeOutcome.UNCONFIRMED; // Don't let an automatic slot replay cancel a trial.
            finish(id, old.ticket, false);
        }
        Preview preview = ticket > 0 && !physicalOnly && expected != null ? Preview.capture(host, id, expected, ticket, w, h) : null;
        int result = ExternalDisplayModes.setExternalDisplayMode(host, id, w, h, hz, scale,
                physicalOnly, ticket > 0, preview != null, expected);
        if (result == PARTIAL_PREVIEW) {
            if (preview != null && expected.equals(identity(id))) preview.finish(host, id, false);
            return DisplayModeOutcome.REJECTED;
        }
        if (preview != null && result == DisplayModeOutcome.LOGICAL_SIZE && expected.equals(identity(id))) {
            pending.put(id, preview);
            clock.schedule(() -> finish(id, ticket, false), DisplayModeOutcome.PREVIEW_SECONDS, TimeUnit.SECONDS);
        }
        return result;
    }

    static int finishNativeSize(boolean size, boolean scaling, boolean scalingRequired, boolean preview) {
        if (!size) return DisplayModeOutcome.REJECTED;
        return scaling || !scalingRequired ? DisplayModeOutcome.LOGICAL_SIZE
                : (preview ? PARTIAL_PREVIEW : DisplayModeOutcome.REJECTED);
    }

    synchronized boolean setRefresh(int id, float hz) {
        return !pending.containsKey(id) && ExternalDisplayModes.setExternalDisplayRefreshRate(host, id, hz);
    }

    synchronized boolean finish(int id, long ticket, boolean keep) {
        Preview preview = pending.get(id);
        if (preview == null || preview.ticket != ticket) return false;
        pending.remove(id);
        if (!preview.identity.equals(identity(id))) return false;
        boolean ok = preview.finish(host, id, keep);
        System.out.println("OPALDESK_EXT_LOGICAL_PREVIEW id=" + id + " action=" + (keep ? "keep" : "revert") + " ok=" + ok);
        return ok;
    }

    private static final class Preview {
        final long ticket;
        final String identity;
        final Point previous, nativeSize, applied;
        final boolean previousScaleDisabled, sizeOwned, scaleOwned;

        Preview(long ticket, String identity, Point previous, Point nativeSize, Point applied,
                boolean previousScaleDisabled, boolean sizeOwned, boolean scaleOwned) {
            this.ticket = ticket; this.identity = identity; this.previous = previous; this.nativeSize = nativeSize;
            this.applied = applied; this.previousScaleDisabled = previousScaleDisabled;
            this.sizeOwned = sizeOwned; this.scaleOwned = scaleOwned;
        }

        static Preview capture(AndroidDisplayPowerHelper host, int id, String key, long ticket, int w, int h) {
            Point base = readSize(host, id, "getBaseDisplaySize"), initial = readSize(host, id, "getInitialDisplaySize");
            Boolean disabled = readScaling(host, id);
            int[] aligned = DisplayGeometryUtil.alignExternalForcedSize(w, h);
            if (base == null || initial == null || disabled == null || aligned == null) return null;
            return new Preview(ticket, key, base, initial, new Point(aligned[0], aligned[1]), disabled,
                    host.overrideJournal.hasSizeOverride(id), host.overrideJournal.hasScalingOverride(id));
        }

        boolean finish(AndroidDisplayPowerHelper host, int id, boolean keep) {
            // Do not reset a newer or independently changed viewport, or read from the primary display.
            if (!host.overrideJournal.hasSizeOverride(id) || !applied.equals(readSize(host, id, "getBaseDisplaySize"))) return false;
            if (keep) return true;
            boolean ok = previous.equals(nativeSize) && !sizeOwned ? host.clearForcedExternalDisplaySize(id)
                    : host.setForcedExternalDisplaySize(id, previous.x, previous.y);
            if (ok) host.overrideJournal.markSize(id, sizeOwned);
            Boolean nowDisabled = readScaling(host, id);
            if (nowDisabled != null && nowDisabled != previousScaleDisabled && host.overrideJournal.hasScalingOverride(id) != scaleOwned) {
                boolean restored = host.setForcedExternalDisplayScalingMode(id, previousScaleDisabled ? 1 : 0);
                if (restored) host.overrideJournal.markScaling(id, scaleOwned);
                ok &= restored;
            }
            return ok;
        }

        private static Point readSize(AndroidDisplayPowerHelper host, int id, String name) {
            try {
                Object wm = host.services.iWindowManager;
                if (wm == null || id <= 0) return null;
                Point point = new Point();
                wm.getClass().getMethod(name, int.class, Point.class).invoke(wm, id, point);
                return point.x > 0 && point.y > 0 ? point : null;
            } catch (ReflectiveOperationException | RuntimeException unavailable) { return null; }
        }

        private static Boolean readScaling(AndroidDisplayPowerHelper host, int id) {
            try {
                Display display = host.services.displayManager.getDisplay(id);
                if (display == null || !display.isValid()) return null;
                int disabled = Display.class.getField("FLAG_SCALING_DISABLED").getInt(null);
                return (display.getFlags() & disabled) != 0;
            } catch (ReflectiveOperationException | RuntimeException unavailable) { return null; }
        }
    }
}
