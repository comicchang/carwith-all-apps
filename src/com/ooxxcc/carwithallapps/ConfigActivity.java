package com.ooxxcc.carwithallapps;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.LauncherActivityInfo;
import android.content.pm.LauncherApps;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.os.Build;
import android.os.Bundle;
import android.os.Process;
import android.os.UserHandle;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.CheckBox;
import android.widget.CompoundButton;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import com.ooxxcc.evaui.EvaTelemetryViews.MagiTriadView;
import com.ooxxcc.evaui.EvaTelemetryViews.SectorTableView;
import com.ooxxcc.evaui.EvaTelemetryViews.SegmentedMeterView;
import com.ooxxcc.evaui.EvaTelemetryViews.SevenSegmentView;
import com.ooxxcc.evaui.EvaUi;

import java.text.Collator;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * CarWithAllApps 配置界面：
 * - 深色卡片 UI + 实时搜索 + 状态筛选 + 真实应用图标 + 直白 3 步使用指引。
 * - 完整兼容既有持久化契约：SharedPreferences("config", MODE_PRIVATE) 中的
 *   master_enabled 与 enabled_apps（空集=全选，单元素 NONE_SENTINEL=全清）。
 */
public class ConfigActivity extends Activity {

    private static final String PREFS_NAME = "config";
    private static final String KEY_MASTER_ENABLED = "master_enabled";
    private static final String KEY_ENABLED_APPS = "enabled_apps";
    private static final String NONE_SENTINEL = AppFilterPolicy.NONE_SENTINEL;

    private EvaUi ui;
    private Switch masterSwitch;
    private TextView statusBadge;
    private TextView countSummary;
    private EditText searchInput;
    private TextView tabAll;
    private TextView tabChecked;
    private TextView tabUnchecked;
    private LinearLayout listContainer;
    private TextView emptyHint;
    private MagiTriadView mTriad;
    private SevenSegmentView mSegCount;
    private SegmentedMeterView mMeter;
    private SectorTableView mRules;

    private final List<AppRow> rows = new ArrayList<>();
    private int currentFilter = FILTER_ALL;
    private String currentQuery = "";
    private int defaultAllowCount = 0;
    private boolean batchUpdate;

    private static final class AppRow {
        final String label;
        final String labelLower;
        final String pkg;
        final String pkgLower;
        final View rowView;
        final CheckBox checkBox;

        AppRow(String label, String pkg, View rowView, CheckBox checkBox) {
            this.label = label;
            this.labelLower = label.toLowerCase(Locale.ROOT);
            this.pkg = pkg;
            this.pkgLower = pkg.toLowerCase(Locale.ROOT);
            this.rowView = rowView;
            this.checkBox = checkBox;
        }
    }

    private static final class AppEntry {
        final String label;
        final String pkg;
        final Drawable icon;

        AppEntry(String label, String pkg, Drawable icon) {
            this.label = label;
            this.pkg = pkg;
            this.icon = icon;
        }
    }

