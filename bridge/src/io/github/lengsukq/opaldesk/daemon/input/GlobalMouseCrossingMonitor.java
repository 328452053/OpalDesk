package io.github.lengsukq.opaldesk.daemon.input;

import android.os.SystemClock;
import android.system.ErrnoException;
import android.system.Os;
import android.system.OsConstants;
import android.system.StructPollfd;
import android.view.Display;
import android.view.InputDevice;

import io.github.lengsukq.opaldesk.daemon.platform.AndroidServices;
import io.github.lengsukq.opaldesk.daemon.util.ShellCommand;
import io.github.lengsukq.opaldesk.input.MouseCrossing;

import java.io.FileDescriptor;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;

/**
 * Optional read-only movement notification for a single verified wired mouse lease.
 * No grab, event injection, key forwarding or cursor polling while the pointer is idle.
 * Each reader owns its resources. A replacement session cannot inherit old motion or grants.
 */
final class GlobalMouseCrossingMonitor {
    private static final int EVENT_SIZE_64 = 24;
    private static final int VERIFY_DELAY_MS = 260; // Same native association settling time as Helper.
    private final ExternalMouseRouter router;
    private final AndroidServices services;
    private volatile Session active;
    private long generation;

    GlobalMouseCrossingMonitor(ExternalMouseRouter router, AndroidServices services) {
        this.router = router;
        this.services = services;
    }

    boolean isActive() { return active != null; }

    int activeDisplay(int external, int id, String descriptor) {
        Session s = active;
        if (s == null || s.external != external || s.device != id || !s.descriptor.equals(descriptor)) return -1;
        if (!ready(external, id, descriptor) || !s.heartbeat.renew(SystemClock.elapsedRealtime())) {
            finish(s);
            return -1;
        }
        return active == s ? s.display : -1;
    }

    synchronized void onDeviceRemoved(int id) {
        // Invalidate a node lookup in progress too: an event path may already have been recycled.
        if (active == null || active.device == id) stop();
    }

    synchronized void stop() {
        generation++;
        Session s = active;
        active = null;
        if (s != null) close(s.shutdown[1]); // Wake a blocked poll even with an idle or unplugged mouse.
    }

    private synchronized void finish(Session session) {
        if (active == session) stop();
    }

    private boolean ready(int external, int id, String descriptor) {
        try {
            if (services == null || services.isHostScreenOff() || !router.crossingAllowed(external)
                    || !services.hasDirectCursorPositionApi() || services.displayManager == null
                    || services.inputManager == null) return false;
            Display host = services.displayManager.getDisplay(0);
            Display output = services.displayManager.getDisplay(external);
            if (host == null || host.getState() != Display.STATE_ON ||
                    output == null || output.getState() != Display.STATE_ON) return false;
            InputDevice dev = services.inputManager.getInputDevice(id);
            return dev != null && descriptor.equals(dev.getDescriptor()) &&
                    MouseCrossing.dedicated(dev.getName(), dev.getSources(), dev.getKeyboardType(),
                            dev.isVirtual(), dev.isExternal());
        } catch (RuntimeException unavailable) {
            return false;
        }
    }

    boolean startOrUpdate(int external, int id, String descriptor, int side, int hostW, int hostH,
            int extW, int extH, int offsetPx, boolean castActive, ExternalMouseRouter.CrossingRestoreGrant grant) {
        final long token;
        synchronized (this) {
            stop();
            token = generation;
        }
        if (castActive || grant == null || id <= 0 || descriptor == null || descriptor.isEmpty()
                || !GlobalMouseCrossingPolicy.SeamConfig.isValid(external, side, hostW, hostH, extW, extH)
                || !ready(external, id, descriptor) || !android.os.Process.is64Bit()) return false;

        FileDescriptor fd = null;
        FileDescriptor[] pipe = null;
        boolean started = false;
        try {
            // One bounded metadata lookup on opt-in. Never log or retain the dump.
            ShellCommand.Result info = ShellCommand.runWithTimeout(750L, "/system/bin/dumpsys", "input");
            if (!info.isSuccess()) return false;
            String path = GlobalMouseCrossingPolicy.mouseNode(info.output, descriptor);
            if (path == null) return false;
            fd = Os.open(path, OsConstants.O_RDONLY | OsConstants.O_CLOEXEC | OsConstants.O_NONBLOCK | OsConstants.O_NOFOLLOW, 0);
            if (!ready(external, id, descriptor)) return false;
            synchronized (this) { if (generation != token) return false; }
            int display = router.crossMouse(external, id, descriptor, MouseCrossing.VERIFY, false, grant);
            if ((display != 0 && display != external) || services.getDirectCursorPosition(display) == null) return false;
            pipe = Os.pipe();
            Session session = new Session(fd, pipe, external, id, descriptor, display, grant);
            session.policy.configure(new GlobalMouseCrossingPolicy.SeamConfig(
                    external, side, hostW, hostH, extW, extH, offsetPx), display);
            Thread reader = new Thread(session, "OpalGlobalMouseCross");
            reader.setDaemon(true);
            synchronized (this) {
                if (generation != token) return false;
                active = session;
                try {
                    reader.start();
                    started = true;
                } finally {
                    if (!started) active = null;
                }
            }
            return true;
        } catch (ErrnoException | RuntimeException unavailable) {
            return false;
        } finally {
            if (!started) {
                close(fd);
                if (pipe != null) { close(pipe[0]); close(pipe[1]); }
            }
        }
    }

