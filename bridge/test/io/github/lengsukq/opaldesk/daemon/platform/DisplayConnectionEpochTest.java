package io.github.lengsukq.opaldesk.daemon.platform;

import org.junit.Test;
import static org.junit.Assert.*;

public class DisplayConnectionEpochTest {
    @Test public void reconnectSamePanelAndSameLogicalIdDoesNotReuseLease() {
        DisplayConnectionEpoch epoch = new DisplayConnectionEpoch();
        String first = epoch.token(27, "panel");
        assertNotNull(first);
        assertFalse(first.contains("panel"));
        assertEquals(first, epoch.token(27, "panel"));
        epoch.invalidate(27);
        assertNotEquals(first, epoch.token(27, "panel"));
    }

    @Test public void differentPanelNoIdentityAndPrimaryCannotReuseLease() {
        DisplayConnectionEpoch epoch = new DisplayConnectionEpoch();
        String first = epoch.token(27, "panel-A");
        assertNotEquals(first, epoch.token(27, "panel-B"));
        assertNull(epoch.token(0, "phone"));
        assertNull(epoch.token(27, null));
    }
}
