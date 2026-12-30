package io.github.lengsukq.opaldesk.external

import io.github.lengsukq.opaldesk.protocol.BridgeProtocol
import io.github.lengsukq.opaldesk.protocol.DaemonStatus
import io.github.lengsukq.opaldesk.protocol.DaemonVersionState
import org.junit.Assert.*
import org.junit.Test

class MouseTargetSelectionPolicyTest {
    @Test fun automaticIsSeparateFromTheManualTarget() {
        for (manual in listOf(0, 1)) {
            assertEquals(manual, MouseTargetSelectionPolicy.index(false, manual))
            assertEquals(2, MouseTargetSelectionPolicy.index(true, manual))
            assertEquals(manual, MouseTargetSelectionPolicy.index(false, manual))
        }
        assertEquals(1, MouseTargetSelectionPolicy.index(false, 2))
    }

    @Test fun onlyOneIdentifiableMouseIsSelectedWithoutUserInput() {
        assertNull(MouseTargetSelectionPolicy.choose(emptyList(), null))
        assertEquals(8, MouseTargetSelectionPolicy.choose(listOf(8), null))
        assertNull(MouseTargetSelectionPolicy.choose(listOf(8, 9), null))
        assertEquals(9, MouseTargetSelectionPolicy.choose(listOf(8, 9), 9))
        assertNull(MouseTargetSelectionPolicy.choose(listOf(3, 4), 9))
        assertEquals(5, MouseTargetSelectionPolicy.choose(listOf(5), 9))
    }

    @Test fun delayedRendererAcknowledgementMustMatchTheGrantAndPhysicalDisplay() {
        val grant = Any()
        assertFalse(MouseTargetSelectionPolicy.rendererMatches(grant, 4, null, null))
        assertFalse(MouseTargetSelectionPolicy.rendererMatches(grant, 4, Any(), 4))
        assertFalse(MouseTargetSelectionPolicy.rendererMatches(grant, 4, grant, 0))
        assertFalse(MouseTargetSelectionPolicy.rendererMatches(grant, 4, grant, 5))
        assertTrue(MouseTargetSelectionPolicy.rendererMatches(grant, 4, grant, 4))
    }

    @Test fun extraMonitorBlocksUntilRemovedButVirtualDisplaysDont() {
        fun extra(id: Int, name: String, type: Int) = MouseTargetSelectionPolicy.otherWiredMonitor(
            2, id, true, name, ExternalDisplayPolicy.FLAG_PRESENTATION, type)
        assertFalse(extra(2, "Main", ExternalDisplayPolicy.TYPE_EXTERNAL))
        assertFalse(extra(3, "Virtual", ExternalDisplayPolicy.TYPE_VIRTUAL))
        assertFalse(extra(4, "OpalWin-1", ExternalDisplayPolicy.TYPE_UNKNOWN))
        assertFalse(extra(5, "Cast", ExternalDisplayPolicy.TYPE_WIFI))
        assertTrue(extra(6, "HDMI", ExternalDisplayPolicy.TYPE_EXTERNAL))
        assertFalse(extra(2, "Main", ExternalDisplayPolicy.TYPE_EXTERNAL))
    }

    @Test fun compositeRecoveryAdviceIsSpecificToTheInitialLocalProbe() {
        for (first in listOf(true, false)) for (aux in listOf(true, false)) for (local in listOf(true, false)) {
            val hint = MouseTargetSelectionPolicy.verificationFailure(first, aux, local)
            assertEquals(first && aux && local, hint == MouseTargetSelectionPolicy.Failure.NEEDS_EXTERNAL)
        }
    }

    @Test fun verificationRetriesAreBoundedAndOptIn() {
        assertNull(MouseTargetSelectionPolicy.verifyDelayMs(false, 0))
        assertEquals(listOf(250L, 500L, 1_000L),
            (0..100).mapNotNull { MouseTargetSelectionPolicy.verifyDelayMs(true, it) })
    }

    @Test fun allPresetsSurviveRecreationAndRotation() {
        for (side in MonitorSide.entries) for (alignment in PairAlignment.entries) {
            val layout = DisplayPairLayout(side, alignment)
            val saved = SavedDisplayPair.capture(layout, 3200, 2136, 2560, 1440)
            assertEquals(layout, SavedDisplayPair.parse(saved.serialize()).restore(2136, 3200, 1440, 2560))
        }
        assertEquals(DisplayPairLayout.DEFAULT, SavedDisplayPair.parse(null).layout)
        assertEquals(DisplayPairLayout.DEFAULT, SavedDisplayPair.parse("bad;value").layout)
    }

    @Test fun staggerScalesAgainstThePanelThatStartsTheOverlap() {
        for (side in MonitorSide.entries) for (offset in listOf(-300, 400)) {
            val layout = DisplayPairLayout(side, offsetPx = offset)
            val saved = SavedDisplayPair.capture(layout, 2000, 2400, 1600, 1500)
            val restored = SavedDisplayPair.parse(saved.serialize())
            assertEquals(layout, restored.restore(2000, 2400, 1600, 1500))
            val next = restored.restore(1000, 3600, 1200, 3000)
            val vertical = side == MonitorSide.LEFT || side == MonitorSide.RIGHT
            val expected = if (offset < 0) (if (vertical) -600 else -225) else (if (vertical) 600 else 200)
            assertEquals(expected, next.offsetPx)
        }
    }

