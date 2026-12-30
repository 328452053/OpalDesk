package io.github.lengsukq.opaldesk.daemon.input;

import android.graphics.Point;
import android.os.SystemClock;
import android.system.ErrnoException;
import android.system.Os;
import android.system.OsConstants;
import android.view.Display;
import android.view.InputDevice;

import io.github.lengsukq.opaldesk.daemon.platform.AndroidServices;

import java.io.FileDescriptor;
import java.util.UUID;
import java.util.function.BooleanSupplier;

/** Owned by one opt-in global reader. Never sends motion after the real mouse has switched. */
final class CrossingCursorPositioner implements AutoCloseable {
    private static final int PRODUCT = 0xEB04;
    // Allow association settling and large multi-packet bursts to converge reliably
    // without blocking the reader loop indefinitely.
    private static final int BUDGET_MS = 250;
    private static final int ASSOC_WAIT_STEP_MS = 10;
    private static final int ASSOC_WAIT_MAX_MS = 80;
    private static final int WAKE_WAIT_STEP_MS = 5;
    private static final int WAKE_WAIT_MAX_MS = 20;
    private static final int SETTLE_MS = 5;
    private static final int SETTLE_MAX_POLLS = 4;
    // Android requires BTN_LEFT to classify a mouse. Its byte is permanently zero.
    // The only mutable fields in the report are relative X and Y. No wheel.
    private static final byte[] MOUSE = {
            0x05, 1, 0x09, 2, (byte) 0xa1, 1, 0x09, 1, (byte) 0xa1, 0, // Mouse / Pointer
            0x05, 9, 0x09, 1, 0x15, 0, 0x25, 1, 0x75, 1, (byte) 0x95, 1, (byte) 0x81, 2,
            0x75, 7, (byte) 0x81, 1, // Seven padding bits
            0x05, 1, 0x09, 0x30, 0x09, 0x31, 0x15, -127, 0x25, 127, // X, Y
            0x75, 8, (byte) 0x95, 2, (byte) 0x81, 6, (byte) 0xc0, (byte) 0xc0
    };

    private final AndroidServices services;
    private final CrossingCursorMotion motion = new CrossingCursorMotion();
    private final UhidReportHelper.PortAssociationBinder binder;
    private String name, port, boundUid;
    private FileDescriptor fd;
    private boolean closed;

    CrossingCursorPositioner(AndroidServices services) {
        this.services = services;
        binder = new UhidReportHelper.PortAssociationBinder(services.inputManager, services.iInputManager);
    }

    boolean enabled() {
        return !closed;
    }

    /** Pre-bind the inactive screen without sleeping or sending any motion. */
    void prepare(int target) {
        if (closed) return;
        try {
            String uid = services.getDisplayUniqueId(target);
            if (uid == null || uid.isEmpty()) return;
            if (fd == null) {
                String token = UUID.randomUUID().toString();
                name = "OpalDesk Virtual Cursor " + token;
                port = "opaldesk-cursor-" + token;
                fd = Os.open(UhidInputDevice.UHID_DEVICE_PATH,
                        OsConstants.O_RDWR | OsConstants.O_NONBLOCK | OsConstants.O_CLOEXEC, 0);
                if (!bind(uid)) return;
                UhidReportHelper.writeAll(fd, UhidProtocol.buildCreate2Event(name, port, token,
                        UhidProtocol.BUS_VIRTUAL, UhidProtocol.VENDOR_ID, PRODUCT,
                        UhidProtocol.DEVICE_VERSION, 0, MOUSE));
            } else {
                bind(uid);
            }
        } catch (Exception unavailable) {
            disable("setup");
        }
    }

    private boolean bind(String uid) {
        if (uid.equals(boundUid)) return true;
        if (boundUid != null) {
            binder.unbindPortAssociation(port);
            boundUid = null;
        }
        if (!binder.bindPortAssociation(port, uid)) { disable("binding"); return false; }
        boundUid = uid;
        return true;
    }

    private boolean verified(int target) {
        if (boundUid == null || !boundUid.equals(services.getDisplayUniqueId(target))) return false;
        boolean found = false;
        for (int id : services.inputManager.getInputDeviceIds()) {
            InputDevice device = services.inputManager.getInputDevice(id);
            if (device == null || !device.supportsSource(InputDevice.SOURCE_MOUSE)) continue;
            if (name.equals(device.getName())) {
                if (found || device.getVendorId() != UhidProtocol.VENDOR_ID || device.getProductId() != PRODUCT
                        || !Integer.valueOf(target).equals(BetaPeripheralRouter.associatedDisplay(device))) return false;
                found = true;
            } else if (device.isExternal() && !device.isVirtual()
                    && Integer.valueOf(target).equals(BetaPeripheralRouter.associatedDisplay(device))) {
                return false; // Never fight another physical pointer on the destination.
            }
        }
        return found;
    }

