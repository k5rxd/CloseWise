package com.kgr.killapps;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Pure-Java explicit state machine for force-stopping apps through Android Settings.
 *
 * Invariants:
 *  1. Immutable session & step tokens invalidate all stale callbacks/events.
 *  2. Strictly 0 taps after cancel() / Stop.
 *  3. Before EVERY Force-stop tap: verify Settings package, a fresh window/event
 *     after our launch, and the exact target label inside that same window.
 *  4. Confirm a dialog ONLY if our own Force-stop tap opened it (new dialog window
 *     or post-click force-stop dialog appearance in Settings/android).
 *  5. Verify FLAG_STOPPED before counting Status.SUCCESS.
 *  6. Screen-off / keyguard locked / focus lost / service disconnected stop the run
 *     and record DEFERRED_* (never FAILED_*).
 */
public final class EngineStateMachine {

    public enum Status {
        SUCCESS,
        ALREADY_STOPPED,
        FAILED_TIMEOUT,
        FAILED_DISABLED,
        FAILED_NOT_FOUND,
        FAILED_SETTINGS,
        FAILED_RESTARTED,
        DEFERRED_LOCKED,
        DEFERRED_FOCUS_LOST,
        DEFERRED_SERVICE_LOST,
        CANCELLED;

        public boolean ok() {
            return this == SUCCESS || this == ALREADY_STOPPED;
        }

        public boolean isDeferred() {
            return this == DEFERRED_LOCKED
                    || this == DEFERRED_FOCUS_LOST
                    || this == DEFERRED_SERVICE_LOST
                    || this == CANCELLED;
        }

        public boolean isFailed() {
            return !ok() && !isDeferred();
        }
    }

    public enum State {
        IDLE,
        OPENING,
        VERIFYING_PAGE,
        WAITING_BUTTON,
        WAITING_CONFIRM,
        VERIFYING_STOPPED
    }

    public static final class ItemResult {
        public final String pkg;
        public final String label;
        public final Status status;
        public final long durationMs;

        public ItemResult(String pkg, String label, Status status, long durationMs) {
            this.pkg = pkg;
            this.label = label == null ? pkg : label;
            this.status = status;
            this.durationMs = Math.max(0L, durationMs);
        }

        public boolean ok() { return status.ok(); }
        public boolean isDeferred() { return status.isDeferred(); }
        public boolean isFailed() { return status.isFailed(); }
    }

    public interface Listener {
        void onRunStarted(List<String> queue);
        void onStepStarted(int done, int total, String pkg, String label);
        void onPageVerified(String pkg, String label);
        void onItemDone(ItemResult result, int done, int total);
        void onAllDone(List<ItemResult> results, long totalDurationMs);
    }

    public interface Platform {
        long nowMs();
        boolean isLockedOrScreenOff();
        boolean isAccessibilityConnected();
        boolean exists(String pkg);
        boolean isStopped(String pkg);
        boolean isHardProtected(String pkg);
        String displayLabel(String pkg);
        List<String> matchLabels(String pkg);
        Set<String> settingsPackages();
        String ownPackage();
        List<String> forceStopTexts();
        List<String> okTexts();
        List<String> cancelTexts();
        int screenAreaPx();
        long windowEventSeq();
        int activeSettingsWindowId(Set<String> settingsPkgs);
        String activeWindowPkg();
        List<NodeSnapshot> captureWindows();
        boolean openAppDetails(String pkg);
        boolean clickNode(NodeSnapshot node);
        void savePendingQueue(List<String> remaining);
        void clearPendingQueue();
        void log(String msg);
    }

    static final long OPEN_TIMEOUT_MS = 3200L;
    static final long VERIFY_TIMEOUT_MS = 2800L;
    static final long ITEM_TIMEOUT_MS = 8500L;
    static final long DISABLED_GRACE_MS = 1800L;
    static final long FOCUS_LOST_LIMIT_MS = 1500L;
    static final long RECLICK_AFTER_MS = 650L;
    static final long CONFIRM_WAIT_MS = 2800L;
    static final long VERIFY_STOP_MS = 2600L;
    static final long SERVICE_DEAD_GRACE_MS = 1200L;

