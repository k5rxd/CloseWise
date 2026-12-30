package com.kgr.killapps;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.app.Dialog;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.content.pm.ShortcutInfo;
import android.content.pm.ShortcutManager;
import android.graphics.Color;
import android.graphics.drawable.Icon;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.text.Editable;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.InputMethodManager;
import android.widget.BaseAdapter;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.GridView;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.PopupMenu;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;
import android.window.OnBackInvokedCallback;
import android.window.OnBackInvokedDispatcher;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * KillApps Ultra 2.0.0 — MIX UI (B · Daylight layout + A · Orbit closing & done experience).
 * Built strictly with Java 17 and Android framework widgets (zero AndroidX / Material / Compose).
 */
public class MainActivity extends Activity {
    private static final int REQ_PERM_NOTIF = 4103;
    private static final int REQ_BACKUP_CREATE = 4101;
    private static final int REQ_BACKUP_OPEN = 4102;
    private static final int REQ_PICKER = 4104;

    private static final int TAB_HOME = 0;
    private static final int TAB_RULES = 1;
    private static final int TAB_HISTORY = 2;

    private static final int SCREEN_MAIN = 0;
    private static final int SCREEN_SETTINGS = 1;
    private static final int SCREEN_ONBOARDING = 2;
    private static final int SCREEN_CLOSING = 3;
    private static final int SCREEN_DONE = 4;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private ThemeTokens t;
    private boolean resumed;
    private int activeTab = TAB_HOME;
    private int activeScreen = SCREEN_MAIN;
    private String searchQuery = "";
    private boolean searchVisible = false;
    private String lastPickerMode = "exceptions";
    private static boolean resumeOffered;

    // Root screen containers
    private FrameLayout screenStack;
    private View mainShellView;
    private View settingsScreenView;
    private View onboardingScreenView;
    private View closingScreenView;
    private View doneScreenView;

    // Main shell tabs
    private View[] tabPanels;
    private LinearLayout[] navTabs;
    private ImageView[] navIcons;
    private TextView[] navLabels;

    // Header status pill
    private LinearLayout statusPill;
    private View statusDot;
    private TextView statusPillText;

    // Home views (B · Daylight)
    private LinearLayout serviceCard;
    private TextView serviceCardTitle, serviceCardMsg;
    private Button serviceCardBtn;
    private TextView headlineTv, memoryLineTv, filterChipTv, emptyPanelTv;
    private UiKit.ThinBarView memoryBar;
    private LinearLayout searchBarWrap;
    private EditText searchInput;
    private LinearLayout loadingWrap;
    private GridView appGrid;
    private AppGridAdapter gridAdapter;
    private Button closeCtaBtn;

    private SelectionModel.Computed currentComputed = new SelectionModel.Computed();
    private final List<SelectionModel.Entry> visibleEntries = new ArrayList<>();

    // Closing & Done views (A · Orbit)
    private OrbitClosingView inAppClosingOrbit;
    private TextView closingTitleTv, closingSubTv;
    private OrbitClosingView doneOrbitView;
    private TextView doneTitleTv, doneDurTv, doneClosedVal, doneKeptVal, doneFailedVal, doneDeferredVal;
    private LinearLayout doneIssuesWrap;
    private Button doneRetryBtn;
    private List<String> lastRetryablePkgs = new ArrayList<>();

    // Rules & History dynamic containers
    private LinearLayout rulesContainer;
    private LinearLayout historyContainer;

    // Settings dynamic refs
    private Switch keepSwitchRef;
    private TextView permA11yStatus, permUsageStatus, permNotifStatus;
    private Button permA11yBtn, permUsageBtn, permNotifBtn;

    private BroadcastReceiver pkgReceiver;
    private Object backCallbackRef; // OnBackInvokedCallback on API 33+

    private final Runnable refreshLoop = new Runnable() {
        @Override public void run() {
            if (resumed && activeScreen == SCREEN_MAIN && !ForceStopEngine.get().isRunning()) {
                updateServiceStatusUi();
                updateMemoryUi();
                if (activeTab == TAB_HOME) {
                    AppScanner.scanAsync(MainActivity.this, r -> {
                        rebuildHomeSelection();
                        updateMemoryUi();
                    });
                }
            }
            handler.postDelayed(this, 3500L);
        }
    };

    @Override
    protected void attachBaseContext(Context newBase) {
        super.attachBaseContext(UltraApp.localize(newBase));
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        UltraApp.applyTheme(this);
        super.onCreate(savedInstanceState);
        Prefs.init(this);
        t = ThemeTokens.of(this);
        UltraApp.enableEdgeToEdge(this, t.dark);

        setContentView(buildRoot());
        registerPredictiveBack();
        registerPackageReceiver();

        if (savedInstanceState != null) {
            activeTab = savedInstanceState.getInt("tab", TAB_HOME);
            activeScreen = savedInstanceState.getInt("screen", SCREEN_MAIN);
            searchQuery = savedInstanceState.getString("query", "");
            searchVisible = savedInstanceState.getBoolean("searchVisible", false);
        }

        // First-run onboarding if service is off and user hasn't seen disclosure or existing 1.1.0 data.
        boolean hasExistingData = !Prefs.exceptions().isEmpty() || !Prefs.history().isEmpty();
        if (savedInstanceState == null && !Prefs.a11yDisclosureSeen() && !hasExistingData
                && ServiceHealth.state(this) == ServiceHealth.State.DISABLED) {
            activeScreen = SCREEN_ONBOARDING;
        }

        applyScreenState();
        selectTab(activeTab);

        if (AppScanner.cached() != null) {
            rebuildHomeSelection();
        }
        AppScanner.scanAsync(this, r -> {
            rebuildHomeSelection();
            updateMemoryUi();
            if (activeTab == TAB_RULES) rebuildRules();
        });
    }

    @Override
    protected void onSaveInstanceState(Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putInt("tab", activeTab);
        outState.putInt("screen", activeScreen == SCREEN_CLOSING ? SCREEN_MAIN : activeScreen);
        outState.putString("query", searchQuery);
        outState.putBoolean("searchVisible", searchVisible);
    }

    @Override
    protected void onResume() {
        super.onResume();
        resumed = true;
        updateServiceStatusUi();
        updateMemoryUi();
        updateSettingsPermissionsUi();
        if (activeScreen == SCREEN_ONBOARDING && ServiceHealth.isConnected(this)) {
            activeScreen = SCREEN_MAIN;
            applyScreenState();
        }
        rebuildHomeSelection();
        if (activeTab == TAB_RULES) rebuildRules();
        if (activeTab == TAB_HISTORY) rebuildHistory();
        if (Prefs.keepRunning()) KillRunner.startKeepAlive(this);
        handler.removeCallbacks(refreshLoop);
        handler.postDelayed(refreshLoop, 1500L);
        maybeOfferResume();
    }

    @Override
    protected void onPause() {
        resumed = false;
        handler.removeCallbacks(refreshLoop);
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        unregisterPredictiveBack();
        if (pkgReceiver != null) {
            try { unregisterReceiver(pkgReceiver); } catch (Exception ignored) {}
        }
        super.onDestroy();
    }

    private void registerPredictiveBack() {
        if (Build.VERSION.SDK_INT >= 33) {
            OnBackInvokedCallback cb = this::handleBackNavigation;
            backCallbackRef = cb;
            getOnBackInvokedDispatcher().registerOnBackInvokedCallback(
                    OnBackInvokedDispatcher.PRIORITY_DEFAULT, cb);
        }
    }

    private void unregisterPredictiveBack() {
        if (Build.VERSION.SDK_INT >= 33 && backCallbackRef instanceof OnBackInvokedCallback) {
            try {
                getOnBackInvokedDispatcher().unregisterOnBackInvokedCallback((OnBackInvokedCallback) backCallbackRef);
            } catch (Exception ignored) {}
        }
    }

    @Override
    @SuppressWarnings("deprecation")
    @android.annotation.SuppressLint("GestureBackNavigation")
    public void onBackPressed() {
        if (!handleBackNavigation()) {
            super.onBackPressed();
        }
    }

    private boolean handleBackNavigation() {
        if (activeScreen == SCREEN_CLOSING) {
            ForceStopEngine.get().cancel();
            return true;
        }
        if (activeScreen == SCREEN_SETTINGS || activeScreen == SCREEN_ONBOARDING || activeScreen == SCREEN_DONE) {
            activeScreen = SCREEN_MAIN;
            applyScreenState();
            return true;
        }
        if (searchVisible) {
            toggleSearchBar(false);
            return true;
        }
        if (activeTab != TAB_HOME) {
            selectTab(TAB_HOME);
            return true;
        }
        if (Build.VERSION.SDK_INT >= 33) {
            finish();
        }
        return false;
    }

    private void registerPackageReceiver() {
        pkgReceiver = new BroadcastReceiver() {
            @Override public void onReceive(Context c, Intent i) {
                AppScanner.scanAsync(MainActivity.this, r -> {
                    rebuildHomeSelection();
                    updateMemoryUi();
                });
            }
        };
        IntentFilter f = new IntentFilter();
        f.addAction(Intent.ACTION_PACKAGE_ADDED);
        f.addAction(Intent.ACTION_PACKAGE_REMOVED);
        f.addAction(Intent.ACTION_PACKAGE_REPLACED);
        f.addDataScheme("package");
        if (Build.VERSION.SDK_INT >= 33) {
            registerReceiver(pkgReceiver, f, RECEIVER_NOT_EXPORTED);
        } else {
            registerReceiver(pkgReceiver, f);
        }
    }

    private void maybeOfferResume() {
        if (resumeOffered || ForceStopEngine.get().isRunning()) return;
        resumeOffered = true;
        List<String> pending = Prefs.loadPendingQueue();
        if (pending.isEmpty() || !ServiceHealth.isConnected(this)) return;
        String countStr = LocaleFormat.integer(this, pending.size());
        new AlertDialog.Builder(this)
                .setTitle(R.string.resume_title)
                .setMessage(getResources().getQuantityString(R.plurals.resume_msg, pending.size(), countStr))
                .setPositiveButton(R.string.resume_btn, (d, w) -> startClosingRun(pending, 0))
                .setNegativeButton(R.string.no, (d, w) -> Prefs.clearPendingQueue())
                .show();
    }

    // =========================================================================
    // ROOT SHELL
    // =========================================================================

    private View buildRoot() {
        screenStack = new FrameLayout(this);
        screenStack.setBackground(t.backgroundDrawable());

        mainShellView = buildMainShell();
        screenStack.addView(mainShellView);

        UltraApp.padForSystemBars(screenStack, 0, 0, 0);
        return screenStack;
    }

    private void ensureScreenBuilt(int screen) {
        if (screen == SCREEN_SETTINGS && settingsScreenView == null) {
            settingsScreenView = buildSettingsScreen();
            screenStack.addView(settingsScreenView);
        } else if (screen == SCREEN_ONBOARDING && onboardingScreenView == null) {
            onboardingScreenView = buildOnboardingScreen();
            screenStack.addView(onboardingScreenView);
        } else if (screen == SCREEN_CLOSING && closingScreenView == null) {
            closingScreenView = buildClosingScreen();
            screenStack.addView(closingScreenView);
        } else if (screen == SCREEN_DONE && doneScreenView == null) {
            doneScreenView = buildDoneScreen();
            screenStack.addView(doneScreenView);
        }
    }

    private void applyScreenState() {
        ensureScreenBuilt(activeScreen);
        if (mainShellView != null) mainShellView.setVisibility(activeScreen == SCREEN_MAIN ? View.VISIBLE : View.GONE);
        if (settingsScreenView != null) settingsScreenView.setVisibility(activeScreen == SCREEN_SETTINGS ? View.VISIBLE : View.GONE);
        if (onboardingScreenView != null) onboardingScreenView.setVisibility(activeScreen == SCREEN_ONBOARDING ? View.VISIBLE : View.GONE);
        if (closingScreenView != null) closingScreenView.setVisibility(activeScreen == SCREEN_CLOSING ? View.VISIBLE : View.GONE);
        if (doneScreenView != null) doneScreenView.setVisibility(activeScreen == SCREEN_DONE ? View.VISIBLE : View.GONE);
        if (activeScreen == SCREEN_SETTINGS) updateSettingsPermissionsUi();
    }

