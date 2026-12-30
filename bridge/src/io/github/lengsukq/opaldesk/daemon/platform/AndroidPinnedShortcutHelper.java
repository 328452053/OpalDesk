package io.github.lengsukq.opaldesk.daemon.platform;

import android.app.ActivityOptions;
import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.pm.LauncherApps;
import android.content.pm.ShortcutInfo;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;
import android.os.Binder;
import android.os.Process;
import android.os.UserHandle;
import android.os.UserManager;
import android.util.DisplayMetrics;

import io.github.lengsukq.opaldesk.daemon.config.DaemonConfig.PackagePolicy;
import io.github.lengsukq.opaldesk.daemon.contract.BridgeBuildConfig;
import io.github.lengsukq.opaldesk.daemon.util.AppIdentity;

import java.io.ByteArrayOutputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Standard AOSP {@link LauncherApps} adapter for querying, decoding icons, and launching system
 * pinned shortcuts as {@code com.android.shell} ({@code uid=2000}, holds
 * {@code android.permission.ACCESS_SHORTCUTS} on Android 11+).
 *
 * <p>Every entry point clears the calling Binder identity so IPC invocations from the helper app
 * always execute under the daemon's own shell identity rather than the caller's UID.
 */
final class AndroidPinnedShortcutHelper {
    private static final int FALLBACK_ICON_EDGE_PX = 128;
    private static final AtomicBoolean LOGGED_QUERY_WARNING = new AtomicBoolean(false);

    private AndroidPinnedShortcutHelper() {}

    static List<PinnedShortcutPolicy.PinnedShortcutEntry> queryPinnedShortcuts(Context context) {
        if (context == null) return Collections.emptyList();
        long identity = Binder.clearCallingIdentity();
        try {
            LauncherApps launcherApps = context.getSystemService(LauncherApps.class);
            if (launcherApps == null || !launcherApps.hasShortcutHostPermission()) {
                logQueryWarningOnce("host_permission_unavailable");
                return Collections.emptyList();
            }
            UserManager userManager = context.getSystemService(UserManager.class);
            List<PinnedShortcutPolicy.PinnedShortcutEntry> out = new ArrayList<>();
            queryForUser(launcherApps, userManager, AppIdentity.PRIMARY_USER_ID,
                    AppIdentity.PROFILE_PRIMARY, out);
            List<UserProfileAppPolicy.UserProfileInfo> secondaryProfiles =
                    AndroidMultiUserHelper.querySecondaryUserProfiles();
            for (UserProfileAppPolicy.UserProfileInfo profile : secondaryProfiles) {
                queryForUser(launcherApps, userManager, profile.userId, profile.profileType, out);
            }
            return out;
        } catch (RuntimeException e) {
            logQueryWarningOnce(e.getClass().getSimpleName());
            return Collections.emptyList();
        } finally {
            Binder.restoreCallingIdentity(identity);
        }
    }

    private static void queryForUser(
            LauncherApps launcherApps,
            UserManager userManager,
            int userId,
            String profileType,
            List<PinnedShortcutPolicy.PinnedShortcutEntry> out) {
        UserHandle handle = userHandleFor(userId);
        if (userManager == null) return;
        try {
            if (!userManager.isUserUnlocked(handle) || userManager.isQuietModeEnabled(handle)) return;
        } catch (RuntimeException denied) {
            logQueryWarningOnce("profile_unavailable");
            return;
        }
        try {
            LauncherApps.ShortcutQuery query = new LauncherApps.ShortcutQuery()
                    .setQueryFlags(LauncherApps.ShortcutQuery.FLAG_MATCH_PINNED_BY_ANY_LAUNCHER);
            List<ShortcutInfo> shortcuts = launcherApps.getShortcuts(query, handle);
            if (shortcuts == null || shortcuts.isEmpty()) return;
            for (ShortcutInfo si : shortcuts) {
                if (si == null || !handle.equals(si.getUserHandle())) continue;
                String pkg = si.getPackage();
                String id = si.getId();
                // AOSP FLAG_MATCH_PINNED_BY_ANY_LAUNCHER already filters to shortcuts pinned by
                // at least one launcher; si.isPinned() is caller-relative and false for non-pinning callers.
                if (!PinnedShortcutPolicy.shouldIncludeShortcut(
                        pkg, id, true, si.isEnabled(), BridgeBuildConfig.HELPER_PACKAGE)) {
                    continue;
                }
                CharSequence rawLabel = (si.getShortLabel() != null && si.getShortLabel().length() > 0)
                        ? si.getShortLabel() : si.getLongLabel();
                String cls = (si.getActivity() != null && si.getActivity().getClassName() != null)
                        ? si.getActivity().getClassName() : "";
                out.add(new PinnedShortcutPolicy.PinnedShortcutEntry(
                        pkg,
                        id,
                        rawLabel != null ? rawLabel.toString() : pkg,
                        cls,
                        userId,
                        profileType,
                        si.getRank()));
            }
        } catch (RuntimeException e) {
            logQueryWarningOnce("user=" + userId + ":" + e.getClass().getSimpleName());
        }
    }