    private final Platform platform;
    private final ArrayDeque<String> queue = new ArrayDeque<>();
    private final List<ItemResult> results = new ArrayList<>();

    private Listener listener;
    private State state = State.IDLE;
    private int sessionId = 0;
    private int stepId = 0;
    private int total = 0;
    private long runStartedAt = 0L;

    private String currentPkg;
    private String currentDisplayLabel = "";
    private List<String> currentMatchLabels = Collections.emptyList();
    private List<String> prevMatchLabels = Collections.emptyList();

    private Set<String> cachedSettingsPkgs = Collections.emptySet();
    private List<String> cachedForceStopTexts = Collections.emptyList();
    private List<String> cachedOkTexts = Collections.emptyList();
    private List<String> cachedCancelTexts = Collections.emptyList();

    private long itemStartedAt;
    private long stateStartedAt;
    private long disabledSince;
    private long clickedAt;
    private long focusLostSince;
    private long serviceDeadSince;

    private int preOpenWindowId = -1;
    private long preOpenEventSeq = -1L;
    private int verifiedWindowId = -1;
    private String verifiedWindowPkg = "";

    private boolean forceClicked;
    private boolean confirmClicked;
    private boolean sawStopped;
    private boolean retried;
    private int reclicks;
    private long preClickEventSeq = -1L;
    private final Set<Integer> preClickWindowIds = new HashSet<>();
    private boolean preClickHadConfirmButtonId;

    public EngineStateMachine(Platform platform) {
        this.platform = platform;
    }

    public synchronized boolean isRunning() {
        return state != State.IDLE;
    }

    public synchronized State state() {
        return state;
    }

    public synchronized int sessionId() {
        return sessionId;
    }

    public synchronized int stepId() {
        return stepId;
    }

    public synchronized String currentPkg() {
        return currentPkg;
    }

    public synchronized String currentLabel() {
        return currentDisplayLabel;
    }

    public synchronized int doneCount() {
        return results.size();
    }

    public synchronized int totalCount() {
        return total;
    }

    public synchronized boolean start(List<String> pkgs, Listener l) {
        if (state != State.IDLE) return false;
        listener = l;
        queue.clear();
        results.clear();

        String self = platform.ownPackage();
        Set<String> seen = new HashSet<>();
        if (pkgs != null) {
            for (String p : pkgs) {
                if (p == null || p.isEmpty() || p.equals(self)) continue;
                if (!seen.add(p)) continue;
                if (platform.isHardProtected(p)) continue;
                if (!platform.exists(p)) continue;
                queue.add(p);
            }
        }
        total = queue.size();
        sessionId++;
        stepId = 0;
        runStartedAt = platform.nowMs();

        cachedSettingsPkgs = new HashSet<>(platform.settingsPackages());
        cachedForceStopTexts = new ArrayList<>(platform.forceStopTexts());
        cachedOkTexts = new ArrayList<>(platform.okTexts());
        cachedCancelTexts = new ArrayList<>(platform.cancelTexts());

        if (total == 0) {
            if (listener != null) listener.onAllDone(Collections.emptyList(), 0L);
            listener = null;
            return true;
        }

        if (platform.isLockedOrScreenOff()) {
            state = State.OPENING;
            abortRun(Status.DEFERRED_LOCKED);
            return true;
        }

        platform.log("s=" + sessionId + " ev=start total=" + total);
        if (listener != null) listener.onRunStarted(new ArrayList<>(queue));
        state = State.OPENING;
        advance();
        return true;
    }

    public synchronized void cancel() {
        if (state == State.IDLE) return;
        platform.log("s=" + sessionId + " step=" + stepId + " ev=cancel");
        sessionId++; // immediately invalidate any in-flight tick/event
        long now = platform.nowMs();
        if (currentPkg != null) {
            recordItem(new ItemResult(currentPkg, currentDisplayLabel, Status.CANCELLED, now - itemStartedAt));
            currentPkg = null;
        }
        String p;
        while ((p = queue.poll()) != null) {
            recordItem(new ItemResult(p, platform.displayLabel(p), Status.CANCELLED, 0L));
        }
        finishInternal();
    }

