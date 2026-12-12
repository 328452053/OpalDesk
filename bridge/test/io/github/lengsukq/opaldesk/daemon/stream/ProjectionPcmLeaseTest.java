package io.github.lengsukq.opaldesk.daemon.stream;

import io.github.lengsukq.opaldesk.daemon.plugin.sdk.projection.ProjectionResources.PcmCapture;
import java.util.Collection;
import java.util.List;
import org.junit.Test;
import static org.junit.Assert.*;

public class ProjectionPcmLeaseTest {
    static final class Capture implements PcmCapture {
        int starts,stops,updates;boolean active;
        public boolean start(boolean split,Collection<Integer> uids){starts++;active=true;return true;}
        public boolean isActive(){return active;}
        public boolean isSplitPolicyActive(){return active;}
        public void updateTargetUids(Collection<Integer> uids){updates++;}
        public void stop(){stops++;active=false;}
    }
    @Test public void retryBeforeRevokeButNeverAfter(){
        var capture=new Capture();var lease=new ProjectionPcmLease(capture);
        assertTrue(lease.start(true,List.of(12345)));lease.stop();assertFalse(lease.isActive());
        assertTrue(lease.start(true,List.of(12345)));lease.updateTargetUids(List.of(12346));
        lease.revoke();lease.revoke();lease.stop();assertFalse(lease.isActive());assertFalse(lease.isSplitPolicyActive());
        assertFalse(lease.start(false,null));lease.updateTargetUids(List.of(12347));
        assertEquals(2,capture.starts);assertEquals(2,capture.stops);assertEquals(1,capture.updates);
    }
}
