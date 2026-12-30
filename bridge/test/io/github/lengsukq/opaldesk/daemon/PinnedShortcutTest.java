package io.github.lengsukq.opaldesk.daemon;

import io.github.lengsukq.opaldesk.daemon.compositor.CompositorEngine;
import io.github.lengsukq.opaldesk.daemon.compositor.VirtualDisplayPool;
import io.github.lengsukq.opaldesk.daemon.compositor.WindowSession;
import io.github.lengsukq.opaldesk.daemon.config.DaemonConfig;
import io.github.lengsukq.opaldesk.daemon.contract.WindowContract;
import io.github.lengsukq.opaldesk.daemon.ipc.BridgeProtocol;
import io.github.lengsukq.opaldesk.daemon.platform.PinnedShortcutPolicy;
import io.github.lengsukq.opaldesk.daemon.platform.PinnedShortcutPolicy.PinnedShortcutEntry;
import io.github.lengsukq.opaldesk.daemon.util.AppIdentity;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;

public class PinnedShortcutTest {

    private static final class FakeDisplayDriver implements VirtualDisplayPool.DisplayDriver {
        private final AtomicInteger nextId = new AtomicInteger(10);

        @Override
        public CreatedDisplay createVirtualDisplay(
                String name, int width, int height, int dpi, float fps, Object surface, boolean allowSecure) {
            int id = nextId.getAndIncrement();
            return new CreatedDisplay(new Object(), id, "virtual:test:" + id);
        }

        @Override public void resizeVirtualDisplay(Object handle, int width, int height, int dpi) {}
        @Override public void setVirtualDisplaySurface(Object handle, Object surface) {}
        @Override public void setSurfaceFrameRate(Object surface, float fps) {}
        @Override public void releaseVirtualDisplay(Object handle, int displayId) {}
        @Override public byte[] captureTaskSnapshotBytes(int taskId) { return null; }
    }

    private static final class FakeRuntimeBridge implements CompositorEngine.AppRuntimeBridge {
        final AtomicInteger nextTaskId = new AtomicInteger(100);
        final List<String> launchedShortcuts = new ArrayList<>();
        final List<String> launchedApps = new ArrayList<>();
        final List<String> forceStopped = new ArrayList<>();
        final List<Integer> removedTasks = new ArrayList<>();
        int shortcutLaunchOverride = Integer.MIN_VALUE;
        boolean supportsIndependent;
        boolean pinnedLaunchAllowed = true;
        boolean removeOwnedAllowed = true;
        boolean pinnedReloadAllowed = true;

        @Override public String resolveAppLabel(String pkg) { return "App(" + pkg + ")"; }

        @Override
        public int launchOrMoveFullscreenApp(String pkg, String cls, int displayId, int existingTaskId) {
            launchedApps.add(pkg + "@" + displayId);
            return nextTaskId.getAndIncrement();
        }

        @Override
        public int launchPinnedShortcutOnDisplay(String pkg, String shortcutId, int userId, int displayId, int existingTaskId) {
            launchedShortcuts.add(pkg + ":" + shortcutId + "@" + displayId);
            if (shortcutLaunchOverride != Integer.MIN_VALUE) {
                return shortcutLaunchOverride;
            }
            return nextTaskId.getAndIncrement();
        }