    /** Process a tick or accessibility event for the given session token. Stale tokens are ignored. */
    public synchronized void onTick(int tokenSessionId) {
        if (tokenSessionId != sessionId || state == State.IDLE || currentPkg == null) return;
        stepLoop(tokenSessionId);
    }

    /** Process a step-scoped callback; stale session or step tokens are ignored. */
    public synchronized void onStepEvent(int tokenSessionId, int tokenStepId) {
        if (tokenSessionId != sessionId || tokenStepId != stepId || state == State.IDLE || currentPkg == null) return;
        stepLoop(tokenSessionId);
    }

    private void stepLoop(int tokenSessionId) {
        // Immediate fall-through up to 4 transitions avoids artificial 40-80ms sleep between states.
        for (int guard = 0; guard < 4; guard++) {
            if (tokenSessionId != sessionId || state == State.IDLE || currentPkg == null) return;
            State before = state;
            int beforeStep = stepId;
            tickOnce(tokenSessionId);
            if (tokenSessionId != sessionId || state == State.IDLE || currentPkg == null) return;
            if (state == before && stepId == beforeStep) return;
            // Don't fall through immediately after opening a brand-new app or clicking Force stop / OK.
            if (stepId != beforeStep || state == State.OPENING
                    || state == State.WAITING_CONFIRM || state == State.VERIFYING_STOPPED) {
                return;
            }
        }
    }

    private void advance() {
        prevMatchLabels = currentMatchLabels;
        currentPkg = queue.poll();
        if (currentPkg == null) {
            finishInternal();
            return;
        }
        stepId++;
        currentDisplayLabel = platform.displayLabel(currentPkg);
        currentMatchLabels = platform.matchLabels(currentPkg);
        if (currentMatchLabels == null || currentMatchLabels.isEmpty()) {
            currentMatchLabels = Collections.singletonList(currentDisplayLabel);
        }

        itemStartedAt = platform.nowMs();
        stateStartedAt = itemStartedAt;
        disabledSince = 0L;
        clickedAt = 0L;
        focusLostSince = 0L;
        serviceDeadSince = 0L;
        verifiedWindowId = -1;
        verifiedWindowPkg = "";
        forceClicked = false;
        confirmClicked = false;
        sawStopped = false;
        retried = false;
        reclicks = 0;
        preClickEventSeq = -1L;
        preClickWindowIds.clear();
        preClickHadConfirmButtonId = false;

        List<String> remaining = new ArrayList<>();
        remaining.add(currentPkg);
        remaining.addAll(queue);
        platform.savePendingQueue(remaining);

        if (platform.isStopped(currentPkg)) {
            recordItem(new ItemResult(currentPkg, currentDisplayLabel, Status.ALREADY_STOPPED, 0L));
            platform.log("s=" + sessionId + " step=" + stepId + " pkg=" + currentPkg + " ev=already_stopped");
            currentPkg = null;
            advance();
            return;
        }

        if (platform.isLockedOrScreenOff()) {
            abortRun(Status.DEFERRED_LOCKED);
            return;
        }

        if (!platform.isAccessibilityConnected()) {
            abortRun(Status.DEFERRED_SERVICE_LOST);
            return;
        }

        preOpenWindowId = platform.activeSettingsWindowId(cachedSettingsPkgs);
        preOpenEventSeq = platform.windowEventSeq();
        state = State.OPENING;
        stateStartedAt = platform.nowMs();
        if (listener != null) {
            listener.onStepStarted(results.size(), total, currentPkg, currentDisplayLabel);
        }
        if (!platform.openAppDetails(currentPkg)) {
            failCurrent(Status.FAILED_SETTINGS);
        }
    }