    private final class Session implements Runnable {
        final FileDescriptor mouse;
        final FileDescriptor[] shutdown;
        final int external, device;
        final String descriptor;
        final ExternalMouseRouter.CrossingRestoreGrant grant;
        final GlobalMouseCrossingPolicy policy = new GlobalMouseCrossingPolicy();
        final GlobalMouseCrossingPolicy.Samples samples = new GlobalMouseCrossingPolicy.Samples();
        final GlobalMouseCrossingPolicy.Heartbeat heartbeat =
                new GlobalMouseCrossingPolicy.Heartbeat(SystemClock.elapsedRealtime());
        volatile int display;
        int expected = -1;
        long verifyAt;

        Session(FileDescriptor mouse, FileDescriptor[] shutdown, int external, int device, String descriptor,
                int display, ExternalMouseRouter.CrossingRestoreGrant grant) {
            this.mouse = mouse;
            this.shutdown = shutdown;
            this.external = external;
            this.device = device;
            this.descriptor = descriptor;
            this.display = display;
            this.grant = grant;
        }

        private int route(int source) {
            int[] result = {-1};
            grant.runIfCurrent(() -> {
                synchronized (router) {
                    if (active == this && heartbeat.remaining(SystemClock.elapsedRealtime()) > 0
                            && ready(external, device, descriptor)) {
                        result[0] = router.crossMouse(external, device, descriptor, source, false, grant);
                    }
                }
            });
            return result[0];
        }

        @Override public void run() {
            try {
                readMouse();
            } catch (ErrnoException | IOException | RuntimeException unavailable) {
                // Input access revoked or device removed. Helper will resume window-local observation.
            } finally {
                finish(this);
                close(mouse);
                close(shutdown[0]);
            }
        }

        private void readMouse() throws ErrnoException, IOException {
            StructPollfd[] fds = {pollInput(mouse), pollInput(shutdown[0])};
            byte[] data = new byte[EVENT_SIZE_64 * 32];
            ByteBuffer events = ByteBuffer.wrap(data).order(ByteOrder.nativeOrder());
            while (active == this) {
                long now = SystemClock.uptimeMillis();
                int wait = expected >= 0 ? (int) Math.max(0L, verifyAt - now) : samples.timeout(now, policy);
                fds[0].revents = fds[1].revents = 0;
                int remaining = heartbeat.remaining(SystemClock.elapsedRealtime());
                if (remaining == 0) return;
                Os.poll(fds, wait < 0 ? remaining : Math.min(wait, remaining));
                if (active != this || heartbeat.remaining(SystemClock.elapsedRealtime()) == 0 || fds[1].revents != 0 ||
                        (fds[0].revents & (OsConstants.POLLHUP | OsConstants.POLLERR | OsConstants.POLLNVAL)) != 0) return;
                now = SystemClock.uptimeMillis();
                if ((fds[0].revents & OsConstants.POLLIN) != 0) {
                    int size = Os.read(mouse, data, 0, data.length);
                    if (size <= 0 || size % EVENT_SIZE_64 != 0) return;
                    for (int off = 0; off < size; off += EVENT_SIZE_64) {
                        int type = events.getShort(off + 16);
                        int code = events.getShort(off + 18);
                        if (type == 0 && code == 3) return; // SYN_DROPPED: button state no longer reliable.
                        samples.observe(type, code, events.getInt(off + 20), now, policy);
                    }
                    if (size == data.length) continue; // Drain queued button changes before committing.
                }
                if (expected >= 0) {
                    if (now < verifyAt) continue;
                    if (route(MouseCrossing.VERIFY) != expected) return;
                    display = expected;
                    expected = -1;
                    policy.onDisplaySwitched(display, now);
                    samples.sampled();
                } else if (samples.timeout(now, policy) == 0) {
                    samples.sampled();
                    float[] pos = services.getDirectCursorPosition(display);
                    if (pos == null) return;
                    GlobalMouseCrossingPolicy.Decision decision = policy.evaluate(display, pos[0], pos[1], false, now);
                    if (decision == null) continue;
                    expected = decision.targetDisplayId;
                    if (route(decision.sourceDisplayId) != expected) return;
                    verifyAt = SystemClock.uptimeMillis() + VERIFY_DELAY_MS;
                }
            }
        }
    }

    private static StructPollfd pollInput(FileDescriptor fd) {
        StructPollfd input = new StructPollfd();
        input.fd = fd;
        input.events = (short) OsConstants.POLLIN;
        return input;
    }

    private static void close(FileDescriptor fd) {
        if (fd != null) try { Os.close(fd); } catch (ErrnoException ignored) {}
    }
}