        @Override public boolean canLaunchPinnedShortcut() { return pinnedLaunchAllowed; }
        @Override public boolean canReloadPinnedShortcut(String pkg, int userId, int displayId, int taskId) {
            return pinnedReloadAllowed && CompositorEngine.AppRuntimeBridge.super.canReloadPinnedShortcut(pkg, userId, displayId, taskId);
        }
        @Override public boolean removeTaskOnOwnedDisplay(int taskId, int displayId) {
            if (!removeOwnedAllowed) return false;
            return CompositorEngine.AppRuntimeBridge.super.removeTaskOnOwnedDisplay(taskId, displayId);
        }
        @Override public boolean supportsIndependentLaunch(String pkg, String cls, int userId) {
            return supportsIndependent;
        }
        @Override public int launchIndependentFullscreenApp(String pkg, String cls, int userId, int displayId, int oldTaskId) {
            return launchOrMoveFullscreenApp(pkg, cls, displayId, oldTaskId);
        }
        @Override public int findTopTaskIdOnDisplay(int displayId, String expectedPkg) { return -1; }
        @Override public Set<Integer> collectAliveTaskIds() { return Collections.emptySet(); }
        @Override public void removeTask(int taskId) { removedTasks.add(taskId); }
        @Override public void forceStopPackage(String pkg) { forceStopped.add(pkg); }
        @Override public void onDisplayReleased(int displayId) {}
        @Override public void releaseSurfaceHandle(Object surface) {}
        @Override public boolean taskIdentityMatches(int taskId, String pkg, int userId) { return taskId > 0; }
        @Override public int inspectTaskDisplayId(int taskId) { return -1; }
    }

    @Rule
    public TemporaryFolder tmpDir = new TemporaryFolder();

    private CompositorEngine newEngine(FakeRuntimeBridge bridge) {
        DaemonConfig cfg = new DaemonConfig(new File(tmpDir.getRoot(), "pinned-shortcut.conf"));
        cfg.updateRuntimeConfig(BridgeProtocol.INPUT_BACKEND_AUTO, 6, 1920, 1200, 240);
        VirtualDisplayPool pool = new VirtualDisplayPool(new FakeDisplayDriver(), 6, false);
        return new CompositorEngine(cfg, pool, bridge, () -> {});
    }

    @Test
    public void appIdentityEncodesAndDecodesShortcutTokens() {
        String id = "web:https://example.com/a,b#c?x=1&y=中文 path";
        String token = AppIdentity.encodeShortcutToken(id);
        assertFalse(token.contains(","));
        assertFalse(token.contains("#"));
        assertFalse(token.contains("="));
        assertEquals(id, AppIdentity.decodeShortcutToken(token));
        assertEquals("com.example.browser", AppIdentity.formatAppKey("com.example.browser", 0, ""));
        assertEquals("com.example.browser#u999", AppIdentity.formatAppKey("com.example.browser", 999, null));
        assertEquals("com.example.browser#s" + token, AppIdentity.formatAppKey("com.example.browser", 0, id));
        assertEquals("com.example.browser#u10#s" + token, AppIdentity.formatAppKey("com.example.browser", 10, id));
    }

    @Test
    public void policyFiltersSanitizesSortsDeduplicatesAndEncodesJson() {
        assertTrue(PinnedShortcutPolicy.isValidShortcutId("shortcut-1"));
        assertFalse(PinnedShortcutPolicy.isValidShortcutId(""));
        assertFalse(PinnedShortcutPolicy.isValidShortcutId("bad\nid"));
        assertFalse(PinnedShortcutPolicy.isValidShortcutId("x".repeat(PinnedShortcutPolicy.MAX_SHORTCUT_ID_LEN + 1)));

        assertTrue(PinnedShortcutPolicy.shouldIncludeShortcut(
                "com.example.browser", "sc-1", true, true, "io.github.lengsukq.opaldesk"));
        assertFalse(PinnedShortcutPolicy.shouldIncludeShortcut(
                "com.example.browser", "sc-1", false, true, "io.github.lengsukq.opaldesk"));
        assertFalse(PinnedShortcutPolicy.shouldIncludeShortcut(
                "com.example.browser", "sc-1", true, false, "io.github.lengsukq.opaldesk"));
        assertFalse(PinnedShortcutPolicy.shouldIncludeShortcut(
                "io.github.lengsukq.opaldesk", "sc-1", true, true, "io.github.lengsukq.opaldesk"));
        assertFalse(PinnedShortcutPolicy.shouldIncludeShortcut(
                "com.android.systemui", "sc-1", true, true, "io.github.lengsukq.opaldesk"));

        List<PinnedShortcutEntry> entries = Arrays.asList(
                new PinnedShortcutEntry("com.example.browser", "id-2", "  Beta\u0007  ", "com.example.Main", 0, "", 1),
                new PinnedShortcutEntry("com.example.browser", "id-1", "Alpha", "", 0, "", 0),
                new PinnedShortcutEntry("com.example.browser", "id-1", "Alpha Duplicate", "", 0, "", 2));
        String json = PinnedShortcutPolicy.encodeShortcutsJson(entries);
        assertTrue(json.startsWith("["));
        assertTrue(json.indexOf("\"Alpha\"") < json.indexOf("\"Beta\""));
        assertFalse(json.contains("Duplicate"));
        assertFalse(json.contains("\u0007"));
    }