    private void tickOnce(int tokenSessionId) {
        long now = platform.nowMs();

        if (platform.isLockedOrScreenOff()) {
            platform.log("s=" + sessionId + " step=" + stepId + " ev=locked_abort");
            abortRun(Status.DEFERRED_LOCKED);
            return;
        }

        if (!platform.isAccessibilityConnected()) {
            if (serviceDeadSince == 0L) serviceDeadSince = now;
            if (now - serviceDeadSince > SERVICE_DEAD_GRACE_MS) {
                platform.log("s=" + sessionId + " step=" + stepId + " ev=service_lost_abort");
                abortRun(Status.DEFERRED_SERVICE_LOST);
            }
            return;
        } else {
            serviceDeadSince = 0L;
        }

        if (platform.isStopped(currentPkg)) {
            sawStopped = true;
            if (state == State.WAITING_CONFIRM || state == State.VERIFYING_STOPPED
                    || (state == State.WAITING_BUTTON && disabledSince > 0L)) {
                succeed();
                return;
            }
        }

        switch (state) {
            case OPENING: {
                List<NodeSnapshot> windows = platform.captureWindows();
                NodeSnapshot settingsWin = findSettingsWindow(windows);
                if (settingsWin != null) {
                    state = State.VERIFYING_PAGE;
                    stateStartedAt = now;
                } else if (now - stateStartedAt > OPEN_TIMEOUT_MS) {
                    retryOrFail(Status.FAILED_SETTINGS);
                }
                break;
            }

            case VERIFYING_PAGE: {
                List<NodeSnapshot> windows = platform.captureWindows();
                NodeSnapshot matchedWin = findVerifiedTargetWindow(windows);
                if (matchedWin != null) {
                    verifiedWindowId = matchedWin.rootWindowId;
                    verifiedWindowPkg = matchedWin.rootPkg;
                    state = State.WAITING_BUTTON;
                    stateStartedAt = now;
                    disabledSince = 0L;
                    platform.log("s=" + sessionId + " step=" + stepId + " pkg=" + currentPkg
                            + " ev=page_verified win=" + verifiedWindowId + " pkgWin=" + verifiedWindowPkg);
                    if (listener != null) listener.onPageVerified(currentPkg, currentDisplayLabel);
                } else if (now - stateStartedAt > VERIFY_TIMEOUT_MS) {
                    retryOrFail(Status.FAILED_SETTINGS);
                } else if (now - itemStartedAt > ITEM_TIMEOUT_MS) {
                    retryOrFail(Status.FAILED_SETTINGS);
                }
                break;
            }

            case WAITING_BUTTON: {
                if (!checkFocusAllowed(now)) return;
                List<NodeSnapshot> windows = platform.captureWindows();
                // Mandatory pre-tap re-verification: exact target label must STILL be on the Settings window.
                NodeSnapshot verifiedWin = findVerifiedTargetWindow(windows);
                if (verifiedWin == null) {
                    if (now - stateStartedAt > VERIFY_TIMEOUT_MS) {
                        retryOrFail(Status.FAILED_SETTINGS);
                    }
                    break;
                }
                verifiedWindowId = verifiedWin.rootWindowId;
                verifiedWindowPkg = verifiedWin.rootPkg;

                NodeSnapshot btn = NodeSnapshot.findBestInRoot(verifiedWin, cachedForceStopTexts);
                if (btn != null && btn.clickable && btn.enabled) {
                    if (tokenSessionId != sessionId || state != State.WAITING_BUTTON) return;
                    capturePreClickSnapshot(windows);
                    platform.log("s=" + sessionId + " step=" + stepId + " pkg=" + currentPkg + " ev=click_force_stop");
                    if (platform.clickNode(btn)) {
                        forceClicked = true;
                        clickedAt = now;
                        state = State.WAITING_CONFIRM;
                        stateStartedAt = now;
                    }
                } else if (btn != null && btn.clickable && !btn.enabled) {
                    if (disabledSince == 0L) disabledSince = now;
                    if (sawStopped || platform.isStopped(currentPkg)) {
                        succeed();
                        return;
                    }
                    if (now - disabledSince > DISABLED_GRACE_MS) {
                        // Force stop stayed disabled on the verified target page — don't waste time retrying.
                        failCurrent(Status.FAILED_DISABLED);
                    }
                } else if (now - itemStartedAt > ITEM_TIMEOUT_MS) {
                    retryOrFail(Status.FAILED_NOT_FOUND);
                }
                break;
            }

            case WAITING_CONFIRM: {
                if (platform.isStopped(currentPkg)) {
                    succeed();
                    return;
                }
                if (!forceClicked) {
                    // Safety invariant: never confirm a dialog unless our own tap opened it.
                    state = State.WAITING_BUTTON;
                    stateStartedAt = now;
                    break;
                }
                if (!checkFocusAllowed(now)) return;

                List<NodeSnapshot> windows = platform.captureWindows();
                NodeSnapshot confirmBtn = findVerifiedConfirmButton(windows);
                if (confirmBtn != null && confirmBtn.clickable && confirmBtn.enabled) {
                    if (tokenSessionId != sessionId || state != State.WAITING_CONFIRM) return;
                    platform.log("s=" + sessionId + " step=" + stepId + " pkg=" + currentPkg + " ev=click_confirm");
                    if (platform.clickNode(confirmBtn)) {
                        confirmClicked = true;
                        clickedAt = now;
                        state = State.VERIFYING_STOPPED;
                        stateStartedAt = now;
                    }
                } else if (!confirmClicked && now - clickedAt > RECLICK_AFTER_MS && reclicks < 1) {
                    // Re-verify the exact target window before any re-click.
                    NodeSnapshot verifiedWin = findVerifiedTargetWindow(windows);
                    if (verifiedWin != null) {
                        NodeSnapshot btn = NodeSnapshot.findBestInRoot(verifiedWin, cachedForceStopTexts);
                        if (btn != null && btn.clickable && btn.enabled) {
                            if (tokenSessionId != sessionId || state != State.WAITING_CONFIRM) return;
                            capturePreClickSnapshot(windows);
                            if (platform.clickNode(btn)) {
                                reclicks++;
                                clickedAt = now;
                                platform.log("s=" + sessionId + " step=" + stepId + " pkg=" + currentPkg + " ev=reclick");
                            }
                        }
                    }
                } else if (now - stateStartedAt > CONFIRM_WAIT_MS) {
                    if (platform.isStopped(currentPkg)) succeed();
                    else retryOrFail(Status.FAILED_TIMEOUT);
                }
                break;
            }

            case VERIFYING_STOPPED: {
                if (platform.isStopped(currentPkg)) {
                    succeed();
                    return;
                }
                if (now - stateStartedAt > VERIFY_STOP_MS) {
                    if (platform.isStopped(currentPkg)) succeed();
                    else if (sawStopped) failCurrent(Status.FAILED_RESTARTED);
                    else retryOrFail(Status.FAILED_TIMEOUT);
                }
                break;
            }

            default:
                break;
        }
    }

