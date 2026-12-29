package io.github.lengsukq.opaldesk.daemon.input;

import io.github.lengsukq.opaldesk.input.MouseCrossing;
import org.junit.Test;

import static org.junit.Assert.*;

public class GlobalMouseCrossingPolicyTest {
    @Test public void crossesAcrossSharedSeamAndMapsTargetPoint() {
        GlobalMouseCrossingPolicy policy = new GlobalMouseCrossingPolicy();
        GlobalMouseCrossingPolicy.SeamConfig cfg = new GlobalMouseCrossingPolicy.SeamConfig(
                5, GlobalMouseCrossingPolicy.SIDE_ABOVE, 1600, 1000, 2560, 1440, -480);
        policy.configure(cfg, 0);

        // Approach from interior.
        assertNull(policy.evaluate(0, 800f, 500f, false, 10L));
        // Hit top edge: dwell starts.
        assertNull(policy.evaluate(0, 800f, 0f, false, 20L));
        assertTrue(policy.hasPendingDwell());
        // Too early.
        assertNull(policy.evaluate(0, 800f, 0f, false, 179L));
        // Dwell satisfied.
        GlobalMouseCrossingPolicy.Decision decision = policy.evaluate(0, 800f, 0f, false, 180L);
        assertNotNull(decision);
        assertEquals(0, decision.sourceDisplayId);
        assertEquals(5, decision.targetDisplayId);
        assertEquals(1280f, decision.targetX, 0.5f);
        assertEquals(1438f, decision.targetY, 0.5f);
    }

    @Test public void suppressesCrossingDuringDragAndOutsideStaggeredSeam() {
        GlobalMouseCrossingPolicy policy = new GlobalMouseCrossingPolicy();
        GlobalMouseCrossingPolicy.SeamConfig cfg = new GlobalMouseCrossingPolicy.SeamConfig(
                3, GlobalMouseCrossingPolicy.SIDE_RIGHT, 1000, 800, 1000, 800, 400);
        policy.configure(cfg, 0);

        // Outside shared seam (y=200 < 400).
        assertNull(policy.evaluate(0, 500f, 200f, false, 10L));
        assertNull(policy.evaluate(0, 999f, 200f, false, 20L));
        assertNull(policy.evaluate(0, 999f, 200f, false, 200L));

        // Inside shared seam, but button held (dragging).
        assertNull(policy.evaluate(0, 500f, 600f, false, 300L));
        assertNull(policy.evaluate(0, 999f, 600f, true, 310L));
        assertNull(policy.evaluate(0, 999f, 600f, true, 490L));
        assertFalse(policy.hasPendingDwell());
    }

    @Test public void enforcesCooldownAndFreshInteriorApproachAfterSwitch() {
        GlobalMouseCrossingPolicy policy = new GlobalMouseCrossingPolicy();
        GlobalMouseCrossingPolicy.SeamConfig cfg = new GlobalMouseCrossingPolicy.SeamConfig(
                7, GlobalMouseCrossingPolicy.SIDE_RIGHT, 1000, 800, 1000, 800, 0);
        policy.configure(cfg, 0);

        assertNull(policy.evaluate(0, 500f, 400f, false, 1L));
        assertNull(policy.evaluate(0, 999f, 400f, false, 10L));
        assertNotNull(policy.evaluate(0, 999f, 400f, false, 170L));

        // During cooldown, cannot immediately bounce back even from interior.
        assertNull(policy.evaluate(7, 400f, 400f, false, 200L));
        assertNull(policy.evaluate(7, 0f, 400f, false, 210L));
        assertNull(policy.evaluate(7, 0f, 400f, false, 380L));

        // After cooldown, staying at the edge still requires moving away into interior first.
        assertNull(policy.evaluate(7, 0f, 400f, false, 600L));
        assertNull(policy.evaluate(7, 0f, 400f, false, 780L));
        assertNull(policy.evaluate(7, 40f, 400f, false, 790L));
        assertNull(policy.evaluate(7, 0f, 400f, false, 800L));
        assertNotNull(policy.evaluate(7, 0f, 400f, false, 960L));
    }

    @Test public void rejectsInvalidCoordinatesAndUnknownDisplays() {
        GlobalMouseCrossingPolicy policy = new GlobalMouseCrossingPolicy();
        GlobalMouseCrossingPolicy.SeamConfig cfg = new GlobalMouseCrossingPolicy.SeamConfig(
                2, GlobalMouseCrossingPolicy.SIDE_LEFT, 1000, 800, 1000, 800, 0);
        policy.configure(cfg, 0);

        assertNull(policy.evaluate(99, 500f, 400f, false, 10L));
        assertNull(policy.evaluate(0, Float.NaN, 400f, false, 20L));
        assertNull(policy.evaluate(0, -1f, 400f, false, 30L));
        assertNull(policy.evaluate(0, 1000f, 400f, false, 40L));
    }

