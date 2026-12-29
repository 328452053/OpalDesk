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
import java.io.InterruptedIOException;
import java.util.UUID;
import java.util.function.BooleanSupplier;

/** Owned by one opt-in global reader. Never sends motion after the real mouse has switched. */
final class CrossingCursorPositioner implements AutoCloseable {
    private static final int PRODUCT = 0xEB04;
    // Includes the optional association check and all six readback steps. Keep below
    // the 140 ms source recheck window even on a slower display.
    private static final int BUDGET_MS = 60;
    private static final int ASSOC_SETTLE_MS = 12;
    private static final int SETTLE_MS = 5;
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
            // Port association notifications are asynchronous. Never move until the virtual mouse
            // is uniquely confirmed on the destination and no real pointer is bound there.
            if (!verified(target)) {
                if (SystemClock.elapsedRealtime() + ASSOC_SETTLE_MS > deadline) return;
                SystemClock.sleep(ASSOC_SETTLE_MS);
                if (!active.getAsBoolean() || !verified(target)) {
                    if (active.getAsBoolean()) nativeLanding("association");
                    return;
                }
            }
            Point size = new Point();
            display.getRealSize(size);
            boolean aligned = motion.align(size.x, size.y, decision.targetX, decision.targetY,
                    () -> services.getDirectCursorPosition(target),
                    (dx, dy) -> {
                        if (!active.getAsBoolean() || SystemClock.elapsedRealtime() >= deadline
                                || !verified(target) || !CrossingCursorMotion.emit(dx, dy,
                                event -> active.getAsBoolean() && SystemClock.elapsedRealtime() < deadline
                                        && writeMotion(event))) return false;
                        if (SystemClock.elapsedRealtime() + SETTLE_MS > deadline) return false;
                        SystemClock.sleep(SETTLE_MS);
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

    private boolean writeMotion(byte[] event) {
        try {
            return Os.write(fd, event, 0, event.length) == event.length;
        } catch (ErrnoException failure) {
            if (failure.errno != OsConstants.EAGAIN && failure.errno != OsConstants.EINTR) disable("write");
            return false;
        } catch (InterruptedIOException interrupted) {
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
