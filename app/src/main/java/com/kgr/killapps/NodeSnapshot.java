package com.kgr.killapps;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Pure-Java snapshot of an accessibility window tree (no Android runtime types),
 * enabling exhaustive JVM unit testing with saved Settings node trees.
 */
public final class NodeSnapshot {
    public String text = "";
    public String viewId = "";
    public boolean clickable;
    public boolean enabled = true;
    public Object liveClickable;
    public int x1, y1, x2, y2;
    public String rootPkg = "";
    public int rootWindowId = -1;
    public int winX1, winY1, winX2, winY2;
    public final List<NodeSnapshot> children = new ArrayList<>();

    public static String normalize(String s) {
        if (s == null) return "";
        StringBuilder sb = new StringBuilder(s.length());
        boolean lastSpace = true;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '\u00A0' || c == '\u2007' || c == '\u202F') c = ' ';
            if (c == '\u200B' || c == '\u200C' || c == '\u200D' || c == '\uFEFF'
                    || (c >= '\u200E' && c <= '\u200F')
                    || (c >= '\u202A' && c <= '\u202E')) continue;
            if (Character.isWhitespace(c)) {
                if (!lastSpace) sb.append(' ');
                lastSpace = true;
            } else {
                sb.append(c);
                lastSpace = false;
            }
        }
        return sb.toString().trim();
    }

    private static int score(NodeSnapshot n, int priority) {
        return priority * 1000 + (n.clickable ? 0 : 100) + (n.enabled ? 0 : 10);
    }

    /** Best exact-match snapshot across given roots, or null. */
    public static NodeSnapshot findBest(List<NodeSnapshot> roots, List<String> textsPriority) {
        if (roots == null || textsPriority == null) return null;
        List<String> wants = normalizeList(textsPriority);
        if (wants.isEmpty()) return null;
        NodeSnapshot best = null;
        int bestScore = Integer.MAX_VALUE;
        for (NodeSnapshot root : roots) {
            if (root == null) continue;
            int[] bs = {bestScore};
            NodeSnapshot[] bb = {best};
            collect(root, wants, bs, bb);
            bestScore = bs[0];
            best = bb[0];
        }
        return best;
    }

    /** Best exact-match snapshot inside ONE specific window root. */
    public static NodeSnapshot findBestInRoot(NodeSnapshot root, List<String> textsPriority) {
        if (root == null || textsPriority == null) return null;
        List<String> wants = normalizeList(textsPriority);
        if (wants.isEmpty()) return null;
        int[] bs = {Integer.MAX_VALUE};
        NodeSnapshot[] bb = {null};
        collect(root, wants, bs, bb);
        return bb[0];
    }

    /** Find the first clickable (or matching) node with one of the given viewIds inside ONE root. */
    public static NodeSnapshot findByViewIdInRoot(NodeSnapshot root, List<String> viewIds) {
        if (root == null || viewIds == null || viewIds.isEmpty()) return null;
        NodeSnapshot[] fallback = {null};
        NodeSnapshot hit = findByViewIdRecursive(root, viewIds, fallback);
        return hit != null ? hit : fallback[0];
    }

    private static NodeSnapshot findByViewIdRecursive(NodeSnapshot n, List<String> ids, NodeSnapshot[] fallback) {
        if (n == null) return null;
        if (n.viewId != null && !n.viewId.isEmpty()) {
            for (String id : ids) {
                if (id.equals(n.viewId)) {
                    if (n.clickable && n.enabled) return n;
                    if (fallback[0] == null) fallback[0] = n;
                }
            }
        }
        for (NodeSnapshot c : n.children) {
            NodeSnapshot r = findByViewIdRecursive(c, ids, fallback);
            if (r != null) return r;
        }
        return null;
    }

    private static void collect(NodeSnapshot n, List<String> wants, int[] bestScore, NodeSnapshot[] best) {
        if (n == null) return;
        if (n.text != null && !n.text.isEmpty()) {
            for (int i = 0; i < wants.size(); i++) {
                if (n.text.equalsIgnoreCase(wants.get(i))) {
                    int sc = score(n, i);
                    if (sc < bestScore[0]) {
                        bestScore[0] = sc;
                        best[0] = n;
                    }
                    break;
                }
            }
        }
        for (NodeSnapshot c : n.children) collect(c, wants, bestScore, best);
    }

    /** True if any node text in {@code roots} exactly equals {@code text} (normalized). */
    public static boolean containsExact(List<NodeSnapshot> roots, String text) {
        if (roots == null) return false;
        String want = normalize(text);
        if (want.isEmpty()) return false;
        for (NodeSnapshot r : roots) {
            if (r != null && containsExact(r, want)) return true;
        }
        return false;
    }

    /** True if any node in {@code root} exactly equals any label in {@code labels}. */
    public static boolean containsAnyExact(NodeSnapshot root, List<String> labels) {
        if (root == null || labels == null || labels.isEmpty()) return false;
        List<String> wants = normalizeList(labels);
        if (wants.isEmpty()) return false;
        return containsAnyExactRec(root, wants);
    }

    private static boolean containsAnyExactRec(NodeSnapshot n, List<String> wants) {
        if (n == null) return false;
        if (n.text != null && !n.text.isEmpty()) {
            for (String w : wants) {
                if (n.text.equalsIgnoreCase(w)) return true;
            }
        }
        for (NodeSnapshot c : n.children) {
            if (containsAnyExactRec(c, wants)) return true;
        }
        return false;
    }

    private static boolean containsExact(NodeSnapshot n, String wantNorm) {
        if (n.text != null && n.text.equalsIgnoreCase(wantNorm)) return true;
        for (NodeSnapshot c : n.children) if (containsExact(c, wantNorm)) return true;
        return false;
    }

    /** True if any node text contains one of the cue substrings (case-insensitive). */
    public static boolean containsSubstring(NodeSnapshot root, List<String> cues) {
        if (root == null || cues == null || cues.isEmpty()) return false;
        List<String> normCues = new ArrayList<>();
        for (String c : cues) {
            String n = normalize(c).toLowerCase(Locale.ROOT);
            if (!n.isEmpty()) normCues.add(n);
        }
        if (normCues.isEmpty()) return false;
        return containsSubstringRec(root, normCues);
    }

    private static boolean containsSubstringRec(NodeSnapshot n, List<String> normCues) {
        if (n == null) return false;
        if (n.text != null && !n.text.isEmpty()) {
            String low = n.text.toLowerCase(Locale.ROOT);
            for (String cue : normCues) {
                if (low.contains(cue)) return true;
            }
        }
        for (NodeSnapshot c : n.children) {
            if (containsSubstringRec(c, normCues)) return true;
        }
        return false;
    }

    public boolean isDialogBounds(int screenArea) {
        if (screenArea <= 0) return false;
        int w = winX2 - winX1;
        int h = winY2 - winY1;
        if (w <= 0 || h <= 0) return false;
        long area = (long) w * (long) h;
        return area < (long) (screenArea * 0.68);
    }

    private static List<String> normalizeList(List<String> in) {
        List<String> wants = new ArrayList<>();
        for (String t : in) {
            String n = normalize(t);
            if (!n.isEmpty() && !wants.contains(n)) wants.add(n);
        }
        return wants;
    }
}
