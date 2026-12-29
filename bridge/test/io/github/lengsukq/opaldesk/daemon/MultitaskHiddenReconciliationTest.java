package io.github.lengsukq.opaldesk.daemon;

import io.github.lengsukq.opaldesk.daemon.config.DaemonConfig;
import io.github.lengsukq.opaldesk.daemon.CompositorEngineTest.FakeRuntime;
import io.github.lengsukq.opaldesk.daemon.CompositorEngineTest.RecordingDriver;
import io.github.lengsukq.opaldesk.daemon.compositor.CompositorEngine;
import io.github.lengsukq.opaldesk.daemon.compositor.VirtualDisplayPool;
import io.github.lengsukq.opaldesk.daemon.compositor.WindowSession;
import io.github.lengsukq.opaldesk.daemon.ipc.BridgeProtocol;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import java.io.File;
import static org.junit.Assert.*;

/** The same surface detach/reattach sequence as multitask fullscreen and paged-out previews. */
public class MultitaskHiddenReconciliationTest {
    @Rule public TemporaryFolder tmpDir = new TemporaryFolder();
    private final RecordingDriver driver = new RecordingDriver();
    private final FakeRuntime runtime = new FakeRuntime(driver.events);
    private CompositorEngine engine;

    @Before public void setUp() {
        DaemonConfig cfg = new DaemonConfig(new File(tmpDir.getRoot(), "multitask.conf"));
        cfg.updateRuntimeConfig(BridgeProtocol.INPUT_BACKEND_AUTO, 6, 1920, 1080, 160);
        engine = new CompositorEngine(cfg, new VirtualDisplayPool(driver, 6, false), runtime, null);
    }

    private WindowSession open(String pkg, boolean multitask) {
        int id = engine.openOrFocusWindow(pkg, "", 0, 0, 0, 0);
        assertTrue(engine.attachWindowSurface(id, new Object(), 800, 600, 160, 60f) > 0);
        if (multitask) assertTrue(engine.updateWindowFrame(id, 0, 48, 420, 980, BridgeProtocol.PRES_MULTITASK_AREA));
        WindowSession ws = engine.getWindowSnapshot(id);
        engine.reconcileWithSystemTasks();
        return ws;
    }

    private void hide(WindowSession w) {
        assertTrue(engine.detachWindowSurface(w.windowId, false));
        runtime.visibleTaskByDisplay.remove(w.displayId);
    }

    private void scanAfterGrace(WindowSession w) {
        long later = Math.max(w.lastResizeAtMs, w.lastLaunchAtMs) + 10_000;
        engine.reconcileWithSystemTasks(later);
        engine.reconcileWithSystemTasks(later + CompositorEngine.EMPTY_DISPLAY_SETTLE_MS + 50);
        engine.reconcileWithSystemTasks(later + 75_000);
    }

    @Test public void temporaryFullscreenKeepsBackgroundPaneAliveAndReusesExactDisplayAndTask() {
        WindowSession a = open("com.example.portrait", true);
        WindowSession b = open("com.example.landscape", true);
        int display = a.displayId, task = a.taskId, launches = runtime.launchCount;
        assertTrue(engine.performWindowAction(b.windowId, BridgeProtocol.WIN_ACTION_TOGGLE_FULLSCREEN, null));
        hide(a);
        runtime.taskDisplayOverride.put(task, display);
        scanAfterGrace(a);
        assertSame(a, engine.getWindowSnapshot(a.windowId));
        assertTrue(a.isLive());
        assertFalse(a.isMinimized());
        assertEquals(display, a.displayId);
        assertEquals(task, a.taskId);
        assertEquals(0, a.emptyDisplayTicks);
        assertEquals(0L, a.emptySinceMs);
        assertEquals(0, driver.releaseDisplayCount);
        assertTrue(engine.performWindowAction(b.windowId, BridgeProtocol.WIN_ACTION_TOGGLE_FULLSCREEN, null));
        int focuses = runtime.focusDisplayCount;
        // Render consumer reattaches before Android publishes the new visible-task state.
        assertEquals(display, engine.attachWindowSurface(a.windowId, new Object(), 0, 0, 0, 60f));
        assertEquals(task, a.taskId);
        assertEquals(launches, runtime.launchCount);
        assertEquals(focuses, runtime.focusDisplayCount);
        assertTrue(b.focused);
        assertFalse(a.focused);
    }

    @Test public void genuinelyClosedHiddenPaneStillReleasesItsOwnedTaskAndDisplay() {
        WindowSession hidden = open("com.example.closed", true);
        WindowSession sibling = open("com.example.still", true);
        int display = hidden.displayId, task = hidden.taskId;
        hide(hidden);
        runtime.topTaskByDisplay.remove(display);
        runtime.runningBgTasks.remove(task);
        runtime.aliveTasks.remove(task);
        long later = Math.max(hidden.lastLaunchAtMs, hidden.lastResizeAtMs) + 10_000;
        engine.reconcileWithSystemTasks(later);
        assertNotNull(engine.getWindowSnapshot(hidden.windowId));
        engine.reconcileWithSystemTasks(later + CompositorEngine.EMPTY_DISPLAY_SETTLE_MS + 50);
        assertNull(engine.getWindowSnapshot(hidden.windowId));
        assertSame(sibling, engine.getWindowSnapshot(sibling.windowId));
        assertEquals(1, driver.releaseDisplayCount);
        assertTrue(runtime.forceStoppedPackages.isEmpty());
    }

    @Test public void hiddenTaskMovedToHostDetachesWithoutKillingIt() {
        WindowSession hidden = open("com.example.moved", true);
        int task = hidden.taskId;
        hide(hidden);
        runtime.taskDisplayOverride.put(task, 0);
        scanAfterGrace(hidden);
        assertNull(engine.getWindowSnapshot(hidden.windowId));
        assertTrue(runtime.aliveTasks.contains(task));
        assertFalse(runtime.removedTasks.contains(task));
        assertTrue(runtime.forceStoppedPackages.isEmpty());
    }

    @Test public void manualMinimizeAndOrdinaryDesktopBackgroundKeepExistingLifecycle() {
        WindowSession multitask = open("com.example.explicit", true);
        assertTrue(engine.performWindowAction(multitask.windowId, BridgeProtocol.WIN_ACTION_MINIMIZE, null));
        assertTrue(multitask.isMinimized());
        assertTrue(multitask.multitaskFrame);
        scanAfterGrace(multitask);
        assertTrue(multitask.displayId <= 0);

        WindowSession desktop = open("com.example.desktop", false);
        hide(desktop);
        scanAfterGrace(desktop);
        assertTrue(desktop.isMinimized());
        assertFalse(desktop.multitaskFrame);
        assertTrue(desktop.displayId <= 0);
    }

    @Test public void stillAttachedMultitaskAppReallyMovingToBackgroundIsMinimized() {
        WindowSession visible = open("com.example.background", true);
        runtime.visibleTaskByDisplay.remove(visible.displayId);
        scanAfterGrace(visible);
        assertTrue(visible.isMinimized());
        assertTrue(visible.displayId <= 0);
    }
}