    @SuppressWarnings("deprecation")
    void place(GlobalMouseCrossingPolicy.Decision decision, BooleanSupplier active) {
        if (closed || !active.getAsBoolean()) return;
        long deadline = SystemClock.elapsedRealtime() + BUDGET_MS;
        int target = decision.targetDisplayId;
        try {
            Display display = services.displayManager.getDisplay(target);
            if (display == null || target == decision.sourceDisplayId || display.getState() != Display.STATE_ON) {
                return;
            }
            // Self-heal if a previous prepare() was skipped on this target.
            prepare(target);
            if (closed || !active.getAsBoolean()) return;
            // Port association notifications are asynchronous. Verify once before aligning
            // rather than rescanning every InputDevice on every closed-loop step.
            if (!verified(target) && !waitUntil(
                    Math.min(deadline, SystemClock.elapsedRealtime() + ASSOC_WAIT_MAX_MS),
                    ASSOC_WAIT_STEP_MS, active, () -> verified(target))) {
                if (active.getAsBoolean()) nativeLanding("association");
                return;
            }
            if (!active.getAsBoolean()) return;
            // Wake an uninitialized MousePointerController before closed-loop alignment.
            if (!validPos(services.getDirectCursorPosition(target))
                    && CrossingCursorMotion.emit(1, 0,
                            event -> active.getAsBoolean() && SystemClock.elapsedRealtime() < deadline
                                    && writeMotion(event))) {
                waitUntil(Math.min(deadline, SystemClock.elapsedRealtime() + WAKE_WAIT_MAX_MS),
                        WAKE_WAIT_STEP_MS, active, () -> validPos(services.getDirectCursorPosition(target)));
            }
            if (closed || !active.getAsBoolean()) return;
            Point size = new Point();
            display.getRealSize(size);
            boolean aligned = motion.align(size.x, size.y, decision.targetX, decision.targetY,
                    () -> services.getDirectCursorPosition(target),
                    (dx, dy) -> {
                        if (!active.getAsBoolean() || SystemClock.elapsedRealtime() >= deadline) return false;
                        float[] before = services.getDirectCursorPosition(target);
                        if (!CrossingCursorMotion.emit(dx, dy,
                                event -> active.getAsBoolean() && SystemClock.elapsedRealtime() < deadline
                                        && writeMotion(event))) return false;
                        if (SystemClock.elapsedRealtime() >= deadline) return false;
                        waitUntil(Math.min(deadline, SystemClock.elapsedRealtime() + SETTLE_MS * SETTLE_MAX_POLLS),
                                SETTLE_MS, active, () -> moved(before, services.getDirectCursorPosition(target)));
                        return active.getAsBoolean();
                    });
            // A late readback only affects this crossing. Rebind the same helper pointer to
            // the opposite display after verification, even when this correction timed out.
            if (!aligned && !closed && active.getAsBoolean()) nativeLanding("unsettled");
        } catch (SecurityException denied) {
            disable("permission");
        } catch (RuntimeException unavailable) {
            nativeLanding("unavailable");
        }
    }

    private static boolean waitUntil(long until, int stepMs, BooleanSupplier active, BooleanSupplier ready) {
        while (active.getAsBoolean()) {
            long remaining = until - SystemClock.elapsedRealtime();
            if (remaining <= 0L) return false;
            SystemClock.sleep(Math.min(stepMs, remaining));
            if (active.getAsBoolean() && ready.getAsBoolean()) return true;
        }
        return false;
    }

    private static boolean validPos(float[] p) {
        return p != null && p.length == 2 && Float.isFinite(p[0]) && Float.isFinite(p[1]);
    }

    private static boolean moved(float[] before, float[] after) {
        return !validPos(before) || !validPos(after) || after[0] != before[0] || after[1] != before[1];
    }

    private boolean writeMotion(byte[] event) {
        try {
            UhidReportHelper.writeAll(fd, event);
            return true;
        } catch (ErrnoException failure) {
            if (failure.errno != OsConstants.EAGAIN && failure.errno != OsConstants.EINTR) disable("write");
            return false;
        } catch (Exception interrupted) {
            return false;
        }
    }

    private static void nativeLanding(String reason) {
        System.err.println("OPALDESK_MOUSE_CROSSING_POSITION native=true reason=" + reason);
    }

    // Permanent errors stay disabled until a new session. Do not reopen UHID at every edge.
    private void disable(String reason) {
        nativeLanding(reason);
        close();
    }

    @Override public void close() {
        if (closed) return;
        closed = true;
        try {
            UhidReportHelper.destroyAndCloseFd(fd);
        } finally {
            if (boundUid != null) binder.unbindPortAssociation(port);
        }
    }
}
