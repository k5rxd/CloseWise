package com.kgr.killapps;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.graphics.Color;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/** Multi-select app picker for Protected and Custom lists in KillApps Ultra 2.0 MIX style. */
public class PickerActivity extends Activity {
    public static final String EXTRA_MODE = "mode"; // "exceptions" | "custom"
    public static final String EXTRA_PRESELECTED = "preselected";
    public static final String EXTRA_RESULT = "selected";

    private ThemeTokens t;
    private final Set<String> checked = new LinkedHashSet<>();
    private Map<String, Integer> suggestions;
    private final List<Object> rows = new ArrayList<>();
    private PickerAdapter adapter;
    private Button saveBtn;
    private String query = "";
    private boolean exceptionsMode;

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

        exceptionsMode = "exceptions".equals(getIntent().getStringExtra(EXTRA_MODE));
        suggestions = EssentialApps.suggestedProtection(this);
        String[] pre = getIntent().getStringArrayExtra(EXTRA_PRESELECTED);
        if (pre != null) {
            for (String s : pre) if (s != null && !s.isEmpty()) checked.add(s);
        }
        if (checked.isEmpty() && exceptionsMode && !Prefs.pickerSuggestedDone()) {
            checked.addAll(suggestions.keySet());
        }

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackground(t.backgroundDrawable());

        // Header
        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setPadding(ThemeTokens.dp(this, 16), ThemeTokens.dp(this, 8),
                ThemeTokens.dp(this, 16), ThemeTokens.dp(this, 8));
        ImageButton back = UiKit.iconButton(this, t, R.drawable.ic_back, t.textPrimary,
                R.string.cancel, v -> finish());
        header.addView(back, new LinearLayout.LayoutParams(ThemeTokens.dp(this, 48), ThemeTokens.dp(this, 48)));

