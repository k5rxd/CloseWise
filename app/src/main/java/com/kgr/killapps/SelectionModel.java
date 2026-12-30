package com.kgr.killapps;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Pure-Java Home filter, display list, and close-target computation.
 *
 * Invariant:
 *  - Close target count N ALWAYS equals the unlocked closeable apps in the current filter.
 *  - Typing a search query filters displayed tiles ONLY and NEVER alters closeTargets or N.
 */
public final class SelectionModel {

    public enum Filter {
        RECENT("recent"),
        ALL_NOT_STOPPED("all"),
        CUSTOM("custom"),
        PROTECTED("protected"),
        SYSTEM("system");

        public final String key;
        Filter(String key) { this.key = key; }

        public static Filter fromKey(String key) {
            if (key == null) return ALL_NOT_STOPPED;
            for (Filter f : values()) {
                if (f.key.equals(key)) return f;
            }
            return ALL_NOT_STOPPED;
        }
    }

    public static final class Entry {
        public final String pkg;
        public final String label;
        public final boolean system;
        public final boolean launched;
        public final boolean essential;
        public final long lastUsedAt;

        public Entry(String pkg, String label, boolean system, boolean launched,
                     boolean essential, long lastUsedAt) {
            this.pkg = pkg;
            this.label = label == null ? pkg : label;
            this.system = system;
            this.launched = launched;
            this.essential = essential;
            this.lastUsedAt = lastUsedAt;
        }
    }

    public static final class Computed {
        /** All apps matching the active filter (ignoring search). */
        public final List<Entry> filterItems = new ArrayList<>();
        /** Displayed apps (filterItems narrowed by search query). */
        public final List<Entry> visibleItems = new ArrayList<>();
        /** Unlocked closeable package names in the active filter (never affected by search). */
        public final List<String> closeTargets = new ArrayList<>();
        /** Locked/protected apps in the active filter. */
        public int keptCount;
    }

    private SelectionModel() {}

    public static Computed compute(List<Entry> allApps,
                                   String ownPkg,
                                   Filter filter,
                                   Set<String> userLocked,
                                   Set<String> customList,
                                   String searchQuery) {
        Computed out = new Computed();
        if (allApps == null) return out;
        Set<String> locked = userLocked == null ? Collections.emptySet() : userLocked;
        Set<String> custom = customList == null ? Collections.emptySet() : customList;
        String q = searchQuery == null ? "" : searchQuery.trim().toLowerCase(Locale.ROOT);

        for (Entry e : allApps) {
            if (e == null || e.pkg == null || e.pkg.equals(ownPkg)) continue;
            boolean isLocked = e.essential || locked.contains(e.pkg);
            boolean matchesFilter;
            switch (filter) {
                case RECENT:
                    matchesFilter = e.launched && !e.system;
                    break;
                case ALL_NOT_STOPPED:
                    matchesFilter = e.launched && !e.system;
                    break;
                case CUSTOM:
                    matchesFilter = custom.contains(e.pkg);
                    break;
                case PROTECTED:
                    matchesFilter = isLocked && (!e.system || locked.contains(e.pkg));
                    break;
                case SYSTEM:
                    matchesFilter = e.launched && e.system;
                    break;
                default:
                    matchesFilter = e.launched && !e.system;
                    break;
            }
            if (!matchesFilter) continue;
            out.filterItems.add(e);
        }

        // Sort: RECENT by lastUsedAt desc then label; others by unlocked first (except PROTECTED) then label.
        if (filter == Filter.RECENT) {
            out.filterItems.sort((a, b) -> {
                int c = Long.compare(b.lastUsedAt, a.lastUsedAt);
                return c != 0 ? c : a.label.compareToIgnoreCase(b.label);
            });
        } else {
            out.filterItems.sort((a, b) -> {
                boolean al = a.essential || locked.contains(a.pkg);
                boolean bl = b.essential || locked.contains(b.pkg);
                if (filter != Filter.PROTECTED && al != bl) return al ? 1 : -1;
                return a.label.compareToIgnoreCase(b.label);
            });
        }

        for (Entry e : out.filterItems) {
            boolean isLocked = e.essential || locked.contains(e.pkg);
            if (isLocked) {
                out.keptCount++;
            } else if (e.launched && filter != Filter.PROTECTED) {
                out.closeTargets.add(e.pkg);
            }
            if (q.isEmpty()
                    || e.label.toLowerCase(Locale.ROOT).contains(q)
                    || e.pkg.toLowerCase(Locale.ROOT).contains(q)) {
                out.visibleItems.add(e);
            }
        }
        return out;
    }
}
