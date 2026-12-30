package com.kgr.killapps;

import static org.junit.Assert.*;

import org.junit.Before;
import org.junit.Test;

import java.util.*;

public class EngineStateMachineTest {

    /** Scripted fake device: a fake Settings that shows whichever app was last opened. */
    static final class Fake implements EngineStateMachine.Platform {
        long now = 1000;
        boolean locked, connected = true;
        long seq = 0;
        int winId = 10;
        String shown = null;           // label shown on settings page
        boolean forceEnabled = true;
        boolean dialogOpen;            // dialog opened by our tap
        boolean extraDialog;           // unexpected dialog not from our tap
        boolean stopOnConfirm = true;
        boolean wrongPageAlways;       // opens a different app's page
        boolean noPage;                // settings never opens
        final Set<String> stopped = new HashSet<>();
        final Set<String> protectedPkgs = new HashSet<>();
        final Map<String, String> labels = new HashMap<>();
        final List<String> clicks = new ArrayList<>();
        String pendingOpen;
        String activePkg = "com.android.settings";

        public long nowMs() { return now; }
        public boolean isLockedOrScreenOff() { return locked; }
        public boolean isAccessibilityConnected() { return connected; }
        public boolean exists(String p) { return labels.containsKey(p); }
        public boolean isStopped(String p) { return stopped.contains(p); }
        public boolean isHardProtected(String p) { return protectedPkgs.contains(p); }
        public String displayLabel(String p) { return labels.get(p); }
        public List<String> matchLabels(String p) { return Collections.singletonList(labels.get(p)); }
        public Set<String> settingsPackages() { return Collections.singleton("com.android.settings"); }
        public String ownPackage() { return "com.kgr.killapps"; }
        public List<String> forceStopTexts() { return Collections.singletonList("Force stop"); }
        public List<String> okTexts() { return Collections.singletonList("OK"); }
        public List<String> cancelTexts() { return Collections.singletonList("Cancel"); }
        public int screenAreaPx() { return 1000 * 2000; }
        public long windowEventSeq() { return seq; }
        public int activeSettingsWindowId(Set<String> s) { return shown == null ? -1 : winId; }
        public String activeWindowPkg() { return activePkg; }

        static NodeSnapshot n(String text, boolean clickable, boolean enabled) {
            NodeSnapshot s = new NodeSnapshot();
            s.text = text; s.clickable = clickable; s.enabled = enabled;
            return s;
        }
        public List<NodeSnapshot> captureWindows() {
            List<NodeSnapshot> out = new ArrayList<>();
            if (shown != null) {
                NodeSnapshot root = n("", false, true);
                root.rootPkg = "com.android.settings"; root.rootWindowId = winId;
                root.children.add(n(shown, false, true));
                root.children.add(n("Force stop", true, forceEnabled));
                out.add(root);
            }
            if (dialogOpen || extraDialog) {
                NodeSnapshot d = n("", false, true);
                d.rootPkg = "android"; d.rootWindowId = 99;
                d.winX1 = 100; d.winY1 = 500; d.winX2 = 900; d.winY2 = 900;
                d.children.add(n("Force stop?", false, true));
                d.children.add(n("Cancel", true, true));
                d.children.add(n("OK", true, true));
                out.add(d);
            }
            return out;
        }
        public boolean openAppDetails(String pkg) {
            if (noPage) return true;
            winId++; seq++;
            shown = wrongPageAlways ? "SomethingElse" : labels.get(pkg);
            dialogOpen = false;
            return true;
        }
        public boolean clickNode(NodeSnapshot node) {
            clicks.add(node.text + "@" + shown);
            seq++;
            if (node.text.equals("Force stop")) { dialogOpen = true; }
            else if (node.text.equals("OK")) {
                dialogOpen = false; extraDialog = false;
                if (stopOnConfirm) stopped.add(lastTarget());
            }
            return true;
        }
        String target;
        String lastTarget() { return target; }
        public void savePendingQueue(List<String> r) {}
        public void clearPendingQueue() {}
        public void log(String m) {}
    }

    Fake f;
    EngineStateMachine m;
    List<EngineStateMachine.ItemResult> done;

    @Before public void setUp() {
        f = new Fake();
        f.labels.put("a.one", "One");
        f.labels.put("b.two", "Two");
        f.labels.put("c.three", "Three");
        m = new EngineStateMachine(f);
    }

    private void run(List<String> pkgs, int maxSteps) {
        done = null;
        // target tracking for the fake: set before each page opens
        m.start(pkgs, new EngineStateMachine.Listener() {
            public void onRunStarted(List<String> q) {}
            public void onStepStarted(int d, int t, String pkg, String l) { f.target = pkg; }
            public void onPageVerified(String p, String l) {}
            public void onItemDone(EngineStateMachine.ItemResult r, int d, int t) {}
            public void onAllDone(List<EngineStateMachine.ItemResult> r, long ms) { done = r; }
        });
        for (int i = 0; i < maxSteps && m.isRunning(); i++) {
            f.now += 40;
            m.onTick(m.sessionId());
        }
    }

