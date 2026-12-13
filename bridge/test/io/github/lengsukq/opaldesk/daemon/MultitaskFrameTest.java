package io.github.lengsukq.opaldesk.daemon;

import io.github.lengsukq.opaldesk.daemon.DisplayGeometryUtil.IntRect;
import io.github.lengsukq.opaldesk.daemon.compositor.CompositorEngine;
import io.github.lengsukq.opaldesk.daemon.compositor.VirtualDisplayPool;
import io.github.lengsukq.opaldesk.daemon.ipc.BridgeProtocol;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import java.io.File;
import static org.junit.Assert.*;

public class MultitaskFrameTest {
    @Rule public TemporaryFolder tmp = new TemporaryFolder();
    private CompositorEngine engine;
    private int window;
    private IntRect ordinary;

    @Before public void setUp() {
        DaemonConfig config = new DaemonConfig(new File(tmp.getRoot(), "multitask.conf"));
        config.updateRuntimeConfig(BridgeProtocol.INPUT_BACKEND_AUTO, 4, 1920, 1200, 240);
        engine = new CompositorEngine(config,
                new VirtualDisplayPool(new CompositorEngineTest.RecordingDriver(), 4, false),
                new CompositorEngineTest.FakeRuntime(), null);
        window = engine.openOrFocusWindow("com.example.notes", "", 0, 0, 0, 0);
        engine.updateWindowFrame(window, 200, 160, 1000, 760, BridgeProtocol.PRES_FLOATING);
        ordinary = engine.getWindowSnapshot(window).frame;
    }

    private boolean command(String mode) {
        return engine.updateWindowFrame(window, 416, 130, 1900, 1160, mode);
    }

    @Test public void repeatedFitsAndRendererLossKeepOneRestorableOriginal() {
        assertTrue(command(BridgeProtocol.PRES_MULTITASK_AREA));
        assertTrue(engine.updateWindowFrame(window, 450, 140, 1850, 1120, BridgeProtocol.PRES_MULTITASK_AREA));
        assertEquals(new IntRect(450, 140, 1850, 1120), engine.getWindowSnapshot(window).frame);
        engine.detachAfterHelperDeath();
        assertTrue(engine.getWindowSnapshot(window).toJson().contains("\"multitaskFrame\":true"));
        assertTrue(command(BridgeProtocol.PRES_MULTITASK_RESTORE));
        assertFalse(engine.getWindowSnapshot(window).multitaskFrame);
        assertEquals(ordinary, engine.getWindowSnapshot(window).frame);
        assertTrue(command(BridgeProtocol.PRES_MULTITASK_RESTORE));
        assertEquals(ordinary, engine.getWindowSnapshot(window).frame);
    }

    @Test public void lateMultitaskRestoreCannotChangeStageGeometry() {
        assertTrue(command(BridgeProtocol.PRES_STAGE_AREA));
        IntRect stage = engine.getWindowSnapshot(window).frame;
        assertFalse(command(BridgeProtocol.PRES_MULTITASK_AREA));
        assertTrue(command(BridgeProtocol.PRES_MULTITASK_RESTORE));
        assertEquals(stage, engine.getWindowSnapshot(window).frame);
        assertTrue(command(BridgeProtocol.PRES_STAGE_RESTORE));
        assertEquals(ordinary, engine.getWindowSnapshot(window).frame);
    }

    @Test public void oldStageActionsCannotOverwriteNewWorkspace() {
        assertTrue(command(BridgeProtocol.PRES_MULTITASK_AREA));
        assertFalse(command(BridgeProtocol.PRES_STAGE_RESTORE));
        assertFalse(command(BridgeProtocol.PRES_STAGE_AREA));
        assertTrue(engine.getWindowSnapshot(window).multitaskFrame);
        assertTrue(command(BridgeProtocol.PRES_MULTITASK_RESTORE));
        assertEquals(ordinary, engine.getWindowSnapshot(window).frame);
    }

    @Test public void staleBackgroundOrFullscreenTargetNeverResizes() {
        int other = engine.openOrFocusWindow("com.example.browser", "", 0, 0, 0, 0);
        assertTrue(engine.getWindowSnapshot(other).focused);
        assertFalse(command(BridgeProtocol.PRES_MULTITASK_AREA));
        assertEquals(ordinary, engine.getWindowSnapshot(window).frame);
        engine.performWindowAction(window, BridgeProtocol.WIN_ACTION_FOCUS, null);
        engine.performWindowAction(window, BridgeProtocol.WIN_ACTION_TOGGLE_FULLSCREEN, null);
        assertFalse(command(BridgeProtocol.PRES_MULTITASK_AREA));
        assertEquals(BridgeProtocol.PRES_FULLSCREEN, engine.getWindowSnapshot(window).presentation);
    }
}
