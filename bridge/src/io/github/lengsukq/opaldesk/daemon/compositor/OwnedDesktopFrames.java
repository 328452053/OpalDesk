package io.github.lengsukq.opaldesk.daemon.compositor;

import io.github.lengsukq.opaldesk.input.WindowPresetSizing;
import io.github.lengsukq.opaldesk.daemon.geometry.DisplayGeometryUtil.IntRect;
import io.github.lengsukq.opaldesk.daemon.contract.WindowContract;
import java.util.Arrays;

/** Receipt for an ordinary floating window resize. It never creates a Canvas/Stage layout lease. */
final class OwnedDesktopFrames {
    private OwnedDesktopFrames() {}

    static boolean nativeAllowed(CompositorEngine e, int id, CanvasFrameTarget target) {
        int task, display;
        synchronized (e.lock) {
            WindowSession w = e.sessionsById.get(id);
            if (w == null || !CanvasFrameTarget.admits(target, w, WindowPresetSizing.OWNED_FLOATING)
                    || !target.matchesBefore(w)) return false;
            task = w.taskId; display = w.displayId;
        }
        return e.runtimeBridge.supportsCanvasTaskResize(task, display);
    }

    /** Unlike an ordinary drag, rollback must never publish/persist an unconfirmed frame. */
    static boolean undo(CompositorEngine e, int id, CanvasFrameTarget target, int l, int t, int r, int b) {
        final IntRect frame = new IntRect(l, t, r, b);
        final WindowSession source;
        final VirtualDisplayPool.ResizeRequest request;
        final long surface;
        synchronized (e.lock) {
            source = e.sessionsById.get(id);
            if (!canRestore(e, source, target, frame) || !e.vdPool.confirmsCurrentGeometry(source)) return false;
            surface = source.surfaceGeneration;
            request = e.vdPool.reserveResize(id, target.restoreSpec[0], target.restoreSpec[1], target.restoreSpec[2]);
            if (request == null) return false;
            source.canvasGeometryUnconfirmed = true; // reuse the existing transient input fence, not the Canvas layout
        }
        resize(e, request);
        VirtualDisplayPool.ResizeRequest recovery = null;
        boolean committed = false;
        synchronized (e.lock) {
            WindowSession now = e.sessionsById.get(id);
            if (now == source && source.surfaceGeneration == surface && canRestore(e, now, target, frame)
                    && e.vdPool.confirmedResize(request)) {
                source.userAdjustedGeometry = true;
                e.layoutManager.applyFrameUpdateLocked(e.sessionsById.values(), source, l, t, r, b, WindowContract.PRES_FLOATING, null);
                e.stateSeq.incrementAndGet();
                source.canvasGeometryUnconfirmed = false;
                committed = true;
            } else if (now == source && e.vdPool.isCurrentResize(request)) {
                // Never write the rejected frame or touch a replacement lease. Recover the current model's native size.
                recovery = e.vdPool.reserveResize(id, now.contentWidth, now.contentHeight, now.contentDpi);
            }
        }
        if (recovery != null) {
            resize(e, recovery);
            CanvasFrameUpdates.confirmIfSettled(e, id, recovery);
        }
        synchronized (e.lock) {
            WindowSession now = e.sessionsById.get(id);
            // Driver migration may transfer the same WindowSession to an already-confirmed replacement VD.
            // Only release the old input fence when no newer Canvas transaction owns it and reality matches.
            if (!committed && now == source && !now.canvasResizeInFlight && e.vdPool.confirmsCurrentGeometry(now))
                now.canvasGeometryUnconfirmed = false;
        }
        e.notifySceneDirty();
        return committed;
    }

    private static void resize(CompositorEngine e, VirtualDisplayPool.ResizeRequest request) {
        try { e.vdPool.applyResize(request); }
        catch (RuntimeException failed) { System.err.println("OPALDESK_DESKTOP_RESIZE_UNCONFIRMED " + failed.getClass().getSimpleName()); }
    }

    private static boolean canRestore(CompositorEngine e, WindowSession w, CanvasFrameTarget target, IntRect requested) {
        return w != null && !w.canvasResizeInFlight && target.restoreSpec != null && target.restoreSpec.length == 3
                && CanvasFrameTarget.admits(target, w, WindowPresetSizing.OWNED_FLOATING) && target.matchesBefore(w)
                && !e.config.hasAppRenderResolution(w.pkg) && requested.equals(e.layoutManager.clampTransientFrame(requested))
                && Arrays.equals(target.restoreSpec, e.layoutManager.computeWindowSpecLocked(requested, false, w.pkg))
                && (w.contentWidth != target.restoreSpec[0] || w.contentHeight != target.restoreSpec[1]);
    }

    static boolean confirmed(CompositorEngine e, int id, CanvasFrameTarget target, int left, int top, int right, int bottom) {
        synchronized (e.lock) {
            WindowSession w = e.sessionsById.get(id);
            return w != null && CanvasFrameTarget.admits(target, w, WindowPresetSizing.OWNED_FLOATING)
                    && w.frame.left == left && w.frame.top == top && w.frame.right == right && w.frame.bottom == bottom
                    && (w.contentWidth != target.before[4] || w.contentHeight != target.before[5])
                    && w.contentDpi == target.before[6] && e.vdPool.confirmsCurrentGeometry(w);
        }
    }
}
