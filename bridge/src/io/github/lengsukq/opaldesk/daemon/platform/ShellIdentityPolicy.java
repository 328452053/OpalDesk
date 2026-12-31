package io.github.lengsukq.opaldesk.daemon.platform;

import java.util.EnumSet;

/** Pure JVM policy for the root-to-shell bootstrap. */
public final class ShellIdentityPolicy {
    private ShellIdentityPolicy() {}

    public static boolean isShellContext(String context) {
        return "u:r:shell:s0".equals(context);
    }

    public static boolean isVerifiedIdentity(int uid, int euid, int gid, int egid, String context) {
        return uid == 2000 && euid == 2000 && gid == 2000 && egid == 2000 && isShellContext(context);
    }

    /** Verify kernel credentials, including saved and filesystem IDs, not only effective UID.
     * The SELinux label is intentionally not treated as proof of Linux credential isolation. */
    public static boolean hasDroppedRootCredentials(String status, int[] allowedGroups) {
        return droppedRootCredentialFailures(status, allowedGroups).isEmpty();
    }

    /** Only field names are returned, never the contents of the kernel status. */
    public enum CredentialFailure {
        UNAVAILABLE, UID, GID, CAP_INH, CAP_PRM, CAP_EFF, CAP_AMB,
        NO_NEW_PRIVS, GROUPS_MISSING, GROUP_MALFORMED, GROUP_NOT_ALLOWED
    }

    public static EnumSet<CredentialFailure> droppedRootCredentialFailures(String status, int[] allowedGroups) {
        EnumSet<CredentialFailure> failures = EnumSet.noneOf(CredentialFailure.class);
        if (status == null || allowedGroups == null) {
            failures.add(CredentialFailure.UNAVAILABLE);
            return failures;
        }
        java.util.Map<String, String> fields = new java.util.HashMap<>();
        for (String line : status.split("\\n")) {
            int sep = line.indexOf(':');
            if (sep > 0) fields.put(line.substring(0, sep), line.substring(sep + 1).trim());
        }
        for (String key : new String[]{"Uid", "Gid"}) {
            String ids = fields.get(key);
            if (ids == null || !ids.matches("2000\\s+2000\\s+2000\\s+2000")) {
                failures.add(key.equals("Uid") ? CredentialFailure.UID : CredentialFailure.GID);
            }
        }
        checkEmptyCapability(fields.get("CapInh"), CredentialFailure.CAP_INH, failures);
        checkEmptyCapability(fields.get("CapPrm"), CredentialFailure.CAP_PRM, failures);
        checkEmptyCapability(fields.get("CapEff"), CredentialFailure.CAP_EFF, failures);
        checkEmptyCapability(fields.get("CapAmb"), CredentialFailure.CAP_AMB, failures);
        if (!"1".equals(fields.get("NoNewPrivs"))) failures.add(CredentialFailure.NO_NEW_PRIVS);
        String groups = fields.get("Groups");
        if (groups == null) {
            failures.add(CredentialFailure.GROUPS_MISSING);
            return failures;
        }
        if (!groups.isEmpty()) {
            for (String group : groups.split("\\s+")) {
                int gid;
                try {
                    gid = Integer.parseInt(group);
                } catch (NumberFormatException ex) {
                    failures.add(CredentialFailure.GROUP_MALFORMED);
                    continue;
                }
                boolean allowed = false;
                for (int candidate : allowedGroups) if (gid == candidate) { allowed = true; break; }
                if (!allowed || gid == 0 || gid == 1000) failures.add(CredentialFailure.GROUP_NOT_ALLOWED);
            }
        }
        return failures;
    }

    private static void checkEmptyCapability(String value, CredentialFailure failure,
                                            EnumSet<CredentialFailure> failures) {
        if (value == null || !value.matches("0+")) failures.add(failure);
    }
}
