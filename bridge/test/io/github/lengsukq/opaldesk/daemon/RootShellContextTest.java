package io.github.lengsukq.opaldesk.daemon;

import org.junit.Test;
import io.github.lengsukq.opaldesk.daemon.platform.ShellIdentityPolicy;
import io.github.lengsukq.opaldesk.daemon.platform.ShellIdentityPolicy.CredentialFailure;
import java.util.EnumSet;
import static org.junit.Assert.*;

public class RootShellContextTest {
    @Test public void requiresVerifiedShellDomain() {
        assertTrue(ShellIdentityPolicy.isShellContext("u:r:shell:s0"));
        assertFalse(ShellIdentityPolicy.isShellContext("u:r:su:s0"));
        assertFalse(ShellIdentityPolicy.isShellContext("u:r:magisk:s0"));
        assertFalse(ShellIdentityPolicy.isShellContext("unknown"));
        assertFalse(ShellIdentityPolicy.isShellContext(null));
        assertTrue(ShellIdentityPolicy.isVerifiedIdentity(2000, 2000, 2000, 2000, "u:r:shell:s0"));
        assertFalse(ShellIdentityPolicy.isVerifiedIdentity(2000, 0, 2000, 2000, "u:r:shell:s0"));
        assertFalse(ShellIdentityPolicy.isVerifiedIdentity(2000, 2000, 2000, 0, "u:r:shell:s0"));
        assertFalse(ShellIdentityPolicy.isVerifiedIdentity(2000, 2000, 2000, 2000, "u:r:su:s0"));
    }

    private static final String DROPPED = "Uid:\t2000\t2000\t2000\t2000\nGid:\t2000\t2000\t2000\t2000\n"
            + "Groups:\t2000 3003 3011\nCapInh:\t0000000000000000\nCapPrm:\t0000000000000000\n"
            + "CapEff:\t0000000000000000\nCapAmb:\t0000000000000000\nNoNewPrivs:\t1\n";

    @Test public void verifiesIrreversibleLinuxCredentialsIndependentlyOfDomain() {
        int[] groups = {2000, 3003, 3011};
        assertTrue(ShellIdentityPolicy.hasDroppedRootCredentials(DROPPED, groups));
        assertFalse(ShellIdentityPolicy.hasDroppedRootCredentials(DROPPED.replace("Uid:\t2000\t2000\t2000\t2000", "Uid:\t2000\t2000\t0\t2000"), groups));
        assertFalse(ShellIdentityPolicy.hasDroppedRootCredentials(DROPPED.replace("Gid:\t2000\t2000\t2000\t2000", "Gid:\t2000\t2000\t2000\t0"), groups));
        assertFalse(ShellIdentityPolicy.hasDroppedRootCredentials(DROPPED.replace("Groups:\t2000 3003 3011", "Groups:\t0 2000"), groups));
        assertFalse(ShellIdentityPolicy.hasDroppedRootCredentials(DROPPED.replace("Groups:\t2000 3003 3011", "Groups:\t1000 2000"), groups));
        for (String key : new String[]{"CapInh", "CapPrm", "CapEff", "CapAmb"}) {
            assertFalse(ShellIdentityPolicy.hasDroppedRootCredentials(DROPPED.replace(key + ":\t0000000000000000", key + ":\t0000000000000080"), groups));
        }
        assertFalse(ShellIdentityPolicy.hasDroppedRootCredentials(DROPPED.replace("NoNewPrivs:\t1", "NoNewPrivs:\t0"), groups));
        assertFalse(ShellIdentityPolicy.hasDroppedRootCredentials(DROPPED.replace("CapAmb:\t0000000000000000\n", ""), groups));
        assertFalse(ShellIdentityPolicy.hasDroppedRootCredentials(null, groups));
    }

    @Test public void diagnosesIndividualFieldsWithoutReportingRawCredentials() {
        int[] groups = {2000, 3003, 3011};
        assertEquals(EnumSet.noneOf(CredentialFailure.class),
                ShellIdentityPolicy.droppedRootCredentialFailures(DROPPED, groups));
        String combined = DROPPED.replace("Uid:\t2000\t2000\t2000\t2000", "Uid:\t2000\t2000\t0\t2000")
                .replace("NoNewPrivs:\t1", "NoNewPrivs:\t0")
                .replace("Groups:\t2000 3003 3011", "Groups:\t2000 1000 bad");
        assertEquals(EnumSet.of(CredentialFailure.UID, CredentialFailure.NO_NEW_PRIVS,
                CredentialFailure.GROUP_NOT_ALLOWED, CredentialFailure.GROUP_MALFORMED),
                ShellIdentityPolicy.droppedRootCredentialFailures(combined, groups));
        assertEquals(EnumSet.of(CredentialFailure.UNAVAILABLE),
                ShellIdentityPolicy.droppedRootCredentialFailures(null, groups));
        assertEquals(EnumSet.of(CredentialFailure.GROUPS_MISSING),
                ShellIdentityPolicy.droppedRootCredentialFailures(
                        DROPPED.replace("Groups:\t2000 3003 3011\n", ""), groups));
        assertEquals(EnumSet.of(CredentialFailure.GID),
                ShellIdentityPolicy.droppedRootCredentialFailures(
                        DROPPED.replace("Gid:\t2000\t2000\t2000\t2000", "Gid:\t2000\t2000\t2000\t0"), groups));
        for (int i = 0; i < 4; i++) {
            String key = new String[]{"CapInh", "CapPrm", "CapEff", "CapAmb"}[i];
            CredentialFailure expected = new CredentialFailure[]{CredentialFailure.CAP_INH,
                    CredentialFailure.CAP_PRM, CredentialFailure.CAP_EFF, CredentialFailure.CAP_AMB}[i];
            assertEquals(EnumSet.of(expected), ShellIdentityPolicy.droppedRootCredentialFailures(
                    DROPPED.replace(key + ":\t0000000000000000\n", ""), groups));
        }
    }
}