    @Test
    public void samePublisherConflictsAreRejectedBeforeAnyTaskOrDisplayCanBeStolen() {
        FakeRuntimeBridge bridge = new FakeRuntimeBridge();
        CompositorEngine engine = newEngine(bridge);
        int alpha = engine.openPinnedShortcutWindow("com.example.browser", "sc-alpha", "Docs", 0, 100, 100, 900, 700);
        assertTrue(alpha > 0);
        // Reservation already owns the package/profile, even before surface attach.
        assertEquals(WindowContract.PINNED_SHORTCUT_CONFLICT,
                engine.openPinnedShortcutWindow("com.example.browser", "sc-beta", "Mail", 0, 0, 0, 0, 0));
        assertEquals(WindowContract.PINNED_SHORTCUT_CONFLICT,
                engine.openOrFocusWindow("com.example.browser", "Main", 0, 0, 0, 0, 0));
        assertEquals(alpha, engine.openPinnedShortcutWindow("com.example.browser", "sc-alpha", "Docs", 0, 0, 0, 0, 0));
        assertTrue(engine.attachWindowSurface(alpha, new Object(), 800, 600, 240, 60f) > 0);
        WindowSession original = engine.getWindowSnapshot(alpha);
        assertEquals("Docs", original.title);
        assertEquals("sc-alpha", original.shortcutId);
        assertEquals(alpha, engine.openPinnedShortcutWindow("com.example.browser", "sc-alpha", "Docs", 0, 0, 0, 0, 0));
        assertEquals(WindowContract.PINNED_SHORTCUT_CONFLICT,
                engine.openPinnedShortcutWindow("com.example.browser", "sc-beta", "Mail", 0, 0, 0, 0, 0));
        assertEquals(original.taskId, engine.getWindowSnapshot(alpha).taskId);
        assertEquals(original.displayId, engine.getWindowSnapshot(alpha).displayId);
        assertEquals(1, bridge.launchedShortcuts.size());
        assertTrue(bridge.removedTasks.isEmpty());

        int otherPublisher = engine.openPinnedShortcutWindow("com.example.notes", "sc-beta", "Mail", 0, 0, 0, 0, 0);
        int otherProfile = engine.openPinnedShortcutWindow("com.example.browser", "sc-beta", "Work Mail", 10, 0, 0, 0, 0);
        assertTrue(otherPublisher > 0 && otherProfile > 0);
        assertNotEquals(original.appKey(), engine.getWindowSnapshot(otherProfile).appKey());
        assertTrue(engine.attachWindowSurface(otherPublisher, new Object(), 800, 600, 240, 60f) > 0);
        assertTrue(engine.attachWindowSurface(otherProfile, new Object(), 800, 600, 240, 60f) > 0);
        assertTrue(engine.performWindowAction(alpha, WindowContract.WIN_ACTION_CLOSE, null));
        int beta = engine.openPinnedShortcutWindow("com.example.browser", "sc-beta", "Mail", 0, 0, 0, 0, 0);
        assertTrue(beta > 0 && beta != alpha);
        assertTrue(engine.attachWindowSurface(beta, new Object(), 800, 600, 240, 60f) > 0);
        assertEquals("Mail", engine.getWindowSnapshot(beta).title);
    }

