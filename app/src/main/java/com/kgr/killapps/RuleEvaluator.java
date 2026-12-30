package com.kgr.killapps;

/**
 * Pure-Java evaluator for suggestion-only rules.
 * Rules NEVER start closing on their own; they only decide whether to post
 * a user-tappable suggestion notification.
 */
public final class RuleEvaluator {
    public static final long COOLDOWN_MS = 30L * 60L * 1000L;

    public static final class Input {
        public boolean engineRunning;
        public boolean serviceConnected;
        public boolean unlockEvent;
        public boolean powerEvent;
        public boolean bootPending;
        public boolean ruleUnlock;
        public int timerMinutes;
        public int ramThresholdPercent;
        public int currentRamPercent;
        public long nowMs;
        public long lastSuggestAtMs;
        public long lastTimerAtMs;
        public int targetCount;
    }

    public static final class Decision {
        public final boolean shouldSuggest;
        public final boolean triggeredByBoot;
        public final boolean triggeredByUnlock;
        public final boolean triggeredByTimer;
        public final boolean triggeredByRam;

        Decision(boolean s, boolean b, boolean u, boolean t, boolean r) {
            shouldSuggest = s;
            triggeredByBoot = b;
            triggeredByUnlock = u;
            triggeredByTimer = t;
            triggeredByRam = r;
        }
    }

    private RuleEvaluator() {}

    public static Decision evaluate(Input in) {
        if (in == null || in.engineRunning || !in.serviceConnected) {
            return new Decision(false, false, false, false, false);
        }
        if (in.nowMs - in.lastSuggestAtMs < COOLDOWN_MS) {
            return new Decision(false, false, false, false, false);
        }
        boolean byBoot = in.bootPending && in.unlockEvent;
        boolean byUnlock = in.ruleUnlock && in.unlockEvent;
        boolean byTimer = in.timerMinutes > 0
                && (in.nowMs - in.lastTimerAtMs) >= in.timerMinutes * 60_000L;
        boolean byRam = in.ramThresholdPercent > 0
                && in.currentRamPercent >= in.ramThresholdPercent;

        boolean anyRule = byBoot || byUnlock || byTimer || byRam;
        boolean shouldSuggest = anyRule && in.targetCount > 0;
        return new Decision(shouldSuggest, byBoot, byUnlock, byTimer, byRam);
    }
}
