package io.github.lengsukq.opaldesk.daemon.platform;

import android.view.Display;
import java.lang.reflect.Method;
import java.util.Objects;

/** Only undo a timed-out preference when both the old value and ownership of the new value are known. */
final class PreviousModePreference {
    private final boolean readable, tracked;
    private final Display.Mode value;

    private PreviousModePreference(boolean readable, Display.Mode value, boolean tracked) {
        this.readable = readable;
        this.value = value;
        this.tracked = tracked;
    }

    static PreviousModePreference capture(Display display, boolean tracked) {
        try {
            Method getter = Display.class.getMethod("getUserPreferredDisplayMode");
            return new PreviousModePreference(true, (Display.Mode) getter.invoke(display), tracked);
        } catch (ReflectiveOperationException | RuntimeException unavailable) {
            return new PreviousModePreference(false, null, tracked);
        }
    }

    void reconcile(AndroidDisplayPowerHelper host, int id, Display.Mode requested, PhysicalModeVerifier.State outcome) {
        if (outcome == PhysicalModeVerifier.State.TARGET_LOST) host.overrideJournal.markPreferredMode(id, false);
        if (outcome == PhysicalModeVerifier.State.CONFIRMED && readable && sameTiming(value, requested)) {
            host.overrideJournal.markPreferredMode(id, tracked);
        }
    }

    String restoreIfOwned(AndroidDisplayPowerHelper self, Display display, Display.Mode requested) {
        int id = display.getDisplayId();
        if (!readable) { self.overrideJournal.markPreferredMode(id, tracked); return "unknown_previous"; }
        PreviousModePreference current = capture(display, false);
        if (!current.readable || !sameTiming(current.value, requested)) {
            self.overrideJournal.markPreferredMode(id, false); return "not_owned";
        }
        if (sameTiming(value, requested)) {
            self.overrideJournal.markPreferredMode(id, tracked); return "unchanged";
        }
        boolean ok = value == null ? self.clearUserPreferredDisplayMode(display, id)
                : self.invokeSetUserPreferredDisplayMode(display, id, value);
        self.overrideJournal.markPreferredMode(id, ok ? tracked : true);
        return ok ? "preference_restored" : "restore_denied";
    }

    private static boolean sameTiming(Display.Mode a, Display.Mode b) {
        if (a == null || b == null) return Objects.equals(a, b);
        return a.getPhysicalWidth() == b.getPhysicalWidth() && a.getPhysicalHeight() == b.getPhysicalHeight()
                && Math.abs(a.getRefreshRate() - b.getRefreshRate()) < .01f;
    }
}
