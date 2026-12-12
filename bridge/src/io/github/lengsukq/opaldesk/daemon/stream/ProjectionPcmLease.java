package io.github.lengsukq.opaldesk.daemon.stream;

import io.github.lengsukq.opaldesk.daemon.plugin.sdk.projection.ProjectionResources.PcmCapture;
import java.util.Collection;
import java.util.Objects;

/** One capture per admitted projection lease. Stop permits retry; revoke is permanent. */
final class ProjectionPcmLease implements PcmCapture {
    private final PcmCapture delegate;
    private boolean revoked;
    ProjectionPcmLease(PcmCapture delegate){this.delegate=Objects.requireNonNull(delegate);}
    @Override public synchronized boolean start(boolean splitByUid,Collection<Integer> uids){
        return !revoked && delegate.start(splitByUid,uids);
    }
    @Override public synchronized boolean isActive(){return !revoked&&delegate.isActive();}
    @Override public synchronized boolean isSplitPolicyActive(){return !revoked&&delegate.isSplitPolicyActive();}
    @Override public synchronized void updateTargetUids(Collection<Integer> uids){if(!revoked)delegate.updateTargetUids(uids);}
    @Override public synchronized void stop(){if(!revoked)delegate.stop();}
    synchronized void revoke(){if(revoked)return;revoked=true;delegate.stop();}
}
