package io.github.lengsukq.opaldesk.daemon;

import io.github.lengsukq.opaldesk.daemon.compositor.CanvasFrameTarget;
import io.github.lengsukq.opaldesk.daemon.compositor.CompositorEngine;
import io.github.lengsukq.opaldesk.daemon.compositor.VirtualDisplayPool;
import io.github.lengsukq.opaldesk.daemon.compositor.WindowSession;
import io.github.lengsukq.opaldesk.daemon.config.DaemonConfig;
import io.github.lengsukq.opaldesk.daemon.geometry.DisplayGeometryUtil;
import io.github.lengsukq.opaldesk.daemon.geometry.DisplayGeometryUtil.IntRect;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import java.io.File;

import static io.github.lengsukq.opaldesk.daemon.ipc.BridgeProtocol.*;
import static org.junit.Assert.*;

public class CanvasFrameLeaseTest {
    @Rule public TemporaryFolder tmp = new TemporaryFolder();
    private static final String APP = "com.example.notes";
    private CompositorEngine engine;
    private DaemonConfig config;
    private final RefreshDriver driver = new RefreshDriver();
    private final Object consumer = new Object();
    private final CompositorEngineTest.FakeRuntime runtime = new CompositorEngineTest.FakeRuntime();
    private static class RefreshDriver extends CompositorEngineTest.RecordingDriver {
        int refreshes;
        Object refreshedSurface;
        final java.util.ArrayDeque<Boolean> resizeAnswers = new java.util.ArrayDeque<>();
        Runnable beforeResize;
        int actualWidth, actualHeight;
        @Override public boolean resizeAndVerify(Object handle, int width, int height, int dpi) {
            if (beforeResize != null) beforeResize.run();
            resizeVirtualDisplay(handle, width, height, dpi);
            boolean verified = resizeAnswers.isEmpty() || resizeAnswers.removeFirst();
            if (verified) { actualWidth = width; actualHeight = height; }
            return verified;
        }
        @Override public boolean refreshSurface(Object handle, Object surface, int width, int height, int dpi) {
            refreshes++;
            refreshedSurface = surface;
            return true;
        }
    }
    private WindowSession ws;
    private IntRect desktop;
    private int desktopHeight;

    @Before public void openApp() {
        config = new DaemonConfig(new File(tmp.getRoot(), "canvas-frame.conf"));
        config.updateRuntimeConfig(INPUT_BACKEND_AUTO, 4, 1920, 1200, 240);
        config.updateDisplayPrefs(-1, -1, DisplayGeometryUtil.WINDOW_SUPERSAMPLE_NATIVE_1X);
        engine = new CompositorEngine(config, new VirtualDisplayPool(driver, 4, false),
                runtime, null);
        int id = engine.openOrFocusWindow(APP, "", 0, 0, 0, 0);
        engine.updateWindowFrame(id, 200, 160, 1000, 760, PRES_FLOATING);
        assertTrue(engine.attachWindowSurface(id, consumer, 0, 0, 0, 60f) > 0);
        ws = engine.getWindowSnapshot(id);
        ws.taskConfirmedDisplayId = ws.displayId;
        desktop = ws.frame;
        desktopHeight = ws.contentHeight;
    }

    private boolean area(String mode, int w, int h) {
        CanvasFrameTarget target = CanvasFrameTarget.isRequired(mode) ? currentTarget() : null;
        return engine.updateWindowFrame(ws.windowId, 200, 160, 200 + w, 160 + h, mode, target);
    }

    private static final String OWNED = io.github.lengsukq.opaldesk.input.WindowPresetSizing.OWNED_FLOATING;

    private CanvasFrameTarget desktopTarget(boolean undo) {
        return new CanvasFrameTarget(ws.displayId, ws.taskId, ws.vdUniqueId, new int[]{
                ws.frame.left, ws.frame.top, ws.frame.right, ws.frame.bottom, ws.contentWidth, ws.contentHeight, ws.contentDpi}, undo,
                undo ? new int[]{desktop.width(), desktopHeight, ws.contentDpi} : null);
    }

