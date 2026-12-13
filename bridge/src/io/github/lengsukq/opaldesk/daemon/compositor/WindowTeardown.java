package io.github.lengsukq.opaldesk.daemon.compositor;

import io.github.lengsukq.opaldesk.daemon.util.Cleanup;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/** One close-all batch. Only collect and claim run under the scene lock. */
final class WindowTeardown {
    private final VirtualDisplayPool pool;
    private final CompositorEngine.AppRuntimeBridge runtime;
    private final boolean removeTasks;
    private final List<Integer> displays = new ArrayList<>();
    private final Set<Integer> tasks = new LinkedHashSet<>();
    private final List<Object> surfaces = new ArrayList<>();
    private List<VirtualDisplayPool.Lease> leases;

    WindowTeardown(VirtualDisplayPool pool, CompositorEngine.AppRuntimeBridge runtime, boolean removeTasks) {
        this.pool = pool;
        this.runtime = runtime;
        this.removeTasks = removeTasks;
    }

    void collect(WindowSession window) {
        if (window.displayId > 0) {
            Cleanup.run("detach window", () -> pool.detachSurfaceOnly(window.windowId));
            displays.add(window.displayId);
        }
        if (removeTasks && window.taskId > 0) tasks.add(window.taskId);
    }

    void claim(Collection<Object> attached) {
        surfaces.addAll(attached);
        leases = pool.claimAll();
    }

    void release() {
        for (Object surface : surfaces) Cleanup.run("surface", () -> runtime.releaseSurfaceHandle(surface));
        if (removeTasks) {
            for (int id : displays) Cleanup.run("display tasks", () -> {
                List<Integer> ids = runtime.findAllTaskIdsOnDisplay(id);
                if (ids != null) for (Integer task : ids) if (task != null && task > 0) tasks.add(task);
            });
            for (int id : tasks) Cleanup.run("window task", () -> runtime.removeTask(id));
        }
        pool.releaseClaimed(leases);
        for (int id : displays) Cleanup.run("display input", () -> runtime.onDisplayReleased(id));
    }
}