    @Test
    public void reloadAndCloseShortcutNeverForceStopHostPackage() {
        FakeRuntimeBridge bridge = new FakeRuntimeBridge();
        CompositorEngine engine = newEngine(bridge);

        int shortcut = engine.openPinnedShortcutWindow(
                "com.example.browser", "sc-docs", "Docs", 0, 100, 100, 900, 700);
        assertTrue(engine.attachWindowSurface(shortcut, new Object(), 800, 600, 240, 60f) > 0);
        int oldTaskId = engine.getWindowSnapshot(shortcut).taskId;

        assertTrue(engine.performWindowAction(shortcut, WindowContract.WIN_ACTION_RELOAD_APP, null));
        assertTrue(bridge.forceStopped.isEmpty());
        assertTrue(bridge.removedTasks.contains(oldTaskId));
        assertEquals(2, bridge.launchedShortcuts.size());

        assertTrue(engine.performWindowAction(shortcut, WindowContract.WIN_ACTION_CLOSE, null));
        assertTrue(bridge.forceStopped.isEmpty());
        assertEquals(0, engine.getWindowCount());
    }

    @Test
    public void unconfirmedShortcutLaunchClosesPlaceholderRatherThanClaimingSuccess() {
        FakeRuntimeBridge bridge = new FakeRuntimeBridge();
        CompositorEngine engine = newEngine(bridge);

        int browserWin = engine.openOrFocusWindow(
                "com.example.unrelated", "com.example.unrelated.Main", 0, 0, 0, 0, 0);
        assertTrue(engine.attachWindowSurface(browserWin, new Object(), 800, 600, 240, 60f) > 0);

        bridge.shortcutLaunchOverride = 0;
        int shortcut = engine.openPinnedShortcutWindow(
                "com.example.browser", "sc-single", "Docs", 0, 100, 100, 900, 700);
        assertEquals(-1, engine.attachWindowSurface(shortcut, new Object(), 800, 600, 240, 60f));
        assertEquals(1, engine.getWindowCount());
        assertEquals(browserWin, engine.getFocusedLiveWindow().windowId);
        assertTrue(bridge.forceStopped.isEmpty());
    }

    @Test public void shortcutReloadWithoutForegroundCapabilityPreservesExistingTask() {
        FakeRuntimeBridge bridge = new FakeRuntimeBridge();
        CompositorEngine engine = newEngine(bridge);
        int shortcut = engine.openPinnedShortcutWindow("com.example.browser", "docs", "Docs", 0, 0, 0, 0, 0);
        assertTrue(engine.attachWindowSurface(shortcut, new Object(), 800, 600, 240, 60f) > 0);
        int task = engine.getWindowSnapshot(shortcut).taskId;
        bridge.pinnedLaunchAllowed = false;
        assertFalse(engine.performWindowAction(shortcut, WindowContract.WIN_ACTION_RELOAD_APP, null));
        assertEquals(task, engine.getWindowSnapshot(shortcut).taskId);
        assertEquals(1, bridge.launchedShortcuts.size());
        assertTrue(bridge.removedTasks.isEmpty());
        assertTrue(bridge.forceStopped.isEmpty());
    }

    @Test public void rejectedShortcutReloadPreflightAndRemovalKeepTheOriginalTask() {
        FakeRuntimeBridge bridge = new FakeRuntimeBridge();
        CompositorEngine engine = newEngine(bridge);
        int sid = engine.openPinnedShortcutWindow("com.example.browser", "docs", "Docs", 0, 0, 0, 0, 0);
        assertTrue(engine.attachWindowSurface(sid, new Object(), 800, 600, 240, 60f) > 0);
        int task = engine.getWindowSnapshot(sid).taskId;
        bridge.pinnedReloadAllowed = false;
        assertFalse(engine.performWindowAction(sid, WindowContract.WIN_ACTION_RELOAD_APP, null));
        bridge.pinnedReloadAllowed = true;
        bridge.removeOwnedAllowed = false;
        assertFalse(engine.performWindowAction(sid, WindowContract.WIN_ACTION_RELOAD_APP, null));
        assertEquals(task, engine.getWindowSnapshot(sid).taskId);
        assertTrue(bridge.removedTasks.isEmpty());
        assertEquals(1, bridge.launchedShortcuts.size());
    }

