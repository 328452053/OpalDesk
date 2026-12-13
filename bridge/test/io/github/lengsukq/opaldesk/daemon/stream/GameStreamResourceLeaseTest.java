package io.github.lengsukq.opaldesk.daemon.stream;

import io.github.lengsukq.opaldesk.daemon.sink.DisplaySink;
import java.io.ByteArrayOutputStream;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.Test;
import static org.junit.Assert.*;

public class GameStreamResourceLeaseTest {
    private static OpalCastProtocol.HelloMsg hello() {
        return hello(OpalCastProtocol.SESSION_ROLE_DESKTOP);
    }
    private static OpalCastProtocol.HelloMsg hello(String role) {
        return new OpalCastProtocol.HelloMsg(1, "Test", "id", "h264", 1920,1080,240,60,
                12000,0,true,"","","wifi_tls",role,appPackage(role),"","macos");
    }
    private static String appPackage(String role) {
        return OpalCastProtocol.SESSION_ROLE_STANDALONE_APP.equals(role) ? "com.example" : "";
    }

    @Test public void automaticUsbReverseDoesNotEvictExistingDesktop() {
        RemoteSessionRegistry registry = new RemoteSessionRegistry();
        ClientSession wifi = client(10);
        ClientSession reverse = new ClientSession(11, DisplaySink.SINK_REMOTE_USB, false, false,
                OpalCastProtocol.SESSION_ROLE_DESKTOP, "", "usb-id", "Android USB",
                () -> {}, new ByteArrayOutputStream(), null);
        assertFalse(registry.registerSession(wifi, hello(), "id").capacityExceeded);
        assertTrue(registry.registerSession(reverse, hello(), "usb-id").capacityExceeded);
        assertFalse(wifi.isClosed());
        registry.unregisterSession(wifi, false, false, false);
        registry.finishTransportCleanup(10);
        assertFalse(registry.registerSession(reverse, hello(), "usb-id").capacityExceeded);
    }
    private static ClientSession client(int id) {
        return client(id, OpalCastProtocol.SESSION_ROLE_DESKTOP);
    }
    private static ClientSession client(int id, String role) {
        return new ClientSession(id, DisplaySink.SINK_REMOTE_WIFI,false,true,
                role,appPackage(role),"id","test", () -> {},
                new ByteArrayOutputStream(),null);
    }

    @Test public void catalogAndProjectionCoexistInEitherOrderWithoutGrantingDesktopAccess() {
        RemoteSessionRegistry registry = new RemoteSessionRegistry();
        String role = OpalCastProtocol.SESSION_ROLE_APP_CATALOG;
        ClientSession picker = client(1, role);
        assertFalse(registry.registerSession(picker, hello(role), "id").capacityExceeded);
        assertFalse(registry.beginOpalCastSetup(1));
        long lease = registry.acquireProjectionLease();
        assertTrue(lease > 0);
        assertSame(picker, registry.getSession(1));
        assertTrue(registry.hasCapacityForSession(hello(role), "id"));
        ClientSession second = client(2, role);
        assertFalse(registry.registerSession(second, hello(role), "id").capacityExceeded);
        assertFalse(registry.beginOpalCastSetup(2));
        assertFalse(RemoteUplinkFrameDispatcher.permits(role, OpalCastProtocol.TYPE_INPUT_MOUSE));
        assertTrue(RemoteUplinkFrameDispatcher.permits(role, OpalCastProtocol.TYPE_LIST_APPS));
        registry.unregisterSession(picker, false, false, true);
        registry.finishTransportCleanup(1);
        assertTrue(registry.registerSession(client(3), hello(), "id").projectionBusy);
        assertEquals(0L, registry.acquireProjectionLease());
        assertTrue(registry.releaseProjectionLease(lease));
        registry.unregisterSession(second, false, false, true);
        assertTrue(registry.acquireProjectionLease() > lease);
        registry.finishTransportCleanup(2);
    }

