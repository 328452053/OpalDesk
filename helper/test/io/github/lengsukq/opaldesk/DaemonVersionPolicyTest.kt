package io.github.lengsukq.opaldesk

import io.github.lengsukq.opaldesk.protocol.*
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DaemonVersionPolicyTest {
    private val bundled = "a".repeat(64)
    private val previous = "b".repeat(64)
    private val protocol = BridgeProtocol.PROTOCOL_VERSION

    @Test fun sameProtocolDifferentJarRequiresRestart() {
        assertEquals(DaemonVersionState.RESTART_REQUIRED, DaemonVersionPolicy.evaluate(true, protocol, bundled, previous))
        assertEquals(DaemonVersionState.MATCH, DaemonVersionPolicy.evaluate(true, protocol, bundled, bundled))
    }
    @Test fun oldDaemonWithoutFingerprintRequiresRestart() {
        assertEquals(DaemonVersionState.RESTART_REQUIRED, DaemonVersionPolicy.evaluate(true, protocol, bundled, null))
    }
    @Test fun failedHashAndDisconnectedAreNotFalseMismatch() {
        assertEquals(DaemonVersionState.UNKNOWN, DaemonVersionPolicy.evaluate(false, protocol, bundled, previous))
        assertEquals(DaemonVersionState.UNKNOWN, DaemonVersionPolicy.evaluate(true, protocol, "", previous))
        assertEquals(DaemonVersionState.UNKNOWN, DaemonVersionPolicy.evaluate(true, protocol, bundled, ""))
    }
    @Test fun newShortcutTransactionsRequireExactlyTheBundledDaemon() {
        val current = DaemonStatus(connected = true, protocolVersion = protocol)
        assertFalse(current.supportsPinnedShortcuts)
        val old = DaemonVersionPolicy.evaluate(true, protocol, bundled, previous)
        assertFalse(current.copy(versionState = old).supportsPinnedShortcuts)
        val match = DaemonVersionPolicy.evaluate(true, protocol, bundled, bundled)
        assertTrue(current.copy(versionState = match).supportsPinnedShortcuts)
        assertFalse(current.copy(versionState = match, connected = false).supportsPinnedShortcuts)
        assertFalse(current.copy(versionState = match, protocolVersion = protocol + 1).supportsPinnedShortcuts)
        assertEquals(137, BridgeProtocol.Tx.PINNED_SHORTCUTS)
        assertEquals(138, BridgeProtocol.Tx.OPEN_PINNED_SHORTCUT)
    }
    @Test fun protocolMismatchIsDetectedEvenWithoutHash() {
        assertEquals(DaemonVersionState.RESTART_REQUIRED, DaemonVersionPolicy.evaluate(true, protocol + 1, "", null))
    }
}
