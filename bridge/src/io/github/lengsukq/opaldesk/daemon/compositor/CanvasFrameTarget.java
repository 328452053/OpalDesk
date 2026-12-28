package io.github.lengsukq.opaldesk.daemon.compositor;

import io.github.lengsukq.opaldesk.daemon.contract.WindowContract;

/** A canvas drag is tied to the source the renderer saw, not just its reusable session ID. */
public final class CanvasFrameTarget {
    private final int displayId, taskId;
    private final String displayUniqueId;

    public CanvasFrameTarget(int displayId, int taskId, String displayUniqueId) {
        this.displayId = displayId;
        this.taskId = taskId;
        this.displayUniqueId = displayUniqueId;
    }

    public static boolean isRequired(String presentation) {
        return WindowContract.PRES_CANVAS_AREA.equals(presentation) || WindowContract.PRES_CANVAS_RESTORE.equals(presentation);
    }

    /** One task query per committed size. No compositor lock is held across an Android binder call. */
    static boolean allowsNativeSize(CompositorEngine engine, int id, String presentation, CanvasFrameTarget target) {
        if (!WindowContract.PRES_CANVAS_AREA.equals(presentation)) return true; // Restores always remain available.
        synchronized (engine.lock) {
            WindowSession w = engine.sessionsById.get(id);
            if (w == null || !admits(target, w, presentation)) return false;
        }
        if (engine.runtimeBridge.supportsCanvasTaskResize(target.taskId, target.displayId)) return true;
        System.out.println("OPALDESK_CANVAS_NATIVE_FIT_SKIPPED wid=" + id + " reason=task_resize_policy");
        return false;
    }

    /** Called with the same compositor lock held until the frame/lease mutation completes. */
    static boolean admits(CanvasFrameTarget target, WindowSession ws, String presentation) {
        if (!isRequired(presentation)) return target == null;
        if (target == null || target.displayId != ws.displayId || target.taskId != ws.taskId ||
                target.displayUniqueId == null || !target.displayUniqueId.equals(ws.vdUniqueId)) return false;
        // A matching inactive source can release its own lease; only a confirmed live app may acquire one.
        return WindowContract.PRES_CANVAS_RESTORE.equals(presentation) ||
                ws.displayId > 0 && ws.taskId > 0 && ws.taskConfirmedDisplayId == ws.displayId && !target.displayUniqueId.isEmpty();
    }
}