    @Test public void closesThreeAppsAndOnlyTapsMatchingPage() {
        run(Arrays.asList("a.one", "b.two", "c.three"), 200);
        assertNotNull(done);
        assertEquals(3, done.size());
        for (EngineStateMachine.ItemResult r : done) assertEquals(EngineStateMachine.Status.SUCCESS, r.status);
        for (String c : f.clicks) {
            if (c.startsWith("Force stop")) assertTrue(c, c.equals("Force stop@One") || c.equals("Force stop@Two") || c.equals("Force stop@Three"));
        }
        assertEquals(6, f.clicks.size());
    }

    @Test public void wrongPageNeverTapped() {
        f.wrongPageAlways = true;
        run(Collections.singletonList("a.one"), 400);
        assertEquals(0, f.clicks.size());
        assertEquals(EngineStateMachine.Status.FAILED_SETTINGS, done.get(0).status);
    }

    @Test public void settingsNeverOpensIsFailedSettings() {
        f.noPage = true;
        run(Collections.singletonList("a.one"), 600);
        assertEquals(0, f.clicks.size());
        assertEquals(EngineStateMachine.Status.FAILED_SETTINGS, done.get(0).status);
    }

    @Test public void disabledButtonFailsDisabledWithoutTap() {
        f.forceEnabled = false;
        run(Collections.singletonList("a.one"), 400);
        assertEquals(0, f.clicks.size());
        assertEquals(EngineStateMachine.Status.FAILED_DISABLED, done.get(0).status);
    }

    @Test public void lockedScreenIsDeferredNotFailed() {
        f.locked = true;
        run(Arrays.asList("a.one", "b.two"), 10);
        assertEquals(2, done.size());
        for (EngineStateMachine.ItemResult r : done) {
            assertEquals(EngineStateMachine.Status.DEFERRED_LOCKED, r.status);
            assertTrue(r.isDeferred()); assertFalse(r.isFailed());
        }
        assertEquals(0, f.clicks.size());
    }

    @Test public void lockMidRunDefersRest() {
        run(Arrays.asList("a.one", "b.two"), 3);
        f.locked = true;
        for (int i = 0; i < 5 && m.isRunning(); i++) { f.now += 40; m.onTick(m.sessionId()); }
        assertNotNull(done);
        for (EngineStateMachine.ItemResult r : done) assertFalse(r.isFailed());
    }

    @Test public void noTapAfterCancel() {
        run(Arrays.asList("a.one", "b.two"), 2);
        int before = f.clicks.size();
        int staleSession = m.sessionId();
        m.cancel();
        m.onTick(staleSession);
        m.onStepEvent(staleSession, 1);
        for (int i = 0; i < 20; i++) { f.now += 40; m.onTick(m.sessionId()); }
        assertEquals(before, f.clicks.size());
        assertFalse(m.isRunning());
        for (EngineStateMachine.ItemResult r : done) assertEquals(EngineStateMachine.Status.CANCELLED, r.status);
    }

    @Test public void unexpectedDialogNotConfirmed() {
        f.extraDialog = true;   // exists before any tap of ours
        f.forceEnabled = false; // we never tap Force stop
        run(Collections.singletonList("a.one"), 300);
        for (String c : f.clicks) assertFalse(c, c.startsWith("OK"));
    }

    @Test public void protectedAndSelfSkipped() {
        f.labels.put("com.kgr.killapps", "Me");
        f.labels.put("p.rot", "Prot");
        f.protectedPkgs.add("p.rot");
        run(Arrays.asList("com.kgr.killapps", "p.rot", "a.one"), 200);
        assertEquals(1, done.size());
        assertEquals("a.one", done.get(0).pkg);
    }

    @Test public void notCountedSuccessIfNotStopped() {
        f.stopOnConfirm = false;
        run(Collections.singletonList("a.one"), 600);
        assertFalse(done.get(0).ok());
    }

    @Test public void serviceLostIsDeferred() {
        f.connected = false;
        run(Collections.singletonList("a.one"), 20);
        assertEquals(EngineStateMachine.Status.DEFERRED_SERVICE_LOST, done.get(0).status);
    }

    @Test public void duplicatesAndMissingPackagesDropped() {
        run(Arrays.asList("a.one", "a.one", "nope.x"), 200);
        assertEquals(1, done.size());
    }

    @Test public void emptyQueueCompletes() {
        run(Collections.emptyList(), 1);
        assertNotNull(done);
        assertTrue(done.isEmpty());
    }

    @Test public void alreadyStoppedNotTapped() {
        f.stopped.add("a.one");
        run(Collections.singletonList("a.one"), 20);
        assertEquals(EngineStateMachine.Status.ALREADY_STOPPED, done.get(0).status);
        assertEquals(0, f.clicks.size());
    }

    @Test public void hundredApps() {
        List<String> l = new ArrayList<>();
        for (int i = 0; i < 100; i++) { f.labels.put("app.n" + i, "App " + i); l.add("app.n" + i); }
        run(l, 20000);
        assertEquals(100, done.size());
        for (EngineStateMachine.ItemResult r : done) assertEquals(EngineStateMachine.Status.SUCCESS, r.status);
    }
}