    @Test public void catalogDoesNotWeakenAdmissionDuringStreamingSetupOrCleanup() {
        for (String role : new String[]{OpalCastProtocol.SESSION_ROLE_DESKTOP,
                OpalCastProtocol.SESSION_ROLE_STANDALONE_APP, OpalCastProtocol.SESSION_ROLE_COMPANION}) {
            RemoteSessionRegistry registry = new RemoteSessionRegistry();
            String catalog = OpalCastProtocol.SESSION_ROLE_APP_CATALOG;
            assertFalse(registry.registerSession(client(1, catalog), hello(catalog), "id").capacityExceeded);
            ClientSession stream = client(2, role);
            OpalCastProtocol.HelloMsg request = hello(role);
            assertFalse(registry.registerSession(stream, request, "id").capacityExceeded);
            assertEquals(0L, registry.acquireProjectionLease());
            assertTrue(registry.beginOpalCastSetup(2));
            registry.unregisterSession(stream, request.isCompanion(), request.isStandaloneApp(), false);
            registry.finishOpalCastSetup(2);
            assertEquals(0L, registry.acquireProjectionLease());
            registry.finishTransportCleanup(2);
            long lease = registry.acquireProjectionLease();
            assertTrue(lease > 0);
            assertFalse(registry.hasCapacityForSession(request, "id"));
            assertTrue(registry.registerSession(client(3, role), request, "id").projectionBusy);
        }
    }

    @Test public void reservationBlocksRegistrationAndStaleRelease() {
        RemoteSessionRegistry registry = new RemoteSessionRegistry();
        long lease = registry.acquireProjectionLease();
        assertTrue(lease > 0);
        assertFalse(registry.hasCapacityForSession(hello(), "id"));
        ClientSession client = client(1);
        assertTrue(registry.registerSession(client,hello(),"id").projectionBusy);
        assertFalse(registry.releaseProjectionLease(lease+1));
        assertEquals(0,registry.acquireProjectionLease());
        assertTrue(registry.releaseProjectionLease(lease));
        assertFalse(registry.registerSession(client,hello(),"id").capacityExceeded);
        assertEquals(0,registry.acquireProjectionLease());
        registry.unregisterSession(client,false,false,false);
        assertEquals(0,registry.acquireProjectionLease());
        registry.finishTransportCleanup(1);
        long next = registry.acquireProjectionLease();
        assertTrue(next > lease);
        assertFalse(registry.releaseProjectionLease(lease));
        assertTrue(registry.releaseProjectionLease(next));
    }

    @Test public void disconnectedTransportCannotRacePendingDisplayConstruction() {
        RemoteSessionRegistry registry = new RemoteSessionRegistry();
        ClientSession client = client(2);
        assertFalse(registry.registerSession(client,hello(),"id").capacityExceeded);
        assertTrue(registry.beginOpalCastSetup(2));
        registry.unregisterSession(client,false,false,false);
        registry.finishTransportCleanup(2);
        assertEquals(0,registry.acquireProjectionLease());
        assertFalse(registry.beginOpalCastSetup(2));
        registry.finishOpalCastSetup(2);
        assertTrue(registry.acquireProjectionLease() > 0);
    }

    @Test public void simultaneousReservationAndRegistrationHaveOnlyOneWinner() throws Exception {
        for (int i = 0; i < 50; i++) {
            RemoteSessionRegistry registry = new RemoteSessionRegistry();
            ClientSession client = client(3);
            CountDownLatch start = new CountDownLatch(1);
            AtomicReference<Long> lease = new AtomicReference<>();
            AtomicReference<RemoteSessionRegistry.RegistrationOutcome> registered = new AtomicReference<>();
            Thread a = new Thread(() -> { await(start); lease.set(registry.acquireProjectionLease()); });
            Thread b = new Thread(() -> { await(start); registered.set(registry.registerSession(client,hello(),"id")); });
            a.start(); b.start(); start.countDown();
            a.join(2000); b.join(2000);
            assertNotNull(lease.get());
            assertNotNull(registered.get());
            assertEquals(lease.get() > 0, registered.get().projectionBusy);
        }
    }

    private static void await(CountDownLatch latch) {
        try { if (!latch.await(2, TimeUnit.SECONDS)) throw new AssertionError("timeout"); }
        catch (InterruptedException e) { throw new AssertionError(e); }
    }
}