    @Test public void matchesUniqueExternalCursorDescriptorEvenWhenNamesCoincide() {
        String mouse = "    10: Mouse\n      Classes: CURSOR | EXTERNAL\n      Path: /dev/input/event3\n"
                + "      Enabled: true\n      Descriptor: chosen\n";
        String other = mouse.replace("chosen", "other").replace("event3", "event4").replace("10:", "11:");
        String header = "Event Hub State:\n  Devices:\n";
        String footer = "Input Reader State:\n";
        String valid = header + other + mouse + footer;
        assertEquals("/dev/input/event3", GlobalMouseCrossingPolicy.mouseNode(valid, "chosen"));
        assertEquals("/dev/input/event3", GlobalMouseCrossingPolicy.mouseNode(
                valid.replace("Input Reader State:", "Input Reader State (Nums of device: 21):"), "chosen"));
        assertNull(GlobalMouseCrossingPolicy.mouseNode(valid, "unknown"));
        assertNull(GlobalMouseCrossingPolicy.mouseNode(valid.replace("other", "chosen"), "chosen"));
        assertNull(GlobalMouseCrossingPolicy.mouseNode(valid.replace("event3", "event3/../other"), "chosen"));
        assertNull(GlobalMouseCrossingPolicy.mouseNode(valid.replace("Enabled: true", "Enabled: false"), "chosen"));
        assertNull(GlobalMouseCrossingPolicy.mouseNode(header + mouse, "chosen"));
        for (String compound : new String[]{"TOUCHPAD", "JOYSTICK", "KEYBOARD"}) {
            assertNull(GlobalMouseCrossingPolicy.mouseNode(valid.replace("CURSOR", "CURSOR | " + compound), "chosen"));
        }
        assertFalse(MouseCrossing.dedicated("Composite", 0x1002313, 1, false, true));
    }

    @Test public void samplesLastMoveAndCommitsIdleDwellWithoutMoreMotion() {
        GlobalMouseCrossingPolicy policy = new GlobalMouseCrossingPolicy();
        policy.configure(new GlobalMouseCrossingPolicy.SeamConfig(3, 1, 1000, 800, 1000, 800, 0), 0);
        GlobalMouseCrossingPolicy.Samples samples = new GlobalMouseCrossingPolicy.Samples();
        assertEquals(-1, samples.timeout(0L, policy));
        assertNull(policy.evaluate(0, 700f, 400f, false, 0L));
        samples.observe(2, 0, 20, 1L, policy);
        samples.observe(2, 0, 20, 15L, policy);
        assertEquals(2, samples.timeout(15L, policy));
        samples.sampled();
        assertNull(policy.evaluate(0, 999f, 400f, false, 17L));
        assertEquals(160, samples.timeout(17L, policy));
        assertEquals(0, samples.timeout(177L, policy));
        assertNotNull(policy.evaluate(0, 999f, 400f, false, 177L));
        assertEquals(-1, samples.timeout(177L, policy));
    }

    @Test public void releasingOnlyOneOfTwoButtonsNeverRearmsCrossing() {
        GlobalMouseCrossingPolicy policy = new GlobalMouseCrossingPolicy();
        policy.configure(new GlobalMouseCrossingPolicy.SeamConfig(3, 1, 1000, 800, 1000, 800, 0), 0);
        GlobalMouseCrossingPolicy.Samples samples = new GlobalMouseCrossingPolicy.Samples();
        assertNull(policy.evaluate(0, 700f, 400f, false, 0L));
        assertNull(policy.evaluate(0, 999f, 400f, false, 17L));
        samples.observe(1, 0x110, 1, 20L, policy);
        samples.observe(1, 0x113, 1, 25L, policy);
        samples.observe(1, 0x110, 0, 35L, policy);
        samples.observe(2, 1, 10, 40L, policy);
        assertEquals(-1, samples.timeout(177L, policy));
        samples.observe(1, 0x113, 0, 200L, policy);
        samples.observe(2, 0, 5, 205L, policy);
        assertEquals(16, samples.timeout(205L, policy));
        assertNull(policy.evaluate(0, 999f, 400f, false, 221L));
        assertFalse(policy.hasPendingDwell());
    }

    @Test public void reconfigurationDropsPreviousDwellAndNeedsFreshApproach() {
        GlobalMouseCrossingPolicy policy = new GlobalMouseCrossingPolicy();
        policy.configure(new GlobalMouseCrossingPolicy.SeamConfig(3, 1, 1000, 800, 1000, 800, 0), 0);
        assertNull(policy.evaluate(0, 500f, 400f, false, 0L));
        assertNull(policy.evaluate(0, 999f, 400f, false, 17L));
        assertTrue(policy.hasPendingDwell());
        policy.configure(new GlobalMouseCrossingPolicy.SeamConfig(5, 1, 1000, 800, 1000, 800, 0), 0);
        assertNull(policy.evaluate(0, 999f, 400f, false, 180L));
        assertFalse(policy.hasPendingDwell());
    }

    @Test public void minimumOverlapUsesTheSameMiddleHalfAsHelper() {
        GlobalMouseCrossingPolicy policy = new GlobalMouseCrossingPolicy();
        // External starts at y=752. The 48 px overlap has 12 px margins on either side.
        policy.configure(new GlobalMouseCrossingPolicy.SeamConfig(3, 1, 1000, 800, 1000, 800, 752), 0);
        assertNull(policy.evaluate(0, 800f, 763f, false, 0L));
        assertNull(policy.evaluate(0, 999f, 763f, false, 15L));
        assertFalse(policy.hasPendingDwell());
        assertNull(policy.evaluate(0, 800f, 764f, false, 30L));
        assertNull(policy.evaluate(0, 999f, 764f, false, 50L));
        assertTrue(policy.hasPendingDwell());
        assertEquals(12f, policy.evaluate(0, 999f, 764f, false, 210L).targetY, 0f);
    }

    @Test public void stalledOrDisconnectedHelperCannotReviveExpiredMonitor() {
        GlobalMouseCrossingPolicy.Heartbeat heartbeat = new GlobalMouseCrossingPolicy.Heartbeat(10L);
        assertTrue(heartbeat.renew(1510L));
        assertEquals(1, heartbeat.remaining(7509L));
        assertFalse(heartbeat.renew(7510L));
        assertEquals(0, heartbeat.remaining(8100L));
    }
}