    @Test public void dexGripAndUndoConfirmActualNativeSizesOnSameLiveTaskAndDisplay() {
        final int id = ws.windowId, display = ws.displayId, task = ws.taskId, dpi = ws.contentDpi;
        final String unique = ws.vdUniqueId;
        int oldWidth = ws.contentWidth, oldHeight = ws.contentHeight;
        assertTrue(ws.toJson().contains("\"ownedDesktopResize\":true"));
        assertTrue(guarded(OWNED, desktopTarget(false)));
        assertEquals(ws.contentWidth, driver.actualWidth);
        assertEquals(ws.contentHeight, driver.actualHeight);
        assertNotEquals(oldWidth, driver.actualWidth);
        assertTrue(engine.updateWindowFrame(id, desktop.left, desktop.top, desktop.right, desktop.bottom, OWNED, desktopTarget(true)));
        assertEquals(oldWidth, driver.actualWidth); assertEquals(oldHeight, driver.actualHeight);
        assertEquals(display, ws.displayId); assertEquals(task, ws.taskId); assertEquals(unique, ws.vdUniqueId);
        assertEquals(dpi, ws.contentDpi); assertFalse(ws.canvasFrame); assertFalse(ws.multitaskFrame);
    }

    @Test public void newDesktopWireRefusesMissingUnknownReplacedOrChangedSourceWithoutWriting() {
        assertFalse(guarded(OWNED, null));
        assertFalse(guarded(OWNED, currentTarget())); // Not a new-format source fingerprint.
        CanvasFrameTarget stale = desktopTarget(false);
        assertTrue(engine.updateWindowFrame(ws.windowId, 220, 170, 1020, 770, PRES_FLOATING)); // independent move
        assertFalse(guarded(OWNED, stale));
        CanvasFrameTarget recycled = desktopTarget(true);
        ws.taskId += 1;
        assertFalse(guarded(OWNED, recycled));
        ws.renderResolutionPinned = true;
        assertFalse(guarded(OWNED, desktopTarget(false)));
        ws.renderResolutionPinned = false;
        ws.stageParked = true;
        assertFalse(guarded(OWNED, desktopTarget(false)));
        assertEquals(220, ws.frame.left);
    }

    @Test public void deniedUndoAfterSuccessfulResizePreservesVisibleAndRememberedFrameAndActualVD() {
        assertTrue(guarded(OWNED, desktopTarget(false)));
        IntRect confirmed = ws.frame;
        java.util.Map<String, DaemonConfig.SavedWindowBounds> saved = config.getAllSavedWindowBoundsSnapshot();
        assertFalse(saved.isEmpty());
        int nativeW = driver.actualWidth, nativeH = driver.actualHeight;
        int focus = ws.windowId, task = ws.taskId, display = ws.displayId;
        driver.resizeAnswers.add(false); driver.resizeAnswers.add(false);
        assertFalse(engine.updateWindowFrame(focus, desktop.left, desktop.top, desktop.right, desktop.bottom, OWNED, desktopTarget(true)));
        assertEquals(confirmed, ws.frame);
        assertEquals(saved, config.getAllSavedWindowBoundsSnapshot());
        assertEquals(nativeW, ws.contentWidth); assertEquals(nativeH, ws.contentHeight);
        assertEquals(nativeW, driver.actualWidth); assertEquals(nativeH, driver.actualHeight);
        assertEquals(task, ws.taskId); assertEquals(display, ws.displayId);
        assertFalse(ws.canvasGeometryUnconfirmed);
        assertTrue(engine.updateWindowFrame(focus, desktop.left, desktop.top, desktop.right, desktop.bottom, OWNED, desktopTarget(true)));
    }

    @Test public void replacingDisplayDuringUndoDoesNotLeaveInputFencedOnConfirmedReplacement() {
        assertTrue(guarded(OWNED, desktopTarget(false)));
        int oldDisplay = ws.displayId;
        driver.beforeResize = () -> {
            driver.beforeResize = null;
            assertEquals(1, engine.migrateLiveWindowsToCurrentDisplayDriver());
        };
        assertFalse(engine.updateWindowFrame(ws.windowId, desktop.left, desktop.top, desktop.right, desktop.bottom, OWNED, desktopTarget(true)));
        assertNotEquals(oldDisplay, ws.displayId);
        assertFalse(ws.canvasGeometryUnconfirmed);
    }

