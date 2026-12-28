package io.github.lengsukq.opaldesk.daemon.platform;

import java.util.List;

import static io.github.lengsukq.opaldesk.daemon.platform.TaskApiAdapter.*;

/** Inspect the actual app task, not its orientation or the device-wide force-resizable switch. */
final class CanvasTaskResizePolicy {
    private static final int UNKNOWN = -1;
    // AOSP ActivityInfo resize modes; orientation-preserving modes (5–7) are not freeform.
    private static final int SDK_RESIZABLE = 1, RESIZABLE = 2, FORCE_RESIZABLE = 4;
    private CanvasTaskResizePolicy() {}

    static boolean allows(List<?> running, int taskId, int displayId) {
        if (running == null || taskId <= 0 || displayId <= 0) return false;
        for (Object task : running) {
            if (extractTaskId(task) != taskId || readIntField(task, "displayId", -1) != displayId) continue;
            int root = readIntField(task, "resizeMode", UNKNOWN);
            int top = readIntField(readObjField(task, "topActivityInfo"), "resizeMode", UNKNOWN);
            // ROMs expose either or both fields. A declared restriction always wins over a permissive root.
            return (freeform(root) || freeform(top))
                    && (root == UNKNOWN || freeform(root)) && (top == UNKNOWN || freeform(top));
        }
        return false;
    }

    private static boolean freeform(int mode) {
        return mode == SDK_RESIZABLE || mode == RESIZABLE || mode == FORCE_RESIZABLE;
    }
}
