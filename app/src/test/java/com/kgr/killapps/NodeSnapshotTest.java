package com.kgr.killapps;

import static org.junit.Assert.*;

import org.junit.Test;

import java.util.*;

public class NodeSnapshotTest {
    private static NodeSnapshot n(String text, boolean clickable, boolean enabled, NodeSnapshot... kids) {
        NodeSnapshot s = new NodeSnapshot();
        s.text = NodeSnapshot.normalize(text);
        s.clickable = clickable; s.enabled = enabled;
        s.children.addAll(Arrays.asList(kids));
        return s;
    }
    private static NodeSnapshot page(String app) {
        return n("", false, true, n(app, false, true), n("Force stop", true, true));
    }

    @Test public void findsForceStop() {
        NodeSnapshot b = NodeSnapshot.findBestInRoot(page("Chrome"), Arrays.asList("Force stop"));
        assertTrue(b.clickable && b.enabled);
    }
    @Test public void dialogTitleNotExact() {
        NodeSnapshot d = n("", false, true, n("Force stop?", false, true), n("OK", true, true));
        assertEquals("OK", NodeSnapshot.findBestInRoot(d, Arrays.asList("OK", "Force stop")).text);
    }
    @Test public void disabledMarked() {
        NodeSnapshot b = NodeSnapshot.findBestInRoot(n("", false, true, n("Force stop", true, false)), Arrays.asList("Force stop"));
        assertFalse(b.enabled);
    }
    @Test public void pageLabelExact() {
        assertTrue(NodeSnapshot.containsAnyExact(page("WhatsApp"), Arrays.asList("WhatsApp")));
        assertFalse(NodeSnapshot.containsAnyExact(page("WhatsApp"), Arrays.asList("Calculator")));
        assertFalse(NodeSnapshot.containsAnyExact(page("WhatsApp Business"), Arrays.asList("WhatsApp")));
    }
    @Test public void normalizeAndBengali() {
        assertEquals("Force stop", NodeSnapshot.normalize("Force\u200b\u00a0 stop\ufeff"));
        NodeSnapshot b = NodeSnapshot.findBestInRoot(n("", false, true, n("জোরপূর্বক বন্ধ", true, true)), Arrays.asList("জোরপূর্বক বন্ধ"));
        assertNotNull(b);
    }
    @Test public void viewIdLookup() {
        NodeSnapshot ok = n("OK", true, true); ok.viewId = "android:id/button1";
        assertNotNull(NodeSnapshot.findByViewIdInRoot(n("", false, true, ok), Arrays.asList("android:id/button1")));
        assertNull(NodeSnapshot.findByViewIdInRoot(n("", false, true, ok), Arrays.asList("x:id/y")));
    }
    @Test public void nullsSafe() {
        assertNull(NodeSnapshot.findBest(null, null));
        assertNull(NodeSnapshot.findBestInRoot(null, Arrays.asList("a")));
        assertFalse(NodeSnapshot.containsSubstring(null, null));
    }
    @Test public void dialogBounds() {
        NodeSnapshot d = new NodeSnapshot(); d.winX2 = 500; d.winY2 = 500;
        assertTrue(d.isDialogBounds(1000 * 2000));
        d.winX2 = 1000; d.winY2 = 2000;
        assertFalse(d.isDialogBounds(1000 * 2000));
    }
}