    private NodeSnapshot findSettingsWindow(List<NodeSnapshot> windows) {
        if (windows == null) return null;
        for (NodeSnapshot w : windows) {
            if (w != null && cachedSettingsPkgs.contains(w.rootPkg)) return w;
        }
        return null;
    }

    /**
     * Strict page verification:
     *  - Window must belong to a resolved Settings package.
     *  - Window must be fresh after openAppDetails() (new window id OR new event sequence
     *    after launch, OR distinct label when no prior Settings window existed).
     *  - Window must contain an exact normalized match for the target app's label.
     */
    private NodeSnapshot findVerifiedTargetWindow(List<NodeSnapshot> windows) {
        if (windows == null) return null;
        long curSeq = platform.windowEventSeq();
        boolean sameLabelAsPrev = labelsOverlap(currentMatchLabels, prevMatchLabels);
        for (NodeSnapshot w : windows) {
            if (w == null || !cachedSettingsPkgs.contains(w.rootPkg)) continue;
            if (!NodeSnapshot.containsAnyExact(w, currentMatchLabels)) continue;

            boolean windowChanged = (preOpenWindowId == -1) || (w.rootWindowId != preOpenWindowId);
            boolean eventAdvanced = curSeq > preOpenEventSeq;
            boolean fresh;
            if (sameLabelAsPrev) {
                // If previous app had the exact same label, strictly require a new event or window change.
                fresh = windowChanged || eventAdvanced;
            } else {
                // Different target label on a Settings window: require either a new event/window OR
                // no previous Settings window was open.
                fresh = windowChanged || eventAdvanced;
            }
            if (fresh) return w;
        }
        return null;
    }

    private boolean labelsOverlap(List<String> a, List<String> b) {
        if (a == null || b == null || a.isEmpty() || b.isEmpty()) return false;
        for (String x : a) {
            String nx = NodeSnapshot.normalize(x);
            for (String y : b) {
                if (nx.equalsIgnoreCase(NodeSnapshot.normalize(y))) return true;
            }
        }
        return false;
    }