    @Test public void movingWindowDuringNativeUndoPreservesNewLocationAndOriginalActualSize() {
        assertTrue(guarded(OWNED, desktopTarget(false)));
        final IntRect original = ws.frame;
        int nativeW = ws.contentWidth, nativeH = ws.contentHeight;
        driver.beforeResize = () -> {
            driver.beforeResize = null;
            assertTrue(engine.updateWindowFrame(ws.windowId, original.left + 20, original.top, original.right + 20, original.bottom, PRES_FLOATING));
        };
        assertFalse(engine.updateWindowFrame(ws.windowId, desktop.left, desktop.top, desktop.right, desktop.bottom, OWNED, desktopTarget(true)));
        assertEquals(original.left + 20, ws.frame.left); assertEquals(original.right + 20, ws.frame.right);
        assertEquals(nativeW, driver.actualWidth); assertEquals(nativeH, driver.actualHeight);
        assertFalse(ws.canvasGeometryUnconfirmed);
    }

    @Test public void rejectedNativeOrFixedAppCannotMintAReceiptOrForceUndo() {
        runtime.canvasTaskResizable = false;
        assertFalse(guarded(OWNED, desktopTarget(true))); // No mutation for an undo on a fixed app.
        assertEquals(desktop, ws.frame);
        assertFalse(guarded(OWNED, desktopTarget(false))); // A normal user resize still follows R4's layout path.
        assertEquals(1100, ws.frame.right);
        runtime.canvasTaskResizable = true;
        driver.resizeAnswers.add(false); driver.resizeAnswers.add(false);
        assertFalse(engine.updateWindowFrame(ws.windowId, 200, 160, 1140, 860, OWNED, desktopTarget(false)));
        assertNotEquals(ws.contentWidth, driver.actualWidth);
        assertFalse(engine.updateWindowFrame(ws.windowId, desktop.left, desktop.top, desktop.right, desktop.bottom, OWNED, desktopTarget(true)));
    }

    @Test public void cannotResizeFixedTaskButCanRestoreExistingLease() {
        runtime.canvasTaskResizable = false;
        assertFalse(area(PRES_CANVAS_AREA, 600, 400));
        assertDesktopRestored();
        runtime.canvasTaskResizable = true;
        assertTrue(area(PRES_CANVAS_AREA, 600, 400));
        runtime.canvasTaskResizable = false;
        assertTrue(area(PRES_CANVAS_RESTORE, 600, 400));
        assertDesktopRestored();
    }

    private CanvasFrameTarget currentTarget() {
        return new CanvasFrameTarget(ws.displayId, ws.taskId, ws.vdUniqueId);
    }

    private boolean guarded(String mode, CanvasFrameTarget target) {
        return engine.updateWindowFrame(ws.windowId, 200, 160, 1100, 800, mode, target);
    }

    private void assertDesktopRestored() {
        assertFalse(ws.canvasFrame);
        assertEquals(desktop, ws.frame);
        assertEquals(desktop.width(), ws.contentWidth);
        assertEquals(desktopHeight, ws.contentHeight);
    }

    @Test public void independentAxesReflowTheSameDisplayOncePerCommitAndRestoreDesktop() {
        int display = ws.displayId, task = ws.taskId;
        long surface = ws.surfaceGeneration;
        assertTrue(area(PRES_CANVAS_AREA, 800, 600));
        assertTrue(ws.canvasFrame);
        assertFalse(ws.isStageProtected());
        assertTrue(ws.toJson().contains("\"stageFrame\":false"));
        assertEquals(600, ws.contentHeight);
        int resizes = driver.resizeCount;
        assertTrue(area(PRES_CANVAS_AREA, 1080, 600));
        assertEquals(1080, ws.contentWidth);
        assertEquals(600, ws.contentHeight);
        assertTrue(area(PRES_CANVAS_AREA, 1080, 600));
        assertEquals(resizes + 1, driver.resizeCount);
        assertTrue(area(PRES_CANVAS_AREA, 1080, 820));
        assertEquals(1080, ws.contentWidth);
        assertEquals(820, ws.contentHeight);
        assertEquals(resizes + 2, driver.resizeCount);
        assertEquals(display, ws.displayId);
        assertEquals(task, ws.taskId);
        assertEquals(surface, ws.surfaceGeneration);
        assertEquals(0, driver.releaseDisplayCount);
        assertTrue(area(PRES_CANVAS_RESTORE, 0, 0));
        assertTrue(area(PRES_CANVAS_RESTORE, 0, 0));
        assertDesktopRestored();
    }

