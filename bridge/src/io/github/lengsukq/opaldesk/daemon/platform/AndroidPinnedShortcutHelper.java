package io.github.lengsukq.opaldesk.daemon.platform;

import io.github.lengsukq.opaldesk.daemon.config.DaemonConfig.PackagePolicy;

/** Validates a shortcut-window launch and delegates to its one-use foreground launcher. */
final class AndroidPinnedShortcutHelper {
    private AndroidPinnedShortcutHelper() {}

    static boolean startPinnedShortcutOnDisplay(
            AndroidServices services, String pkg, String shortcutId, int userId, int displayId) {
        if (services == null || services.context == null || displayId <= 0 || userId < 0
                || !PackagePolicy.isValidPackageName(pkg)
                || PackagePolicy.isBlockedWindowPkg(pkg)
                || userId > PinnedShortcutPolicy.MAX_USER_ID
                || !PinnedShortcutPolicy.isValidShortcutId(shortcutId)) {
            return false;
        }
        // The authenticated foreground launcher, not the background shell, requests Android
        // to start its own pinned shortcut. Without a live capability there is no launch.
        return PinnedShortcutLaunchContext.launch(pkg, shortcutId, userId, displayId);
    }
}