    private void capturePreClickSnapshot(List<NodeSnapshot> windows) {
        preClickEventSeq = platform.windowEventSeq();
        preClickWindowIds.clear();
        preClickHadConfirmButtonId = false;
        if (windows != null) {
            List<String> btnIds = confirmButtonIds();
            for (NodeSnapshot w : windows) {
                if (w == null) continue;
                preClickWindowIds.add(w.rootWindowId);
                if (isSettingsOrAndroid(w.rootPkg)
                        && NodeSnapshot.findByViewIdInRoot(w, btnIds) != null) {
                    preClickHadConfirmButtonId = true;
                }
            }
        }
    }

    /**
     * Find a confirmation OK button ONLY inside a dialog that appeared after our own Force-stop tap.
     * Prevents tapping unexpected/pre-existing dialogs or non-Settings windows.
     */
    private NodeSnapshot findVerifiedConfirmButton(List<NodeSnapshot> windows) {
        if (windows == null || !forceClicked) return null;
        long curSeq = platform.windowEventSeq();
        int screenArea = platform.screenAreaPx();
        List<String> btnIds = confirmButtonIds();

        // Priority 1: A NEW Settings/android window that did not exist before our Force-stop click.
        for (NodeSnapshot w : windows) {
            if (w == null || !isSettingsOrAndroid(w.rootPkg)) continue;
            boolean isNewWindow = !preClickWindowIds.contains(w.rootWindowId);
            if (!isNewWindow) continue;
            if (!isLikelyForceStopDialog(w, screenArea, true)) continue;
            NodeSnapshot hit = findConfirmNodeInDialog(w, btnIds);
            if (hit != null) return hit;
        }

        // Priority 2: Compose/in-window dialog inside Settings/android AFTER windowEventSeq advanced.
        if (curSeq > preClickEventSeq) {
            for (NodeSnapshot w : windows) {
                if (w == null || !isSettingsOrAndroid(w.rootPkg)) continue;
                // Must have a clear dialog cue (force-stop dialog text OR cancel+OK dialog structure
                // OR newly-appeared android:id/button1).
                boolean hasForceStopCue = NodeSnapshot.containsSubstring(w, cachedForceStopTexts);
                boolean hasCancelButton = NodeSnapshot.findBestInRoot(w, cachedCancelTexts) != null;
                NodeSnapshot idBtn = NodeSnapshot.findByViewIdInRoot(w, btnIds);
                boolean newButtonId = (idBtn != null && !preClickHadConfirmButtonId);

                if (newButtonId && (hasForceStopCue || hasCancelButton || w.isDialogBounds(screenArea))) {
                    return idBtn;
                }
                if (hasForceStopCue && hasCancelButton) {
                    NodeSnapshot okHit = NodeSnapshot.findBestInRoot(w, cachedOkTexts);
                    if (okHit != null && okHit.clickable && okHit.enabled) return okHit;
                    if (idBtn != null && idBtn.clickable && idBtn.enabled) return idBtn;
                }
            }
        }
        return null;
    }

    private boolean isLikelyForceStopDialog(NodeSnapshot w, int screenArea, boolean isNewWindow) {
        boolean hasForceStopCue = NodeSnapshot.containsSubstring(w, cachedForceStopTexts);
        if (hasForceStopCue) return true;
        // On some ROMs the dialog text differs slightly from the button text; accept a new small
        // Settings/android dialog that has BOTH a Cancel button and an OK/button1 action.
        boolean hasCancel = NodeSnapshot.findBestInRoot(w, cachedCancelTexts) != null;
        boolean hasOkOrId = NodeSnapshot.findBestInRoot(w, cachedOkTexts) != null
                || NodeSnapshot.findByViewIdInRoot(w, confirmButtonIds()) != null;
        return isNewWindow && hasCancel && hasOkOrId && (w.isDialogBounds(screenArea) || screenArea <= 0);
    }

