package com.kgr.killapps;

import static org.junit.Assert.*;

import org.junit.Test;

import java.util.*;

public class SelectionBackupRuleTest {
    private static SelectionModel.Entry e(String p, boolean sys, boolean launched, boolean ess) {
        return new SelectionModel.Entry(p, p.toUpperCase(), sys, launched, ess, 0);
    }
    private static List<SelectionModel.Entry> apps() {
        return Arrays.asList(e("a.one", false, true, false), e("b.two", false, true, false),
                e("c.three", false, true, false), e("d.stopped", false, false, false),
                e("sys.x", true, true, false), e("com.kgr.killapps", false, true, false));
    }

    @Test public void countEqualsUnlockedInFilter() {
        SelectionModel.Computed c = SelectionModel.compute(apps(), "com.kgr.killapps",
                SelectionModel.Filter.ALL_NOT_STOPPED, new HashSet<>(Collections.singleton("b.two")),
                Collections.emptySet(), "");
        assertEquals(2, c.closeTargets.size());
        assertEquals(1, c.keptCount);
        assertFalse(c.closeTargets.contains("b.two"));
        assertFalse(c.closeTargets.contains("com.kgr.killapps"));
    }

    @Test public void searchNeverChangesCount() {
        SelectionModel.Computed all = SelectionModel.compute(apps(), "x", SelectionModel.Filter.ALL_NOT_STOPPED,
                Collections.emptySet(), Collections.emptySet(), "");
        SelectionModel.Computed q = SelectionModel.compute(apps(), "x", SelectionModel.Filter.ALL_NOT_STOPPED,
                Collections.emptySet(), Collections.emptySet(), "one");
        assertEquals(all.closeTargets, q.closeTargets);
        assertEquals(1, q.visibleItems.size());
    }

    @Test public void essentialNeverTargeted() {
        List<SelectionModel.Entry> l = Arrays.asList(e("ess.a", false, true, true), e("ok.b", false, true, false));
        SelectionModel.Computed c = SelectionModel.compute(l, "x", SelectionModel.Filter.ALL_NOT_STOPPED,
                Collections.emptySet(), Collections.emptySet(), "");
        assertEquals(Collections.singletonList("ok.b"), c.closeTargets);
    }

    @Test public void protectedFilterHasNoTargets() {
        SelectionModel.Computed c = SelectionModel.compute(apps(), "x", SelectionModel.Filter.PROTECTED,
                new HashSet<>(Collections.singleton("a.one")), Collections.emptySet(), "");
        assertEquals(0, c.closeTargets.size());
        assertEquals(1, c.filterItems.size());
    }

    @Test public void systemFilter() {
        SelectionModel.Computed c = SelectionModel.compute(apps(), "x", SelectionModel.Filter.SYSTEM,
                Collections.emptySet(), Collections.emptySet(), "");
        assertEquals(Collections.singletonList("sys.x"), c.closeTargets);
    }

    @Test public void customFilterOnlyCustom() {
        SelectionModel.Computed c = SelectionModel.compute(apps(), "x", SelectionModel.Filter.CUSTOM,
                Collections.emptySet(), new HashSet<>(Collections.singleton("c.three")), "");
        assertEquals(Collections.singletonList("c.three"), c.closeTargets);
    }

    @Test public void backupRoundTrip() {
        BackupCodec.Data d = new BackupCodec.Data();
        d.exceptions.add("a.one"); d.customList.add("b.two"); d.theme = "dark"; d.autoTimerMinutes = 15;
        BackupCodec.Data r = BackupCodec.parse(BackupCodec.encode(d, "2.0.0").toString());
        assertNotNull(r);
        assertTrue(r.exceptions.contains("a.one"));
        assertEquals("dark", r.theme);
        assertEquals(15, r.autoTimerMinutes);
    }

    @Test public void backupHostile() {
        assertNull(BackupCodec.parse(null));
        assertNull(BackupCodec.parse(""));
        assertNull(BackupCodec.parse("not json"));
        assertNull(BackupCodec.parse("{\"app\":\"Other\",\"format\":2}"));
        assertNull(BackupCodec.parse("{\"app\":\"KillAppsUltra\",\"format\":99}"));
        assertNull(BackupCodec.parse("{\"app\":\"KillAppsUltra\",\"format\":2,\"exceptions\":[\"../../etc\"]}"));
        assertNull(BackupCodec.parse("{\"app\":\"KillAppsUltra\",\"format\":2,\"exceptions\":[1]}"));
        assertNull(BackupCodec.parse("{\"app\":\"KillAppsUltra\",\"format\":2,\"exceptions\":\"x\"}"));
        assertNull(BackupCodec.parse("{\"app\":\"KillAppsUltra\",\"format\":2,\"package\":\"evil.pkg\"}"));
        StringBuilder big = new StringBuilder("{\"app\":\"KillAppsUltra\",\"format\":2,\"x\":\"");
        for (int i = 0; i < BackupCodec.MAX_BYTES; i++) big.append('a');
        assertNull(BackupCodec.parse(big.toString() + "\"}"));
        BackupCodec.Data d = BackupCodec.parse("{\"app\":\"KillAppsUltra\",\"format\":2,\"settings\":{\"theme\":\"<script>\",\"autoTimerMinutes\":7}}");
        assertEquals("system", d.theme);
        assertEquals(0, d.autoTimerMinutes);
    }

    @Test public void v1BackupAccepted() {
        assertNotNull(BackupCodec.parse("{\"app\":\"KillAppsUltra\",\"format\":1,\"exceptions\":[\"com.a.b\"]}"));
    }

    private RuleEvaluator.Input in() {
        RuleEvaluator.Input i = new RuleEvaluator.Input();
        i.serviceConnected = true; i.targetCount = 3; i.nowMs = 10_000_000; i.lastSuggestAtMs = 0;
        return i;
    }
    @Test public void ruleSuggestOnUnlock() {
        RuleEvaluator.Input i = in(); i.ruleUnlock = true; i.unlockEvent = true;
        assertTrue(RuleEvaluator.evaluate(i).shouldSuggest);
    }
    @Test public void ruleCooldown() {
        RuleEvaluator.Input i = in(); i.ruleUnlock = true; i.unlockEvent = true; i.lastSuggestAtMs = i.nowMs - 1000;
        assertFalse(RuleEvaluator.evaluate(i).shouldSuggest);
    }
    @Test public void ruleNoTargetsNoSuggest() {
        RuleEvaluator.Input i = in(); i.ruleUnlock = true; i.unlockEvent = true; i.targetCount = 0;
        assertFalse(RuleEvaluator.evaluate(i).shouldSuggest);
    }
    @Test public void ruleNotWhileRunningOrDisconnected() {
        RuleEvaluator.Input i = in(); i.ruleUnlock = true; i.unlockEvent = true; i.engineRunning = true;
        assertFalse(RuleEvaluator.evaluate(i).shouldSuggest);
        i.engineRunning = false; i.serviceConnected = false;
        assertFalse(RuleEvaluator.evaluate(i).shouldSuggest);
    }
    @Test public void ruleRam() {
        RuleEvaluator.Input i = in(); i.ramThresholdPercent = 80; i.currentRamPercent = 85;
        assertTrue(RuleEvaluator.evaluate(i).shouldSuggest);
        i.currentRamPercent = 50;
        assertFalse(RuleEvaluator.evaluate(i).shouldSuggest);
    }
}
