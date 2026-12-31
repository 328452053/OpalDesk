package io.github.lengsukq.opaldesk.daemon.ipc;

import android.os.Parcel;

import io.github.lengsukq.opaldesk.daemon.compositor.CanvasFrameTarget;
import io.github.lengsukq.opaldesk.daemon.compositor.CompositorEngine;

/** Decode canvas-only identity after the legacy frame fields; a missing target never falls back to desktop mode. */
final class WindowFrameTransactions {
    private static final int MIN_TARGET_BYTES = 3 * Integer.BYTES; // display, task, UTF-16 string length
    private static final int MAX_TARGET_BYTES = 4096;

    private WindowFrameTransactions() {}

    static boolean update(CompositorEngine engine, long generation, Parcel data, Parcel reply) {
        int window = data.readInt(), left = data.readInt(), top = data.readInt(), right = data.readInt(), bottom = data.readInt();
        String presentation = data.readString();
        CanvasFrameTarget target = null;
        boolean desktop = CanvasFrameTarget.isOwnedDesktop(presentation);
        if (desktop || CanvasFrameTarget.isRequired(presentation)) {
            if (generation != 0L && data.dataAvail() >= MIN_TARGET_BYTES && data.dataAvail() <= MAX_TARGET_BYTES) {
                int display = data.readInt(), task = data.readInt();
                String unique = data.readString();
                if (!desktop) target = new CanvasFrameTarget(display, task, unique);
                else if (data.dataAvail() >= 8 * Integer.BYTES) {
                    int operation = data.readInt();
                    int[] source = new int[7];
                    for (int i = 0; i < source.length; i++) source[i] = data.readInt();
                    if (operation == 0) target = new CanvasFrameTarget(display, task, unique, source, false);
                    else if (operation == 1 && data.dataAvail() == 3 * Integer.BYTES) {
                        int[] spec = {data.readInt(), data.readInt(), data.readInt()};
                        target = new CanvasFrameTarget(display, task, unique, source, true, spec);
                    }
                }
                if (data.dataAvail() != 0) target = null;
            }
        }
        boolean ok = engine.updateWindowFrame(window, left, top, right, bottom, presentation, target);
        if (reply != null) reply.writeInt(ok ? 1 : 0);
        return true;
    }

    static boolean refresh(CompositorEngine engine, int window, long grant, Parcel data, Parcel reply) {
        if (grant == 0L || data.dataAvail() < 36) return false;
        int display = data.readInt(), task = data.readInt();
        String unique = data.readString();
        long generation = data.readLong();
        int width = data.readInt(), height = data.readInt(), dpi = data.readInt();
        String owner = null; // Legacy multitask request.
        if (data.dataAvail() != 0) {
            if (data.dataAvail() > 128) return false;
            owner = data.readString();
            if ((!CanvasFrameTarget.isRequired(owner) && !CanvasFrameTarget.isOwnedDesktop(owner)) || data.dataAvail() != 0) return false;
        }
        boolean ok = engine.refreshFittedSurface(window, display, task, unique, generation, width, height, dpi, owner);
        if (reply != null) reply.writeInt(ok ? 1 : 0);
        return true;
    }
}
