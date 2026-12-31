package io.github.lengsukq.opaldesk.daemon.platform;

import android.view.Display;

import java.util.function.Supplier;

import org.junit.Test;

import static org.junit.Assert.*;

/** Logical Display 0 observations, not evidence of an illuminated physical panel. */
public final class HostWakeObservationLifecycleTest {
    private final HostScreenBroadcastReconciler evidence = new HostScreenBroadcastReconciler();
    private final HostPhysicalScreenOffTest.FakeDisplayManager manager =
            new HostPhysicalScreenOffTest.FakeDisplayManager();

    @Test public void rejectedRestoreThenCommittedOnMayReconcileTheSameBlackout() {
        evidence.beginBlackout(100);
        state(Display.STATE_OFF, Display.STATE_OFF);
        evidence.observationProbe(manager, true).get();
        manager.accept = false;
        assertEquals(LogicalHostDisplayPower.Outcome.REJECTED,
                LogicalHostDisplayPower.request(manager, true, () -> {}));
        assertEquals(1, manager.requests);
        // Screen-on notification arrived after the rejected restore. An incomplete ON is not enough.
        state(Display.STATE_ON, Display.STATE_OFF);
        assertFalse(evidence.reconcileLogical(manager, 200));
        assertEquals(1, manager.requests);
        state(Display.STATE_ON, Display.STATE_ON);
        assertTrue(evidence.reconcileLogical(manager, 220));
        assertEquals(2, manager.requests);
        assertEquals(Display.STATE_UNKNOWN, manager.requestedState);
    }

    @Test public void aNewBlackoutRejectsPriorEvidenceAndItsLateSamples() {
        evidence.beginBlackout(100);
        state(Display.STATE_OFF, Display.STATE_OFF);
        Supplier<String> prior = evidence.observationProbe(manager, true);
        prior.get();
        evidence.beginBlackout(200);
        prior.get();
        state(Display.STATE_ON, Display.STATE_ON);
        assertFalse(evidence.reconcileLogical(manager, 230));
        assertEquals(0, manager.requests);
    }

    @Test public void anotherDisplayCannotSupplyOffEvidenceOrReceiveTheReset() {
        evidence.beginBlackout(100);
        manager.info.displayId = 7;
        state(Display.STATE_OFF, Display.STATE_OFF);
        evidence.observationProbe(manager, true).get();
        manager.info.displayId = Display.DEFAULT_DISPLAY;
        state(Display.STATE_ON, Display.STATE_ON);
        assertFalse(evidence.reconcileLogical(manager, 120));

        state(Display.STATE_OFF, Display.STATE_OFF);
        evidence.observationProbe(manager, true).get();
        manager.info.displayId = 7;
        state(Display.STATE_ON, Display.STATE_ON);
        assertFalse(evidence.reconcileLogical(manager, 130));
        assertEquals(0, manager.requests);
    }

    private void state(int requested, int committed) {
        manager.info.state = requested;
        manager.info.committedState = committed;
    }
}