    private static final int FILTER_ALL = 0;
    private static final int FILTER_CHECKED = 1;
    private static final int FILTER_UNCHECKED = 2;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        ui = EvaUi.of(this);
        ui.applyWindow(this);
        setContentView(buildUi());
        loadConfig();
        attachListeners();
        refreshHeaderAndFilter();
    }

    private View buildUi() {
        LinearLayout outer = new LinearLayout(this);
        outer.setOrientation(LinearLayout.VERTICAL);
        outer.setBackgroundColor(ui.bg);
        outer.setFitsSystemWindows(true);
        outer.addView(ui.hazardBar(5));

        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setBackgroundColor(ui.bg);
        page.setPadding(dp(14), dp(12), dp(14), dp(28));
        ui.resetSectionCounter();

        LinearLayout telemetryRow = new LinearLayout(this);
        telemetryRow.setOrientation(LinearLayout.HORIZONTAL);
        telemetryRow.setGravity(Gravity.CENTER_VERTICAL);
        telemetryRow.addView(ui.mono("MAGI-05 // CARWITH.ALL", 10f, ui.accent, true),
                new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView themeBtn = ui.chip(EvaUi.themeModeLabel(this), ui.surface, ui.text, ui.borderBright);
        themeBtn.setOnClickListener(v -> {
            EvaUi.cycleThemeMode(this);
            recreate();
        });
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tlp.rightMargin = dp(6);
        telemetryRow.addView(themeBtn, tlp);

        TextView restartPill = ui.chip("REBOOT", ui.accentSoft, ui.accent, ui.accent);
        restartPill.setOnClickListener(v -> HyperUi.restartScopedApps(this, restartPill, this::persist, null));
        LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rlp.rightMargin = dp(6);
        telemetryRow.addView(restartPill, rlp);

        statusBadge = ui.chip("● ARMED", ui.greenSoft, ui.green, ui.green);
        telemetryRow.addView(statusBadge);
        page.addView(telemetryRow, lpMatchWrap(0, dp(10)));

        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        View rail = new View(this);
        rail.setBackgroundColor(ui.accent);
        LinearLayout.LayoutParams railLp = new LinearLayout.LayoutParams(dp(3), dp(36));
        railLp.rightMargin = dp(10);
        header.addView(rail, railLp);

        LinearLayout titleBox = new LinearLayout(this);
        titleBox.setOrientation(LinearLayout.VERTICAL);
        TextView title = makeText("CARWITH.UNLOCK", 23, ui.text, true);
        if (Build.VERSION.SDK_INT >= 21) title.setLetterSpacing(0.08f);
        TextView sub = ui.mono("NERV CARLINK BRIDGE // 解除车机白名单 · 自由选择投屏应用", 10f, ui.muted, false);
        sub.setPadding(0, dp(2), 0, 0);
        titleBox.addView(title);
        titleBox.addView(sub);
        header.addView(titleBox, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        page.addView(header, lpMatchWrap(0, dp(10)));

        LinearLayout ruleBar = new LinearLayout(this);
        ruleBar.setOrientation(LinearLayout.HORIZONTAL);
        View ruleA = new View(this);
        ruleA.setBackgroundColor(ui.accent);
        ruleBar.addView(ruleA, new LinearLayout.LayoutParams(dp(56), dp(2)));
        View ruleB = new View(this);
        ruleB.setBackgroundColor(ui.border);
        LinearLayout.LayoutParams rblp = new LinearLayout.LayoutParams(0, Math.max(1, dp(1)), 1f);
        rblp.gravity = Gravity.BOTTOM;
        ruleBar.addView(ruleB, rblp);
        page.addView(ruleBar, lpMatchWrap(0, dp(10)));

        // 卡片 1：3 步上手说明
        LinearLayout guideCard = ui.card(ui.accent);
        guideCard.setPadding(dp(14), dp(10), dp(12), dp(10));
        guideCard.addView(ui.mono("BRIEFING // QUICK START", 9.5f, ui.accent, true));
        TextView gBody = makeText(
                "3 步上手：1. Vector 勾选「智能出行 (com.miui.carlink)」  2. 勾选要投屏的应用（自动保存）  3. 点「REBOOT」重启 CarWith 生效。原生已支持与银行类 App 已自动隐藏。",
                11.5f, ui.muted, false);
        gBody.setPadding(0, dp(4), 0, 0);
        guideCard.addView(gBody);
        page.addView(guideCard, lpMatchWrap(0, dp(4)));

        // MAGI-05 遥测面板：三节点共识 / 解锁计数 / 覆盖比例 / 钩子状态表
        page.addView(ui.sectionHeader("解锁遥测", "MAGI-05.TELEMETRY"));
        LinearLayout teleCard = ui.card(ui.green);
        mTriad = ui.magiTriad(
                new String[]{"CARWITH", "WHITELIST", "LAUNCHER"},
                new int[]{MagiTriadView.STATE_OFFLINE, MagiTriadView.STATE_OFFLINE, MagiTriadView.STATE_OFFLINE},
                "OFF");
        teleCard.addView(mTriad, lpMatchWrap(0, dp(8)));

        LinearLayout countRow = new LinearLayout(this);
        countRow.setOrientation(LinearLayout.HORIZONTAL);
        countRow.setGravity(Gravity.CENTER_VERTICAL);
        countRow.setPadding(0, dp(6), 0, dp(4));
        countRow.addView(ui.mono("UNLOCKED APP COUNT // 已解锁应用", 9.5f, ui.muted, true),
                new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        mSegCount = ui.sevenSegment(3, "0");
        mSegCount.setColor(ui.green);
        countRow.addView(mSegCount, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        teleCard.addView(countRow);

        mMeter = ui.segmentedMeter(16, 0f, "WHITELIST COVERAGE // 白名单覆盖");
        teleCard.addView(mMeter, lpMatchWrap(0, dp(8)));

        mRules = ui.sectorTable("HOOK", "TARGET", "STATE");
        teleCard.addView(mRules, lpMatchWrap(0, dp(8)));
        page.addView(teleCard, lpMatchWrap(0, dp(4)));

        // 分组：投屏总控
        page.addView(ui.sectionHeader("投屏总控", "MASTER"));
        LinearLayout ctrlCard = makeCard();
        masterSwitch = new Switch(this);
        ctrlCard.addView(ui.switchRow("CAR", ui.accent,
                "启用全应用投屏解锁",
                "关闭后恢复 CarWith 原厂白名单（重启 CarWith 使内部缓存彻底还原）", masterSwitch), lpMatchWrap(0, dp(10)));

        LinearLayout batchRow = new LinearLayout(this);
        batchRow.setOrientation(LinearLayout.HORIZONTAL);
        TextView btnAll = ui.primaryButton("SELECT ALL // 全选");
        btnAll.setOnClickListener(v -> {
            setAllChecked(true);
            Toast.makeText(ConfigActivity.this, "已勾选全部可投屏应用", Toast.LENGTH_SHORT).show();
        });
        LinearLayout.LayoutParams lp1 = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        lp1.rightMargin = dp(6);
        batchRow.addView(btnAll, lp1);

        TextView btnNone = ui.secondaryButton("CLEAR ALL // 全清");
        btnNone.setOnClickListener(v -> {
            setAllChecked(false);
            Toast.makeText(ConfigActivity.this, "已取消全部额外应用", Toast.LENGTH_SHORT).show();
        });
        LinearLayout.LayoutParams lp2 = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        lp2.leftMargin = dp(6);
        batchRow.addView(btnNone, lp2);
        ctrlCard.addView(batchRow, lpMatchWrap(0, dp(8)));

        TextView btnRestartScope = ui.secondaryButton("REBOOT // 重启 CarWith");
        btnRestartScope.setOnClickListener(v -> HyperUi.restartScopedApps(
                ConfigActivity.this, btnRestartScope, this::persist, null));
        ctrlCard.addView(btnRestartScope);
        page.addView(ctrlCard, lpMatchWrap(0, dp(4)));

        // 分组：应用列表
        LinearLayout listSecRow = new LinearLayout(this);
        listSecRow.setOrientation(LinearLayout.HORIZONTAL);
        listSecRow.setGravity(Gravity.CENTER_VERTICAL);
        listSecRow.addView(ui.sectionHeader("应用选择", "ALLOWLIST"),
                new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        countSummary = ui.mono("", 10f, ui.muted, false);
        countSummary.setPadding(dp(6), dp(10), dp(2), dp(2));
        listSecRow.addView(countSummary);
        page.addView(listSecRow);

        LinearLayout listCard = makeCard();
        searchInput = new EditText(this);
        searchInput.setHint("> SEARCH // 搜索应用名称或包名…");
        searchInput.setHintTextColor(ui.muted);
        searchInput.setTextColor(ui.text);
        searchInput.setTextSize(12.5f);
        searchInput.setTypeface(Typeface.MONOSPACE);
        searchInput.setSingleLine(true);
        searchInput.setPadding(dp(12), dp(9), dp(12), dp(9));
        searchInput.setBackground(ui.chamfer(ui.surface, ui.border, 4));
        listCard.addView(searchInput, lpMatchWrap(0, dp(10)));

        LinearLayout filterRow = new LinearLayout(this);
        filterRow.setOrientation(LinearLayout.HORIZONTAL);
        tabAll = makeFilterChip("01 全部", FILTER_ALL);
        tabChecked = makeFilterChip("02 已允许", FILTER_CHECKED);
        tabUnchecked = makeFilterChip("03 已排除", FILTER_UNCHECKED);
        addChip(filterRow, tabAll, true);
        addChip(filterRow, tabChecked, true);
        addChip(filterRow, tabUnchecked, false);
        listCard.addView(filterRow, lpMatchWrap(0, dp(10)));

        listContainer = new LinearLayout(this);
        listContainer.setOrientation(LinearLayout.VERTICAL);

        List<AppEntry> entries = launcherApps();
        for (int i = 0; i < entries.size(); i++) {
            AppEntry entry = entries.get(i);
            AppRow appRow = buildAppRow(entry);
            rows.add(appRow);
            listContainer.addView(appRow.rowView);
        }
        listCard.addView(listContainer);

        emptyHint = ui.mono("NO MATCH // 没有匹配的应用", 12f, ui.muted, false);
        emptyHint.setGravity(Gravity.CENTER);
        emptyHint.setPadding(0, dp(16), 0, dp(8));
        emptyHint.setVisibility(View.GONE);
        listCard.addView(emptyHint);

        page.addView(listCard);

        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(ui.bg);
        scroll.addView(page);
        outer.addView(scroll, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        return outer;
    }

    private AppRow buildAppRow(AppEntry entry) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(10), dp(10), dp(10), dp(10));
        row.setBackground(rounded(ui.surface, 0, 12));
        LinearLayout.LayoutParams rlp = lpMatchWrap(0, dp(8));
        row.setLayoutParams(rlp);

        ImageView iconView = new ImageView(this);
        iconView.setScaleType(ImageView.ScaleType.FIT_CENTER);
        if (entry.icon != null) {
            iconView.setImageDrawable(entry.icon);
        }
        LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(dp(36), dp(36));
        ilp.rightMargin = dp(12);
        row.addView(iconView, ilp);

        LinearLayout texts = new LinearLayout(this);
        texts.setOrientation(LinearLayout.VERTICAL);
        texts.addView(makeText(entry.label, 15, ui.text, true));
        TextView pkgView = makeText(entry.pkg, 11, ui.muted, false);
        pkgView.setPadding(0, dp(2), 0, 0);
        texts.addView(pkgView);
        row.addView(texts, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        final CheckBox box = new CheckBox(this);
        row.addView(box);
        row.setOnClickListener(v -> box.setChecked(!box.isChecked()));

        return new AppRow(entry.label, entry.pkg, row, box);
    }

    private TextView makeFilterChip(String label, final int filterMode) {
        TextView tv = makeText(label, 12, ui.text, true);
        tv.setGravity(Gravity.CENTER);
        tv.setPadding(dp(12), dp(7), dp(12), dp(7));
        tv.setOnClickListener(v -> {
            currentFilter = filterMode;
            refreshHeaderAndFilter();
        });
        return tv;
    }

    private void addChip(LinearLayout parent, TextView chip, boolean rightGap) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        if (rightGap) lp.rightMargin = dp(8);
        parent.addView(chip, lp);
    }

    private void attachListeners() {
        CompoundButton.OnCheckedChangeListener persistOnChange =
                new CompoundButton.OnCheckedChangeListener() {
                    @Override
                    public void onCheckedChanged(CompoundButton buttonView, boolean isChecked) {
                        if (!batchUpdate) {
                            persist();
                            refreshHeaderAndFilter();
                        }
                    }
                };
        masterSwitch.setOnCheckedChangeListener(persistOnChange);
        for (AppRow row : rows) {
            row.checkBox.setOnCheckedChangeListener(persistOnChange);
        }
        searchInput.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
                currentQuery = s == null ? "" : s.toString().trim().toLowerCase(Locale.ROOT);
                refreshHeaderAndFilter();
            }

            @Override
            public void afterTextChanged(Editable s) {
            }
        });
    }

    private void refreshHeaderAndFilter() {
        boolean masterOn = masterSwitch.isChecked();
        statusBadge.setText(masterOn ? "● ARMED" : "○ PAUSED");
        statusBadge.setTextColor(masterOn ? ui.green : ui.muted);
        statusBadge.setBackground(ui.chamfer(masterOn ? ui.greenSoft : ui.surface, masterOn ? ui.green : ui.border, 4));

        updateChipStyle(tabAll, currentFilter == FILTER_ALL);
        updateChipStyle(tabChecked, currentFilter == FILTER_CHECKED);
        updateChipStyle(tabUnchecked, currentFilter == FILTER_UNCHECKED);

        int checkedCount = 0;
        int visibleCount = 0;
        for (AppRow row : rows) {
            boolean checked = row.checkBox.isChecked();
            if (checked) checkedCount++;
            boolean matchFilter = (currentFilter == FILTER_ALL)
                    || (currentFilter == FILTER_CHECKED && checked)
                    || (currentFilter == FILTER_UNCHECKED && !checked);
            boolean matchQuery = currentQuery.isEmpty()
                    || row.labelLower.contains(currentQuery)
                    || row.pkgLower.contains(currentQuery);
            boolean show = matchFilter && matchQuery;
            row.rowView.setVisibility(show ? View.VISIBLE : View.GONE);
            if (show) visibleCount++;
        }

        String snapNote = defaultAllowCount > 0 ? (" · 已隐藏原厂 " + defaultAllowCount + " 个") : "";
        countSummary.setText("已勾选 " + checkedCount + " / " + rows.size() + snapNote);
        emptyHint.setVisibility(visibleCount == 0 ? View.VISIBLE : View.GONE);
        refreshTelemetry(checkedCount);
    }

    private void refreshTelemetry(int checkedCount) {
        if (mTriad == null) return;
        boolean masterOn = masterSwitch.isChecked();
        int total = rows.size();
        mTriad.setNode(0, "CARWITH", masterOn
                ? MagiTriadView.STATE_ONLINE : MagiTriadView.STATE_OFFLINE);
        mTriad.setNode(1, "WHITELIST", total > 0
                ? MagiTriadView.STATE_ONLINE : MagiTriadView.STATE_DEGRADED);
        mTriad.setNode(2, "LAUNCHER", checkedCount > 0
                ? MagiTriadView.STATE_ONLINE : MagiTriadView.STATE_DEGRADED);
        mTriad.setConsensus(masterOn ? "ONLINE" : "PAUSED");
        String cnt = checkedCount < 1000 ? String.valueOf(checkedCount) : "999";
        mSegCount.setValue(cnt);
        float ratio = total > 0 ? checkedCount / (float) total : 0f;
        mMeter.setRatio(ratio);
        mRules.clearRows();
        mRules.addRow(masterOn ? ui.green : ui.red,
                "master.gate", "carlink", masterOn ? "UNLOCK" : "STOCK");
        mRules.addRow(total > 0 ? ui.green : ui.yellow,
                "allowlist", "scope", total > 0 ? "ACTIVE" : "EMPTY");
        mRules.addRow(checkedCount > 0 ? ui.green : ui.muted,
                "launcher.adapter", "ui", checkedCount > 0 ? "EXPOSE" : "IDLE");
        mRules.addRow(defaultAllowCount > 0 ? ui.green : ui.muted,
                "bank.filter", "policy", defaultAllowCount > 0 ? "HIDE" : "OFF");
    }

    private void updateChipStyle(TextView chip, boolean active) {
        chip.setBackground(ui.chamfer(active ? ui.accent : ui.surface, active ? ui.accent : ui.border, 4));
        chip.setTextColor(active ? ui.textOnAccent : ui.muted);
    }

    private void loadConfig() {
        SharedPreferences prefs = getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        masterSwitch.setChecked(prefs.getBoolean(KEY_MASTER_ENABLED, true));
        Set<String> enabled = prefs.getStringSet(KEY_ENABLED_APPS, null);
        if (enabled == null || enabled.isEmpty()) {
            for (AppRow row : rows) {
                row.checkBox.setChecked(true);
            }
            return;
        }
        if (enabled.size() == 1 && enabled.contains(NONE_SENTINEL)) {
            return;
        }
        for (AppRow row : rows) {
            row.checkBox.setChecked(enabled.contains(row.pkg));
        }
    }

    private List<AppEntry> launcherApps() {
        PackageManager pm = getPackageManager();
        Map<String, AppEntry> byPkg = new LinkedHashMap<>();

        boolean launcherOk = false;
        Set<String> launcherVisible = new HashSet<>();
        try {
            LauncherApps la = (LauncherApps) getSystemService(Context.LAUNCHER_APPS_SERVICE);
            List<LauncherActivityInfo> infos = la.getActivityList(null,
                    UserHandle.getUserHandleForUid(Process.myUid()));
            if (infos != null && !infos.isEmpty()) {
                for (LauncherActivityInfo info : infos) {
                    if (info == null || info.getComponentName() == null) continue;
                    String pkg = info.getComponentName().getPackageName();
                    if (pkg == null || !launcherVisible.add(pkg)) continue;
                    CharSequence label = info.getLabel();
                    Drawable icon = null;
                    try {
                        icon = info.getIcon(0);
                    } catch (Throwable ignored) {
                    }
                    byPkg.put(pkg, new AppEntry(label != null ? label.toString() : pkg, pkg, icon));
                }
                launcherOk = true;
            }
        } catch (Throwable t) {
            byPkg.clear();
            launcherVisible.clear();
        }

        for (String category : new String[]{Intent.CATEGORY_LAUNCHER, Intent.CATEGORY_LEANBACK_LAUNCHER}) {
            try {
                Intent intent = new Intent(Intent.ACTION_MAIN);
                intent.addCategory(category);
                List<ResolveInfo> resolved = pm.queryIntentActivities(intent, 0);
                if (resolved != null) {
                    for (ResolveInfo ri : resolved) {
                        if (ri.activityInfo == null || ri.activityInfo.packageName == null) continue;
                        String pkg = ri.activityInfo.packageName;
                        if (byPkg.containsKey(pkg)) continue;
                        if (launcherOk && Intent.CATEGORY_LAUNCHER.equals(category) && !launcherVisible.contains(pkg)) continue;
                        CharSequence label = ri.loadLabel(pm);
                        Drawable icon = null;
                        try {
                            icon = ri.loadIcon(pm);
                        } catch (Throwable ignored) {
                        }
                        byPkg.put(pkg, new AppEntry(label != null ? label.toString() : pkg, pkg, icon));
                    }
                }
            } catch (Throwable ignored) {
            }
        }

        Set<String> defaultAllowed = readDefaultAllowSnapshot();
        defaultAllowCount = defaultAllowed.size();
        List<AppEntry> entries = new ArrayList<>(byPkg.size());
        for (AppEntry e : byPkg.values()) {
            if (defaultAllowed.contains(e.pkg)) continue;
            if (isFinanceApp(e.pkg, e.label)) continue;
            entries.add(e);
        }
        final Collator collator = Collator.getInstance();
        Collections.sort(entries, new Comparator<AppEntry>() {
            @Override
            public int compare(AppEntry a, AppEntry b) {
                int byLabel = collator.compare(a.label, b.label);
                return byLabel != 0 ? byLabel : a.pkg.compareTo(b.pkg);
            }
        });
        return entries;
    }

    private Set<String> readDefaultAllowSnapshot() {
        try {
            SharedPreferences prefs = getSharedPreferences(
                    DefaultAllowProvider.SNAPSHOT_PREFS, Context.MODE_PRIVATE);
            Set<String> snapshot = prefs.getStringSet(
                    DefaultAllowProvider.SNAPSHOT_KEY, null);
            if (snapshot == null || snapshot.isEmpty()) {
                return Collections.emptySet();
            }
            return new HashSet<>(snapshot);
        } catch (Throwable t) {
            return Collections.emptySet();
        }
    }

    private static boolean isFinanceApp(String pkg, String label) {
        return AppFilterPolicy.isFinanceApp(pkg, label);
    }

    private void setAllChecked(boolean checked) {
        batchUpdate = true;
        try {
            for (AppRow row : rows) {
                row.checkBox.setChecked(checked);
            }
        } finally {
            batchUpdate = false;
        }
        persist();
        refreshHeaderAndFilter();
    }

    private void persist() {
        Set<String> checked = new HashSet<>();
        boolean anyUnchecked = false;
        for (AppRow row : rows) {
            if (row.checkBox.isChecked()) {
                checked.add(row.pkg);
            } else {
                anyUnchecked = true;
            }
        }
        Set<String> encoded = AppFilterPolicy.encodeEnabledApps(checked, anyUnchecked);
        boolean ok = getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit()
                .putBoolean(KEY_MASTER_ENABLED, masterSwitch.isChecked())
                .putStringSet(KEY_ENABLED_APPS, encoded)
                .commit();
        if (!ok) {
            Toast.makeText(this, "保存配置失败，请重试", Toast.LENGTH_SHORT).show();
        }
    }

    private LinearLayout makeCard() {
        LinearLayout card = ui.card();
        card.setPadding(dp(16), dp(14), dp(16), dp(14));
        return card;
    }

    private TextView makeText(String text, float sp, int color, boolean bold) {
        return ui.text(text, sp, color, bold);
    }

    private Drawable rounded(int fill, int stroke, int radiusDp) {
        return ui.rounded(fill, stroke, radiusDp);
    }

    private LinearLayout.LayoutParams lpMatchWrap(int top, int bottom) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.topMargin = top;
        lp.bottomMargin = bottom;
        return lp;
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}
