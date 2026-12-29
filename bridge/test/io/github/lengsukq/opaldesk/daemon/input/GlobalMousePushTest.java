package io.github.lengsukq.opaldesk.daemon.input;

import org.junit.Test;

import static io.github.lengsukq.opaldesk.daemon.input.GlobalMouseCrossingPolicy.*;
import static org.junit.Assert.*;

public class GlobalMousePushTest {
    private final GlobalMouseCrossingPolicy policy = new GlobalMouseCrossingPolicy();
    private final Samples samples = new Samples();

    private void configure(int side, int display) {
        policy.configure(new SeamConfig(2, side, 3200, 2136, 2560, 1440, 348), display);
    }

    private Decision move(int display, int x, int y, int dx, int dy, int time) {
        samples.observe(2, 0, dx, time, policy);
        samples.observe(2, 1, dy, time, policy);
        return samples.evaluate(policy, display, x, y, time + 16);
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

    @Test public void fastPushRequiresTheActualSharedEdge() {
        configure(SIDE_LEFT, 0);
        assertNull(move(0, 500, 700, -20, 0, 0));
        assertNull(move(0, 5, 700, -20, 0, 20));
        assertNull(move(0, 0, 700, -3, 0, 40));
        assertNull(move(0, 0, 700, -4, 0, 60));
        assertNotNull(move(0, 0, 700, -1, 0, 80));
        configure(SIDE_LEFT, 0);
        for (int y : new int[] {300, 371, 1764, 2000}) {
            assertNull(move(0, 500, y, 1, 0, 0));
            assertNull(move(0, 0, y, -40, 0, 20));
            assertFalse(policy.hasPendingDwell());
        }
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
        assertNull(move(0, 0, 700, -20, 0, 46));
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
        Decision decision = move(0, 2135, 700, 20, 0, 100);
        assertNotNull(decision);
        samples.recheckAfterPlacement(decision, 120);
        samples.requestLayout(new SeamConfig(2, SIDE_LEFT, 2136, 3200, 2560, 1440, 0));
        assertTrue(samples.applyLayout(policy));
        assertFalse(samples.awaitingRecheck());
        assertEquals(-1, samples.timeout(140, policy));
        assertNull(move(0, 0, 700, -20, 0, 160));
    }

    @Test public void slidingAlongTheEdgeCancelsBothPushAndDwellUntilRearmed() {
        configure(SIDE_ABOVE, 0);
        assertNull(move(0, 1000, 200, 0, -10, 0));
        assertNull(move(0, 1000, 0, 0, -7, 20));
        // Cursor travelled over 12 px along the edge even though the raw outward axis dominates.
        assertNull(move(0, 1013, 0, 4, -10, 40));
        assertFalse(policy.hasPendingDwell());
        assertEquals(-1, samples.timeout(56, policy));
        assertNull(move(0, 1013, 0, 0, -30, 200));
        assertNull(move(0, 1013, 28, 0, 10, 220));
        assertNotNull(move(0, 1013, 0, 0, -8, 240));
    }

    @Test public void sameBurstCannotHideReversalOrParallelJitter() {
        configure(SIDE_RIGHT, 0);
        assertNull(move(0, 3110, 980, 10, 0, 1));
        samples.observe(2, 0, 16, 20, policy);
        assertNull(move(0, 3199, 980, -1, 0, 21));
        samples.observe(2, 1, -10, 40, policy);
        assertNull(move(0, 3199, 980, 8, 10, 42));
        samples.observe(2, 0, 4, 60, policy);
        assertNotNull(move(0, 3199, 980, 4, 0, 62));
    }

    @Test public void returningNeedsFreshInteriorMotionAfterDisplayVerification() {
        configure(SIDE_LEFT, 2);
        assertNull(move(2, 1000, 700, 1, 0, 0));
        assertNotNull(move(2, 2559, 700, 10, 0, 20));
        policy.onDisplaySwitched(0, 300);
        assertNull(move(0, 300, 700, 20, 0, 400));
        assertNull(move(0, 0, 700, -20, 0, 700));
        assertNull(move(0, 300, 700, 20, 0, 720));
        assertNotNull(move(0, 0, 700, -8, 0, 740));
    }

    private Decision startPlacement() {
        configure(SIDE_LEFT, 0);
        assertNull(move(0, 500, 700, -20, 0, 0));
        Decision decision = move(0, 0, 700, -8, 0, 20);
        assertNotNull(decision);
        samples.recheckAfterPlacement(decision, 36);
        return decision;
    }

    @Test public void placementDrainsMultipleBatchesAndRechecksEvenWhenIdle() {
        for (int reports : new int[]{0, 32, 256, 512}) {
            Decision decision = startPlacement();
            for (int i = 0; i < reports; i++) {
                samples.observe(2, 0, -1, 50, policy);
                samples.observe(0, 0, 0, 50, policy);
            }
            assertTrue(samples.awaitingRecheck());
            assertEquals(0, samples.timeout(51, policy));
            assertSame(decision, samples.evaluate(policy, 0, 0, 700, 51));
            assertFalse(samples.awaitingRecheck());
            assertEquals(-1, samples.timeout(51, policy));
        }
    }

    @Test public void reversalHiddenInABurstCancelsPlacementWithoutStartingCooldown() {
        startPlacement();
        for (int i = 0; i < 300; i++) samples.observe(2, 0, -1, 45, policy);
        samples.observe(2, 0, 1, 46, policy);
        samples.observe(2, 0, -5, 48, policy);
        assertNull(samples.evaluate(policy, 0, 0, 700, 50));
        assertFalse(samples.awaitingRecheck());
        assertNull(move(0, 0, 700, -20, 0, 60));
        assertNull(move(0, 500, 700, 20, 0, 80));
        assertNotNull(move(0, 0, 700, -8, 0, 100));
    }

    @Test public void buttonTransitionOrStaleSourceCancelsPlacement() {
        startPlacement();
        samples.observe(1, 0x110, 1, 42, policy);
        samples.observe(1, 0x110, 0, 45, policy);
        assertFalse(samples.awaitingRecheck());
        assertEquals(-1, samples.timeout(50, policy));
        assertNull(move(0, 0, 700, -8, 0, 52));
        startPlacement();
        assertNull(samples.evaluate(policy, 0, 5, 700, 50));
        startPlacement();
        assertNull(samples.evaluate(policy, 0, 0, 713, 50));
        startPlacement();
        assertNull(samples.evaluate(policy, 0, 0, 700, 500));
        startPlacement();
        assertNull(samples.evaluate(policy, 2, 2559, 700, 50));
    }

    @Test public void idleInteriorApproachCanResumeOnlyWithFreshOutwardMotion() {
        configure(SIDE_LEFT, 0);
        assertNull(move(0, 0, 700, -20, 0, 1));
        assertNull(move(0, 500, 700, 20, 0, 20));
        assertNull(move(0, 0, 700, -4, 0, 1400));
        assertNotNull(move(0, 0, 700, -4, 0, 1420));
        configure(SIDE_LEFT, 0);
        assertNull(move(0, 500, 700, -20, 0, 20));
        assertNull(move(0, 0, 700, 1, 0, 1400));
        assertNull(move(0, 0, 700, -20, 0, 1420));
        assertFalse(policy.hasPendingDwell());
    }

    @Test public void cooldownStartsAtRebindAndAnInsetEntryCannotBounceBack() {
        configure(SIDE_LEFT, 2);
        policy.onDisplaySwitched(0, 300);
        // Native transfer is verified after 260 ms. Landing at the inset cannot arm a return.
        assertNull(move(0, 10, 700, -20, 0, 560));
        assertNull(move(0, 27, 700, 20, 0, 584));
        assertNull(move(0, 0, 700, -20, 0, 610));
        assertNull(move(0, 28, 700, 20, 0, 630));
        Decision back = move(0, 0, 700, -20, 0, 660);
        assertNotNull(back);
        assertEquals(2, back.targetDisplayId);
        assertEquals(352f, back.targetY, 0f);
        samples.recheckAfterPlacement(back, 676);
        assertSame(back, samples.evaluate(policy, 0, 0, 700, 710));
    }
}