    private NodeSnapshot findConfirmNodeInDialog(NodeSnapshot w, List<String> btnIds) {
        List<String> dialogTexts = new ArrayList<>(cachedOkTexts);
        dialogTexts.addAll(cachedForceStopTexts);
        NodeSnapshot byText = NodeSnapshot.findBestInRoot(w, dialogTexts);
        if (byText != null && byText.clickable && byText.enabled) return byText;
        NodeSnapshot byId = NodeSnapshot.findByViewIdInRoot(w, btnIds);
        if (byId != null && byId.clickable && byId.enabled) return byId;
        return null;
    }

    private List<String> confirmButtonIds() {
        List<String> ids = new ArrayList<>();
        ids.add("android:id/button1");
        for (String sp : cachedSettingsPkgs) {
            ids.add(sp + ":id/button1");
        }
        return ids;
    }

    private boolean isSettingsOrAndroid(String pkg) {
        if (pkg == null) return false;
        return "android".equals(pkg) || cachedSettingsPkgs.contains(pkg);
    }

    private boolean checkFocusAllowed(long now) {
        String active = platform.activeWindowPkg();
        String own = platform.ownPackage();
        boolean allowed = active == null || active.isEmpty()
                || isSettingsOrAndroid(active)
                || (own != null && own.equals(active));
        if (allowed) {
            focusLostSince = 0L;
            return true;
        }
        if (focusLostSince == 0L) focusLostSince = now;
        if (now - focusLostSince > FOCUS_LOST_LIMIT_MS) {
            platform.log("s=" + sessionId + " step=" + stepId + " ev=focus_lost active=" + active);
            abortRun(Status.DEFERRED_FOCUS_LOST);
        }
        return false;
    }

    private void succeed() {
        long dur = platform.nowMs() - itemStartedAt;
        recordItem(new ItemResult(currentPkg, currentDisplayLabel, Status.SUCCESS, dur));
        platform.log("s=" + sessionId + " step=" + stepId + " pkg=" + currentPkg + " ev=success ms=" + dur);
        currentPkg = null;
        advance();
    }

    private void failCurrent(Status status) {
        if (currentPkg == null) return;
        long dur = platform.nowMs() - itemStartedAt;
        recordItem(new ItemResult(currentPkg, currentDisplayLabel, status, dur));
        platform.log("s=" + sessionId + " step=" + stepId + " pkg=" + currentPkg + " ev=fail status=" + status);
        currentPkg = null;
        advance();
    }

    private void retryOrFail(Status status) {
        if (!retried && !platform.isStopped(currentPkg)) {
            retried = true;
            itemStartedAt = platform.nowMs();
            stateStartedAt = itemStartedAt;
            disabledSince = 0L;
            focusLostSince = 0L;
            forceClicked = false;
            confirmClicked = false;
            reclicks = 0;
            preOpenWindowId = platform.activeSettingsWindowId(cachedSettingsPkgs);
            preOpenEventSeq = platform.windowEventSeq();
            platform.log("s=" + sessionId + " step=" + stepId + " pkg=" + currentPkg + " ev=retry after=" + status);
            if (!platform.openAppDetails(currentPkg)) {
                failCurrent(Status.FAILED_SETTINGS);
                return;
            }
            state = State.OPENING;
        } else {
            failCurrent(status);
        }
    }

    private void abortRun(Status status) {
        long now = platform.nowMs();
        if (currentPkg != null) {
            recordItem(new ItemResult(currentPkg, currentDisplayLabel, status, now - itemStartedAt));
            currentPkg = null;
        }
        String p;
        while ((p = queue.poll()) != null) {
            recordItem(new ItemResult(p, platform.displayLabel(p), status, 0L));
        }
        finishInternal();
    }

    private void recordItem(ItemResult r) {
        results.add(r);
        if (listener != null) listener.onItemDone(r, results.size(), total);
    }

    private void finishInternal() {
        sessionId++;
        state = State.IDLE;
        currentPkg = null;
        platform.clearPendingQueue();
        long totalDur = Math.max(0L, platform.nowMs() - runStartedAt);
        Listener l = listener;
        listener = null;
        List<ItemResult> copy = new ArrayList<>(results);
        platform.log("s=" + sessionId + " ev=finish count=" + copy.size() + " durMs=" + totalDur);
        if (l != null) l.onAllDone(copy, totalDur);
    }
}
