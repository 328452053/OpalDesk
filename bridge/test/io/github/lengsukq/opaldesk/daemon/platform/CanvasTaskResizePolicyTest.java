package io.github.lengsukq.opaldesk.daemon.platform;

import java.util.Collections;
import org.junit.Test;
import static org.junit.Assert.*;

public class CanvasTaskResizePolicyTest {
    static class Info { int resizeMode; Info(int v) { resizeMode = v; } }
    static class Task {
        int taskId = 39, displayId = 8, resizeMode;
        Info topActivityInfo;
        Task(int root, int top) { resizeMode = root; topActivityInfo = new Info(top); }
    }
    private boolean allows(int root, int top) {
        return CanvasTaskResizePolicy.allows(Collections.singletonList(new Task(root, top)), 39, 8);
    }
    @Test public void acceptsIndependentResizeRegardlessOfRequestedOrientation() {
        assertTrue(allows(1, 2)); assertTrue(allows(2, -1)); assertTrue(allows(-1, 4));
    }
    @Test public void restrictiveRootOrActivityWinsEvenUnderSystemCompatibilityOverride() {
        for (int fixed : new int[]{0, 3, 5, 6, 7, 99}) {
            assertFalse(allows(2, fixed)); assertFalse(allows(fixed, 4));
        }
        assertFalse(allows(-1, -1));
    }
    @Test public void rejectsMissingOrReassignedSource() {
        assertFalse(CanvasTaskResizePolicy.allows(null,39,8));
        assertFalse(CanvasTaskResizePolicy.allows(Collections.singletonList(new Task(2,2)),39,9));
        assertFalse(CanvasTaskResizePolicy.allows(Collections.singletonList(new Task(2,2)),40,8));
    }
}
