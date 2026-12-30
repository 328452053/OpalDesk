package io.github.lengsukq.opaldesk.daemon.platform;

import java.util.List;
import java.util.Map;
import org.junit.Test;

import static io.github.lengsukq.opaldesk.daemon.platform.ReplayLaunchCheck.*;
import static org.junit.Assert.*;

public class WorkspaceReplayTaskCheckTest {
    @Test public void absentOrTruncatedQueriesRemainFailClosed() {
        assertEquals(TASK_QUERY_UNAVAILABLE, TaskApiAdapter.checkReplayTaskLists(
                "com.fixture.maps", 0, Map.of(), List.of(), List.of(), 256));
        assertEquals(TASK_QUERY_UNAVAILABLE, TaskApiAdapter.checkReplayTaskLists(
                "com.fixture.maps", 0, Map.of(), List.of(new Object()), null, 256));
        assertEquals(TASK_QUERY_UNAVAILABLE, TaskApiAdapter.checkReplayTaskLists(
                "com.fixture.maps", 0, Map.of(), List.of(new Object()), List.of(new Object()), 1));
        assertEquals(TASK_METADATA_UNVERIFIED, TaskApiAdapter.checkReplayTaskLists(
                "com.fixture.maps", 0, Map.of(), List.of(new Object()), List.of(), 256));
    }

    @Test public void pinnedShortcutCannotUseAbsentTruncatedOrUnidentifiedTaskData() {
        assertTrue(TaskApiAdapter.hasConflictingShortcutTasks("com.fixture", 0, null, 256));
        assertTrue(TaskApiAdapter.hasConflictingShortcutTasks("com.fixture", 0, List.of(), 256));
        assertTrue(TaskApiAdapter.hasConflictingShortcutTasks("com.fixture", 0, List.of(new Object()), 1));
        assertTrue(TaskApiAdapter.hasConflictingShortcutTasks("com.fixture", 0, List.of(new Object()), 256));
        assertFalse(TaskApiAdapter.hasConflictingShortcutTasks("com.fixture", 0, List.of(new FinishedTask()), 256));
    }

    public static final class FinishedTask {
        public final boolean isRunning = false;
        public final int numActivities = 0;
    }

    @Test public void recentTaskCannotBeTreatedAsOwnedFromWindowIdOrMatchingPackageAlone() {
        assertEquals(UNOWNED_RECENT_TASK,
                TaskApiAdapter.checkReplayTaskOwnership(true, 315, 38, false, Map.of()));
        assertEquals(UNOWNED_RUNNING_TASK,
                TaskApiAdapter.checkReplayTaskOwnership(true, 315, 38, true, Map.of()));
        assertEquals(UNOWNED_RECENT_TASK,
                TaskApiAdapter.checkReplayTaskOwnership(true, 315, 0, false, Map.of(315, 38)));
        assertEquals(UNOWNED_RUNNING_TASK,
                TaskApiAdapter.checkReplayTaskOwnership(true, 315, 39, true, Map.of(315, 38)));
        assertEquals(UNOWNED_RUNNING_TASK,
                TaskApiAdapter.checkReplayTaskOwnership(false, 315, 38, true, Map.of(315, 38)));
        assertEquals(CLEAR, TaskApiAdapter.checkReplayTaskOwnership(true, 315, 38, false, Map.of(315, 38)));
    }
}
