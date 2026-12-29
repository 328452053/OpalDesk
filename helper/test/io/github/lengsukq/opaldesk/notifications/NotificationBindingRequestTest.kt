package io.github.lengsukq.opaldesk.notifications

import org.junit.Assert.assertEquals
import org.junit.Test

class NotificationBindingRequestTest {
    @Test fun unsupportedResetUsesOnlyNormalRequest() {
        val events = mutableListOf<String>()
        NotificationBindingRequest.submit(true, false, { true }, { events += "reset" },
            { events += "failure" }, { events += "bind" })
        assertEquals(listOf("bind"), events)
    }

    @Test fun failedResetStillRebinds() {
        val events = mutableListOf<String>()
        NotificationBindingRequest.submit(true, true, { true },
            { events += "reset"; throw SecurityException() },
            { events += "failure" }, { events += "bind" })
        assertEquals(listOf("reset", "failure", "bind"), events)
    }

    @Test fun grantLostDuringResetNeverRebinds() {
        var granted = true
        val events = mutableListOf<String>()
        NotificationBindingRequest.submit(true, true, { granted },
            { events += "reset"; granted = false }, { events += "failure" }, { events += "bind" })
        assertEquals(listOf("reset"), events)
    }

    @Test fun grantedResetPairsImmediatelyWithRebind() {
        val events = mutableListOf<String>()
        NotificationBindingRequest.submit(true, true, { true }, { events += "reset" },
            { events += "failure" }, { events += "bind" })
        assertEquals(listOf("reset", "bind"), events)
    }
}
