package io.github.lengsukq.opaldesk.daemon.platform;

/** Pure JVM policy for the root-to-shell bootstrap. */
public final class ShellIdentityPolicy {
    private ShellIdentityPolicy() {}

    public static boolean isShellContext(String context) {
        return "u:r:shell:s0".equals(context);
    }

    public static boolean isVerifiedIdentity(int uid, int euid, int gid, int egid, String context) {
        return uid == 2000 && euid == 2000 && gid == 2000 && egid == 2000 && isShellContext(context);
    }
}