        TextView title = new TextView(this);
        title.setText(exceptionsMode ? R.string.picker_title_exceptions : R.string.picker_title_custom);
        ThemeTokens.styleText(this, title, 19, t.textPrimary, true);
        title.setPadding(ThemeTokens.dp(this, 12), 0, 0, 0);
        header.addView(title, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        root.addView(header);

        // Search input
        EditText search = new EditText(this);
        search.setHint(R.string.search_hint);
        search.setHintTextColor(t.textMuted);
        ThemeTokens.styleText(this, search, 15, t.textPrimary, false);
        search.setSingleLine(true);
        search.setBackground(t.panelDrawable(this, 16));
        search.setPadding(ThemeTokens.dp(this, 14), ThemeTokens.dp(this, 12),
                ThemeTokens.dp(this, 14), ThemeTokens.dp(this, 12));
        search.setMinimumHeight(ThemeTokens.dp(this, 48));
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        slp.setMargins(ThemeTokens.dp(this, 16), 0, ThemeTokens.dp(this, 16), ThemeTokens.dp(this, 10));
        root.addView(search, slp);

        // Quick action chips
        LinearLayout quick = new LinearLayout(this);
        quick.setOrientation(LinearLayout.HORIZONTAL);
        quick.setPadding(ThemeTokens.dp(this, 16), 0, ThemeTokens.dp(this, 16), ThemeTokens.dp(this, 10));
        Button bNotStopped = chipBtn(R.string.picker_select_launched, v -> {
            AppScanner.Result r = AppScanner.cached();
            if (r != null) {
                for (AppItem it : r.all) {
                    if (it.isLaunched() && !it.pkg.equals(getPackageName())) checked.add(it.pkg);
                }
            }
            updateSaveLabel();
            adapter.notifyDataSetChanged();
        });
        Button bAll = chipBtn(R.string.picker_all, v -> {
            AppScanner.Result r = AppScanner.cached();
            if (r != null) {
                for (AppItem it : r.all) {
                    if (!it.pkg.equals(getPackageName())) checked.add(it.pkg);
                }
            }
            updateSaveLabel();
            adapter.notifyDataSetChanged();
        });
        Button bNone = chipBtn(R.string.picker_none, v -> {
            checked.clear();
            updateSaveLabel();
            adapter.notifyDataSetChanged();
        });
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(0, ThemeTokens.dp(this, 48), 1f);
        clp.setMarginEnd(ThemeTokens.dp(this, 8));
        quick.addView(bNotStopped, clp);
        quick.addView(bAll, clp);
        quick.addView(bNone, new LinearLayout.LayoutParams(0, ThemeTokens.dp(this, 48), 1f));
        root.addView(quick);

        // Rounded list panel
        LinearLayout listPanel = new LinearLayout(this);
        listPanel.setOrientation(LinearLayout.VERTICAL);
        listPanel.setBackground(t.panelDrawable(this, 24));
        ListView list = new ListView(this);
        list.setDivider(null);
        list.setDividerHeight(0);
        list.setClipToPadding(false);
        list.setPadding(0, ThemeTokens.dp(this, 8), 0, ThemeTokens.dp(this, 8));
        adapter = new PickerAdapter();
        list.setAdapter(adapter);
        listPanel.addView(list, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        LinearLayout.LayoutParams lpPanel = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f);
        lpPanel.setMargins(ThemeTokens.dp(this, 16), 0, ThemeTokens.dp(this, 16), ThemeTokens.dp(this, 12));
        root.addView(listPanel, lpPanel);

        // Bottom save CTA
        saveBtn = new Button(this);
        ThemeTokens.styleText(this, saveBtn, 16, Color.WHITE, true);
        saveBtn.setBackground(t.primaryCtaDrawable(this, true, false));
        saveBtn.setStateListAnimator(null);
        saveBtn.setOnClickListener(v -> {
            if (exceptionsMode) Prefs.setPickerSuggestedDone();
            Intent out = new Intent();
            out.putStringArrayListExtra(EXTRA_RESULT, new ArrayList<>(checked));
            setResult(RESULT_OK, out);
            finish();
        });
        LinearLayout.LayoutParams saveLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ThemeTokens.dp(this, 56));
        saveLp.setMargins(ThemeTokens.dp(this, 16), 0, ThemeTokens.dp(this, 16), ThemeTokens.dp(this, 12));
        root.addView(saveBtn, saveLp);

        setContentView(root);
        UltraApp.padForSystemBars(root, 0, 0, 0);
        updateSaveLabel();