    @Test public void staleAndForeignOwnersCannotEraseOneAnothersGeometry() {
        for (String owner : new String[]{PRES_STAGE_AREA, PRES_MULTITASK_AREA}) {
            String restore = owner.equals(PRES_STAGE_AREA) ? PRES_STAGE_RESTORE : PRES_MULTITASK_RESTORE;
            assertTrue(area(owner, 600, 900));
            IntRect otherFrame = ws.frame;
            assertFalse(area(PRES_CANVAS_AREA, 1200, 500));
            assertTrue(area(PRES_CANVAS_RESTORE, 0, 0));
            assertEquals(otherFrame, ws.frame);
            assertTrue(area(restore, 0, 0));
            assertTrue(area(PRES_CANVAS_AREA, 1200, 500));
            assertFalse(area(owner, 600, 900));
            area(restore, 0, 0);
            assertTrue(ws.canvasFrame);
            assertFalse(engine.performWindowAction(ws.windowId, WIN_ACTION_STAGE_PARK, null));
            assertTrue(area(PRES_CANVAS_RESTORE, 0, 0));
            assertDesktopRestored();
        }
    }

    @Test public void fullscreenReleaseRestoresUnderlyingDesktopOnlyOnExit() {
        assertTrue(area(PRES_CANVAS_AREA, 1300, 500));
        assertTrue(engine.performWindowAction(ws.windowId, WIN_ACTION_TOGGLE_FULLSCREEN, null));
        IntRect full = ws.frame;
        assertFalse(area(PRES_CANVAS_AREA, 900, 600));
        assertTrue(area(PRES_CANVAS_RESTORE, 0, 0));
        assertEquals(PRES_FULLSCREEN, ws.presentation);
        assertEquals(full, ws.frame);
        assertTrue(engine.performWindowAction(ws.windowId, WIN_ACTION_TOGGLE_FULLSCREEN, null));
        assertDesktopRestored();
    }

    @Test public void rendererLossRestoresOnlyCanvasGeometryForAReplacementClient() {
        assertTrue(area(PRES_CANVAS_AREA, 600, 850));
        engine.detachAfterHelperDeath();
        assertDesktopRestored();
    }

    @Test public void pinnedAndExplicitLocksWinButAppOrientationAloneNeverVetoesManualCanvasSize() {
        assertTrue(config.setAppRenderResolution(APP, 720, 1280));
        assertFalse(area(PRES_CANVAS_AREA, 900, 600));
        assertTrue(config.setAppRenderResolution(APP, 0, 0));
        assertTrue(area(PRES_CANVAS_AREA, 900, 600));
        assertTrue(engine.onAppOrientationRequested(ws.taskId, ws.displayId, APP + "/Portrait", 1, true));
        assertTrue(ws.canvasFrame);
        assertTrue(area(PRES_CANVAS_AREA, 960, 640));
        assertEquals(960, ws.contentWidth);
        assertEquals(640, ws.contentHeight);
        assertTrue(area(PRES_CANVAS_RESTORE, 0, 0));
        assertDesktopRestored();
        // Returning to Canvas with a known PORTRAIT request still permits a native resize.
        assertTrue(area(PRES_CANVAS_AREA, 600, 880));
        assertEquals(880, ws.contentHeight);
        assertTrue(engine.onAppOrientationRequested(ws.taskId, ws.displayId, APP + "/Locked", 14, true));
        assertDesktopRestored();
        assertFalse(area(PRES_CANVAS_AREA, 900, 600));
        assertTrue(ws.toJson().contains("\"canvasResizeAllowed\":false"));
    }

    @Test public void fixingRenderResolutionDuringDragWinsWithoutTouchingDesktopBounds() {
        assertTrue(area(PRES_CANVAS_AREA, 1080, 700));
        assertTrue(config.setAppRenderResolution(APP, 720, 1280));
        engine.reapplyAppDpi(APP);
        assertFalse(ws.canvasFrame);
        assertEquals(desktop, ws.frame);
        assertEquals(720, ws.contentWidth);
        assertEquals(1280, ws.contentHeight);
    }

    @Test public void payloadCannotClaimAChangedTaskDisplayOrDisplayIdentity() {
        assertFalse(guarded(PRES_CANVAS_AREA, null));
        assertFalse(guarded(PRES_CANVAS_AREA, new CanvasFrameTarget(ws.displayId + 1, ws.taskId, ws.vdUniqueId)));
        assertFalse(guarded(PRES_CANVAS_AREA, new CanvasFrameTarget(ws.displayId, ws.taskId + 1, ws.vdUniqueId)));
        assertFalse(guarded(PRES_CANVAS_AREA, new CanvasFrameTarget(ws.displayId, ws.taskId, "previous-source")));
        assertFalse(guarded(PRES_CANVAS_AREA, new CanvasFrameTarget(ws.displayId, ws.taskId, null)));
        assertFalse(guarded(PRES_FLOATING, currentTarget()));
        ws.taskConfirmedDisplayId = -1;
        assertFalse(guarded(PRES_CANVAS_AREA, currentTarget()));
        assertDesktopRestored();
    }

