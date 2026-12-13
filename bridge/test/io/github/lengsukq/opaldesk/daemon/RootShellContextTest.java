package io.github.lengsukq.opaldesk.daemon;

import org.junit.Test;
import io.github.lengsukq.opaldesk.daemon.platform.ShellIdentityPolicy;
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
}