    private View buildMainShell() {
        LinearLayout shell = new LinearLayout(this);
        shell.setOrientation(LinearLayout.VERTICAL);

        // Header: App Title + Service Status Pill + Settings Icon
        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setPadding(dp(20), dp(12), dp(16), dp(6));

        TextView brand = new TextView(this);
        brand.setText(R.string.app_name);
        ThemeTokens.styleText(this, brand, 20, t.textPrimary, true);
        header.addView(brand, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        statusPill = new LinearLayout(this);
        statusPill.setOrientation(LinearLayout.HORIZONTAL);
        statusPill.setGravity(Gravity.CENTER_VERTICAL);
        statusPill.setMinimumHeight(dp(40));
        statusPill.setPadding(dp(12), dp(6), dp(12), dp(6));
        statusPill.setBackground(t.rippleRounded(this, t.surface, t.surfaceStroke, 20));
        statusDot = new View(this);
        statusPill.addView(statusDot, new LinearLayout.LayoutParams(dp(8), dp(8)));
        statusPillText = new TextView(this);
        statusPillText.setPadding(dp(6), 0, 0, 0);
        ThemeTokens.styleText(this, statusPillText, 12, t.textPrimary, true);
        statusPill.addView(statusPillText);
        statusPill.setOnClickListener(v -> onServiceActionTapped());
        LinearLayout.LayoutParams pillLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        pillLp.setMarginEnd(dp(8));
        header.addView(statusPill, pillLp);

        ImageButton gear = UiKit.iconButton(this, t, R.drawable.ic_settings, t.textPrimary,
                R.string.tab_settings, v -> {
                    activeScreen = SCREEN_SETTINGS;
                    applyScreenState();
                });
        header.addView(gear, new LinearLayout.LayoutParams(dp(48), dp(48)));
        shell.addView(header);

        // Content stack for Home / Rules / History
        FrameLayout tabFrame = new FrameLayout(this);
        View homePanel = buildHomeTab();
        View rulesPanel = buildRulesTab();
        View historyPanel = buildHistoryTab();
        tabPanels = new View[]{homePanel, rulesPanel, historyPanel};
        tabFrame.addView(homePanel);
        tabFrame.addView(rulesPanel);
        tabFrame.addView(historyPanel);
        shell.addView(tabFrame, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        // Floating rounded Bottom Navigation (Home, Rules, History)
        shell.addView(buildBottomNav());
        return shell;
    }

    private View buildBottomNav() {
        LinearLayout wrap = new LinearLayout(this);
        wrap.setOrientation(LinearLayout.VERTICAL);
        wrap.setPadding(dp(20), dp(6), dp(20), dp(12));

        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setBackground(t.elevatedDrawable(this, 32));
        bar.setPadding(dp(6), dp(6), dp(6), dp(6));

        int[] titles = {R.string.tab_home, R.string.tab_rules, R.string.tab_history};
        int[] icons = {R.drawable.ic_home, R.drawable.ic_rules, R.drawable.ic_history};
        navTabs = new LinearLayout[3];
        navIcons = new ImageView[3];
        navLabels = new TextView[3];

        boolean largeFont = getResources().getConfiguration().fontScale >= 1.5f;
        for (int i = 0; i < 3; i++) {
            final int idx = i;
            LinearLayout item = new LinearLayout(this);
            item.setOrientation(largeFont ? LinearLayout.VERTICAL : LinearLayout.HORIZONTAL);
            item.setGravity(Gravity.CENTER);
            item.setMinimumHeight(dp(50));
            item.setPadding(dp(6), dp(8), dp(6), dp(8));

            ImageView iv = new ImageView(this);
            iv.setImageResource(icons[i]);
            LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(dp(18), dp(18));
            if (largeFont) ilp.bottomMargin = dp(2);
            else ilp.setMarginEnd(dp(6));
            item.addView(iv, ilp);

            TextView tv = new TextView(this);
            tv.setText(titles[i]);
            tv.setMaxLines(1);
            tv.setEllipsize(TextUtils.TruncateAt.END);
            ThemeTokens.styleText(this, tv, largeFont ? 11 : 13, t.textMuted, true);
            item.addView(tv);

            item.setOnClickListener(v -> selectTab(idx));
            bar.addView(item, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            navTabs[i] = item;
            navIcons[i] = iv;
            navLabels[i] = tv;
        }
        wrap.addView(bar, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        return wrap;
    }

    private void selectTab(int idx) {
        activeTab = idx;
        for (int i = 0; i < tabPanels.length; i++) {
            tabPanels[i].setVisibility(i == idx ? View.VISIBLE : View.GONE);
            boolean sel = (i == idx);
            navTabs[i].setBackground(sel ? t.pillDrawable(this, t.accentSoft, 0, 26) : null);
            int tint = sel ? (t.dark ? Color.WHITE : t.accent) : t.textMuted;
            navIcons[i].setColorFilter(tint);
            navLabels[i].setTextColor(tint);
            navTabs[i].setSelected(sel);
        }
        if (idx == TAB_RULES) rebuildRules();
        if (idx == TAB_HISTORY) rebuildHistory();
    }

    // =========================================================================
    // HOME TAB (B · Daylight)
    // =========================================================================

    private View buildHomeTab() {
        LinearLayout p = new LinearLayout(this);
        p.setOrientation(LinearLayout.VERTICAL);
        p.setPadding(dp(20), dp(4), dp(20), dp(6));

        // Single Service Off / Recovery banner card (hidden when service is CONNECTED!)
        serviceCard = UiKit.card(this, t, 20);
        serviceCard.setVisibility(View.GONE);
        serviceCardTitle = new TextView(this);
        ThemeTokens.styleText(this, serviceCardTitle, 15, t.textPrimary, true);
        serviceCard.addView(serviceCardTitle);
        serviceCardMsg = new TextView(this);
        ThemeTokens.styleText(this, serviceCardMsg, 13, t.textMuted, false);
        LinearLayout.LayoutParams smLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        smLp.topMargin = dp(4);
        serviceCard.addView(serviceCardMsg, smLp);
        serviceCardBtn = new Button(this);
        ThemeTokens.styleText(this, serviceCardBtn, 14, Color.WHITE, true);
        serviceCardBtn.setBackground(t.primaryCtaDrawable(this, true, false));
        serviceCardBtn.setStateListAnimator(null);
        serviceCardBtn.setPadding(dp(18), 0, dp(18), 0);
        serviceCardBtn.setOnClickListener(v -> onServiceActionTapped());
        LinearLayout.LayoutParams sbLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, dp(48));
        sbLp.topMargin = dp(10);
        serviceCard.addView(serviceCardBtn, sbLp);
        LinearLayout.LayoutParams scLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        scLp.bottomMargin = dp(12);
        p.addView(serviceCard, scLp);

        // Large bold headline ("N apps can be closed")
        headlineTv = new TextView(this);
        headlineTv.setText(R.string.headline_loading);
        ThemeTokens.styleText(this, headlineTv, 28, t.textPrimary, true);
        p.addView(headlineTv);

        // Real MemoryInfo line + thin progress bar
        memoryLineTv = new TextView(this);
        ThemeTokens.styleText(this, memoryLineTv, 13, t.textMuted, false);
        LinearLayout.LayoutParams mlLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        mlLp.topMargin = dp(6);
        p.addView(memoryLineTv, mlLp);

        memoryBar = new UiKit.ThinBarView(this, t);
        LinearLayout.LayoutParams mbLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(6));
        mbLp.topMargin = dp(8);
        mbLp.bottomMargin = dp(14);
        p.addView(memoryBar, mbLp);

        // One rounded white (or dark glass) panel with Search/Filter icons & 4-col scrollable grid
        LinearLayout gridPanel = new LinearLayout(this);
        gridPanel.setOrientation(LinearLayout.VERTICAL);
        gridPanel.setBackground(t.panelDrawable(this, 24));
        gridPanel.setPadding(dp(12), dp(12), dp(12), dp(12));

        // Panel top bar: active filter pill + compact Search & Filter icons
        LinearLayout panelBar = new LinearLayout(this);
        panelBar.setOrientation(LinearLayout.HORIZONTAL);
        panelBar.setGravity(Gravity.CENTER_VERTICAL);
        panelBar.setPadding(dp(4), 0, dp(4), dp(8));

        filterChipTv = new TextView(this);
        ThemeTokens.styleText(this, filterChipTv, 13, t.dark ? Color.WHITE : t.accent, true);
        filterChipTv.setBackground(t.rippleRounded(this, t.accentSoft, 0, 16));
        filterChipTv.setPadding(dp(14), dp(8), dp(14), dp(8));
        filterChipTv.setMinHeight(dp(40));
        filterChipTv.setGravity(Gravity.CENTER_VERTICAL);
        filterChipTv.setOnClickListener(this::showFilterSheet);
        panelBar.addView(filterChipTv);

        View barSpacer = new View(this);
        panelBar.addView(barSpacer, new LinearLayout.LayoutParams(0, 1, 1f));

        ImageButton searchBtn = UiKit.iconButton(this, t, R.drawable.ic_search, t.textPrimary,
                R.string.search_apps, v -> toggleSearchBar(!searchVisible));
        LinearLayout.LayoutParams iconLp = new LinearLayout.LayoutParams(dp(48), dp(48));
        iconLp.setMarginEnd(dp(8));
        panelBar.addView(searchBtn, iconLp);

        ImageButton filterBtn = UiKit.iconButton(this, t, R.drawable.ic_filter, t.textPrimary,
                R.string.filter_apps, this::showFilterSheet);
        panelBar.addView(filterBtn, new LinearLayout.LayoutParams(dp(48), dp(48)));
        gridPanel.addView(panelBar);

        // Collapsible inline search field (never alters selection count N!)
        searchBarWrap = new LinearLayout(this);
        searchBarWrap.setOrientation(LinearLayout.HORIZONTAL);
        searchBarWrap.setGravity(Gravity.CENTER_VERTICAL);
        searchBarWrap.setBackground(t.pillDrawable(this, t.surfaceMuted, t.surfaceStroke, 16));
        searchBarWrap.setPadding(dp(12), dp(2), dp(4), dp(2));
        searchBarWrap.setVisibility(View.GONE);

        searchInput = new EditText(this);
        searchInput.setHint(R.string.search_hint);
        searchInput.setHintTextColor(t.textMuted);
        ThemeTokens.styleText(this, searchInput, 14, t.textPrimary, false);
        searchInput.setSingleLine(true);
        searchInput.setBackground(null);
        searchInput.setMinimumHeight(dp(44));
        searchInput.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
            @Override public void onTextChanged(CharSequence s, int a, int b, int c) {
                searchQuery = s == null ? "" : s.toString();
                rebuildHomeSelection();
            }
            @Override public void afterTextChanged(Editable s) {}
        });
        searchBarWrap.addView(searchInput, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        ImageButton clearSearch = new ImageButton(this);
        clearSearch.setImageResource(R.drawable.ic_close);
        clearSearch.setColorFilter(t.textMuted);
        clearSearch.setBackground(null);
        clearSearch.setContentDescription(getString(R.string.clear_search));
        clearSearch.setOnClickListener(v -> {
            searchInput.setText("");
            toggleSearchBar(false);
        });
        searchBarWrap.addView(clearSearch, new LinearLayout.LayoutParams(dp(48), dp(48)));
        LinearLayout.LayoutParams sbWrapLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        sbWrapLp.bottomMargin = dp(8);
        gridPanel.addView(searchBarWrap, sbWrapLp);

        // Grid + loading + empty state frame
        FrameLayout gridFrame = new FrameLayout(this);

        loadingWrap = new LinearLayout(this);
        loadingWrap.setOrientation(LinearLayout.VERTICAL);
        loadingWrap.setGravity(Gravity.CENTER);
        ProgressBar spinner = new ProgressBar(this);
        loadingWrap.addView(spinner);
        TextView loadTv = new TextView(this);
        loadTv.setText(R.string.loading_apps);
        ThemeTokens.styleText(this, loadTv, 14, t.textMuted, false);
        loadTv.setPadding(0, dp(10), 0, 0);
        loadingWrap.addView(loadTv);
        gridFrame.addView(loadingWrap, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        emptyPanelTv = new TextView(this);
        ThemeTokens.styleText(this, emptyPanelTv, 14, t.textMuted, false);
        emptyPanelTv.setGravity(Gravity.CENTER);
        emptyPanelTv.setPadding(dp(20), dp(24), dp(20), dp(24));
        emptyPanelTv.setVisibility(View.GONE);
        gridFrame.addView(emptyPanelTv, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        appGrid = new GridView(this);
        float fontScale = getResources().getConfiguration().fontScale;
        appGrid.setNumColumns(fontScale >= 1.6f ? 3 : 4);
        appGrid.setStretchMode(GridView.STRETCH_COLUMN_WIDTH);
        appGrid.setHorizontalSpacing(dp(6));
        appGrid.setVerticalSpacing(dp(10));
        appGrid.setClipToPadding(false);
        appGrid.setPadding(dp(2), dp(4), dp(2), dp(8));
        appGrid.setSelector(android.R.color.transparent);
        gridAdapter = new AppGridAdapter();
        appGrid.setAdapter(gridAdapter);
        gridFrame.addView(appGrid, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        gridPanel.addView(gridFrame, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        LinearLayout.LayoutParams gpLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f);
        gpLp.bottomMargin = dp(14);
        boolean isLandscape = getResources().getConfiguration().orientation
                == android.content.res.Configuration.ORIENTATION_LANDSCAPE;
        if (isLandscape) {
            gpLp.height = dp(240);
            gpLp.weight = 0f;
        }
        p.addView(gridPanel, gpLp);

        // One 66dp CTA button: "Close N apps"
        closeCtaBtn = new Button(this);
        ThemeTokens.styleText(this, closeCtaBtn, 18, Color.WHITE, true);
        closeCtaBtn.setBackground(t.primaryCtaDrawable(this, false, false));
        closeCtaBtn.setStateListAnimator(null);
        closeCtaBtn.setOnClickListener(v -> onCloseButtonClicked());
        p.addView(closeCtaBtn, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(66)));

        if (isLandscape) {
            ScrollView landScroll = new ScrollView(this);
            landScroll.setFillViewport(true);
            landScroll.setBackgroundColor(Color.TRANSPARENT);
            landScroll.addView(p);
            return landScroll;
        }
        return p;
    }

    private void toggleSearchBar(boolean show) {
        searchVisible = show;
        searchBarWrap.setVisibility(show ? View.VISIBLE : View.GONE);
        if (show) {
            searchInput.requestFocus();
            try {
                InputMethodManager imm = (InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
                if (imm != null) imm.showSoftInput(searchInput, InputMethodManager.SHOW_IMPLICIT);
            } catch (Exception ignored) {}
        } else {
            searchQuery = "";
            if (searchInput.getText().length() > 0) searchInput.setText("");
            try {
                InputMethodManager imm = (InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
                if (imm != null) imm.hideSoftInputFromWindow(searchInput.getWindowToken(), 0);
            } catch (Exception ignored) {}
            rebuildHomeSelection();
        }
    }

    private void showFilterSheet(View anchor) {
        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);

        TextView heading = new TextView(this);
        heading.setText(R.string.filter_apps);
        ThemeTokens.styleText(this, heading, 18, t.textPrimary, true);
        heading.setPadding(dp(8), 0, dp(8), dp(12));
        content.addView(heading);

        SelectionModel.Filter active = Prefs.homeFilter();
        SelectionModel.Filter[] filters = {
                SelectionModel.Filter.RECENT,
                SelectionModel.Filter.ALL_NOT_STOPPED,
                SelectionModel.Filter.CUSTOM,
                SelectionModel.Filter.PROTECTED,
                SelectionModel.Filter.SYSTEM
        };
        int[] labels = {
                R.string.filter_recent,
                R.string.filter_all_not_stopped,
                R.string.filter_custom,
                R.string.filter_protected,
                R.string.filter_system
        };

        Dialog dlg = UiKit.bottomSheet(this, t, content);
        for (int i = 0; i < filters.length; i++) {
            final SelectionModel.Filter f = filters[i];
            boolean sel = (f == active);
            UiKit.actionRow(this, t, content, getString(labels[i]),
                    sel ? "✓" : "", 0, t.accent, v -> {
                        dlg.dismiss();
                        if (f == SelectionModel.Filter.SYSTEM && !Prefs.systemWarningSeen()) {
                            new AlertDialog.Builder(this)
                                    .setTitle(R.string.system_warning_title)
                                    .setMessage(R.string.system_warning_msg)
                                    .setPositiveButton(R.string.yes, (d, w) -> {
                                        Prefs.setSystemWarningSeen();
                                        Prefs.setHomeFilter(f);
                                        rebuildHomeSelection();
                                    })
                                    .setNegativeButton(R.string.no, null)
                                    .show();
                            return;
                        }
                        Prefs.setHomeFilter(f);
                        rebuildHomeSelection();
                    });
        }
        dlg.show();
    }

    private void rebuildHomeSelection() {
        if (gridAdapter == null) return;
        SelectionModel.Filter filter = Prefs.homeFilter();
        filterChipTv.setText(filterLabel(filter));

        AppScanner.Result scan = AppScanner.cached();
        if (scan == null) {
            loadingWrap.setVisibility(View.VISIBLE);
            appGrid.setVisibility(View.GONE);
            emptyPanelTv.setVisibility(View.GONE);
            headlineTv.setText(R.string.headline_loading);
            closeCtaBtn.setText(R.string.cta_nothing_to_close);
            closeCtaBtn.setEnabled(false);
            closeCtaBtn.setBackground(t.primaryCtaDrawable(this, false, false));
            closeCtaBtn.setTextColor(t.textMuted);
            return;
        }

        loadingWrap.setVisibility(View.GONE);
        List<SelectionModel.Entry> allEntries = new ArrayList<>(scan.all.size());
        for (AppItem it : scan.all) allEntries.add(it.toEntry());

        currentComputed = SelectionModel.compute(
                allEntries,
                getPackageName(),
                filter,
                Prefs.exceptions(),
                Prefs.customList(),
                searchQuery);

        visibleEntries.clear();
        visibleEntries.addAll(currentComputed.visibleItems);
        gridAdapter.notifyDataSetChanged();

        int n = currentComputed.closeTargets.size();
        if (n > 0) {
            String nStr = LocaleFormat.integer(this, n);
            headlineTv.setText(getResources().getQuantityString(R.plurals.headline_can_close, n, nStr));
            closeCtaBtn.setText(getResources().getQuantityString(R.plurals.cta_close_apps, n, nStr));
            closeCtaBtn.setEnabled(true);
            closeCtaBtn.setBackground(t.primaryCtaDrawable(this, true, false));
            closeCtaBtn.setTextColor(Color.WHITE);
        } else {
            headlineTv.setText(R.string.headline_all_clear);
            closeCtaBtn.setText(R.string.cta_nothing_to_close);
            closeCtaBtn.setEnabled(false);
            closeCtaBtn.setBackground(t.primaryCtaDrawable(this, false, false));
            closeCtaBtn.setTextColor(t.textMuted);
        }

        if (visibleEntries.isEmpty()) {
            appGrid.setVisibility(View.GONE);
            emptyPanelTv.setVisibility(View.VISIBLE);
            if (!searchQuery.trim().isEmpty()) {
                emptyPanelTv.setText(getString(R.string.empty_search, searchQuery.trim()));
            } else {
                emptyPanelTv.setText(emptyMessageForFilter(filter));
            }
        } else {
            appGrid.setVisibility(View.VISIBLE);
            emptyPanelTv.setVisibility(View.GONE);
        }
    }

    private String filterLabel(SelectionModel.Filter f) {
        switch (f) {
            case RECENT: return getString(R.string.filter_recent);
            case CUSTOM: return getString(R.string.filter_custom);
            case PROTECTED: return getString(R.string.filter_protected);
            case SYSTEM: return getString(R.string.filter_system);
            default: return getString(R.string.filter_all_not_stopped);
        }
    }

    private int emptyMessageForFilter(SelectionModel.Filter f) {
        switch (f) {
            case RECENT: return R.string.empty_home_recent;
            case CUSTOM: return R.string.empty_home_custom;
            case PROTECTED: return R.string.empty_home_protected;
            case SYSTEM: return R.string.empty_home_system;
            default: return R.string.empty_home_all;
        }
    }

    private void updateMemoryUi() {
        if (memoryLineTv == null || memoryBar == null) return;
        AppScanner.RamInfo ram = AppScanner.ram(this);
        String used = LocaleFormat.bytes(this, ram.used);
        String total = LocaleFormat.bytes(this, ram.total);
        String avail = LocaleFormat.bytes(this, ram.avail);
        String pct = LocaleFormat.integer(this, ram.percentUsed);
        memoryLineTv.setText(getString(R.string.memory_line, used, total, avail, pct));
        memoryLineTv.setContentDescription(getString(R.string.memory_a11y, pct, avail, total));
        memoryBar.setFraction(ram.percentUsed / 100f, t);
    }

    private void updateServiceStatusUi() {
        if (statusPill == null) return;
        ServiceHealth.State hs = ServiceHealth.state(this);
        if (hs == ServiceHealth.State.CONNECTED) {
            statusDot.setBackground(t.pillDrawable(this, t.success, 0, 8));
            statusPillText.setText(R.string.status_ready);
            if (serviceCard != null) serviceCard.setVisibility(View.GONE);
        } else if (hs == ServiceHealth.State.ENABLED_NOT_CONNECTED) {
            statusDot.setBackground(t.pillDrawable(this, t.warning, 0, 8));
            statusPillText.setText(R.string.status_restart);
            if (serviceCard != null) {
                serviceCard.setVisibility(View.VISIBLE);
                serviceCardTitle.setText(R.string.service_disconnected_title);
                serviceCardMsg.setText(R.string.service_disconnected_msg);
                serviceCardBtn.setText(R.string.service_disconnected_btn);
            }
        } else {
            statusDot.setBackground(t.pillDrawable(this, t.error, 0, 8));
            statusPillText.setText(R.string.status_off);
            if (serviceCard != null) {
                serviceCard.setVisibility(View.VISIBLE);
                serviceCardTitle.setText(R.string.service_off_title);
                serviceCardMsg.setText(R.string.service_off_msg);
                serviceCardBtn.setText(R.string.service_off_btn);
            }
        }
    }

    private void onServiceActionTapped() {
        ServiceHealth.State hs = ServiceHealth.state(this);
        if (hs == ServiceHealth.State.DISABLED) {
            activeScreen = SCREEN_ONBOARDING;
            applyScreenState();
        } else {
            openAccessibilitySettings();
        }
    }

    private void onCloseButtonClicked() {
        if (!ServiceHealth.isConnected(this)) {
            onServiceActionTapped();
            return;
        }
        List<String> targets = new ArrayList<>(currentComputed.closeTargets);
        int kept = currentComputed.keptCount;
        if (targets.isEmpty()) {
            Toast.makeText(this, R.string.kill_none, Toast.LENGTH_SHORT).show();
            return;
        }
        if (Prefs.confirmBeforeKill()) {
            String nStr = LocaleFormat.integer(this, targets.size());
            new AlertDialog.Builder(this)
                    .setTitle(R.string.confirm_close_title)
                    .setMessage(getResources().getQuantityString(R.plurals.confirm_close_msg, targets.size(), nStr))
                    .setPositiveButton(R.string.close, (d, w) -> startClosingRun(targets, kept))
                    .setNegativeButton(R.string.cancel, null)
                    .show();
        } else {
            startClosingRun(targets, kept);
        }
    }

    private void startClosingRun(List<String> targets, int keptCount) {
        if (!ServiceHealth.isConnected(this)) {
            onServiceActionTapped();
            return;
        }
        if (targets == null || targets.isEmpty()) {
            Toast.makeText(this, R.string.kill_none, Toast.LENGTH_SHORT).show();
            return;
        }

        final long startedAtWall = System.currentTimeMillis();
        activeScreen = SCREEN_CLOSING;
        applyScreenState();
        inAppClosingOrbit.startRun(targets, keptCount);
        closingTitleTv.setText(getString(R.string.closing_opening, AppInfoUtil.displayLabel(this, targets.get(0))));
        closingSubTv.setText(getString(R.string.closing_step_of,
                LocaleFormat.integer(this, 1), LocaleFormat.integer(this, targets.size())));

        boolean started = ForceStopEngine.get().start(this, targets, new ForceStopEngine.Listener() {
            @Override
            public void onRunStarted(List<String> queue) {
                runOnUiThread(() -> inAppClosingOrbit.startRun(queue, keptCount));
            }

            @Override
            public void onStepStarted(int done, int total, String pkg, String label) {
                runOnUiThread(() -> {
                    closingTitleTv.setText(getString(R.string.closing_opening, label));
                    closingSubTv.setText(getString(R.string.closing_step_of,
                            LocaleFormat.integer(MainActivity.this, Math.min(done + 1, Math.max(1, total))),
                            LocaleFormat.integer(MainActivity.this, total)));
                    inAppClosingOrbit.onStepStarted(done, total, pkg);
                });
            }

            @Override
            public void onPageVerified(String pkg, String label) {
                runOnUiThread(() -> closingTitleTv.setText(getString(R.string.closing_app, label)));
            }

            @Override
            public void onItemDone(EngineStateMachine.ItemResult r, int done, int total) {
                runOnUiThread(() -> inAppClosingOrbit.onItemDone(r.pkg, r.status, done, total));
            }

            @Override
            public void onAllDone(List<EngineStateMachine.ItemResult> results, long totalDurMs) {
                KillRunner.RunSummary summary = KillRunner.recordResults(
                        MainActivity.this, results, keptCount, startedAtWall, totalDurMs);
                runOnUiThread(() -> {
                    showDoneScreen(results, summary);
                    AppScanner.scanAsync(MainActivity.this, r -> {
                        rebuildHomeSelection();
                        updateMemoryUi();
                        if (activeTab == TAB_RULES) rebuildRules();
                        if (activeTab == TAB_HISTORY) rebuildHistory();
                    });
                });
            }
        }, true, keptCount);

        if (!started) {
            activeScreen = SCREEN_MAIN;
            applyScreenState();
        }
    }

    // =========================================================================
    // APP GRID ADAPTER (4-col, 60dp icons, lock badge, tap lock, long press sheet)
    // =========================================================================

    private final class AppGridAdapter extends BaseAdapter {
        @Override public int getCount() { return visibleEntries.size(); }
        @Override public Object getItem(int i) { return visibleEntries.get(i); }
        @Override public long getItemId(int i) { return visibleEntries.get(i).pkg.hashCode(); }

        @Override
        public View getView(int pos, View convert, ViewGroup parent) {
            SelectionModel.Entry entry = visibleEntries.get(pos);
            AppScanner.Result cache = AppScanner.cached();
            AppItem item = cache == null ? null : cache.byPkg.get(entry.pkg);

            LinearLayout tile;
            ImageView iconView;
            FrameLayout lockBadge;
            TextView nameView;

            if (convert instanceof LinearLayout && convert.getTag() instanceof View[]) {
                tile = (LinearLayout) convert;
                View[] refs = (View[]) tile.getTag();
                iconView = (ImageView) refs[0];
                lockBadge = (FrameLayout) refs[1];
                nameView = (TextView) refs[2];
            } else {
                tile = new LinearLayout(MainActivity.this);
                tile.setOrientation(LinearLayout.VERTICAL);
                tile.setGravity(Gravity.CENTER_HORIZONTAL);
                tile.setPadding(dp(4), dp(6), dp(4), dp(6));
                tile.setBackground(t.rippleRounded(MainActivity.this, Color.TRANSPARENT, 0, 16));

                FrameLayout iconWrap = new FrameLayout(MainActivity.this);
                iconView = new ImageView(MainActivity.this);
                iconView.setScaleType(ImageView.ScaleType.FIT_CENTER);
                FrameLayout.LayoutParams ilp = new FrameLayout.LayoutParams(dp(60), dp(60));
                ilp.gravity = Gravity.CENTER;
                iconWrap.addView(iconView, ilp);

                lockBadge = new FrameLayout(MainActivity.this);
                lockBadge.setBackground(t.pillDrawable(MainActivity.this, t.lockBg, 0, 12));
                ImageView lockIcon = new ImageView(MainActivity.this);
                lockIcon.setImageResource(R.drawable.ic_lock);
                lockIcon.setColorFilter(t.lockFg);
                FrameLayout.LayoutParams lilp = new FrameLayout.LayoutParams(dp(13), dp(13));
                lilp.gravity = Gravity.CENTER;
                lockBadge.addView(lockIcon, lilp);
                FrameLayout.LayoutParams blp = new FrameLayout.LayoutParams(dp(22), dp(22));
                blp.gravity = Gravity.TOP | Gravity.END;
                iconWrap.addView(lockBadge, blp);

                tile.addView(iconWrap, new LinearLayout.LayoutParams(dp(68), dp(68)));

                nameView = new TextView(MainActivity.this);
                ThemeTokens.styleText(MainActivity.this, nameView, 12, t.textPrimary, false);
                nameView.setGravity(Gravity.CENTER);
                nameView.setMaxLines(2);
                nameView.setEllipsize(TextUtils.TruncateAt.END);
                LinearLayout.LayoutParams nlp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                nlp.topMargin = dp(4);
                tile.addView(nameView, nlp);

                tile.setTag(new View[]{iconView, lockBadge, nameView});
                UiKit.attachLongPressA11y(tile, getString(R.string.tile_action_options));
            }

            if (item != null) {
                iconView.setImageDrawable(item.icon(MainActivity.this));
            } else {
                try {
                    iconView.setImageDrawable(getPackageManager().getApplicationIcon(entry.pkg));
                } catch (Exception e) {
                    iconView.setImageDrawable(getPackageManager().getDefaultActivityIcon());
                }
            }

            boolean userLocked = Prefs.exceptions().contains(entry.pkg);
            boolean isLocked = entry.essential || userLocked;
            lockBadge.setVisibility(isLocked ? View.VISIBLE : View.GONE);
            iconView.setAlpha(isLocked ? 0.72f : 1f);
            nameView.setText(entry.label);

            if (entry.essential) {
                int rRes = item != null && item.essentialReasonRes != 0
                        ? item.essentialReasonRes : EssentialApps.reasonRes(MainActivity.this, entry.pkg);
                String reason = rRes != 0 ? getString(rRes) : getString(R.string.reason_system_core);
                tile.setContentDescription(getString(R.string.tile_a11y_protected, entry.label, reason));
            } else if (userLocked) {
                tile.setContentDescription(getString(R.string.tile_a11y_locked, entry.label));
            } else {
                tile.setContentDescription(getString(R.string.tile_a11y_unlocked, entry.label));
            }

            tile.setOnClickListener(v -> {
                v.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
                if (entry.essential) {
                    int rRes = EssentialApps.reasonRes(MainActivity.this, entry.pkg);
                    String reason = rRes != 0 ? getString(rRes) : getString(R.string.reason_system_core);
                    Toast.makeText(MainActivity.this,
                            getString(R.string.toast_essential_protected, entry.label, reason),
                            Toast.LENGTH_SHORT).show();
                    return;
                }
                if (Prefs.exceptions().contains(entry.pkg)) {
                    Prefs.removeFromExceptions(entry.pkg);
                    Toast.makeText(MainActivity.this,
                            getString(R.string.toast_unlocked, entry.label), Toast.LENGTH_SHORT).show();
                } else {
                    Prefs.addToExceptions(entry.pkg);
                    Toast.makeText(MainActivity.this,
                            getString(R.string.toast_locked, entry.label), Toast.LENGTH_SHORT).show();
                }
                rebuildHomeSelection();
                if (activeTab == TAB_RULES) rebuildRules();
            });

            tile.setOnLongClickListener(v -> {
                v.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
                showAppSheet(entry.pkg);
                return true;
            });

            return tile;
        }
    }

    // =========================================================================
    // APP SHEET (Bottom Sheet)
    // =========================================================================

    private void showAppSheet(String pkg) {
        AppItem item = resolveAppItem(pkg);
        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);

        // Header: icon + app name + metadata
        LinearLayout hdr = new LinearLayout(this);
        hdr.setOrientation(LinearLayout.HORIZONTAL);
        hdr.setGravity(Gravity.CENTER_VERTICAL);
        hdr.setPadding(dp(4), 0, dp(4), dp(12));

        ImageView icon = new ImageView(this);
        icon.setImageDrawable(item.icon(this));
        LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(dp(52), dp(52));
        ilp.setMarginEnd(dp(14));
        hdr.addView(icon, ilp);

        LinearLayout meta = new LinearLayout(this);
        meta.setOrientation(LinearLayout.VERTICAL);
        TextView nameTv = new TextView(this);
        nameTv.setText(item.label);
        ThemeTokens.styleText(this, nameTv, 18, t.textPrimary, true);
        meta.addView(nameTv);

        StringBuilder sub = new StringBuilder();
        sub.append(getString(item.isLaunched() ? R.string.sheet_not_stopped : R.string.sheet_stopped));
        if (item.lastSeenAt() > 0) {
            sub.append(" • ").append(getString(R.string.sheet_last_used, relTime(item.lastSeenAt())));
        }
        TextView statusTv = new TextView(this);
        statusTv.setText(sub.toString());
        ThemeTokens.styleText(this, statusTv, 13, t.textMuted, false);
        meta.addView(statusTv);

        TextView pkgTv = new TextView(this);
        String ver = item.versionName.isEmpty() ? item.pkg
                : getString(R.string.sheet_version, item.versionName) + " • " + item.pkg;
        pkgTv.setText(ver);
        ThemeTokens.styleText(this, pkgTv, 11, t.textMuted, false);
        meta.addView(pkgTv);
        hdr.addView(meta, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        content.addView(hdr);

        boolean userProtected = Prefs.exceptions().contains(pkg);
        boolean inCustom = Prefs.customList().contains(pkg);
        boolean hardProtected = EssentialApps.isHardProtected(this, pkg);

        if (item.essential || userProtected) {
            String reason = item.essential
                    ? getString(item.essentialReasonRes != 0 ? item.essentialReasonRes : R.string.reason_system_core)
                    : getString(R.string.reason_user_locked);
            TextView pill = UiKit.badgePill(this, t,
                    getString(R.string.sheet_protected_reason, reason), t.accentSoft,
                    t.dark ? Color.WHITE : t.accent);
            LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            plp.bottomMargin = dp(10);
            content.addView(pill, plp);
        }

        content.addView(UiKit.divider(this, t));
        Dialog dlg = UiKit.bottomSheet(this, t, content);

        UiKit.actionRow(this, t, content, getString(R.string.sheet_close_now), "",
                R.drawable.ic_notif, hardProtected ? t.textMuted : t.error, v -> {
                    dlg.dismiss();
                    if (hardProtected) {
                        Toast.makeText(this, R.string.essential_blocked, Toast.LENGTH_LONG).show();
                    } else if (!item.isLaunched()) {
                        Toast.makeText(this, R.string.kill_none, Toast.LENGTH_SHORT).show();
                    } else {
                        startClosingRun(Collections.singletonList(pkg), 0);
                    }
                });

        if (!item.essential) {
            UiKit.actionRow(this, t, content,
                    getString(userProtected ? R.string.sheet_unprotect : R.string.sheet_protect), "",
                    R.drawable.ic_lock, t.accent, v -> {
                        dlg.dismiss();
                        if (userProtected) {
                            Map<String, Integer> sugg = EssentialApps.suggestedProtection(this);
                            if (sugg.containsKey(pkg)) {
                                new AlertDialog.Builder(this)
                                        .setTitle(R.string.unprotect_warning_title)
                                        .setMessage(getString(R.string.unprotect_warning_msg,
                                                item.label, getString(sugg.get(pkg))))
                                        .setPositiveButton(R.string.yes, (d, w) -> {
                                            Prefs.removeFromExceptions(pkg);
                                            rebuildHomeSelection();
                                            if (activeTab == TAB_RULES) rebuildRules();
                                        })
                                        .setNegativeButton(R.string.no, null)
                                        .show();
                                return;
                            }
                            Prefs.removeFromExceptions(pkg);
                        } else {
                            Prefs.addToExceptions(pkg);
                        }
                        rebuildHomeSelection();
                        if (activeTab == TAB_RULES) rebuildRules();
                    });
        }

        UiKit.actionRow(this, t, content,
                getString(inCustom ? R.string.sheet_remove_custom : R.string.sheet_add_custom), "",
                R.drawable.ic_rules, t.textPrimary, v -> {
                    dlg.dismiss();
                    if (inCustom) Prefs.removeFromCustom(pkg);
                    else Prefs.addToCustom(pkg);
                    rebuildHomeSelection();
                    if (activeTab == TAB_RULES) rebuildRules();
                });

        UiKit.actionRow(this, t, content, getString(R.string.sheet_app_info), "",
                R.drawable.ic_settings, t.textPrimary, v -> {
                    dlg.dismiss();
                    openAppInfo(pkg);
                });

        UiKit.actionRow(this, t, content, getString(R.string.sheet_create_shortcut), "",
                R.drawable.ic_add, t.textPrimary, v -> {
                    dlg.dismiss();
                    createAppShortcut(item);
                });

        dlg.show();
    }

    // =========================================================================
    // CLOSING & DONE SCREENS (A · Orbit)
    // =========================================================================

    private View buildClosingScreen() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setGravity(Gravity.CENTER_HORIZONTAL);
        root.setPadding(dp(24), dp(24), dp(24), dp(24));

        closingTitleTv = new TextView(this);
        ThemeTokens.styleText(this, closingTitleTv, 26, t.textPrimary, true);
        closingTitleTv.setGravity(Gravity.CENTER);
        root.addView(closingTitleTv);

        closingSubTv = new TextView(this);
        ThemeTokens.styleText(this, closingSubTv, 14, t.textMuted, false);
        closingSubTv.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams subLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        subLp.topMargin = dp(6);
        root.addView(closingSubTv, subLp);

        inAppClosingOrbit = new OrbitClosingView(this, OrbitClosingView.Mode.CLOSING);
        inAppClosingOrbit.setThemeTokens(t);
        root.addView(inAppClosingOrbit, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        Button stopBtn = new Button(this);
        stopBtn.setText(R.string.stop);
        ThemeTokens.styleText(this, stopBtn, 18, Color.WHITE, true);
        stopBtn.setBackground(t.primaryCtaDrawable(this, true, true));
        stopBtn.setStateListAnimator(null);
        stopBtn.setOnClickListener(v -> ForceStopEngine.get().cancel());
        root.addView(stopBtn, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(66)));

        return root;
    }

    private View buildDoneScreen() {
        LinearLayout outer = new LinearLayout(this);
        outer.setOrientation(LinearLayout.VERTICAL);

        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(Color.TRANSPARENT);
        scroll.setClipToPadding(false);
        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setGravity(Gravity.CENTER_HORIZONTAL);
        body.setPadding(dp(24), dp(16), dp(24), dp(12));
        scroll.addView(body);

        doneTitleTv = new TextView(this);
        ThemeTokens.styleText(this, doneTitleTv, 28, t.textPrimary, true);
        doneTitleTv.setGravity(Gravity.CENTER);
        body.addView(doneTitleTv);

        doneDurTv = new TextView(this);
        ThemeTokens.styleText(this, doneDurTv, 14, t.textMuted, false);
        doneDurTv.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams durLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        durLp.topMargin = dp(4);
        body.addView(doneDurTv, durLp);

        doneOrbitView = new OrbitClosingView(this, OrbitClosingView.Mode.DONE);
        doneOrbitView.setThemeTokens(t);
        LinearLayout.LayoutParams olp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(220));
        olp.topMargin = dp(8);
        olp.bottomMargin = dp(12);
        body.addView(doneOrbitView, olp);

        // 4 Verified Stat Cards: Closed, Kept, Failed, Deferred
        LinearLayout statsRow = new LinearLayout(this);
        statsRow.setOrientation(LinearLayout.HORIZONTAL);
        doneClosedVal = addStatChip(statsRow, R.string.done_stat_closed, t.successText);
        doneKeptVal = addStatChip(statsRow, R.string.done_stat_kept, t.accentText);
        doneFailedVal = addStatChip(statsRow, R.string.done_stat_failed, t.error);
        doneDeferredVal = addStatChip(statsRow, R.string.done_stat_deferred, t.warning);
        body.addView(statsRow, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        TextView verifiedNote = new TextView(this);
        verifiedNote.setText(R.string.done_verified_note);
        ThemeTokens.styleText(this, verifiedNote, 12, t.textMuted, false);
        verifiedNote.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams vnLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        vnLp.topMargin = dp(10);
        vnLp.bottomMargin = dp(14);
        body.addView(verifiedNote, vnLp);

        doneIssuesWrap = UiKit.card(this, t, 20);
        doneIssuesWrap.setVisibility(View.GONE);
        body.addView(doneIssuesWrap, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        outer.addView(scroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        // Bottom actions: Retry + Done
        LinearLayout actions = new LinearLayout(this);
        actions.setOrientation(LinearLayout.HORIZONTAL);
        actions.setPadding(dp(24), dp(12), dp(24), dp(20));

        doneRetryBtn = new Button(this);
        ThemeTokens.styleText(this, doneRetryBtn, 16, t.textPrimary, true);
        doneRetryBtn.setBackground(t.rippleRounded(this, t.surface, t.surfaceStroke, 30));
        doneRetryBtn.setStateListAnimator(null);
        doneRetryBtn.setVisibility(View.GONE);
        doneRetryBtn.setOnClickListener(v -> {
            if (!lastRetryablePkgs.isEmpty()) {
                startClosingRun(new ArrayList<>(lastRetryablePkgs), currentComputed.keptCount);
            }
        });
        LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(0, dp(60), 1f);
        rlp.setMarginEnd(dp(10));
        actions.addView(doneRetryBtn, rlp);

        Button doneBtn = new Button(this);
        doneBtn.setText(R.string.done);
        ThemeTokens.styleText(this, doneBtn, 17, Color.WHITE, true);
        doneBtn.setBackground(t.primaryCtaDrawable(this, true, false));
        doneBtn.setStateListAnimator(null);
        doneBtn.setOnClickListener(v -> {
            activeScreen = SCREEN_MAIN;
            applyScreenState();
        });
        actions.addView(doneBtn, new LinearLayout.LayoutParams(0, dp(60), 1f));

        outer.addView(actions);
        return outer;
    }

    private TextView addStatChip(LinearLayout parent, int labelRes, int valColor) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setGravity(Gravity.CENTER);
        box.setBackground(t.panelDrawable(this, 16));
        box.setPadding(dp(6), dp(12), dp(6), dp(12));

        TextView val = new TextView(this);
        ThemeTokens.styleText(this, val, 20, valColor, true);
        val.setGravity(Gravity.CENTER);
        box.addView(val);

        TextView lbl = new TextView(this);
        lbl.setText(labelRes);
        ThemeTokens.styleText(this, lbl, 11, t.textMuted, false);
        lbl.setGravity(Gravity.CENTER);
        lbl.setMaxLines(1);
        lbl.setEllipsize(TextUtils.TruncateAt.END);
        box.addView(lbl);

        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        lp.setMargins(dp(3), 0, dp(3), 0);
        parent.addView(box, lp);
        return val;
    }

    private void showDoneScreen(List<EngineStateMachine.ItemResult> results, KillRunner.RunSummary s) {
        activeScreen = SCREEN_DONE;
        applyScreenState();

        boolean allCancelled = s.closed == 0 && s.failed == 0 && s.deferred > 0;
        if (allCancelled) doneTitleTv.setText(R.string.done_title_stopped);
        else if (s.failed > 0 || s.deferred > 0) doneTitleTv.setText(R.string.done_title_partial);
        else doneTitleTv.setText(R.string.done_title_all_quiet);

        doneDurTv.setText(getString(R.string.done_duration,
                LocaleFormat.decimal1(this, s.durationMs / 1000.0)));
        doneClosedVal.setText(LocaleFormat.integer(this, s.closed));
        doneKeptVal.setText(LocaleFormat.integer(this, s.kept));
        doneFailedVal.setText(LocaleFormat.integer(this, s.failed));
        doneDeferredVal.setText(LocaleFormat.integer(this, s.deferred));

        doneOrbitView.showDone(s.closed, s.kept, s.failed, s.deferred);

        doneIssuesWrap.removeAllViews();
        lastRetryablePkgs = new ArrayList<>();
        List<EngineStateMachine.ItemResult> issues = new ArrayList<>();
        for (EngineStateMachine.ItemResult r : results) {
            if (!r.ok()) {
                issues.add(r);
                if (r.status != EngineStateMachine.Status.FAILED_RESTARTED) {
                    lastRetryablePkgs.add(r.pkg);
                }
            }
        }
        if (issues.isEmpty()) {
            doneIssuesWrap.setVisibility(View.GONE);
        } else {
            doneIssuesWrap.setVisibility(View.VISIBLE);
            TextView hdr = new TextView(this);
            hdr.setText(R.string.done_issues_title);
            ThemeTokens.styleText(this, hdr, 14, t.textPrimary, true);
            hdr.setPadding(0, 0, 0, dp(8));
            doneIssuesWrap.addView(hdr);
            for (EngineStateMachine.ItemResult r : issues) {
                LinearLayout row = new LinearLayout(this);
                row.setOrientation(LinearLayout.VERTICAL);
                row.setPadding(0, dp(6), 0, dp(6));
                TextView appTv = new TextView(this);
                appTv.setText(r.label);
                ThemeTokens.styleText(this, appTv, 14, t.textPrimary, true);
                TextView reasonTv = new TextView(this);
                reasonTv.setText(KillRunner.reasonText(this, r.status.name()));
                ThemeTokens.styleText(this, reasonTv, 12,
                        r.isDeferred() ? t.warning : t.error, false);
                row.addView(appTv);
                row.addView(reasonTv);
                doneIssuesWrap.addView(row);
            }
        }

        if (lastRetryablePkgs.isEmpty()) {
            doneRetryBtn.setVisibility(View.GONE);
        } else {
            doneRetryBtn.setVisibility(View.VISIBLE);
            doneRetryBtn.setText(getString(R.string.retry_count,
                    LocaleFormat.integer(this, lastRetryablePkgs.size())));
        }
    }

    // =========================================================================
    // ONBOARDING, CONSENT & PROTECT SUGGESTIONS
    // =========================================================================

    private View buildOnboardingScreen() {
        LinearLayout outer = new LinearLayout(this);
        outer.setOrientation(LinearLayout.VERTICAL);
        outer.setPadding(dp(20), dp(14), dp(20), dp(18));

        ScrollView scroll = new ScrollView(this);
        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(body);

        TextView title = new TextView(this);
        title.setText(R.string.onboard_title);
        ThemeTokens.styleText(this, title, 26, t.textPrimary, true);
        body.addView(title);

        TextView sub = new TextView(this);
        sub.setText(R.string.onboard_subtitle);
        ThemeTokens.styleText(this, sub, 14, t.textMuted, false);
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        slp.topMargin = dp(6);
        slp.bottomMargin = dp(16);
        body.addView(sub, slp);

        // What it does card
        LinearLayout doesCard = UiKit.card(this, t, 20);
        TextView dt = new TextView(this);
        dt.setText(R.string.onboard_does_title);
        ThemeTokens.styleText(this, dt, 15, t.accentText, true);
        doesCard.addView(dt);
        TextView db = new TextView(this);
        db.setText(R.string.onboard_does_body);
        ThemeTokens.styleText(this, db, 14, t.textPrimary, false);
        db.setPadding(0, dp(6), 0, 0);
        doesCard.addView(db);
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        clp.bottomMargin = dp(12);
        body.addView(doesCard, clp);

        // What it NEVER reads card
        LinearLayout neverCard = UiKit.card(this, t, 20);
        TextView nt = new TextView(this);
        nt.setText(R.string.onboard_never_title);
        ThemeTokens.styleText(this, nt, 15, t.successText, true);
        neverCard.addView(nt);
        TextView nb = new TextView(this);
        nb.setText(R.string.onboard_never_body);
        ThemeTokens.styleText(this, nb, 14, t.textPrimary, false);
        nb.setPadding(0, dp(6), 0, 0);
        neverCard.addView(nb);
        body.addView(neverCard, clp);

        // Protect suggestions with reasons
        Map<String, Integer> sugg = EssentialApps.suggestedProtection(this);
        final Set<String> chosenProtect = new LinkedHashSet<>(sugg.keySet());
        if (!sugg.isEmpty()) {
            LinearLayout protectCard = UiKit.card(this, t, 20);
            TextView pt = new TextView(this);
            pt.setText(R.string.onboard_protect_title);
            ThemeTokens.styleText(this, pt, 15, t.textPrimary, true);
            protectCard.addView(pt);
            TextView ps = new TextView(this);
            ps.setText(R.string.onboard_protect_sub);
            ThemeTokens.styleText(this, ps, 12, t.textMuted, false);
            ps.setPadding(0, dp(4), 0, dp(8));
            protectCard.addView(ps);

            for (Map.Entry<String, Integer> e : sugg.entrySet()) {
                String pkg = e.getKey();
                AppItem ai = resolveAppItem(pkg);
                LinearLayout row = new LinearLayout(this);
                row.setOrientation(LinearLayout.HORIZONTAL);
                row.setGravity(Gravity.CENTER_VERTICAL);
                row.setMinimumHeight(dp(52));
                row.setPadding(0, dp(6), 0, dp(6));

                ImageView iv = new ImageView(this);
                iv.setImageDrawable(ai.icon(this));
                LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(dp(36), dp(36));
                ilp.setMarginEnd(dp(10));
                row.addView(iv, ilp);

                LinearLayout tx = new LinearLayout(this);
                tx.setOrientation(LinearLayout.VERTICAL);
                TextView an = new TextView(this);
                an.setText(ai.label);
                ThemeTokens.styleText(this, an, 14, t.textPrimary, true);
                TextView ar = new TextView(this);
                ar.setText(e.getValue());
                ThemeTokens.styleText(this, ar, 12, t.textMuted, false);
                tx.addView(an);
                tx.addView(ar);
                row.addView(tx, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

                CheckBox cb = new CheckBox(this);
                cb.setChecked(true);
                cb.setOnCheckedChangeListener((b, isChecked) -> {
                    if (isChecked) chosenProtect.add(pkg);
                    else chosenProtect.remove(pkg);
                });
                row.addView(cb);
                row.setOnClickListener(v -> cb.toggle());
                protectCard.addView(row);
            }
            body.addView(protectCard, clp);
        }

        outer.addView(scroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        Button agreeBtn = new Button(this);
        agreeBtn.setText(R.string.onboard_agree_btn);
        ThemeTokens.styleText(this, agreeBtn, 16, Color.WHITE, true);
        agreeBtn.setBackground(t.primaryCtaDrawable(this, true, false));
        agreeBtn.setStateListAnimator(null);
        agreeBtn.setOnClickListener(v -> {
            Prefs.setA11yDisclosureSeen();
            if (!chosenProtect.isEmpty()) {
                Set<String> exc = Prefs.exceptions();
                exc.addAll(chosenProtect);
                Prefs.setExceptions(exc);
                Prefs.setPickerSuggestedDone();
            }
            activeScreen = SCREEN_MAIN;
            applyScreenState();
            openAccessibilitySettings();
        });
        LinearLayout.LayoutParams abLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(60));
        abLp.topMargin = dp(10);
        outer.addView(agreeBtn, abLp);

        Button laterBtn = new Button(this);
        laterBtn.setText(R.string.onboard_later_btn);
        ThemeTokens.styleText(this, laterBtn, 14, t.textMuted, true);
        laterBtn.setBackground(null);
        laterBtn.setStateListAnimator(null);
        laterBtn.setOnClickListener(v -> {
            Prefs.setA11yDisclosureSeen();
            activeScreen = SCREEN_MAIN;
            applyScreenState();
        });
        outer.addView(laterBtn, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(48)));
        return outer;
    }

    // =========================================================================
    // RULES TAB (Protected / Custom / Failed + Suggestion Rules)
    // =========================================================================

    private View buildRulesTab() {
        ScrollView scroll = new ScrollView(this);
        rulesContainer = new LinearLayout(this);
        rulesContainer.setOrientation(LinearLayout.VERTICAL);
        rulesContainer.setPadding(dp(20), dp(4), dp(20), dp(16));
        scroll.addView(rulesContainer);
        return scroll;
    }

    private void rebuildRules() {
        if (rulesContainer == null) return;
        rulesContainer.removeAllViews();

        // 1. Protected apps card
        Set<String> protectedPkgs = Prefs.exceptions();
        LinearLayout protCard = buildRulesListCard(
                R.string.rules_protected_title,
                R.string.rules_protected_sub,
                R.string.empty_protected,
                true,
                () -> openPicker("exceptions"),
                () -> confirmClearList(getString(R.string.rules_protected_title), () -> {
                    Prefs.setExceptions(new LinkedHashSet<>());
                    rebuildRules();
                    rebuildHomeSelection();
                }),
                new ArrayList<>(protectedPkgs),
                0);
        rulesContainer.addView(protCard, cardLp());

        // 2. Custom list card
        Set<String> customPkgs = Prefs.customList();
        LinearLayout custCard = buildRulesListCard(
                R.string.rules_custom_title,
                R.string.rules_custom_sub,
                R.string.empty_custom,
                true,
                () -> openPicker("custom"),
                () -> confirmClearList(getString(R.string.rules_custom_title), () -> {
                    Prefs.setCustomList(new LinkedHashSet<>());
                    rebuildRules();
                    rebuildHomeSelection();
                }),
                new ArrayList<>(customPkgs),
                1);
        rulesContainer.addView(custCard, cardLp());

        // 3. Failed list card (distinct empty state — NEVER says "tap + to add"!)
        List<String[]> failed = Prefs.failedList();
        LinearLayout failCard = UiKit.card(this, t, 22);
        addRuleCardHeader(failCard, R.string.rules_failed_title, R.string.rules_failed_sub,
                false, null, failed.isEmpty() ? null : () -> confirmClearList(
                        getString(R.string.rules_failed_title), () -> {
                            Prefs.clearFailed();
                            rebuildRules();
                        }));
        if (failed.isEmpty()) {
            TextView emp = new TextView(this);
            emp.setText(R.string.empty_failed);
            ThemeTokens.styleText(this, emp, 13, t.textMuted, false);
            emp.setPadding(0, dp(8), 0, dp(4));
            failCard.addView(emp);
        } else {
            for (String[] f : failed) {
                AppItem item = resolveAppItem(f[0]);
                failCard.addView(buildRuleAppRow(item, KillRunner.reasonText(this, f[1]),
                        getString(R.string.retry), t.accent,
                        v -> startClosingRun(Collections.singletonList(item.pkg), 0)));
            }
        }
        rulesContainer.addView(failCard, cardLp());

        // 4. Suggestion rules card (honest suggestion-only wording — NEVER "Auto-close"!)
        LinearLayout sugCard = UiKit.card(this, t, 22);
        TextView st = new TextView(this);
        st.setText(R.string.rules_suggest_title);
        ThemeTokens.styleText(this, st, 17, t.textPrimary, true);
        sugCard.addView(st);
        TextView ss = new TextView(this);
        ss.setText(R.string.rules_suggest_sub);
        ThemeTokens.styleText(this, ss, 13, t.textMuted, false);
        ss.setPadding(0, dp(4), 0, dp(8));
        sugCard.addView(ss);

        UiKit.switchRow(this, t, sugCard, R.string.rule_unlock, 0, Prefs.autoScreenOff(), on -> {
            Prefs.setAutoScreenOff(on);
            if (on) enableKeepAliveFromRule();
        });
        UiKit.switchRow(this, t, sugCard, R.string.rule_boot, 0, Prefs.autoBoot(), on -> {
            Prefs.setAutoBoot(on);
            if (on) enableKeepAliveFromRule();
        });

        int timerVal = Prefs.autoTimerMinutes();
        String timerLabel = timerVal <= 0 ? getString(R.string.rule_off)
                : getString(R.string.rule_minutes, LocaleFormat.integer(this, timerVal));
        UiKit.actionRow(this, t, sugCard, getString(R.string.rule_timer), timerLabel, 0, t.accent,
                v -> showTimerPicker());

        int ramVal = Prefs.ramThresholdPercent();
        String ramLabel = ramVal <= 0 ? getString(R.string.rule_off)
                : getString(R.string.rule_percent, LocaleFormat.integer(this, ramVal));
        UiKit.actionRow(this, t, sugCard, getString(R.string.rule_ram), ramLabel, 0, t.accent,
                v -> showRamPicker());

        TextView cool = new TextView(this);
        cool.setText(R.string.rule_cooldown_note);
        ThemeTokens.styleText(this, cool, 12, t.textMuted, false);
        cool.setPadding(0, dp(8), 0, 0);
        sugCard.addView(cool);

        rulesContainer.addView(sugCard, cardLp());
    }

    private LinearLayout buildRulesListCard(int titleRes, int subRes, int emptyRes,
                                            boolean hasAdd, Runnable onAdd, Runnable onClear,
                                            List<String> pkgs, int kind) {
        LinearLayout card = UiKit.card(this, t, 22);
        addRuleCardHeader(card, titleRes, subRes, hasAdd, onAdd, pkgs.isEmpty() ? null : onClear);
        if (pkgs.isEmpty()) {
            TextView emp = new TextView(this);
            emp.setText(emptyRes);
            ThemeTokens.styleText(this, emp, 13, t.textMuted, false);
            emp.setPadding(0, dp(8), 0, dp(4));
            card.addView(emp);
        } else {
            for (String pkg : pkgs) {
                AppItem it = resolveAppItem(pkg);
                String reason = "";
                if (kind == 0) {
                    Integer sRes = EssentialApps.suggestedProtection(this).get(pkg);
                    if (it.essentialReasonRes != 0) reason = getString(it.essentialReasonRes);
                    else if (sRes != null) reason = getString(sRes);
                }
                card.addView(buildRuleAppRow(it, reason, getString(R.string.remove), t.textMuted, v -> {
                    if (kind == 0) Prefs.removeFromExceptions(pkg);
                    else Prefs.removeFromCustom(pkg);
                    rebuildRules();
                    rebuildHomeSelection();
                }));
            }
        }
        return card;
    }

    private void addRuleCardHeader(LinearLayout card, int titleRes, int subRes,
                                   boolean hasAdd, Runnable onAdd, Runnable onClear) {
        LinearLayout hdr = new LinearLayout(this);
        hdr.setOrientation(LinearLayout.HORIZONTAL);
        hdr.setGravity(Gravity.CENTER_VERTICAL);

        LinearLayout tx = new LinearLayout(this);
        tx.setOrientation(LinearLayout.VERTICAL);
        TextView title = new TextView(this);
        title.setText(titleRes);
        ThemeTokens.styleText(this, title, 17, t.textPrimary, true);
        TextView sub = new TextView(this);
        sub.setText(subRes);
        ThemeTokens.styleText(this, sub, 12, t.textMuted, false);
        tx.addView(title);
        tx.addView(sub);
        hdr.addView(tx, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        if (hasAdd && onAdd != null) {
            Button addBtn = new Button(this);
            addBtn.setText(R.string.rules_add);
            ThemeTokens.styleText(this, addBtn, 13, t.dark ? Color.WHITE : t.accent, true);
            addBtn.setBackground(t.rippleRounded(this, t.accentSoft, 0, 18));
            addBtn.setPadding(dp(14), 0, dp(14), 0);
            addBtn.setStateListAnimator(null);
            addBtn.setOnClickListener(v -> onAdd.run());
            hdr.addView(addBtn, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(48)));
        }

        if (onClear != null) {
            // Safely tuck Clear inside overflow menu — never sitting directly beside + Add!
            ImageButton more = new ImageButton(this);
            more.setImageResource(R.drawable.ic_more);
            more.setColorFilter(t.textMuted);
            more.setBackground(null);
            more.setContentDescription(getString(R.string.rules_more_actions));
            more.setOnClickListener(v -> {
                PopupMenu pm = new PopupMenu(this, v);
                pm.getMenu().add(getString(R.string.rules_clear_confirm_title));
                pm.setOnMenuItemClickListener(mi -> { onClear.run(); return true; });
                pm.show();
            });
            hdr.addView(more, new LinearLayout.LayoutParams(dp(48), dp(48)));
        }
        card.addView(hdr);
    }

    private View buildRuleAppRow(AppItem it, String subText, String actionText, int actionColor,
                                 View.OnClickListener onAction) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setMinimumHeight(dp(56));
        row.setPadding(0, dp(8), 0, dp(8));

        ImageView iv = new ImageView(this);
        iv.setImageDrawable(it.icon(this));
        LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(dp(40), dp(40));
        ilp.setMarginEnd(dp(12));
        row.addView(iv, ilp);

        LinearLayout tx = new LinearLayout(this);
        tx.setOrientation(LinearLayout.VERTICAL);
        TextView name = new TextView(this);
        name.setText(it.label);
        ThemeTokens.styleText(this, name, 15, t.textPrimary, true);
        name.setMaxLines(1);
        name.setEllipsize(TextUtils.TruncateAt.END);
        tx.addView(name);
        if (subText != null && !subText.isEmpty()) {
            TextView sub = new TextView(this);
            sub.setText(subText);
            ThemeTokens.styleText(this, sub, 12, t.textMuted, false);
            tx.addView(sub);
        }
        row.addView(tx, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        Button act = new Button(this);
        act.setText(actionText);
        ThemeTokens.styleText(this, act, 13, actionColor, true);
        act.setBackground(t.rippleRounded(this, t.surfaceMuted, 0, 14));
        act.setPadding(dp(12), 0, dp(12), 0);
        act.setStateListAnimator(null);
        act.setOnClickListener(onAction);
        row.addView(act, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(48)));

        row.setOnClickListener(v -> showAppSheet(it.pkg));
        return row;
    }

    private void confirmClearList(String listName, Runnable onConfirmed) {
        new AlertDialog.Builder(this)
                .setTitle(R.string.rules_clear_confirm_title)
                .setMessage(getString(R.string.rules_clear_confirm_msg, listName))
                .setPositiveButton(R.string.yes, (d, w) -> onConfirmed.run())
                .setNegativeButton(R.string.no, null)
                .show();
    }

    private void showTimerPicker() {
        int[] vals = {0, 5, 15, 30, 60};
        String[] labels = new String[vals.length];
        for (int i = 0; i < vals.length; i++) {
            labels[i] = vals[i] == 0 ? getString(R.string.rule_off)
                    : getString(R.string.rule_minutes, LocaleFormat.integer(this, vals[i]));
        }
        new AlertDialog.Builder(this)
                .setTitle(R.string.rule_timer)
                .setItems(labels, (d, which) -> {
                    Prefs.setAutoTimerMinutes(vals[which]);
                    if (vals[which] > 0) enableKeepAliveFromRule();
                    rebuildRules();
                })
                .show();
    }

    private void showRamPicker() {
        int[] vals = {0, 80, 85, 90, 95};
        String[] labels = new String[vals.length];
        for (int i = 0; i < vals.length; i++) {
            labels[i] = vals[i] == 0 ? getString(R.string.rule_off)
                    : getString(R.string.rule_percent, LocaleFormat.integer(this, vals[i]));
        }
        new AlertDialog.Builder(this)
                .setTitle(R.string.rule_ram)
                .setItems(labels, (d, which) -> {
                    Prefs.setRamThresholdPercent(vals[which]);
                    if (vals[which] > 0) enableKeepAliveFromRule();
                    rebuildRules();
                })
                .show();
    }

    private void enableKeepAliveFromRule() {
        if (!Prefs.keepRunning()) {
            Prefs.setKeepRunning(true);
            if (keepSwitchRef != null) keepSwitchRef.setChecked(true);
        }
        maybeRequestNotif();
        KillRunner.startKeepAlive(this);
    }

    // =========================================================================
    // HISTORY TAB (Grouped by day, human app names, plain reasons, Retry)
    // =========================================================================

    private View buildHistoryTab() {
        ScrollView scroll = new ScrollView(this);
        historyContainer = new LinearLayout(this);
        historyContainer.setOrientation(LinearLayout.VERTICAL);
        historyContainer.setPadding(dp(20), dp(4), dp(20), dp(16));
        scroll.addView(historyContainer);
        return scroll;
    }

    private void rebuildHistory() {
        if (historyContainer == null) return;
        historyContainer.removeAllViews();
        List<String> rawList = Prefs.history();
        if (rawList.isEmpty()) {
            LinearLayout card = UiKit.card(this, t, 22);
            TextView emp = new TextView(this);
            emp.setText(R.string.history_empty);
            ThemeTokens.styleText(this, emp, 14, t.textMuted, false);
            emp.setGravity(Gravity.CENTER);
            emp.setPadding(dp(12), dp(28), dp(12), dp(28));
            card.addView(emp);
            historyContainer.addView(card, cardLp());
            return;
        }

        long now = System.currentTimeMillis();
        Map<String, List<JSONObject>> grouped = new LinkedHashMap<>();
        for (String raw : rawList) {
            try {
                JSONObject o = new JSONObject(raw);
                long ts = o.optLong("t", now);
                String day = LocaleFormat.dayHeader(this, ts, now);
                List<JSONObject> bucket = grouped.get(day);
                if (bucket == null) {
                    bucket = new ArrayList<>();
                    grouped.put(day, bucket);
                }
                bucket.add(o);
            } catch (Exception ignored) {}
        }

        for (Map.Entry<String, List<JSONObject>> dayEntry : grouped.entrySet()) {
            TextView dayHdr = new TextView(this);
            dayHdr.setText(dayEntry.getKey());
            ThemeTokens.styleText(this, dayHdr, 14, t.accentText, true);
            dayHdr.setPadding(dp(4), dp(8), dp(4), dp(8));
            historyContainer.addView(dayHdr);

            for (JSONObject o : dayEntry.getValue()) {
                historyContainer.addView(buildHistoryEntryCard(o), cardLp());
            }
        }
    }

    private LinearLayout buildHistoryEntryCard(JSONObject o) {
        LinearLayout card = UiKit.card(this, t, 20);
        long ts = o.optLong("t", 0L);
        int closed = o.optInt("ok", 0);
        int failed = o.optInt("fail", 0);
        int deferred = o.optInt("deferred", 0);
        double secs = o.optLong("durMs", 0L) / 1000.0;

        List<String[]> issueRows = new ArrayList<>(); // {pkg, label, status, isDeferred}
        List<String> retryPkgs = new ArrayList<>();

        if (o.optInt("v", 1) >= 2) {
            collectV2Items(o.optJSONArray("failItems"), false, issueRows, retryPkgs);
            collectV2Items(o.optJSONArray("deferredItems"), true, issueRows, retryPkgs);
        } else {
            // Backward-compatible 1.1.0 parsing: fix deferred miscounted as failed & resolve app names!
            String legacyFail = o.optString("failList", "");
            String trimmed = legacyFail.replace("[", "").replace("]", "").trim();
            if (!trimmed.isEmpty()) {
                int movedDeferred = 0;
                for (String part : trimmed.split(",")) {
                    String[] kv = part.trim().split(":");
                    if (kv.length == 2) {
                        String pkg = kv[0].trim();
                        String st = kv[1].trim();
                        boolean isDef = "DEFERRED_LOCKED".equals(st) || "CANCELLED".equals(st);
                        if (isDef) movedDeferred++;
                        String lbl = AppInfoUtil.displayLabel(this, pkg);
                        issueRows.add(new String[]{pkg, lbl, st, isDef ? "1" : "0"});
                        if (!"FAILED_RESTARTED".equals(st)) retryPkgs.add(pkg);
                    }
                }
                if (movedDeferred > 0) {
                    failed = Math.max(0, failed - movedDeferred);
                    deferred += movedDeferred;
                }
            }
        }

        // Top row: time + Retry button if applicable
        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);
        TextView timeTv = new TextView(this);
        timeTv.setText(LocaleFormat.timeShort(this, ts));
        ThemeTokens.styleText(this, timeTv, 14, t.textPrimary, true);
        top.addView(timeTv, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        if (!retryPkgs.isEmpty()) {
            Button retry = new Button(this);
            retry.setText(R.string.retry);
            ThemeTokens.styleText(this, retry, 12, t.dark ? Color.WHITE : t.accent, true);
            retry.setBackground(t.rippleRounded(this, t.accentSoft, 0, 14));
            retry.setPadding(dp(12), 0, dp(12), 0);
            retry.setStateListAnimator(null);
            retry.setOnClickListener(v -> startClosingRun(new ArrayList<>(retryPkgs), 0));
            top.addView(retry, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(40)));
        }
        card.addView(top);

        // Summary line with locale digits
        TextView summary = new TextView(this);
        summary.setText(getString(R.string.history_summary_line,
                LocaleFormat.integer(this, closed),
                LocaleFormat.integer(this, failed),
                LocaleFormat.integer(this, deferred),
                LocaleFormat.decimal1(this, secs)));
        ThemeTokens.styleText(this, summary, 13, t.textMuted, false);
        summary.setPadding(0, dp(4), 0, issueRows.isEmpty() ? 0 : dp(8));
        card.addView(summary);

        // Human app names + plain localized reasons
        for (String[] row : issueRows) {
            boolean isDef = "1".equals(row[3]);
            TextView line = new TextView(this);
            line.setText(row[1] + " — " + KillRunner.reasonText(this, row[2]));
            ThemeTokens.styleText(this, line, 13, isDef ? t.warning : t.error, false);
            line.setPadding(0, dp(3), 0, dp(3));
            card.addView(line);
        }

        return card;
    }

    private void collectV2Items(JSONArray arr, boolean isDef, List<String[]> out, List<String> retryPkgs) {
        if (arr == null) return;
        for (int i = 0; i < arr.length(); i++) {
            JSONObject item = arr.optJSONObject(i);
            if (item == null) continue;
            String pkg = item.optString("pkg", "");
            String lbl = item.optString("label", "");
            if (lbl.isEmpty() || lbl.equals(pkg)) lbl = AppInfoUtil.displayLabel(this, pkg);
            String st = item.optString("status", "");
            out.add(new String[]{pkg, lbl, st, isDef ? "1" : "0"});
            if (!pkg.isEmpty() && !"FAILED_RESTARTED".equals(st) && !retryPkgs.contains(pkg)) {
                retryPkgs.add(pkg);
            }
        }
    }

    // =========================================================================
    // SETTINGS SCREEN (Header button -> full-screen Settings + Predictive Back)
    // =========================================================================

    private View buildSettingsScreen() {
        LinearLayout outer = new LinearLayout(this);
        outer.setOrientation(LinearLayout.VERTICAL);

        // Header
        LinearLayout hdr = new LinearLayout(this);
        hdr.setOrientation(LinearLayout.HORIZONTAL);
        hdr.setGravity(Gravity.CENTER_VERTICAL);
        hdr.setPadding(dp(16), dp(10), dp(16), dp(8));

        ImageButton back = UiKit.iconButton(this, t, R.drawable.ic_back, t.textPrimary,
                R.string.close, v -> {
                    activeScreen = SCREEN_MAIN;
                    applyScreenState();
                });
        hdr.addView(back, new LinearLayout.LayoutParams(dp(48), dp(48)));

        TextView title = new TextView(this);
        title.setText(R.string.tab_settings);
        ThemeTokens.styleText(this, title, 20, t.textPrimary, true);
        title.setPadding(dp(12), 0, 0, 0);
        hdr.addView(title, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        outer.addView(hdr);

        ScrollView scroll = new ScrollView(this);
        LinearLayout p = new LinearLayout(this);
        p.setOrientation(LinearLayout.VERTICAL);
        p.setPadding(dp(20), dp(4), dp(20), dp(24));
        scroll.addView(p);

        // Appearance & Language
        p.addView(sectionHeader(R.string.set_section_appearance));
        LinearLayout appCard = UiKit.card(this, t, 22);
        UiKit.actionRow(this, t, appCard, getString(R.string.set_theme), currentThemeLabel(),
                0, t.accent, v -> showThemePicker());
        appCard.addView(UiKit.divider(this, t));
        UiKit.actionRow(this, t, appCard, getString(R.string.set_language), currentLangLabel(),
                0, t.accent, v -> showLanguagePicker());
        p.addView(appCard, cardLp());

        // Closing & Notifications
        p.addView(sectionHeader(R.string.set_section_behavior));
        LinearLayout behCard = UiKit.card(this, t, 22);
        UiKit.switchRow(this, t, behCard, R.string.set_overlay, R.string.set_overlay_sub,
                Prefs.showOverlay(), Prefs::setShowOverlay);
        behCard.addView(UiKit.divider(this, t));
        keepSwitchRef = UiKit.switchRow(this, t, behCard, R.string.set_keep_running,
                R.string.set_keep_running_sub, Prefs.keepRunning(), on -> {
                    Prefs.setKeepRunning(on);
                    if (on) {
                        maybeRequestNotif();
                        KillRunner.startKeepAlive(this);
                    } else {
                        stopKeepService();
                    }
                });
        behCard.addView(UiKit.divider(this, t));
        UiKit.switchRow(this, t, behCard, R.string.set_confirm, R.string.set_confirm_sub,
                Prefs.confirmBeforeKill(), Prefs::setConfirmBeforeKill);
        p.addView(behCard, cardLp());

        // Permissions (NO "Grant" button when already granted!)
        p.addView(sectionHeader(R.string.set_section_permissions));
        LinearLayout permCard = UiKit.card(this, t, 22);
        View[] r1 = addPermissionRow(permCard, R.string.perm_accessibility, R.string.perm_accessibility_hint,
                this::onServiceActionTapped);
        permA11yStatus = (TextView) r1[0];
        permA11yBtn = (Button) r1[1];
        permCard.addView(UiKit.divider(this, t));

        View[] r2 = addPermissionRow(permCard, R.string.perm_usage, R.string.perm_usage_hint,
                this::openUsageSettings);
        permUsageStatus = (TextView) r2[0];
        permUsageBtn = (Button) r2[1];
        permCard.addView(UiKit.divider(this, t));

        View[] r3 = addPermissionRow(permCard, R.string.perm_notifications, R.string.perm_notifications_hint,
                this::handleNotifPermClick);
        permNotifStatus = (TextView) r3[0];
        permNotifBtn = (Button) r3[1];
        p.addView(permCard, cardLp());

        // Backup, Diagnostics & Help
        p.addView(sectionHeader(R.string.set_section_data));
        LinearLayout dataCard = UiKit.card(this, t, 22);
        UiKit.actionRow(this, t, dataCard, getString(R.string.set_backup), "", 0, t.accent, v -> {
            Intent i = new Intent(Intent.ACTION_CREATE_DOCUMENT);
            i.addCategory(Intent.CATEGORY_OPENABLE);
            i.setType("application/json");
            i.putExtra(Intent.EXTRA_TITLE, "killapps-ultra-backup.json");
            startActivityForResult(i, REQ_BACKUP_CREATE);
        });
        dataCard.addView(UiKit.divider(this, t));
        UiKit.actionRow(this, t, dataCard, getString(R.string.set_restore), "", 0, t.accent, v -> {
            Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
            i.addCategory(Intent.CATEGORY_OPENABLE);
            i.setType("application/json");
            startActivityForResult(i, REQ_BACKUP_OPEN);
        });
        dataCard.addView(UiKit.divider(this, t));
        UiKit.actionRow(this, t, dataCard, getString(R.string.set_shortcut), "", 0, t.accent,
                v -> createCloseAllShortcut());
        dataCard.addView(UiKit.divider(this, t));
        UiKit.actionRow(this, t, dataCard, getString(R.string.set_diagnostics), "", 0, t.accent,
                v -> showDiagnosticsDialog());
        dataCard.addView(UiKit.divider(this, t));
        UiKit.actionRow(this, t, dataCard, getString(R.string.set_help), "", 0, t.accent,
                v -> showHelpDialog());
        p.addView(dataCard, cardLp());

        // Dynamic version read directly from PackageInfo (fixes 1.1.0 bug #10!)
        TextView verFooter = new TextView(this);
        String verStr = LocaleFormat.localizeDigits(AppInfoUtil.versionName(this), LocaleFormat.currentLocale(this));
        verFooter.setText(getString(R.string.set_footer_offline, verStr));
        ThemeTokens.styleText(this, verFooter, 12, t.textMuted, false);
        verFooter.setGravity(Gravity.CENTER);
        verFooter.setPadding(0, dp(8), 0, dp(12));
        p.addView(verFooter);

        outer.addView(scroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        return outer;
    }

    private TextView sectionHeader(int res) {
        TextView tv = new TextView(this);
        tv.setText(res);
        ThemeTokens.styleText(this, tv, 13, t.accentText, true);
        tv.setPadding(dp(4), dp(8), dp(4), dp(8));
        return tv;
    }

    private View[] addPermissionRow(LinearLayout parent, int titleRes, int hintRes, Runnable onAction) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setMinimumHeight(dp(58));
        row.setPadding(0, dp(6), 0, dp(6));

        LinearLayout tx = new LinearLayout(this);
        tx.setOrientation(LinearLayout.VERTICAL);
        TextView title = new TextView(this);
        title.setText(titleRes);
        ThemeTokens.styleText(this, title, 15, t.textPrimary, true);
        TextView hint = new TextView(this);
        hint.setText(hintRes);
        ThemeTokens.styleText(this, hint, 12, t.textMuted, false);
        tx.addView(title);
        tx.addView(hint);
        row.addView(tx, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView grantedChip = UiKit.badgePill(this, t, getString(R.string.perm_granted),
                t.successSoft, t.successText);
        grantedChip.setVisibility(View.GONE);
        row.addView(grantedChip);

        Button turnOnBtn = new Button(this);
        turnOnBtn.setText(R.string.perm_turn_on);
        ThemeTokens.styleText(this, turnOnBtn, 13, t.dark ? Color.WHITE : t.accent, true);
        turnOnBtn.setBackground(t.rippleRounded(this, t.accentSoft, 0, 16));
        turnOnBtn.setPadding(dp(14), 0, dp(14), 0);
        turnOnBtn.setStateListAnimator(null);
        turnOnBtn.setOnClickListener(v -> onAction.run());
        row.addView(turnOnBtn, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(48)));

        row.setOnClickListener(v -> onAction.run());
        parent.addView(row);
        return new View[]{grantedChip, turnOnBtn};
    }

    private void updateSettingsPermissionsUi() {
        if (permA11yStatus == null) return;
        ServiceHealth.State hs = ServiceHealth.state(this);
        if (hs == ServiceHealth.State.CONNECTED) {
            permA11yStatus.setVisibility(View.VISIBLE);
            permA11yBtn.setVisibility(View.GONE);
        } else {
            permA11yStatus.setVisibility(View.GONE);
            permA11yBtn.setVisibility(View.VISIBLE);
            permA11yBtn.setText(hs == ServiceHealth.State.ENABLED_NOT_CONNECTED
                    ? R.string.perm_open : R.string.perm_turn_on);
        }
        boolean usageOn = AppScanner.hasUsageAccess(this);
        permUsageStatus.setVisibility(usageOn ? View.VISIBLE : View.GONE);
        permUsageBtn.setVisibility(usageOn ? View.GONE : View.VISIBLE);

        boolean notifOn = notifGranted();
        permNotifStatus.setVisibility(notifOn ? View.VISIBLE : View.GONE);
        permNotifBtn.setVisibility(notifOn ? View.GONE : View.VISIBLE);
    }

    private String currentThemeLabel() {
        String m = Prefs.themeMode();
        if ("light".equals(m)) return getString(R.string.set_theme_light);
        if ("dark".equals(m)) return getString(R.string.set_theme_dark);
        return getString(R.string.set_theme_system);
    }

    private String currentLangLabel() {
        String m = Prefs.languageMode();
        if ("en".equals(m)) return getString(R.string.set_lang_en);
        if ("bn".equals(m)) return getString(R.string.set_lang_bn);
        return getString(R.string.set_lang_system);
    }

    private void showThemePicker() {
        String[] labels = {getString(R.string.set_theme_system),
                getString(R.string.set_theme_light), getString(R.string.set_theme_dark)};
        String[] keys = {"system", "light", "dark"};
        new AlertDialog.Builder(this)
                .setTitle(R.string.set_theme)
                .setItems(labels, (d, which) -> {
                    Prefs.setThemeMode(keys[which]);
                    recreate();
                })
                .show();
    }

    private void showLanguagePicker() {
        String[] labels = {getString(R.string.set_lang_system),
                getString(R.string.set_lang_en), getString(R.string.set_lang_bn)};
        String[] keys = {"system", "en", "bn"};
        new AlertDialog.Builder(this)
                .setTitle(R.string.set_language)
                .setItems(labels, (d, which) -> {
                    Prefs.setLanguageMode(keys[which]);
                    recreate();
                })
                .show();
    }

    // =========================================================================
    // HELPERS, PERMISSIONS, BACKUP, SHORTCUTS, DIAGNOSTICS
    // =========================================================================

    private boolean notifGranted() {
        return Build.VERSION.SDK_INT < 33
                || checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED;
    }

    private void handleNotifPermClick() {
        if (notifGranted()) {
            try {
                Intent i = new Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS);
                i.putExtra(Settings.EXTRA_APP_PACKAGE, getPackageName());
                i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                startActivity(i);
            } catch (Exception ignored) {}
        } else {
            maybeRequestNotif();
        }
    }

    private void maybeRequestNotif() {
        if (Build.VERSION.SDK_INT >= 33 && !notifGranted()) {
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, REQ_PERM_NOTIF);
        }
    }

    @Override
    public void onRequestPermissionsResult(int code, String[] perms, int[] grants) {
        super.onRequestPermissionsResult(code, perms, grants);
        updateSettingsPermissionsUi();
        if (code == REQ_PERM_NOTIF && Prefs.keepRunning()) KillRunner.startKeepAlive(this);
    }

    private void openAccessibilitySettings() {
        try {
            startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        } catch (Exception e) {
            openAppInfo(getPackageName());
        }
    }

    private void openUsageSettings() {
        try {
            startActivity(new Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        } catch (Exception e) {
            startActivity(new Intent(Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        }
    }

    private void openAppInfo(String pkg) {
        try {
            Intent i = new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS);
            i.setData(Uri.parse("package:" + pkg));
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(i);
        } catch (Exception ignored) {}
    }

    private void openPicker(String mode) {
        lastPickerMode = mode;
        Intent i = new Intent(this, PickerActivity.class);
        i.putExtra(PickerActivity.EXTRA_MODE, mode);
        Set<String> pre = "exceptions".equals(mode) ? Prefs.exceptions() : Prefs.customList();
        i.putExtra(PickerActivity.EXTRA_PRESELECTED, pre.toArray(new String[0]));
        startActivityForResult(i, REQ_PICKER);
    }

    @Override
    protected void onActivityResult(int code, int result, Intent data) {
        super.onActivityResult(code, result, data);
        if (code == REQ_PICKER) {
            if (result == RESULT_OK && data != null) {
                ArrayList<String> sel = data.getStringArrayListExtra(PickerActivity.EXTRA_RESULT);
                if (sel != null) {
                    if ("exceptions".equals(lastPickerMode)) Prefs.setExceptions(new LinkedHashSet<>(sel));
                    else Prefs.setCustomList(new LinkedHashSet<>(sel));
                }
                rebuildHomeSelection();
                rebuildRules();
            }
            return;
        }
        if (result != RESULT_OK || data == null || data.getData() == null) return;
        Uri uri = data.getData();
        if (code == REQ_BACKUP_CREATE) {
            try (OutputStream out = getContentResolver().openOutputStream(uri, "wt")) {
                if (out != null) {
                    out.write(Prefs.exportJson(this).toString(2).getBytes(StandardCharsets.UTF_8));
                }
                Toast.makeText(this, R.string.backup_saved, Toast.LENGTH_LONG).show();
            } catch (Exception e) {
                Toast.makeText(this, R.string.backup_failed, Toast.LENGTH_LONG).show();
            }
        } else if (code == REQ_BACKUP_OPEN) {
            try (InputStream in = getContentResolver().openInputStream(uri)) {
                if (in == null) {
                    Toast.makeText(this, R.string.restore_failed, Toast.LENGTH_LONG).show();
                    return;
                }
                String raw = readBoundedUtf8(in, BackupCodec.MAX_BYTES + 1);
                if (raw != null && Prefs.importJsonString(raw)) {
                    Toast.makeText(this, R.string.backup_restored, Toast.LENGTH_LONG).show();
                    recreate();
                } else {
                    Toast.makeText(this, R.string.restore_failed, Toast.LENGTH_LONG).show();
                }
            } catch (Exception e) {
                Toast.makeText(this, R.string.restore_failed, Toast.LENGTH_LONG).show();
            }
        }
    }

    private static String readBoundedUtf8(InputStream in, int maxBytes) throws Exception {
        StringBuilder sb = new StringBuilder();
        try (BufferedReader br = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8))) {
            char[] buf = new char[4096];
            int n;
            while ((n = br.read(buf)) != -1) {
                if (sb.length() + n > maxBytes) return null;
                sb.append(buf, 0, n);
            }
        }
        return sb.toString();
    }

    private void createAppShortcut(AppItem it) {
        try {
            ShortcutManager sm = getSystemService(ShortcutManager.class);
            if (sm == null || !sm.isRequestPinShortcutSupported()) {
                Toast.makeText(this, R.string.shortcut_failed, Toast.LENGTH_LONG).show();
                return;
            }
            Intent intent = new Intent(this, ShortcutActivity.class);
            intent.setAction(ShortcutActivity.ACTION_KILL_ONE);
            intent.putExtra("pkg", it.pkg);
            ShortcutInfo info = new ShortcutInfo.Builder(this, "kill_" + it.pkg)
                    .setShortLabel(it.label)
                    .setIcon(Icon.createWithResource(this, R.drawable.ic_notif))
                    .setIntent(intent)
                    .build();
            sm.requestPinShortcut(info, null);
            Toast.makeText(this, R.string.shortcut_created, Toast.LENGTH_LONG).show();
        } catch (Exception e) {
            Toast.makeText(this, R.string.shortcut_failed, Toast.LENGTH_LONG).show();
        }
    }

    private void createCloseAllShortcut() {
        try {
            ShortcutManager sm = getSystemService(ShortcutManager.class);
            if (sm == null || !sm.isRequestPinShortcutSupported()) {
                Toast.makeText(this, R.string.shortcut_failed, Toast.LENGTH_LONG).show();
                return;
            }
            Intent intent = new Intent(this, ShortcutActivity.class);
            intent.setAction(ShortcutActivity.ACTION_CLOSE_ALL);
            ShortcutInfo info = new ShortcutInfo.Builder(this, "close_all_pinned")
                    .setShortLabel(getString(R.string.shortcut_close_all))
                    .setIcon(Icon.createWithResource(this, R.drawable.ic_notif))
                    .setIntent(intent)
                    .build();
            sm.requestPinShortcut(info, null);
            Toast.makeText(this, R.string.shortcut_created, Toast.LENGTH_LONG).show();
        } catch (Exception e) {
            Toast.makeText(this, R.string.shortcut_failed, Toast.LENGTH_LONG).show();
        }
    }

    private void showDiagnosticsDialog() {
        StringBuilder sb = new StringBuilder();
        sb.append("KillApps Ultra ").append(AppInfoUtil.versionName(this))
                .append(" (").append(AppInfoUtil.versionCode(this)).append(")\n");
        sb.append("Device: ").append(Build.MANUFACTURER).append(" ").append(Build.MODEL)
                .append(" • Android ").append(Build.VERSION.RELEASE)
                .append(" (API ").append(Build.VERSION.SDK_INT).append(")\n");
        sb.append("Service: ").append(ServiceHealth.state(this)).append("\n");
        sb.append("Settings pkgs: ").append(EssentialApps.settingsPackages(this)).append("\n");
        sb.append("Usage access: ").append(AppScanner.hasUsageAccess(this))
                .append(" • Notifications: ").append(notifGranted()).append("\n");
        AppScanner.Result r = AppScanner.cached();
        if (r != null) {
            sb.append("Last scan: ").append(r.scanMs).append(" ms, ")
                    .append(r.all.size()).append(" apps\n");
        }
        if (!Prefs.lastExitInfo().isEmpty()) {
            sb.append("Last exit: ").append(Prefs.lastExitInfo()).append("\n");
        }
        sb.append("Protected: ").append(Prefs.exceptions().size())
                .append(" • Custom: ").append(Prefs.customList().size())
                .append(" • Failed: ").append(Prefs.failedList().size()).append("\n");

        final String diagText = sb.toString();
        ScrollView sv = new ScrollView(this);
        TextView tv = new TextView(this);
        tv.setText(diagText);
        tv.setPadding(dp(20), dp(12), dp(20), dp(12));
        tv.setTextSize(13);
        tv.setTextIsSelectable(true);
        sv.addView(tv);

        new AlertDialog.Builder(this)
                .setTitle(R.string.diag_title)
                .setView(sv)
                .setPositiveButton(R.string.close, null)
                .setNeutralButton(R.string.share, (d, w) -> {
                    Intent send = new Intent(Intent.ACTION_SEND);
                    send.setType("text/plain");
                    send.putExtra(Intent.EXTRA_SUBJECT, "KillApps Ultra diagnostics");
                    send.putExtra(Intent.EXTRA_TEXT, diagText);
                    startActivity(Intent.createChooser(send, getString(R.string.set_diagnostics)));
                })
                .show();
    }

    private void showHelpDialog() {
        ScrollView sv = new ScrollView(this);
        TextView tv = new TextView(this);
        tv.setText(R.string.help_body);
        tv.setPadding(dp(20), dp(12), dp(20), dp(12));
        tv.setTextSize(14);
        sv.addView(tv);
        new AlertDialog.Builder(this)
                .setTitle(R.string.help_title)
                .setView(sv)
                .setPositiveButton(R.string.close, null)
                .show();
    }

    private void stopKeepService() {
        try {
            Intent i = new Intent(this, KillService.class).setAction(KillService.ACTION_HIDE);
            startService(i);
        } catch (Exception ignored) {}
    }

    private AppItem resolveAppItem(String pkg) {
        AppScanner.Result r = AppScanner.cached();
        if (r != null && r.byPkg.containsKey(pkg)) return r.byPkg.get(pkg);
        try {
            android.content.pm.ApplicationInfo ai = getPackageManager().getApplicationInfo(pkg, 0);
            String label = String.valueOf(getPackageManager().getApplicationLabel(ai));
            int reason = EssentialApps.reasonRes(this, pkg);
            return new AppItem(pkg, label, ai, reason != 0, reason, "", 0L);
        } catch (Exception e) {
            return new AppItem(pkg, AppInfoUtil.displayLabel(this, pkg),
                    new android.content.pm.ApplicationInfo(), false, 0, "", 0L);
        }
    }

    private String relTime(long ts) {
        if (ts <= 0) return "";
        long diff = Math.max(0L, System.currentTimeMillis() - ts);
        long mins = diff / 60_000L;
        if (mins < 1) return getString(R.string.just_now);
        if (mins < 60) return getString(R.string.minutes_ago, LocaleFormat.integer(this, mins));
        long hours = mins / 60L;
        if (hours < 24) return getString(R.string.hours_ago, LocaleFormat.integer(this, hours));
        return getString(R.string.days_ago, LocaleFormat.integer(this, hours / 24L));
    }

    private LinearLayout.LayoutParams cardLp() {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = dp(12);
        return lp;
    }

    private int dp(int v) { return ThemeTokens.dp(this, v); }
}