    @Test public void failedAndroidShortcutReloadReportsFailureAndDoesNotForceStopAnything() {
        FakeRuntimeBridge bridge = new FakeRuntimeBridge();
        CompositorEngine engine = newEngine(bridge);
        int sid = engine.openPinnedShortcutWindow("com.example.browser", "docs", "Docs", 0, 0, 0, 0, 0);
        int other = engine.openOrFocusWindow("com.example.unrelated", "Main", 0, 0, 0, 0, 0);
        assertTrue(engine.attachWindowSurface(sid, new Object(), 800, 600, 240, 60f) > 0);
        assertTrue(engine.attachWindowSurface(other, new Object(), 800, 600, 240, 60f) > 0);
        int oldTask = engine.getWindowSnapshot(sid).taskId;
        int otherTask = engine.getWindowSnapshot(other).taskId;
        bridge.shortcutLaunchOverride = 0;
        assertFalse(engine.performWindowAction(sid, WindowContract.WIN_ACTION_RELOAD_APP, null));
        assertEquals(1, engine.getWindowCount());
        assertEquals(otherTask, engine.getWindowSnapshot(other).taskId);
        assertEquals(List.of(oldTask), bridge.removedTasks);
        assertTrue(bridge.forceStopped.isEmpty());
    }

    @Test public void ordinaryWindowThenShortcutCannotStealTheOrdinaryTask() {
        FakeRuntimeBridge bridge = new FakeRuntimeBridge();
        CompositorEngine engine = newEngine(bridge);
        int browser = engine.openOrFocusWindow("com.example.browser", "com.example.browser.Main", 0, 0, 0, 0, 0);
        assertTrue(engine.attachWindowSurface(browser, new Object(), 800, 600, 240, 60f) > 0);
        int originalTask = engine.getWindowSnapshot(browser).taskId;
        assertEquals(WindowContract.PINNED_SHORTCUT_CONFLICT,
                engine.openPinnedShortcutWindow("com.example.browser", "docs", "Docs", 0, 0, 0, 0, 0));
        assertEquals(originalTask, engine.getWindowSnapshot(browser).taskId);
        assertTrue(bridge.launchedShortcuts.isEmpty());
        assertTrue(bridge.removedTasks.isEmpty());
        assertTrue(bridge.forceStopped.isEmpty());
        // The ordinary multi-instance path stays independent of the pinned guard.
        bridge.supportsIndependent = true;
        int secondNormal = engine.openOrFocusWindow("com.example.browser", "com.example.browser.Main", 0, 0, 0, 0, 0, true);
        assertTrue(secondNormal > 0 && secondNormal != browser);
        assertEquals(WindowContract.PINNED_SHORTCUT_CONFLICT,
                engine.openPinnedShortcutWindow("com.example.browser", "docs", "Docs", 0, 0, 0, 0, 0));
    }

    @Test public void exactIdsRemainDistinctAndInvalidUserDoesNotAllocateWindow() {
        assertNotEquals(AppIdentity.formatAppKey("com.example.browser", 0, "id"),
                AppIdentity.formatAppKey("com.example.browser", 0, "id "));
        FakeRuntimeBridge bridge = new FakeRuntimeBridge();
        CompositorEngine engine = newEngine(bridge);
        assertEquals(-1, engine.openPinnedShortcutWindow("com.example.browser", "id", "Docs", -1, 0, 0, 0, 0));
        assertEquals(0, engine.getWindowCount());
    }
}