        search.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
            @Override public void onTextChanged(CharSequence s, int a, int b, int c) {
                query = s == null ? "" : s.toString().trim().toLowerCase(Locale.ROOT);
                rebuild();
            }
            @Override public void afterTextChanged(Editable s) {}
        });

        if (AppScanner.cached() == null) {
            AppScanner.scanAsync(this, r -> rebuild());
        } else {
            rebuild();
        }
    }

    private Button chipBtn(int labelRes, View.OnClickListener click) {
        Button b = new Button(this);
        b.setText(labelRes);
        ThemeTokens.styleText(this, b, 13, t.textPrimary, true);
        b.setBackground(t.rippleRounded(this, t.surface, t.surfaceStroke, 16));
        b.setStateListAnimator(null);
        b.setOnClickListener(click);
        return b;
    }

    private void updateSaveLabel() {
        if (saveBtn != null) {
            saveBtn.setText(getString(R.string.picker_save, LocaleFormat.integer(this, checked.size())));
        }
    }

    private void rebuild() {
        rows.clear();
        AppScanner.Result r = AppScanner.cached();
        if (r == null) {
            adapter.notifyDataSetChanged();
            return;
        }
        String self = getPackageName();
        for (int pass = 0; pass < 2; pass++) {
            boolean wantSystem = pass == 1;
            boolean headerAdded = false;
            for (AppItem it : r.all) {
                if (it.pkg.equals(self)) continue;
                if (it.system != wantSystem) continue;
                if (!query.isEmpty()
                        && !it.label.toLowerCase(Locale.ROOT).contains(query)
                        && !it.pkg.toLowerCase(Locale.ROOT).contains(query)) continue;
                if (!headerAdded) {
                    rows.add(getString(wantSystem ? R.string.system_apps : R.string.user_apps));
                    headerAdded = true;
                }
                rows.add(it);
            }
        }
        adapter.notifyDataSetChanged();
    }

    private final class PickerAdapter extends BaseAdapter {
        @Override public int getCount() { return rows.size(); }
        @Override public Object getItem(int i) { return rows.get(i); }
        @Override public long getItemId(int i) { return i; }
        @Override public boolean isEnabled(int i) { return rows.get(i) instanceof AppItem; }
        @Override public boolean areAllItemsEnabled() { return false; }

        @Override
        public View getView(int pos, View convert, ViewGroup parent) {
            Object o = rows.get(pos);
            if (o instanceof String) {
                TextView hdr = new TextView(PickerActivity.this);
                hdr.setText((String) o);
                ThemeTokens.styleText(PickerActivity.this, hdr, 13, t.accent, true);
                hdr.setPadding(ThemeTokens.dp(PickerActivity.this, 16), ThemeTokens.dp(PickerActivity.this, 14),
                        ThemeTokens.dp(PickerActivity.this, 16), ThemeTokens.dp(PickerActivity.this, 6));
                return hdr;
            }
            AppItem it = (AppItem) o;
            LinearLayout row = new LinearLayout(PickerActivity.this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setMinimumHeight(ThemeTokens.dp(PickerActivity.this, 60));
            row.setPadding(ThemeTokens.dp(PickerActivity.this, 14), ThemeTokens.dp(PickerActivity.this, 8),
                    ThemeTokens.dp(PickerActivity.this, 14), ThemeTokens.dp(PickerActivity.this, 8));
            row.setBackground(t.rippleRounded(PickerActivity.this, Color.TRANSPARENT, 0, 12));

            ImageView icon = new ImageView(PickerActivity.this);
            icon.setImageDrawable(it.icon(PickerActivity.this));
            LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(
                    ThemeTokens.dp(PickerActivity.this, 42), ThemeTokens.dp(PickerActivity.this, 42));
            ilp.setMarginEnd(ThemeTokens.dp(PickerActivity.this, 12));
            row.addView(icon, ilp);

            LinearLayout texts = new LinearLayout(PickerActivity.this);
            texts.setOrientation(LinearLayout.VERTICAL);
            TextView name = new TextView(PickerActivity.this);
            name.setText(it.label);
            ThemeTokens.styleText(PickerActivity.this, name, 15, t.textPrimary, true);
            name.setMaxLines(1);
            texts.addView(name);

            String subStr = "";
            Integer suggestRes = exceptionsMode ? suggestions.get(it.pkg) : null;
            if (suggestRes != null && suggestRes != 0) {
                subStr = getString(suggestRes);
            } else if (it.essentialReasonRes != 0) {
                subStr = getString(it.essentialReasonRes);
            } else {
                subStr = getString(it.isLaunched() ? R.string.sheet_not_stopped : R.string.sheet_stopped);
            }
            TextView sub = new TextView(PickerActivity.this);
            sub.setText(subStr);
            ThemeTokens.styleText(PickerActivity.this, sub, 12,
                    suggestRes != null ? t.successText : t.textMuted, suggestRes != null);
            sub.setMaxLines(2);
            texts.addView(sub);
            row.addView(texts, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

            CheckBox cb = new CheckBox(PickerActivity.this);
            cb.setChecked(checked.contains(it.pkg));
            cb.setFocusable(false);
            cb.setClickable(false);
            row.addView(cb);

            row.setOnClickListener(v -> {
                if (checked.contains(it.pkg)) checked.remove(it.pkg);
                else checked.add(it.pkg);
                cb.setChecked(checked.contains(it.pkg));
                updateSaveLabel();
            });
            return row;
        }
    }
}
