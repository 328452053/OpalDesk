package io.github.lengsukq.opaldesk.daemon.input;

import io.github.lengsukq.opaldesk.input.MouseCrossing;
import org.junit.Test;

import static io.github.lengsukq.opaldesk.daemon.input.GlobalMouseCrossingPolicy.*;
import static org.junit.Assert.*;

public class GlobalMouseCrossingPolicyTest {
    private final GlobalMouseCrossingPolicy policy = new GlobalMouseCrossingPolicy();
    private final Samples samples = new Samples();

    private void configure(int side, int display) {
        policy.configure(new SeamConfig(2, side, 3200, 2136, 2560, 1440, 348), display);
        samples.synchronizeButtons(0, policy);
    }

    private Decision move(int display, int x, int y, int dx, int dy, int time) {
        samples.observe(2, 0, dx, time, policy);
        samples.observe(2, 1, dy, time, policy);
        return samples.evaluate(policy, display, x, y, time + 16);
    }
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
        samples.synchronizeButtons(0, policy);
        assertEquals(-1, samples.timeout(0L, policy));
        assertNull(samples.evaluate(policy, 0, 700f, 400f, 0L));
        // Rapid reports within the 4 ms cap coalesce before the next sample.
        samples.observe(2, 0, 20, 1L, policy);
        samples.observe(2, 0, 20, 2L, policy);
        assertEquals(2, samples.timeout(2L, policy));
        assertEquals(0, samples.timeout(4L, policy));
        samples.sampled();
        assertNull(samples.evaluate(policy, 0, 999f, 400f, 17L));
        assertEquals(160, samples.timeout(17L, policy));
        // First motion after the 4 ms cap evaluates immediately with zero extra batch delay.
        samples.observe(2, 0, 2, 30L, policy);
        assertEquals(0, samples.timeout(30L, policy));
        samples.sampled();
        assertEquals(0, samples.timeout(177L, policy));
        assertNotNull(policy.evaluate(0, 999f, 400f, false, 177L));
        assertEquals(-1, samples.timeout(177L, policy));
    }

    @Test public void releasingOnlyOneOfTwoButtonsBlocksAndFullReleaseKeepsArmed() {
        GlobalMouseCrossingPolicy policy = new GlobalMouseCrossingPolicy();
        policy.configure(new GlobalMouseCrossingPolicy.SeamConfig(3, 1, 1000, 800, 1000, 800, 0), 0);
        GlobalMouseCrossingPolicy.Samples samples = new GlobalMouseCrossingPolicy.Samples();
        samples.synchronizeButtons(0, policy);
        assertNull(samples.evaluate(policy, 0, 700f, 400f, 0L));
        assertNull(samples.evaluate(policy, 0, 999f, 400f, 17L));
        samples.observe(1, 0x110, 1, 20L, policy);
        samples.observe(1, 0x113, 1, 25L, policy);
        samples.observe(1, 0x110, 0, 35L, policy);
        samples.observe(2, 0, 10, 40L, policy);
        assertTrue(samples.buttonsHeld());
        assertEquals(-1, samples.timeout(177L, policy));
        assertNull(samples.evaluate(policy, 0, 999f, 400f, 177L));
        samples.observe(1, 0x113, 0, 200L, policy);
        assertFalse(samples.buttonsHeld());
        // Pre-click motion was dropped, so a small nudge does not cross immediately.
        samples.observe(2, 0, 5, 205L, policy);
        assertEquals(0, samples.timeout(205L, policy));
        assertNull(samples.evaluate(policy, 0, 999f, 400f, 205L));
        // Armed state survives clicking, so a deliberate outward push crosses without pulling back.
        samples.observe(2, 0, 4, 215L, policy);
        assertNotNull(samples.evaluate(policy, 0, 999f, 400f, 215L));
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
        Heartbeat heartbeat = new Heartbeat(10L);
        assertTrue(heartbeat.renew(1510L));
        assertEquals(1, heartbeat.remaining(7509L));
        assertFalse(heartbeat.renew(7510L));
        assertEquals(0, heartbeat.remaining(8100L));
    }

    @Test public void inwardAndOutwardDirectionsDependOnTheCurrentScreen() {
        for (int side = SIDE_LEFT; side <= SIDE_BELOW; side++) {
            for (int display : new int[] {0, 2}) {
                configure(side, display);
                int face = facingSide(side, display == 0);
                int dx = face == SIDE_LEFT ? -1 : face == SIDE_RIGHT ? 1 : 0;
                int dy = face == SIDE_ABOVE ? -1 : face == SIDE_BELOW ? 1 : 0;
                int w = display == 0 ? 3200 : 2560;
                int h = display == 0 ? 2136 : 1440;
                int x = dx == 0 ? w / 2 : dx < 0 ? 0 : w - 1;
                int y = dy == 0 ? h / 2 : dy < 0 ? 0 : h - 1;
                assertNull(move(display, w / 2, h / 2, dx, dy, 0));
                Decision result = move(display, x, y, dx * 8, dy * 8, 20);
                assertNotNull(result);
                assertEquals(display, result.sourceDisplayId);
                assertEquals(display == 0 ? 2 : 0, result.targetDisplayId);
                assertFalse(policy.hasPendingDwell());
                assertEquals(-1, samples.timeout(36, policy));
            }
        }
    }

    @Test public void fastPushCrossesFullContainedEdgeWhileOverhangRejectsDwellAndStaggerBlocksBoth() {
        configure(SIDE_LEFT, 0);
        assertNull(move(0, 500, 700, -20, 0, 0));
        assertNull(move(0, 5, 700, -20, 0, 20));
        assertNull(move(0, 0, 700, -3, 0, 40));
        assertNull(move(0, 0, 700, -4, 0, 60));
        assertNotNull(move(0, 0, 700, -1, 0, 80));
        for (int y : new int[] {5, 300, 371, 1764, 2000}) {
            configure(SIDE_LEFT, 0);
            assertNull(move(0, 500, y, -1, 0, 0));
            Decision pushed = move(0, 0, y, -40, 0, 20);
            assertNotNull("Expected push crossing at y=" + y, pushed);
            assertEquals(2558f, pushed.targetX, 0f);
            assertTrue(pushed.targetY >= 0f && pushed.targetY <= 1439f);
            assertFalse(policy.hasPendingDwell());
        }
        configure(SIDE_LEFT, 0);
        assertNull(policy.evaluate(0, 500f, 2000f, false, 0L));
        assertNull(policy.evaluate(0, 0f, 2000f, false, 20L));
        assertFalse(policy.hasPendingDwell());
        assertNull(policy.evaluate(0, 0f, 2000f, false, 220L));
        policy.configure(new SeamConfig(2, SIDE_RIGHT, 1000, 800, 1000, 800, 400), 0);
        assertNull(move(0, 500, 200, 20, 0, 0));
        assertNull(move(0, 999, 200, 40, 0, 20));
        assertFalse(policy.hasPendingDwell());
        assertNull(policy.evaluate(0, 999f, 200f, false, 220L));
    }

    @Test public void slidesReversalsAndOldCountsCannotCompleteAPush() {
        for (int[] delta : new int[][] {{3, 10}, {-2, 0}, {0, -12}}) {
            configure(SIDE_RIGHT, 0);
            assertNull(move(0, 3110, 980, 10, 0, 1));
            assertNull(move(0, 3199, 980, 6, 0, 20));
            assertNull(move(0, 3199, 980 + delta[1], delta[0], delta[1], 40));
            assertNull(move(0, 3199, 980 + delta[1], 4, 0, 60));
        }
        configure(SIDE_RIGHT, 0);
        assertNull(move(0, 3110, 980, 10, 0, 1));
        assertNull(move(0, 3199, 980, 5, 0, 20));
        assertNull(move(0, 3199, 980, 4, 0, 161));
    }

    @Test public void coalescedMovementIsConsumedExactlyOnceAndCannotSurviveAButton() {
        configure(SIDE_LEFT, 0);
        assertNull(move(0, 500, 700, -20, 0, 0));
        samples.observe(2, 0, -6, 20, policy);
        samples.observe(1, 0x110, 1, 21, policy);
        samples.observe(1, 0x111, 1, 22, policy);
        samples.observe(1, 0x110, 0, 23, policy);
        assertNull(move(0, 0, 700, -20, 0, 24));
        samples.observe(1, 0x111, 0, 44, policy);
        assertNull(move(0, 0, 700, -5, 0, 46));
        assertNull(move(0, 500, 700, 20, 0, 66));
        samples.observe(2, 0, -4, 88, policy);
        samples.observe(2, 0, -2, 91, policy);
        assertNull(samples.evaluate(policy, 0, 0, 700, 104));
        assertNull(samples.evaluate(policy, 0, 0, 700, 120));
        assertEquals(144, samples.timeout(120, policy));
        assertNotNull(samples.evaluate(policy, 0, 0, 700, 264));
    }

    @Test public void rotationPreservesHeldButtonsAndDiscardsOldMotion() {
        configure(SIDE_LEFT, 0);
        samples.observe(1, 0x110, 1, 1, policy);
        samples.observe(1, 0x111, 1, 2, policy);
        samples.requestLayout(new SeamConfig(2, SIDE_ABOVE, 2136, 3200, 2560, 1440, 0));
        samples.requestLayout(new SeamConfig(2, SIDE_RIGHT, 2136, 3200, 2560, 1440, 0));
        assertTrue(samples.layoutPending());
        assertTrue(samples.applyLayout(policy));
        assertFalse(samples.layoutPending());
        samples.observe(1, 0x111, 0, 3, policy);
        assertNull(move(0, 1000, 700, 20, 0, 20));
        assertNull(move(0, 2135, 700, 20, 0, 40));
        assertFalse(policy.hasPendingDwell());
        samples.observe(1, 0x110, 0, 60, policy);
        assertNull(move(0, 1000, 700, 20, 0, 80));
        assertNotNull(move(0, 2135, 700, 20, 0, 100));
        samples.requestLayout(new SeamConfig(2, SIDE_LEFT, 2136, 3200, 2560, 1440, 0));
        assertTrue(samples.applyLayout(policy));
        assertEquals(-1, samples.timeout(140, policy));
        assertNull(move(0, 0, 700, -20, 0, 160));
    }

    @Test public void slidingAlongTheEdgeResetsProgressWhileKeepingArmed() {
        configure(SIDE_ABOVE, 0);
        assertNull(move(0, 1000, 200, 0, -10, 0));
        assertNull(move(0, 1000, 0, 0, -7, 20));
        assertNull(move(0, 1013, 0, 4, -10, 40));
        assertFalse(policy.hasPendingDwell());
        assertEquals(-1, samples.timeout(56, policy));
        assertNotNull(move(0, 1013, 0, 0, -8, 60));
    }

    @Test public void toleratesOneCountBounceButRejectsRealReversalAndSlide() {
        configure(SIDE_RIGHT, 0);
        assertNull(move(0, 3110, 980, 10, 0, 1));
        samples.observe(2, 0, 16, 20, policy);
        assertNotNull(move(0, 3199, 980, -1, 0, 21));
        configure(SIDE_RIGHT, 0);
        assertNull(move(0, 3110, 980, 10, 0, 1));
        samples.observe(2, 0, 16, 20, policy);
        assertNull(move(0, 3199, 980, -4, 0, 21));
        samples.observe(2, 1, -10, 40, policy);
        assertNull(move(0, 3199, 980, 8, 10, 42));
        samples.observe(2, 0, 4, 60, policy);
        assertNotNull(move(0, 3199, 980, 4, 0, 62));
    }

    @Test public void interiorMotionDuringCooldownArmsReturnAfterCooldownExpires() {
        configure(SIDE_LEFT, 2);
        assertNull(move(2, 1000, 700, 1, 0, 0));
        assertNotNull(move(2, 2559, 700, 10, 0, 20));
        policy.onDisplaySwitched(0, 300);
        assertNull(move(0, 300, 700, 20, 0, 400));
        assertNull(move(0, 0, 700, -20, 0, 420));
        assertNull(move(0, 0, 700, -20, 0, 700));
        assertNull(move(0, 300, 700, 20, 0, 720));
        assertNotNull(move(0, 0, 700, -8, 0, 740));
        policy.onDisplaySwitched(0, 1000);
        assertNull(move(0, 300, 700, 20, 0, 1100));
        assertNotNull(move(0, 0, 700, -8, 0, 1320));
    }

    @Test public void withdrawalCheckIgnoresEdgeSlideAndAbortsOnlyOnInteriorPullback() {
        configure(SIDE_LEFT, 0);
        assertNull(move(0, 500, 700, -20, 0, 0));
        assertNotNull(move(0, 0, 700, -8, 0, 20));
        assertFalse(policy.isWithdrawnAfterPlacement(0, 0f, 760f));
        assertFalse(policy.isWithdrawnAfterPlacement(0, 27f, 700f));
        assertTrue(policy.isWithdrawnAfterPlacement(0, 28f, 700f));
        assertNotNull(move(0, 0, 700, -8, 0, 60));
    }

    @Test public void synDroppedNeverAssumesButtonsReleasedAndRequiresFreshApproach() {
        configure(SIDE_LEFT, 0);
        assertNull(move(0, 500, 700, -20, 0, 0));
        samples.observe(1, 0x110, 1, 10, policy);
        assertTrue(samples.buttonsHeld());
        assertNull(move(0, 0, 700, -20, 0, 20));
        long previous = samples.buttonStateGeneration();
        samples.onSynDropped(policy);
        assertTrue(samples.buttonsHeld());
        assertFalse(samples.buttonsKnown());
        assertTrue(previous != samples.buttonStateGeneration());
        assertFalse(policy.hasPendingDwell());
        // Delayed release, move, and stale edge events do not prove current state.
        samples.observe(1, 0x110, 0, 25, policy);
        assertNull(move(0, 0, 700, -20, 0, 40));
        assertEquals(-1, samples.timeout(50, policy));
        samples.synchronizeButtons(1, policy);
        assertTrue(samples.buttonsKnown());
        assertTrue(samples.buttonsHeld());
        assertNull(move(0, 0, 700, -20, 0, 60));
        samples.observe(1, 0x110, 0, 70, policy);
        assertFalse(samples.buttonsHeld());
        assertNull(move(0, 0, 700, -20, 0, 80));
        assertNull(move(0, 500, 700, 20, 0, 100));
        assertNotNull(move(0, 0, 700, -20, 0, 130));
    }

    @Test public void newReaderAndFailedSnapshotRemainBlocked() {
        policy.configure(new SeamConfig(2, SIDE_LEFT, 3200, 2136, 2560, 1440, 348), 0);
        assertFalse(samples.buttonsKnown());
        assertTrue(samples.buttonsHeld());
        assertNull(move(0, 500, 700, -20, 0, 0));
        assertNull(move(0, 0, 700, -20, 0, 10));
        samples.synchronizeButtons(-1, policy);
        assertFalse(samples.buttonsKnown());
        samples.synchronizeButtons(3, policy);
        assertTrue(samples.buttonsHeld());
        samples.observe(1, 0x110, 0, 30, policy);
        assertTrue(samples.buttonsHeld()); // Another physical button was down before opening.
        samples.observe(1, 0x111, 0, 40, policy);
        assertFalse(samples.buttonsHeld());
        assertNull(move(0, 500, 700, -20, 0, 60));
        assertNotNull(move(0, 0, 700, -20, 0, 90));
    }

    @Test public void interveningClickInvalidatesPendingTransferEvenAfterRelease() {
        configure(SIDE_LEFT, 0);
        long initial = samples.buttonStateGeneration();
        samples.observe(1, 0x110, 1, 10, policy);
        samples.observe(1, 0x110, 0, 20, policy);
        assertFalse(samples.buttonsHeld());
        assertTrue(initial != samples.buttonStateGeneration());
    }

    @Test public void idleInteriorApproachKeepsArmedAcrossPauseEvenWhenDiagonal() {
        configure(SIDE_LEFT, 0);
        assertNull(move(0, 0, 700, -20, 0, 1));
        assertNull(move(0, 500, 700, 20, 0, 20));
        assertNull(move(0, 0, 700, -4, 0, 1400));
        assertNotNull(move(0, 0, 700, -4, 0, 1420));
        configure(SIDE_LEFT, 0);
        assertNull(move(0, 500, 700, -20, 0, 20));
        assertNull(move(0, 0, 700, -2, 8, 1400));
        assertNotNull(move(0, 0, 700, -8, 0, 1420));
    }

    @Test public void cooldownStartsAtRebindAndAnInsetEntryCannotBounceBack() {
        configure(SIDE_LEFT, 2);
        policy.onDisplaySwitched(0, 300);
        assertNull(move(0, 10, 700, -20, 0, 560));
        assertNull(move(0, 27, 700, 20, 0, 584));
        assertNull(move(0, 0, 700, -20, 0, 610));
        assertNull(move(0, 28, 700, 20, 0, 630));
        Decision back = move(0, 0, 700, -20, 0, 660);
        assertNotNull(back);
        assertEquals(2, back.targetDisplayId);
        assertEquals(352f, back.targetY, 0f);
    }
}