    @Test fun stalePositionsClampToReachableEdges() {
        for (offset in listOf(Int.MIN_VALUE, Int.MAX_VALUE)) {
            val layout = SavedDisplayPair.parse("LEFT|CENTER|$offset;1").restore(2000, 1600, 1280, 720)
            val geometry = DisplayPairLayoutPolicy.resolve(2000, 1600, 1280, 720, layout)
            assertEquals(DisplayPairLayoutPolicy.MIN_SEAM_OVERLAP_PX, geometry.seamLengthPx)
        }
    }

    @Test fun onlyOneObserverOwnsTheDwellEvenDuringHandoffs() {
        val session = GlobalMouseCrossingSession(7)
        assertTrue(session.mode.windowHover)
        assertFalse(session.mode.requested)
        val start = session.begin()
        assertFalse(session.mode.windowHover)
        assertTrue(session.acknowledge(start, 0))
        assertTrue(session.acknowledge(start, 7))
        assertEquals(GlobalMouseCrossingSession.Mode.ACTIVE, session.mode)
        assertFalse(session.mode.windowHover)
        assertTrue(session.resumeWindow(start))
        assertEquals(GlobalMouseCrossingSession.Mode.FALLBACK, session.mode)
        assertTrue(session.mode.windowHover)
        assertFalse(session.acknowledge(start, 0))
    }

    @Test fun staleLayoutAndForeignDisplayCannotActivateGlobalMode() {
        val session = GlobalMouseCrossingSession(7)
        val previous = session.begin()
        val current = session.begin()
        assertFalse(session.acknowledge(previous, 7))
        assertFalse(session.resumeWindow(previous))
        assertFalse(session.acknowledge(current, 8))
        assertFalse(session.acknowledge(current, -1))
        assertEquals(GlobalMouseCrossingSession.Mode.STARTING, session.mode)
        assertTrue(session.resumeWindow(current))
        assertEquals(GlobalMouseCrossingSession.Mode.FALLBACK, session.mode)
        assertFalse(session.acknowledge(current, 7))
        assertTrue(session.mode.windowHover)
        assertFalse(session.mode.requested)
    }

    @Test fun optionalGlobalTransactionRequiresExactKnownDaemonAndCurrentBinder() {
        val sha = "1".repeat(64)
        val status = DaemonStatus(connected = true, protocolVersion = BridgeProtocol.PROTOCOL_VERSION,
            daemonJarSha256 = sha, versionState = DaemonVersionState.MATCH)
        assertTrue(GlobalMouseCrossingSession.canProbe(true, status, sha))
        assertFalse(GlobalMouseCrossingSession.canProbe(false, status, sha))
        assertFalse(GlobalMouseCrossingSession.canProbe(true, status.copy(connected = false), sha))
        assertFalse(GlobalMouseCrossingSession.canProbe(true, status.copy(protocolVersion = status.protocolVersion - 1), sha))
        assertFalse(GlobalMouseCrossingSession.canProbe(true, status.copy(versionState = DaemonVersionState.UNKNOWN), sha))
        assertFalse(GlobalMouseCrossingSession.canProbe(true, status.copy(daemonJarSha256 = null), sha))
        assertFalse(GlobalMouseCrossingSession.canProbe(true, status.copy(daemonJarSha256 = "short"), sha))
        assertFalse(GlobalMouseCrossingSession.canProbe(true, status.copy(daemonJarSha256 = "2".repeat(64)), sha))
        assertFalse(GlobalMouseCrossingSession.canProbe(true, status, ""))
        // Existing window observer remains usable if this optional probe is rejected.
        val session = GlobalMouseCrossingSession(4)
        assertTrue(session.mode.windowHover)
        val token = session.begin()
        assertTrue(session.resumeWindow(token))
        assertTrue(session.mode.windowHover)
    }

    @Test fun noSecondObserverUntilUnconfirmedLeaseExpires() {
        assertEquals(260L, GlobalMouseCrossingSession.fallbackDelayMs(2000, null, false))
        assertEquals(260L, GlobalMouseCrossingSession.fallbackDelayMs(2000, 1000L, true))
        assertEquals(5200L, GlobalMouseCrossingSession.fallbackDelayMs(2000, 1000L, false))
        assertEquals(260L, GlobalMouseCrossingSession.fallbackDelayMs(9000, 1000L, false))
    }

    @Test fun layoutChangeRequiresANewAcknowledgement() {
        val session = GlobalMouseCrossingSession(4)
        val first = session.begin()
        assertTrue(session.acknowledge(first, 0))
        val refresh = session.begin()
        assertFalse(session.resumeWindow(first))
        assertFalse(session.acknowledge(first, 4))
        assertTrue(session.acknowledge(refresh, 4))
        assertFalse(GlobalMouseCrossingSession(4).acknowledge(refresh, 4))
    }
}
