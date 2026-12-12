package com.carwith.allapps;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.LauncherActivityInfo;
import android.content.pm.LauncherApps;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.os.Process;
import android.os.UserHandle;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.Window;
import android.view.WindowManager;
import android.widget.CheckBox;
import android.widget.CompoundButton;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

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
    private static final String NONE_SENTINEL = "com.carwith.allapps.none";

    private HyperUi ui;
    private Switch masterSwitch;
    private TextView statusBadge;
    private TextView countSummary;
    private EditText searchInput;
    private TextView tabAll;
    private TextView tabChecked;
    private TextView tabUnchecked;
    private LinearLayout listContainer;
    private TextView emptyHint;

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

    // 银行/金融类应用默认隐藏，防止误投屏到车机
    private static final String[] FINANCE_KEYWORDS = {
            "bank", "icbc", "abc", "cmb", "boc", "cib", "ceb", "psbc", "unionpay",
            "pay", "finance", "wemoney", "zhongan", "airstar", "hsbc", "livibank",
            "jrapp", "alipay", "mipay", "longbridge", "钱包", "证券", "长桥", "银行",
    };
    private static final String[] FINANCE_PACKAGES = {
            "cmb.pb",
            "com.android.bankabc",
            "com.icbc",
            "com.icbc.elife",
            "com.icbc.icbcasia",
            "com.chinamworld.bocmbci",
            "com.cib.cibmb",
            "com.cgbchina.xpt",
            "com.cs_credit_bank",
            "com.ecitic.bank.mobile",
            "com.webank.wemoney",
            "com.zhongan.ibank",
            "com.airstarbank.mobilebanking",
            "hk.com.hsbc.hsbchkmobilebanking",
            "com.livibank.hk",
            "com.unionpay",
            "com.mipay.wallet",
            "hk.alipay.wallet",
            "com.eg.android.AlipayGphone",
            "com.umetrip.android.msky.app",
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        ui = HyperUi.of(this);
        ui.applyWindow(this);
        setContentView(buildUi());
        loadConfig();
        attachListeners();
        refreshHeaderAndFilter();
    }

    private View buildUi() {
        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setBackgroundColor(ui.bg);
        page.setPadding(dp(16), dp(20), dp(16), dp(28));

        // HyperOS 大标题 + 主题切换 + 状态胶囊
        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);

        LinearLayout titleBox = new LinearLayout(this);
        titleBox.setOrientation(LinearLayout.VERTICAL);
        TextView title = makeText("CarWith 投屏解锁", 26, ui.text, true);
        TextView sub = makeText("解除 CarWith 应用白名单，自由挑选车机可用 App", 12, ui.muted, false);
        sub.setPadding(0, dp(3), 0, 0);
        titleBox.addView(title);
        titleBox.addView(sub);
        header.addView(titleBox, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        TextView themeBtn = ui.pill("主题：" + HyperUi.themeModeLabel(this), ui.surface, ui.text);
        themeBtn.setOnClickListener(v -> {
            HyperUi.cycleThemeMode(this);
            recreate();
        });
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        tlp.rightMargin = dp(6);
        header.addView(themeBtn, tlp);

        TextView restartPill = ui.pill("重启", ui.accentSoft, ui.accent);
        restartPill.setOnClickListener(v -> HyperUi.restartScopedApps(this, restartPill, this::persist, null));
        LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        rlp.rightMargin = dp(6);
        header.addView(restartPill, rlp);

        statusBadge = ui.pill("已开启", ui.green, Color.WHITE);
        header.addView(statusBadge);
        page.addView(header, lpMatchWrap(0, dp(12)));

        // 卡片 1：3 步上手说明
        LinearLayout guideCard = makeCard();
        guideCard.addView(makeText(
                "3 步上手：1. Vector 勾选「智能出行 (com.miui.carlink)」  2. 勾选要投屏的应用（自动保存）  3. 重启 CarWith 生效。原生已支持与银行类 App 已自动隐藏。",
                12, ui.muted, false));
        page.addView(guideCard, lpMatchWrap(0, dp(4)));

        // 分组：投屏总控
        page.addView(ui.sectionHeader("投屏总控"));
        LinearLayout ctrlCard = makeCard();
        masterSwitch = new Switch(this);
        ctrlCard.addView(ui.switchRow("🚗", ui.accent,
                "启用全应用投屏解锁",
                "关闭后立刻恢复 CarWith 原厂白名单", masterSwitch), lpMatchWrap(0, dp(10)));

        LinearLayout batchRow = new LinearLayout(this);
        batchRow.setOrientation(LinearLayout.HORIZONTAL);
        TextView btnAll = ui.primaryButton("全部勾选");
        btnAll.setOnClickListener(v -> {
            setAllChecked(true);
            Toast.makeText(ConfigActivity.this, "已勾选全部可投屏应用", Toast.LENGTH_SHORT).show();
        });
        LinearLayout.LayoutParams lp1 = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        lp1.rightMargin = dp(8);
        batchRow.addView(btnAll, lp1);

        TextView btnNone = ui.secondaryButton("全部取消");
        btnNone.setOnClickListener(v -> {
            setAllChecked(false);
            Toast.makeText(ConfigActivity.this, "已取消全部额外应用", Toast.LENGTH_SHORT).show();
        });
        LinearLayout.LayoutParams lp2 = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        lp2.leftMargin = dp(8);
        batchRow.addView(btnNone, lp2);
        ctrlCard.addView(batchRow, lpMatchWrap(0, dp(8)));

        TextView btnRestartScope = ui.secondaryButton("重启作用域应用（CarWith）");
        btnRestartScope.setOnClickListener(v -> HyperUi.restartScopedApps(
                ConfigActivity.this, btnRestartScope, this::persist, null));
        ctrlCard.addView(btnRestartScope);
        page.addView(ctrlCard, lpMatchWrap(0, dp(4)));

        // 分组：应用列表
        LinearLayout listSecRow = new LinearLayout(this);
        listSecRow.setOrientation(LinearLayout.HORIZONTAL);
        listSecRow.setGravity(Gravity.CENTER_VERTICAL);
        listSecRow.addView(ui.sectionHeader("应用选择"),
                new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        countSummary = makeText("", 11, ui.muted, false);
        countSummary.setPadding(0, dp(10), dp(12), dp(2));
        listSecRow.addView(countSummary);
        page.addView(listSecRow);

        LinearLayout listCard = makeCard();
        searchInput = new EditText(this);
        searchInput.setHint("搜索应用名称或包名…");
        searchInput.setHintTextColor(ui.muted);
        searchInput.setTextColor(ui.text);
        searchInput.setTextSize(14);
        searchInput.setSingleLine(true);
        searchInput.setPadding(dp(12), dp(10), dp(12), dp(10));
        searchInput.setBackground(rounded(ui.surface, 0, 12));
        listCard.addView(searchInput, lpMatchWrap(0, dp(10)));

        LinearLayout filterRow = new LinearLayout(this);
        filterRow.setOrientation(LinearLayout.HORIZONTAL);
        tabAll = makeFilterChip("全部", FILTER_ALL);
        tabChecked = makeFilterChip("已允许", FILTER_CHECKED);
        tabUnchecked = makeFilterChip("已排除", FILTER_UNCHECKED);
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

        emptyHint = makeText("没有匹配的应用", 13, ui.muted, false);
        emptyHint.setGravity(Gravity.CENTER);
        emptyHint.setPadding(0, dp(16), 0, dp(8));
        emptyHint.setVisibility(View.GONE);
        listCard.addView(emptyHint);

        page.addView(listCard);

        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(ui.bg);
        scroll.addView(page);
        return scroll;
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
        statusBadge.setText(masterOn ? "已开启" : "已暂停");
        statusBadge.setBackground(rounded(masterOn ? ui.green : ui.muted, 0, 999));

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
    }

    private void updateChipStyle(TextView chip, boolean active) {
        chip.setBackground(rounded(active ? ui.accent : ui.surface, 0, 999));
        chip.setTextColor(active ? Color.WHITE : ui.muted);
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

        try {
            Intent intent = new Intent(Intent.ACTION_MAIN);
            intent.addCategory(Intent.CATEGORY_LAUNCHER);
            List<ResolveInfo> resolved = pm.queryIntentActivities(intent, 0);
            if (resolved != null) {
                for (ResolveInfo ri : resolved) {
                    if (ri.activityInfo == null || ri.activityInfo.packageName == null) continue;
                    String pkg = ri.activityInfo.packageName;
                    if (byPkg.containsKey(pkg)) continue;
                    if (launcherOk && !launcherVisible.contains(pkg)) continue;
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
        String p = pkg == null ? "" : pkg.toLowerCase(Locale.ROOT);
        String l = label == null ? "" : label.toLowerCase(Locale.ROOT);
        for (String known : FINANCE_PACKAGES) {
            if (p.equals(known)) return true;
        }
        for (String keyword : FINANCE_KEYWORDS) {
            if (p.contains(keyword) || l.contains(keyword)) return true;
        }
        return false;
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
        Set<String> enabled = new HashSet<>();
        boolean anyUnchecked = false;
        for (AppRow row : rows) {
            if (row.checkBox.isChecked()) {
                enabled.add(row.pkg);
            } else {
                anyUnchecked = true;
            }
        }
        if (enabled.isEmpty()) {
            enabled.add(NONE_SENTINEL);
        } else if (!anyUnchecked) {
            enabled.clear();
        }
        getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit()
                .putBoolean(KEY_MASTER_ENABLED, masterSwitch.isChecked())
                .putStringSet(KEY_ENABLED_APPS, enabled)
                .commit();
    }

    private LinearLayout makeCard() {
        LinearLayout card = ui.card();
        card.setPadding(dp(16), dp(14), dp(16), dp(14));
        return card;
    }

    private TextView makeText(String text, float sp, int color, boolean bold) {
        return ui.text(text, sp, color, bold);
    }

    private GradientDrawable rounded(int fill, int stroke, int radiusDp) {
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
