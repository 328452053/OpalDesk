package io.github.lengsukq.opaldesk.daemon.platform;

import io.github.lengsukq.opaldesk.input.DisplayModeOutcome;
import org.junit.Test;
import static org.junit.Assert.*;

public class ExternalModePreviewTest {
    @Test public void sizeFailureNeverCreatesTrialAndPartialSizeSuccessRequiresRollback() {
        assertEquals(DisplayModeOutcome.REJECTED, ExternalModeSession.finishNativeSize(false, true, true, true));
        assertEquals(ExternalModeSession.PARTIAL_PREVIEW, ExternalModeSession.finishNativeSize(true, false, true, true));
        assertEquals(DisplayModeOutcome.LOGICAL_SIZE, ExternalModeSession.finishNativeSize(true, true, true, true));
        assertEquals(DisplayModeOutcome.LOGICAL_SIZE, ExternalModeSession.finishNativeSize(true, false, false, false));
    }
}