    static byte[] loadPinnedShortcutIconPng(Context context, String pkg, String shortcutId, int userId) {
        if (context == null || userId < 0
                || !PackagePolicy.isValidPackageName(pkg)
                || PackagePolicy.isBlockedWindowPkg(pkg)
                || userId > PinnedShortcutPolicy.MAX_USER_ID
                || !PinnedShortcutPolicy.isValidShortcutId(shortcutId)) {
            return null;
        }
        long identity = Binder.clearCallingIdentity();
        try {
            LauncherApps launcherApps = context.getSystemService(LauncherApps.class);
            if (launcherApps == null || !launcherApps.hasShortcutHostPermission()) {
                return null;
            }
            ShortcutInfo si = findPinnedShortcut(context, launcherApps, pkg, shortcutId, userId);
            if (si == null) return null;
            Drawable drawable = launcherApps.getShortcutIconDrawable(si, DisplayMetrics.DENSITY_XXHIGH);
            if (drawable == null) {
                drawable = launcherApps.getShortcutIconDrawable(si, 0);
            }
            if (drawable == null) return null;
            return encodeBoundedPng(drawable);
        } catch (RuntimeException e) {
            return null;
        } finally {
            Binder.restoreCallingIdentity(identity);
        }
    }

    static boolean startPinnedShortcutOnDisplay(
            AndroidServices services, String pkg, String shortcutId, int userId, int displayId) {
        if (services == null || services.context == null || displayId <= 0 || userId < 0
                || !PackagePolicy.isValidPackageName(pkg)
                || PackagePolicy.isBlockedWindowPkg(pkg)
                || userId > PinnedShortcutPolicy.MAX_USER_ID
                || !PinnedShortcutPolicy.isValidShortcutId(shortcutId)) {
            return false;
        }
        long identity = Binder.clearCallingIdentity();
        try {
            LauncherApps launcherApps = services.context.getSystemService(LauncherApps.class);
            if (launcherApps == null || !launcherApps.hasShortcutHostPermission()) {
                System.err.println("OPALDESK_SHORTCUT_START_DENIED pkg=" + pkg
                        + " user=" + userId + " displayId=" + displayId);
                return false;
            }
            UserHandle handle = userHandleFor(userId);
            if (findPinnedShortcut(services.context, launcherApps, pkg, shortcutId, userId) == null) {
                logQueryWarningOnce("pinned_shortcut_unavailable");
                return false;
            }
            // Keep the publisher's launch identity and Android's background-start decision.
            ActivityOptions options = TaskApiAdapter.makeFullscreenLaunchOptions(displayId);
            launcherApps.startShortcut(pkg, shortcutId, null, options.toBundle(), handle);
            return true;
        } catch (ActivityNotFoundException | SecurityException | IllegalStateException e) {
            System.err.println("OPALDESK_SHORTCUT_START_ERR pkg=" + pkg
                    + " user=" + userId + " displayId=" + displayId
                    + " err=" + e.getClass().getSimpleName());
            return false;
        } catch (RuntimeException e) {
            System.err.println("OPALDESK_SHORTCUT_START_ERR pkg=" + pkg
                    + " user=" + userId + " displayId=" + displayId
                    + " err=" + e.getClass().getSimpleName());
            return false;
        } finally {
            Binder.restoreCallingIdentity(identity);
        }
    }

