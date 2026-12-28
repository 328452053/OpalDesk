package io.github.lengsukq.opaldesk.daemon.input;

import android.view.InputDevice;
import org.junit.Test;
import static org.junit.Assert.*;

public final class CompositePeripheralSelectionTest {
    @Test public void candidateMustBeAnExternalMouseAndControllerOnOneDescriptor() {
        int reported = 0x01002313;
        assertTrue(BetaPeripheralPolicy.isCompositeMouse("HID", reported, false, true));
        assertFalse(BetaPeripheralPolicy.isCompositeMouse("mouse", InputDevice.SOURCE_MOUSE, false, true));
        assertFalse(BetaPeripheralPolicy.isCompositeMouse("pad", InputDevice.SOURCE_GAMEPAD, false, true));
        assertFalse(BetaPeripheralPolicy.isCompositeMouse("HID", reported, true, true));
        assertFalse(BetaPeripheralPolicy.isCompositeMouse("HID", reported, false, false));
        assertFalse(BetaPeripheralPolicy.isCompositeMouse("OpalDesk Virtual", reported, false, true));
        assertFalse(BetaPeripheralPolicy.isCompositeMouse("opaldesk virtual", reported, false, true));
        assertFalse(BetaPeripheralPolicy.isCompositeMouse("touch", reported | InputDevice.SOURCE_TOUCHSCREEN, false, true));
        assertFalse(BetaPeripheralPolicy.isCompositeMouse("pen", reported | InputDevice.SOURCE_STYLUS, false, true));
        assertEquals(BetaPeripheralPolicy.Kind.GAMEPAD,
                BetaPeripheralPolicy.classifyGlobal("HID", reported, 1, false, true));
        assertEquals(-1, BetaPeripheralPolicy.globalTarget(BetaPeripheralPolicy.Kind.GAMEPAD, 51));
    }

    @Test public void noSelectionByDefaultAndOnlyTheChosenDeviceAndPhysicalIdentityMatch() {
        CompositePeripheralSelection lease = new CompositePeripheralSelection();
        assertFalse(lease.matches(32, "abc", 51, "local:screen"));
        assertTrue(lease.select(32, "abc", 51, "local:screen"));
        assertTrue(lease.matches(32, "abc", 51, "local:screen"));
        assertFalse(lease.matches(33, "abc", 51, "local:screen"));
        assertFalse(lease.matches(32, "other", 51, "local:screen"));
        assertFalse(lease.matches(32, "abc", 52, "local:screen"));
        assertFalse(lease.matches(32, "abc", 51, "local:replacement"));
        assertFalse(lease.select(33, "other", 51, "local:screen"));
    }

    @Test public void selectedAssociationIsVerifiedAndReleasedWithoutChangingOrdinaryGamepadRouting() {
        CompositePeripheralSelection lease = new CompositePeripheralSelection();
        int outer = 51;
        String uid = "local:screen";
        assertTrue(lease.select(32, "abc", outer, uid));
        int defaultPadTarget = BetaPeripheralPolicy.globalTarget(BetaPeripheralPolicy.Kind.GAMEPAD, outer);
        assertEquals(-1, defaultPadTarget);
        int target = lease.matches(32, "abc", outer, uid) ? outer : defaultPadTarget;
        assertEquals(outer, target);
        BetaPeripheralBinding binding = new BetaPeripheralBinding("abc", target, uid, -1, 0, true);
        assertEquals(BetaPeripheralBinding.Observation.TARGET, binding.observe(outer, uid));
        assertTrue(lease.matches(32, "abc", outer, uid));
        binding.phase = BetaPeripheralBinding.Phase.BOUND;
        assertEquals(BetaPeripheralBinding.Observation.OTHER, binding.observe(52, "local:foreign"));
        // A stop, explicit release or unplug all revoke the same lease before native cleanup.
        lease.clear();
        assertFalse(lease.matches(32, "abc", outer, uid));
        assertEquals(-1, lease.matches(32, "abc", outer, uid) ? outer : defaultPadTarget);
        binding.beginRelease(10);
        assertEquals(BetaPeripheralBinding.Phase.RELEASING, binding.phase);
        binding.removalSent = true;
        assertFalse(binding.releaseSettled(binding.observe(-1, null), false, 20));
        assertTrue(binding.releaseSettled(binding.observe(-1, null), false, 20 + BetaPeripheralBinding.SETTLE_MS));
    }

    @Test public void releaseDoesNotAutomaticallyReclaimOnReconnection() {
        CompositePeripheralSelection lease = new CompositePeripheralSelection();
        assertTrue(lease.select(32, "abc", 51, "local:screen"));
        lease.clear();
        assertEquals(CompositePeripheralSelection.NONE, lease.id());
        assertFalse(lease.matches(32, "abc", 51, "local:screen"));
        assertFalse(lease.select(0, "abc", 51, "local:screen"));
        assertFalse(lease.select(32, "abc", 0, "local:screen"));
        assertFalse(lease.select(32, "abc", 51, "virtual:screen"));
        assertFalse(lease.select(32, "abc", 51, "wifi:screen"));
        assertFalse(lease.select(32, "abc", 51, null));
        assertFalse(lease.select(32, "a\nb", 51, "local:screen"));
        assertTrue(lease.select(33, "abc", 51, "local:screen"));
    }
}
