package io.github.lengsukq.opaldesk.daemon;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;

import static io.github.lengsukq.opaldesk.daemon.OpalDeskDaemon.SHELL_DROP_GROUP_CANDIDATES;

final class DaemonPrivileges {
    private DaemonPrivileges() {}

    @SuppressWarnings("deprecation")
    static void dropRootFailClosed(String[] args) {
        final String reexecMarker = "OPALDESK_VERIFY_SHELL_REEXEC";
        int initUid = android.os.Process.myUid();
        int osUid = -1;
        try { osUid = android.system.Os.getuid(); } catch (RuntimeException ignored) {}
        if ("1".equals(System.getenv(reexecMarker))) {
            if (initUid != 2000 || !io.github.lengsukq.opaldesk.daemon.platform.ShellIdentityPolicy.isVerifiedIdentity(
                    osUid, android.system.Os.geteuid(), android.system.Os.getgid(), android.system.Os.getegid(),
                    readSeLinuxContextQuietly())) {
                throw new SecurityException("Root-to-shell re-exec identity verification failed");
            }
            return;
        }
        if (initUid != 0 && osUid != 0) return;
        try {
            dropSupplementaryGroupsQuietly();
            android.system.Os.setgid(2000);
            // Change the SELinux domain while still privileged. A uid=2000 alone
            // does not imply adb-shell permissions on root-manager launches.
            if (!io.github.lengsukq.opaldesk.daemon.platform.ShellIdentityPolicy.isShellContext(readSeLinuxContextQuietly())) {
                if (!writeSeLinuxCurrentContext("/proc/thread-self/attr/current")) {
                    writeSeLinuxCurrentContext("/proc/self/attr/current");
                }
            }
            android.system.Os.setuid(2000);
            int curUid = android.system.Os.getuid(), curEuid = android.system.Os.geteuid();
            int curGid = android.system.Os.getgid(), curEgid = android.system.Os.getegid();
            if (android.os.Process.myUid() != 2000 || curUid != 2000 || curEuid != 2000 || curGid != 2000 || curEgid != 2000) {
                System.err.println("OPALDESK_FATAL_DROP_ROOT_INCOMPLETE uid=" + curUid + " gid=" + curGid);
                System.exit(1);
                return;
            }
            String context = readSeLinuxContextQuietly();
            if (!io.github.lengsukq.opaldesk.daemon.platform.ShellIdentityPolicy.isShellContext(context)) {
                throw new SecurityException("Root launch did not enter shell SELinux domain: " + context);
            }
            System.out.println("OPALDESK_ROOT_DROPPED_TO_SHELL uid=2000 gid=2000 ctx=" + context);
            // app_process/ART and framework singletons can cache the UID present at
            // process initialization (notably AttributionSource on vendor ROMs).
            // Re-exec only after the verified irreversible privilege drop, so all
            // framework/Binder state is initialized as shell from the beginning.
            // exec preserves the process PID, environment and supplementary groups.
            String[] originalArgs = args == null ? new String[0] : args;
            String[] argv = new String[originalArgs.length + 3];
            argv[0] = "/system/bin/app_process";
            argv[1] = "/data/local/tmp";
            argv[2] = OpalDeskDaemon.class.getName();
            System.arraycopy(originalArgs, 0, argv, 3, originalArgs.length);
            java.util.Map<String, String> reexecEnv = new java.util.HashMap<>(System.getenv());
            reexecEnv.put(reexecMarker, "1");
            String[] envp = reexecEnv.entrySet().stream()
                    .map(e -> e.getKey() + "=" + e.getValue())
                    .toArray(String[]::new);
            System.out.println("OPALDESK_SHELL_IDENTITY_REEXEC uid=2000");
            android.system.Os.execve(argv[0], argv, envp);
            // execve never returns on success. Do not fall back to a stale VM.
            throw new IllegalStateException("shell identity re-exec returned");
        } catch (Throwable t) {
            System.err.println("OPALDESK_FATAL_DROP_ROOT_FAILED: " + t);
            System.exit(1);
        }
    }

    static boolean writeSeLinuxCurrentContext(String attrPath) {
        try (FileOutputStream out = new FileOutputStream(attrPath)) {
            out.write("u:r:shell:s0\n".getBytes(StandardCharsets.US_ASCII));
            return true;
        } catch (IOException e) {
            System.err.println("OPALDESK_SETCON_FAILED " + attrPath + ": " + e.getMessage());
            return false;
        }
    }

    static void dropSupplementaryGroupsQuietly() {
        try {
            Object osObj = Class.forName("libcore.io.Libcore").getField("os").get(null);
            if (osObj == null) return;
            for (Method m : osObj.getClass().getMethods()) {
                if ("setgroups".equals(m.getName()) && m.getParameterCount() == 1 && m.getParameterTypes()[0] == int[].class) {
                    for (int[] groups : SHELL_DROP_GROUP_CANDIDATES) {
                        try {
                            m.invoke(osObj, (Object) groups);
                            return;
                        } catch (ReflectiveOperationException | RuntimeException ignored) {
                        }
                    }
                    return;
                }
            }
        } catch (ReflectiveOperationException | RuntimeException ignored) {
        }
    }

    static boolean probeUhidReadWrite() {
        try {
            return android.system.Os.access("/dev/uhid",
                    android.system.OsConstants.R_OK | android.system.OsConstants.W_OK);
        } catch (Throwable ignored) {
            java.io.File f = new java.io.File("/dev/uhid");
            return f.canRead() && f.canWrite();
        }
    }

    static String readSeLinuxContextQuietly() {
        try (java.io.FileInputStream in = new java.io.FileInputStream("/proc/self/attr/current")) {
            byte[] buf = new byte[128];
            int n = in.read(buf);
            if (n <= 0) return "unknown";
            int end = 0;
            while (end < n && buf[end] != 0 && buf[end] != '\n' && buf[end] != '\r') {
                end++;
            }
            String s = new String(buf, 0, end, StandardCharsets.US_ASCII).trim();
            return s.isEmpty() ? "unknown" : s;
        } catch (IOException | RuntimeException e) {
            return "unknown";
        }
    }

}