    private static ShortcutInfo findPinnedShortcut(Context context, LauncherApps launcherApps,
            String pkg, String shortcutId, int userId) {
        UserHandle handle = userHandleFor(userId);
        if (!isAccessibleProfile(context, userId, handle)) return null;
        LauncherApps.ShortcutQuery query = new LauncherApps.ShortcutQuery()
                .setPackage(pkg)
                .setShortcutIds(Collections.singletonList(shortcutId))
                .setQueryFlags(LauncherApps.ShortcutQuery.FLAG_MATCH_PINNED_BY_ANY_LAUNCHER);
        List<ShortcutInfo> shortcuts = launcherApps.getShortcuts(query, handle);
        if (shortcuts == null) return null;
        for (ShortcutInfo info : shortcuts) {
            if (info != null && pkg.equals(info.getPackage()) && shortcutId.equals(info.getId())
                    && handle.equals(info.getUserHandle()) && PinnedShortcutPolicy.shouldIncludeShortcut(
                            pkg, shortcutId, true, info.isEnabled(), BridgeBuildConfig.HELPER_PACKAGE)) {
                return info;
            }
        }
        return null;
    }

    private static boolean isAccessibleProfile(Context context, int userId, UserHandle handle) {
        UserManager users = context.getSystemService(UserManager.class);
        if (users == null || !users.isUserUnlocked(handle) || users.isQuietModeEnabled(handle)) return false;
        if (userId == AppIdentity.PRIMARY_USER_ID) return true;
        for (UserProfileAppPolicy.UserProfileInfo profile : AndroidMultiUserHelper.querySecondaryUserProfiles()) {
            if (profile.userId == userId) return true;
        }
        return false;
    }

    private static UserHandle userHandleFor(int userId) {
        if (userId <= AppIdentity.PRIMARY_USER_ID) {
            return Process.myUserHandle();
        }
        return UserHandle.getUserHandleForUid(userId * UserProfileAppPolicy.PER_USER_UID_RANGE);
    }

    private static byte[] encodeBoundedPng(Drawable drawable) {
        Bitmap base = rasterizeDrawable(drawable, PinnedShortcutPolicy.MAX_ICON_EDGE_PX);
        if (base == null) return null;
        Bitmap fallback = null;
        try {
            byte[] encoded = compressPng(base);
            if (encoded != null && encoded.length <= PinnedShortcutPolicy.MAX_ICON_PNG_BYTES) {
                return encoded;
            }
            fallback = Bitmap.createScaledBitmap(base, FALLBACK_ICON_EDGE_PX, FALLBACK_ICON_EDGE_PX, true);
            byte[] smaller = compressPng(fallback);
            return (smaller != null && smaller.length <= PinnedShortcutPolicy.MAX_ICON_PNG_BYTES) ? smaller : null;
        } finally {
            if (fallback != null && fallback != base) fallback.recycle();
            base.recycle();
        }
    }

    private static Bitmap rasterizeDrawable(Drawable drawable, int maxEdgePx) {
        if (drawable instanceof BitmapDrawable) {
            Bitmap src = ((BitmapDrawable) drawable).getBitmap();
            if (src != null && !src.isRecycled()) {
                int w = src.getWidth();
                int h = src.getHeight();
                if (w > 0 && h > 0) {
                    int max = Math.max(w, h);
                    if (max <= maxEdgePx) {
                        return src.copy(Bitmap.Config.ARGB_8888, false);
                    }
                    float scale = maxEdgePx / (float) max;
                    int tw = Math.max(1, Math.round(w * scale));
                    int th = Math.max(1, Math.round(h * scale));
                    Bitmap scaled = Bitmap.createScaledBitmap(src, tw, th, true);
                    if (scaled != src) return scaled;
                    return scaled.copy(Bitmap.Config.ARGB_8888, false);
                }
            }
        }
        int iw = drawable.getIntrinsicWidth();
        int ih = drawable.getIntrinsicHeight();
        int w = (iw > 0) ? Math.min(maxEdgePx, Math.max(48, iw)) : maxEdgePx;
        int h = (ih > 0) ? Math.min(maxEdgePx, Math.max(48, ih)) : maxEdgePx;
        Bitmap bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(bmp);
        drawable.setBounds(0, 0, w, h);
        drawable.draw(canvas);
        return bmp;
    }

    private static byte[] compressPng(Bitmap bitmap) {
        if (bitmap == null || bitmap.isRecycled()) return null;
        ByteArrayOutputStream bos = new ByteArrayOutputStream(8192);
        return bitmap.compress(Bitmap.CompressFormat.PNG, 100, bos) ? bos.toByteArray() : null;
    }

    private static void logQueryWarningOnce(String reason) {
        if (LOGGED_QUERY_WARNING.compareAndSet(false, true)) {
            System.err.println("OPALDESK_SHORTCUT_QUERY_WARN reason=" + reason);
        }
    }
}
