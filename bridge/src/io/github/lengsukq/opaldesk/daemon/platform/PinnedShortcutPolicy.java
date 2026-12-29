package io.github.lengsukq.opaldesk.daemon.platform;

import io.github.lengsukq.opaldesk.daemon.config.DaemonConfig.PackagePolicy;
import io.github.lengsukq.opaldesk.daemon.util.AppIdentity;
import io.github.lengsukq.opaldesk.daemon.util.SimpleJson;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Pure JVM policy for filtering, sanitizing, deduplicating, and encoding Android system pinned
 * shortcuts queried via standard {@code LauncherApps}.
 */
public final class PinnedShortcutPolicy {
    public static final int MAX_SHORTCUT_ID_LEN = 512;
    public static final int MAX_LABEL_LEN = 120;
    public static final int MAX_SHORTCUTS_TOTAL = 256;
    public static final int MAX_ICON_EDGE_PX = 192;
    public static final int MAX_ICON_PNG_BYTES = 262_144;

    private PinnedShortcutPolicy() {}

    public static final class PinnedShortcutEntry {
        public final String pkg;
        public final String shortcutId;
        public final String label;
        public final String activityClass;
        public final int userId;
        public final String profileType;
        public final int rank;

        public PinnedShortcutEntry(
                String pkg,
                String shortcutId,
                String label,
                String activityClass,
                int userId,
                String profileType,
                int rank) {
            this.pkg = (pkg != null) ? pkg.trim() : "";
            this.shortcutId = (shortcutId != null) ? shortcutId : "";
            this.userId = Math.max(0, userId);
            this.profileType = AppIdentity.normalizeProfileType(profileType, this.userId);
            this.label = sanitizeLabel(label, this.pkg);
            this.activityClass = (activityClass != null && PackagePolicy.isValidClassName(activityClass))
                    ? activityClass : "";
            this.rank = rank;
        }
    }

    public static boolean isValidShortcutId(String shortcutId) {
        if (shortcutId == null || shortcutId.isEmpty() || shortcutId.length() > MAX_SHORTCUT_ID_LEN) {
            return false;
        }
        for (int i = 0; i < shortcutId.length(); i++) {
            char ch = shortcutId.charAt(i);
            if (ch < 0x20 || ch == 0x7F) return false;
        }
        return true;
    }

    public static String sanitizeLabel(String raw, String fallbackPkg) {
        String fallback = (fallbackPkg != null) ? fallbackPkg.trim() : "";
        if (raw == null) return fallback;
        StringBuilder sb = new StringBuilder(Math.min(raw.length(), MAX_LABEL_LEN));
        for (int i = 0; i < raw.length() && sb.length() < MAX_LABEL_LEN; i++) {
            char ch = raw.charAt(i);
            if (ch >= 0x20 && ch != 0x7F) {
                sb.append(ch);
            }
        }
        String clean = sb.toString().trim();
        return clean.isEmpty() ? fallback : clean;
    }

    /**
     * Filters candidates returned by {@code LauncherApps.ShortcutQuery}. When querying with
     * {@code FLAG_MATCH_PINNED_BY_ANY_LAUNCHER}, callers pass {@code pinnedByAnyLauncher = true}
     * because {@code ShortcutInfo.isPinned()} is caller-relative and false for shortcuts pinned by
     * another launcher.
     */
    public static boolean shouldIncludeShortcut(
            String pkg,
            String shortcutId,
            boolean pinnedByAnyLauncher,
            boolean enabled,
            String helperPkg) {
        if (!pinnedByAnyLauncher || !enabled) return false;
        if (!isValidShortcutId(shortcutId)) return false;
        if (!PackagePolicy.isValidPackageName(pkg)) return false;
        if (PackagePolicy.isBlockedWindowPkg(pkg)) return false;
        if (helperPkg != null && !helperPkg.isEmpty() && helperPkg.equals(pkg)) return false;
        return true;
    }

    public static String encodeShortcutsJson(List<PinnedShortcutEntry> entries) {
        if (entries == null || entries.isEmpty()) return "[]";
        List<PinnedShortcutEntry> unique = new ArrayList<>(Math.min(entries.size(), MAX_SHORTCUTS_TOTAL));
        Set<String> seen = new HashSet<>();
        for (PinnedShortcutEntry entry : entries) {
            if (entry == null || !isValidShortcutId(entry.shortcutId)
                    || !PackagePolicy.isValidPackageName(entry.pkg)
                    || PackagePolicy.isBlockedWindowPkg(entry.pkg)) {
                continue;
            }
            String key = AppIdentity.formatAppKey(entry.pkg, entry.userId, entry.shortcutId);
            if (seen.add(key)) {
                unique.add(entry);
            }
        }
        unique.sort((a, b) -> {
            int cmp = a.label.compareToIgnoreCase(b.label);
            if (cmp != 0) return cmp;
            cmp = a.pkg.compareTo(b.pkg);
            if (cmp != 0) return cmp;
            cmp = Integer.compare(a.userId, b.userId);
            return cmp != 0 ? cmp : a.shortcutId.compareTo(b.shortcutId);
        });
        int limit = Math.min(unique.size(), MAX_SHORTCUTS_TOTAL);
        StringBuilder sb = new StringBuilder(limit * 96 + 2);
        sb.append('[');
        for (int i = 0; i < limit; i++) {
            PinnedShortcutEntry e = unique.get(i);
            if (i > 0) sb.append(',');
            sb.append(new SimpleJson.ObjectBuilder()
                    .put("pkg", e.pkg)
                    .put("id", e.shortcutId)
                    .put("label", e.label)
                    .put("cls", e.activityClass)
                    .put("userId", e.userId)
                    .put("profileType", e.profileType)
                    .build());
        }
        sb.append(']');
        return sb.toString();
    }
}