    @Test public void delayedRestoreCannotReleaseReplacementTargetsLease() {
        CanvasFrameTarget previous = currentTarget();
        assertTrue(guarded(PRES_CANVAS_AREA, previous));
        ws.taskId++;
        assertFalse(guarded(PRES_CANVAS_RESTORE, previous));
        assertTrue(ws.canvasFrame);
        assertTrue(guarded(PRES_CANVAS_RESTORE, currentTarget()));
        assertDesktopRestored();
    }

    private boolean refresh(String owner) {
        return engine.refreshFittedSurface(ws.windowId, ws.displayId, ws.taskId, ws.vdUniqueId,
                ws.surfaceGeneration, ws.contentWidth, ws.contentHeight, ws.contentDpi, owner);
    }

    @Test public void sameNativeProducerRefreshesOncePerResizeAndOnceForRealReturn() {
        assertFalse(refresh(PRES_CANVAS_RESTORE));
        assertFalse(refresh(PRES_CANVAS_AREA));
        assertTrue(area(PRES_CANVAS_AREA, 600, 850));
        assertFalse(refresh(null)); // legacy stays restricted to multitask
        assertFalse(refresh(PRES_CANVAS_RESTORE));
        assertTrue(refresh(PRES_CANVAS_AREA));
        assertFalse(refresh(PRES_CANVAS_AREA));
        assertTrue(area(PRES_CANVAS_AREA, 600, 750));
        assertFalse(engine.refreshFittedSurface(ws.windowId, ws.displayId, ws.taskId, ws.vdUniqueId,
                ws.surfaceGeneration, ws.contentWidth, 850, ws.contentDpi, PRES_CANVAS_AREA));
        int resizes = driver.resizeCount;
        assertTrue(refresh(PRES_CANVAS_AREA));
        assertEquals(resizes, driver.resizeCount);
        assertTrue(area(PRES_CANVAS_RESTORE, 0, 0));
        assertFalse(refresh(PRES_CANVAS_AREA));
        assertTrue(refresh(PRES_CANVAS_RESTORE));
        assertFalse(refresh(PRES_CANVAS_RESTORE));
        assertDesktopRestored();
        assertEquals(3, driver.refreshes);
        assertSame(consumer, driver.refreshedSurface);
        assertEquals(0, driver.releaseDisplayCount);
    }

    @Test public void oldReturnReceiptCannotBeUsedByLateOrdinaryOrReplacementOwner() {
        assertTrue(area(PRES_CANVAS_AREA, 600, 850));
        assertTrue(area(PRES_CANVAS_RESTORE, 0, 0));
        ws.taskId++;
        assertFalse(refresh(PRES_CANVAS_RESTORE));
        ws.taskId--;
        assertTrue(area(PRES_FLOATING, 850, 650));
        assertFalse(refresh(PRES_CANVAS_RESTORE));
        assertTrue(area(PRES_CANVAS_AREA, 700, 800));
        assertTrue(area(PRES_CANVAS_RESTORE, 0, 0));
        assertTrue(area(PRES_MULTITASK_AREA, 900, 600));
        assertFalse(refresh(PRES_CANVAS_RESTORE));
        assertFalse(refresh(PRES_CANVAS_AREA));
        assertTrue(refresh(null)); // legacy works normally in its real owner
        assertEquals(1, driver.refreshes);
    }

    @Test public void failedNativeFitNeverPublishesOrClaimsUnverifiedDimensions() {
        driver.beforeResize = () -> {
            assertEquals(desktop, ws.frame);
            assertEquals(desktopHeight, ws.contentHeight);
            assertFalse(ws.canvasFrame);
            assertTrue(ws.canvasGeometryUnconfirmed);
        };
        java.util.Collections.addAll(driver.resizeAnswers, false, false, true);
        assertFalse(area(PRES_CANVAS_AREA, 1000, 500));
        assertDesktopRestored();
        assertEquals(desktop.width(), driver.actualWidth);
        assertEquals(desktopHeight, driver.actualHeight);
        assertFalse(ws.canvasGeometryUnconfirmed);
        driver.beforeResize = null;
        assertTrue(area(PRES_CANVAS_AREA, 1000, 500));
        assertEquals(1000, ws.contentWidth);
        assertEquals(500, ws.contentHeight);
    }

    @Test public void failedReturnRetainsLastVerifiedCanvasAndUncertainProducerFailsClosed() {
        assertTrue(area(PRES_CANVAS_AREA, 600, 800));
        IntRect lastCanvas = ws.frame;
        java.util.Collections.addAll(driver.resizeAnswers, false, false, true);
        assertFalse(area(PRES_CANVAS_RESTORE, 0, 0));
        assertTrue(ws.canvasFrame);
        assertEquals(lastCanvas, ws.frame);
        assertEquals(800, ws.contentHeight);
        assertFalse(ws.canvasGeometryUnconfirmed);
        java.util.Collections.addAll(driver.resizeAnswers, false, false, false, false);
        assertFalse(area(PRES_CANVAS_AREA, 1200, 600));
        assertEquals(lastCanvas, ws.frame);
        assertEquals(600, ws.contentWidth);
        assertTrue(ws.canvasGeometryUnconfirmed);
        assertFalse(refresh(PRES_CANVAS_AREA));
        assertTrue(area(PRES_CANVAS_RESTORE, 0, 0));
        assertDesktopRestored();
        assertFalse(ws.canvasGeometryUnconfirmed);
    }

    @Test public void delayedNativeVerificationDoesNotHoldSceneLockOrPublishSpeculatively() throws Exception {
        java.util.concurrent.CountDownLatch resizeEntered = new java.util.concurrent.CountDownLatch(1);
        java.util.concurrent.CountDownLatch complete = new java.util.concurrent.CountDownLatch(1);
        java.util.concurrent.ExecutorService workers = java.util.concurrent.Executors.newFixedThreadPool(2);
        int other = engine.openOrFocusWindow("com.example.other", "", 0, 0, 0, 0);
        driver.beforeResize = () -> {
            resizeEntered.countDown();
            try { assertTrue(complete.await(5, java.util.concurrent.TimeUnit.SECONDS)); }
            catch (InterruptedException interrupted) { throw new AssertionError(interrupted); }
        };
        try {
            java.util.concurrent.Future<Boolean> resize = workers.submit(() -> area(PRES_CANVAS_AREA, 1000, 700));
            assertTrue(resizeEntered.await(5, java.util.concurrent.TimeUnit.SECONDS));
            java.util.concurrent.Future<Boolean> sceneRead = workers.submit(() ->
                    !engine.getWindowSnapshot(other).canvasFrame && engine.getWindowSnapshot(ws.windowId).frame.equals(desktop));
            assertTrue(sceneRead.get(2, java.util.concurrent.TimeUnit.SECONDS));
            complete.countDown();
            assertTrue(resize.get(5, java.util.concurrent.TimeUnit.SECONDS));
        } finally {
            complete.countDown();
            workers.shutdownNow();
        }
    }

    @Test public void confirmedButSupersededTaskCannotAcquireFrameAndRecoversPreviousDimensions() {
        CanvasFrameTarget previous = currentTarget();
        driver.beforeResize = () -> { driver.beforeResize = null; ws.taskId++; };
        assertFalse(guarded(PRES_CANVAS_AREA, previous));
        assertDesktopRestored();
        assertEquals(desktop.width(), driver.actualWidth);
        assertEquals(desktopHeight, driver.actualHeight);
        assertFalse(ws.canvasGeometryUnconfirmed);
    }

    @Test public void invalidFrameAndMinimizedOrHibernatedTargetsAreRejected() {
        assertFalse(area(PRES_CANVAS_AREA, -1, 520));
        assertFalse(area(PRES_CANVAS_AREA, 600, 0));
        assertFalse(engine.updateWindowFrame(ws.windowId, Integer.MIN_VALUE, 0, Integer.MAX_VALUE, 500, PRES_CANVAS_AREA, currentTarget()));
        assertTrue(engine.performWindowAction(ws.windowId, WIN_ACTION_MINIMIZE, null));
        assertFalse(area(PRES_CANVAS_AREA, 800, 600));
        assertFalse(ws.canvasFrame);
    }
}
