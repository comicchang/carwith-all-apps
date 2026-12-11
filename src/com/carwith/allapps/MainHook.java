package com.carwith.allapps;

import android.app.Application;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.os.Bundle;

import de.robv.android.xposed.IXposedHookLoadPackage;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;
import de.robv.android.xposed.XSharedPreferences;
import de.robv.android.xposed.callbacks.XC_LoadPackage;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

/**
 * Removes the CarWith (com.miui.carlink) cast-app whitelist.
 *
 * Whitelist architecture of CarWith 4.0.20-20260923 (full analysis with
 * file:line evidence: docs/carwith-whitelist-analysis.md):
 *   com.carwith.common.utils.d0 (CarThirdAppsMgr) owns the app whitelist;
 *   d0.P() returns the effective list (CloudControlBean.appWhiteList if the cloud
 *   pushed one, otherwise the hardcoded Constants arrays), d0.Q(workMode) returns
 *   the per-work-mode view of it. Every support check
 *   (q/k0/e0 -> "isSupportTheApp"/"isAvailableTheApp"), the phone-side app list
 *   ("getAllAvailableApp") and the list sent to the head unit
 *   (ControlChannel.sendAppList -> UCarProto.GetAppListResponse) derive from
 *   P()/Q().
 *
 * Strategy: keep the original entries (their appMode/castType metadata drives
 * specialized behaviour for known apps) and append one synthetic AppWhiteItem per
 * installed launcher app, configured like CarWith's own generic "window cast"
 * whitelist entries (applicationType=other, castType=2, appMode=7, versionCode=0):
 *   - castType=2 passes d0.k0()'s castType gate;
 *   - appMode=7 takes the d0.e0() shortcut (no UCAR-SDK intent check) and makes
 *     d0.f0()/n.f() accept the app without com.ucar.intent.action.UCAR integration;
 *   - versionCode=0 passes the minimum-version check d0.n();
 *   - appId 2000+index (index over package names sorted ascending) keeps the car
 *     protocol's appId<->package mapping deterministic.
 * d0.v0(List)'s argument is merged as well, so the per-work-mode tables see the
 * synthetic entries even before any cloud update. Cloud blacklists (app versions,
 * car-model blocks) are neutralized, and o1.j.a(String) returns true to lift the
 * 16-package fullscreen window-cast gate.
 */
public class MainHook implements IXposedHookLoadPackage {

    private static final String TAG = "CarWithAllApps";
    private static final String TARGET_PKG = "com.miui.carlink";

    // Obfuscated names as shipped in CarWith 4.0.20-20260923 (versionCode 104000020).
    private static final String CLS_MGR = "com.carwith.common.utils.d0";
    private static final String CLS_ITEM = "com.carwith.common.bean.AppWhiteItem";
    private static final String CLS_CLOUD = "com.carwith.common.bean.CloudControlBean";
    private static final String CLS_REFLECTOR = "com.carwith.common.utils.a2";

    private static final long SYNTHETIC_TTL_MS = 15_000L;
    private static final int SYNTHETIC_APP_ID_BASE = 2000;

    // Settings UI contract (ConfigActivity writes com.carwith.allapps/config
    // via MODE_PRIVATE; read back cross-process through XSharedPreferences,
    // falling back to DefaultAllowProvider.call("get_config") when xsp only
    // yields unreadable defaults):
    //   master_enabled=false      -> skip all synthetic entries (original
    //                                whitelist);
    //   enabled_apps non-empty    -> only those packages get synthetic entries
    //                                (the UI's checked set);
    //   enabled_apps = {sentinel} -> nothing synthetic (UI "everything
    //                                unchecked"; sentinel com.carwith.allapps.none);
    //   empty/missing set         -> all enabled (UI default: everything checked).
    private static final String CONFIG_PKG = "com.carwith.allapps";
    private static final String CONFIG_FILE = "config";
    private static final String KEY_MASTER_ENABLED = "master_enabled";
    private static final String KEY_ENABLED_APPS = "enabled_apps";
    /** enabled_apps sentinel: one fake member => everything unchecked in the UI. */
    private static final String NONE_SENTINEL = "com.carwith.allapps.none";

    private static volatile ClassLoader sClassLoader;
    private static volatile Context sContext;

    private static volatile TreeMap<String, Object> sSynthetics = new TreeMap<>();
    private static volatile long sSyntheticsAt;
    private static boolean sSyntheticsLogged;

    private static volatile List<Object> sMergedCache;
    private static volatile Object sMergedOrigRef;
    private static volatile int sMergedOrigSize = -1;
    private static volatile long sMergedSyntheticsAt = -1;

    // Reporting of CarWith's ORIGINAL (default) whitelist to the module's
    // exported provider, so ConfigActivity can hide already-allowed packages.
    private static final String SNAPSHOT_AUTHORITY = "com.carwith.allapps.defaultallow";
    private static final String SNAPSHOT_METHOD = "set_default_allow";
    private static final String METHOD_GET_CONFIG = "get_config";
    private static final long SNAPSHOT_MIN_INTERVAL_MS = 30_000L;
    private static volatile long sLastSnapshotAt;

    @Override
    public void handleLoadPackage(XC_LoadPackage.LoadPackageParam lpparam) {
        if (!TARGET_PKG.equals(lpparam.packageName)) {
            return;
        }
        sClassLoader = lpparam.classLoader;
        log("hooking process=" + lpparam.processName);

        hookContext(lpparam.classLoader);
        hookWhitelistAccessors(lpparam.classLoader);
        hookBlacklist(lpparam.classLoader);
        hookFullscreenGate(lpparam.classLoader);
        hookDiagnostics(lpparam.classLoader);
        log("hooks installed: P/Q/v0/getAppWhiteList/getAppBlackList/getCarModelBlackList/i0/o1.j.a diagnostics:c0/b");
    }

    // ---------------------------------------------------------------- hooks

    private static void hookContext(ClassLoader cl) {
        try {
            XposedHelpers.findAndHookMethod(Application.class.getName(), cl, "attach",
                    Context.class, new XC_MethodHook() {
                        @Override
                        protected void afterHookedMethod(MethodHookParam param) {
                            sContext = (Context) param.args[0];
                        }
                    });
        } catch (Throwable t) {
            log("Application.attach hook failed: " + t);
        }
    }

    private static void hookWhitelistAccessors(ClassLoader cl) {
        XC_MethodHook merge = new XC_MethodHook() {
            @Override
            protected void afterHookedMethod(MethodHookParam param) {
                // Original method threw: never swallow it with a setResult().
                if (param.hasThrowable()) {
                    return;
                }
                param.setResult(merge(asList(param.getResult())));
            }
        };
        hookQuietly(cl, merge, CLS_MGR, "P");
        hookQuietly(cl, merge, CLS_MGR, "Q", int.class);
        hookQuietly(cl, merge, CLS_CLOUD, "getAppWhiteList");
        hookQuietly(cl, new XC_MethodHook() {
            @Override
            protected void beforeHookedMethod(MethodHookParam param) {
                // d0's constructor runs v0(f3832c) with the raw cloud list; in a
                // cloud-less session that is the plain hardcoded list, leaving the
                // internal per-mode tables (f3834e/f3835f/f3836g) without synthetic
                // entries, so direct readers like V()/w() never see generic apps.
                // Merging the argument up front fixes that at construction time.
                // merge() is idempotent: an already-merged list hits the marker
                // short-circuit and comes back as a plain copy, never duplicated.
                List<Object> arg = asList(param.args[0]);
                if (arg != null) {
                    param.args[0] = merge(arg);
                }
            }
        }, CLS_MGR, "v0", List.class);
    }

    private static void hookBlacklist(ClassLoader cl) {
        XC_MethodHook empty = new XC_MethodHook() {
            @Override
            protected void afterHookedMethod(MethodHookParam param) {
                // Original method threw: never swallow it with a setResult().
                if (param.hasThrowable()) {
                    return;
                }
                param.setResult(new ArrayList<>());
            }
        };
        hookQuietly(cl, empty, CLS_CLOUD, "getAppBlackList");
        hookQuietly(cl, empty, CLS_CLOUD, "getCarModelBlackList");

        try {
            XposedHelpers.findAndHookMethod(CLS_MGR, cl, "i0", String.class, long.class,
                    new XC_MethodHook() {
                        @Override
                        protected void beforeHookedMethod(MethodHookParam param) {
                            // d0.i0 == version blacklist lookup ("This version is in the blacklist")
                            param.setResult(false);
                        }
                    });
        } catch (Throwable t) {
            log("hook d0.i0 failed: " + t);
        }
    }

    private static void hookFullscreenGate(ClassLoader cl) {
        try {
            // o1.j.a(String) gates fullscreen window-cast (displayMode=1) behind a
            // 16-package hardcoded list (o1.j.f34497b); generic apps are forced to
            // small-window cast. Returning true removes that last app restriction.
            XposedHelpers.findAndHookMethod("o1.j", cl, "a", String.class,
                    new XC_MethodHook() {
                        @Override
                        protected void beforeHookedMethod(MethodHookParam param) {
                            param.setResult(true);
                        }
                    });
        } catch (Throwable t) {
            log("hook o1.j.a failed: " + t);
        }
    }

    private static void hookDiagnostics(ClassLoader cl) {
        try {
            XposedHelpers.findAndHookMethod(CLS_REFLECTOR, cl, "c0", Bundle.class,
                    new XC_MethodHook() {
                        @Override
                        protected void beforeHookedMethod(MethodHookParam param) {
                            log("setAppWindowCastWhiteList <- " + describe((Bundle) param.args[0]));
                        }
                    });
        } catch (Throwable t) {
            log("hook a2.c0 diagnostic failed: " + t);
        }
        try {
            XposedHelpers.findAndHookMethod(CLS_REFLECTOR, cl, "b", List.class,
                    new XC_MethodHook() {
                        @Override
                        protected void beforeHookedMethod(MethodHookParam param) {
                            log("addThirdCastAppSet <- " + summarize((List<?>) param.args[0]));
                        }
                    });
        } catch (Throwable t) {
            log("hook a2.b diagnostic failed: " + t);
        }
    }

    private static void hookQuietly(ClassLoader cl, XC_MethodHook hook, String cls,
            String method, Class<?>... params) {
        try {
            XposedHelpers.findAndHookMethod(cls, cl, method, append(params, hook));
        } catch (Throwable t) {
            log("hook " + cls + "." + method + " failed: " + t);
        }
    }

    private static Object[] append(Class<?>[] params, Object callback) {
        Object[] all = new Object[params.length + 1];
        System.arraycopy(params, 0, all, 0, params.length);
        all[params.length] = callback;
        return all;
    }

    // ------------------------------------------------------- whitelist logic

    private static synchronized List<Object> merge(List<Object> orig) {
        reportOriginalWhitelist(orig);
        TreeMap<String, Object> synthetics = synthetics();
        if (synthetics.isEmpty()) {
            return orig != null ? orig : new ArrayList<>();
        }
        // d0.P() internally calls CloudControlBean.getAppWhiteList() (d0.java:387)
        // and both are hooked, so the inner merge hands the outer one a fresh copy
        // every time and the identity-based cache below would never hit. Synthetic
        // instances can only originate from this merge, so a reference-equality
        // (==) hit on the marker means the list was already merged.
        Object marker = synthetics.firstEntry().getValue();
        if (orig != null) {
            for (Object item : orig) {
                if (item == marker) {
                    return new ArrayList<>(orig);
                }
            }
        }
        int origSize = orig == null ? 0 : orig.size();

        List<Object> cached = sMergedCache;
        if (cached != null && orig == sMergedOrigRef && origSize == sMergedOrigSize
                && sMergedSyntheticsAt == sSyntheticsAt) {
            // Callers mutate the returned list (v0 -> u0's removeIf, and d0.f()'s
            // removeIf/setAppMode), so never hand out the cached instance itself.
            return new ArrayList<>(cached);
        }

        ArrayList<Object> merged = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        if (orig != null) {
            for (Object item : orig) {
                merged.add(item);
                String pkg = pkgOf(item);
                if (pkg != null) {
                    seen.add(pkg);
                }
            }
        }
        for (Map.Entry<String, Object> e : synthetics.entrySet()) {
            if (!seen.contains(e.getKey())) {
                merged.add(e.getValue());
            }
        }

        sMergedCache = merged;
        sMergedOrigRef = orig;
        sMergedOrigSize = origSize;
        sMergedSyntheticsAt = sSyntheticsAt;
        return new ArrayList<>(merged);
    }

    // ------------------------------------------------ default-allow snapshot

    /**
     * Reports CarWith's ORIGINAL (default) whitelist package names to the
     * module's exported provider so ConfigActivity can hide already-allowed
     * apps. Called at the top of merge(): that covers every code path (master
     * switch off, cache hits, marker hits) and sees the pre-merge argument.
     *
     * Fully asynchronous and rate-limited (>=30 s between attempts): the
     * caller's latency budget is one System.currentTimeMillis() plus a thread
     * spawn on the rate-limited path; any failure is silent. Nested merges
     * (P() inside getAppWhiteList() etc.) may hand us a list that already
     * contains synthetic entries from an inner merge; those are stripped by
     * identity and appId, never persisted.
     */
    private static void reportOriginalWhitelist(final List<Object> mergedOrig) {
        try {
            long now = System.currentTimeMillis();
            if (now - sLastSnapshotAt < SNAPSHOT_MIN_INTERVAL_MS) {
                return;
            }
            sLastSnapshotAt = now;
            // Capture the current synthetics generation inside merge()'s
            // synchronized context: the async thread must not read sSynthetics
            // after a TTL rebuild has replaced the instances.
            final TreeMap<String, Object> gen = sSynthetics;
            new Thread(new Runnable() {
                @Override
                public void run() {
                    try {
                        Context ctx = sContext;
                        if (ctx == null) {
                            return;
                        }
                        ArrayList<String> pkgs = extractPackageNames(mergedOrig, gen);
                        if (pkgs.isEmpty()) {
                            return;
                        }
                        Bundle bundle = new Bundle();
                        bundle.putStringArrayList("packages", pkgs);
                        ctx.getContentResolver().call(
                                SNAPSHOT_AUTHORITY, SNAPSHOT_METHOD, null, bundle);
                    } catch (Throwable ignored) {
                        // Reporting must never affect carlink; failures are
                        // silently retried on the next rate-limit window.
                    }
                }
            }, "CarWithAllApps-snapshot").start();
        } catch (Throwable t) {
            // Absolutely nothing here may disturb the hook's main flow.
        }
    }

    /** Package names of the given whitelist entries, minus synthetic ones
     *  (identified by reference against the captured synthetics generation, or
     *  appId >= base). */
    private static ArrayList<String> extractPackageNames(List<Object> items,
            TreeMap<String, Object> synthetics) {
        ArrayList<String> pkgs = new ArrayList<>();
        if (items == null) {
            return pkgs;
        }
        for (Object item : items) {
            try {
                String pkg = pkgOf(item);
                if (pkg == null || pkg.isEmpty()) {
                    continue;
                }
                if (isSyntheticItem(item, pkg, synthetics)) {
                    continue;
                }
                if (!pkgs.contains(pkg)) {
                    pkgs.add(pkg);
                }
            } catch (Throwable ignored) {
            }
        }
        return pkgs;
    }

    private static boolean isSyntheticItem(Object item, String pkg,
            TreeMap<String, Object> synthetics) {
        try {
            if (synthetics != null && synthetics.get(pkg) == item) {
                return true;
            }
            Object appId = XposedHelpers.callMethod(item, "getAppId");
            return appId instanceof Number
                    && ((Number) appId).intValue() >= SYNTHETIC_APP_ID_BASE;
        } catch (Throwable t) {
            return false;
        }
    }

    private static TreeMap<String, Object> synthetics() {
        Context ctx = sContext;
        if (ctx == null) {
            return sSynthetics;
        }
        // Read the config exactly once per rebuild: master switch and filter
        // set must come from the same snapshot.
        Config config = readConfig();
        // Master switch off: hand back an empty map so merge() returns the
        // original list untouched. Checked before the cache so a stale
        // non-empty cache can never survive the switch.
        if (!config.masterEnabled) {
            return new TreeMap<>();
        }
        long now = System.currentTimeMillis();
        TreeMap<String, Object> cached = sSynthetics;
        if (!cached.isEmpty() && now - sSyntheticsAt < SYNTHETIC_TTL_MS) {
            return cached;
        }
        synchronized (MainHook.class) {
            cached = sSynthetics;
            if (!cached.isEmpty() && System.currentTimeMillis() - sSyntheticsAt < SYNTHETIC_TTL_MS) {
                return cached;
            }
            TreeMap<String, Object> built = buildSynthetics(ctx, config.enabledApps);
            if (!built.isEmpty()) {
                sSynthetics = built;
                sSyntheticsAt = System.currentTimeMillis();
                if (!sSyntheticsLogged) {
                    sSyntheticsLogged = true;
                    log("synthetic whitelist built: " + built.size() + " launcher apps");
                }
            }
            return sSynthetics;
        }
    }

    private static TreeMap<String, Object> buildSynthetics(Context ctx,
            Set<String> enabledApps) {
        TreeMap<String, Object> map = new TreeMap<>();
        try {
            // null = no restriction (all enabled); otherwise keep only set
            // members. Same semantics on both channels: xsp hands the raw
            // prefs set, provider hands configFromBundle's decoded one.
            PackageManager pm = ctx.getPackageManager();
            Class<?> itemCls = XposedHelpers.findClass(CLS_ITEM, sClassLoader);
            int id = 0;
            for (String pkg : launcherPackages(pm)) {
                if (enabledApps != null && !enabledApps.contains(pkg)) {
                    continue;
                }
                if (map.containsKey(pkg)) {
                    continue;
                }
                Object item = XposedHelpers.newInstance(itemCls);
                XposedHelpers.callMethod(item, "setPackageName", pkg);
                XposedHelpers.callMethod(item, "setAppName", appName(pm, pkg));
                XposedHelpers.callMethod(item, "setApplicationType", "other");
                XposedHelpers.callMethod(item, "setCastType", 2);
                XposedHelpers.callMethod(item, "setAppMode", 7);
                XposedHelpers.callMethod(item, "setAppCategory", 2);
                XposedHelpers.callMethod(item, "setVersionCode", 0L);
                XposedHelpers.callMethod(item, "setAppId", SYNTHETIC_APP_ID_BASE + id);
                map.put(pkg, item);
                id++;
            }
        } catch (Throwable t) {
            log("buildSynthetics failed: " + t);
        }
        return map;
    }

    // ------------------------------------------------------------- ui config

    /**
     * Dual-channel config read. XSharedPreferences silently yields defaults
     * (not an exception) under Vector when the prefs world-read fails, so an
     * unreadable file is indistinguishable from real values — the provider
     * fallback exists exactly for that. Channel resolution:
     *   xsp      : prefs file exists AND (non-default master OR non-empty set)
     *   provider : xsp inconclusive -> DefaultAllowProvider.call("get_config")
     *   neither  : all enabled (null), the historical default.
     * Never throws; one log line per result so device verification only needs
     * `logcat | grep config:`.
     */
    private static Config readConfig() {
        // Channel 1: XSharedPreferences. Inconclusive while the file reads as
        // "missing/unwritable defaults" (worldRead false, empty set, master
        // still at its default true).
        try {
            XSharedPreferences prefs = new XSharedPreferences(CONFIG_PKG, CONFIG_FILE);
            prefs.reload();
            if (prefs.getFile().exists()) {
                boolean master = prefs.getBoolean(KEY_MASTER_ENABLED, true);
                Set<String> enabled = prefs.getStringSet(KEY_ENABLED_APPS, null);
                if (!master || (enabled != null && !enabled.isEmpty())) {
                    Config c = new Config();
                    c.masterEnabled = master;
                    c.enabledApps = new HashSet<>(enabled);
                    // Shared sentinel decode: {none} = UI's everything-unchecked.
                    if (c.enabledApps.size() == 1 && c.enabledApps.contains(NONE_SENTINEL)) {
                        c.enabledApps = Collections.emptySet();
                    }
                    log(String.format("config: master=%b filter=%d (via xsp)",
                            c.masterEnabled, syntheticFilterSize(c)));
                    return c;
                }
            }
        } catch (Throwable ignored) {
            // Fall through to the provider channel.
        }

        // Channel 2: exported provider call. Covers xsp-unreadable worlds
        // (SELinux MLS denial between carlink and the module app's data dir).
        try {
            Context ctx = sContext;
            if (ctx != null) {
                Bundle out = ctx.getContentResolver().call(
                        SNAPSHOT_AUTHORITY, METHOD_GET_CONFIG, null, null);
                Config c = configFromBundle(out);
                if (c != null) {
                    log(String.format("config: master=%b filter=%d (via provider)",
                            c.masterEnabled, syntheticFilterSize(c)));
                    return c;
                }
            }
        } catch (Throwable ignored) {
        }

        // Channel 3: historical default (all enabled).
        Config c = new Config();
        c.masterEnabled = true;
        c.enabledApps = null;
        log(String.format("config: master=%b filter=%d (via none)",
                c.masterEnabled, syntheticFilterSize(c)));
        return c;
    }

    private static final class Config {
        boolean masterEnabled = true;
        /** Checked packages from the UI; null = unrestricted (all enabled). */
        Set<String> enabledApps;
    }

    private static Config configFromBundle(Bundle bundle) {
        if (bundle == null || !bundle.getBoolean("ok")) {
            return null;
        }
        Config c = new Config();
        c.masterEnabled = bundle.getBoolean("master");
        ArrayList<String> apps = bundle.getStringArrayList("enabled");
        if (apps == null || apps.isEmpty()) {
            c.enabledApps = null;
        } else {
            c.enabledApps = new HashSet<>(apps);
            // A single sentinel member is the UI's "everything unchecked".
            if (c.enabledApps.size() == 1 && c.enabledApps.contains(NONE_SENTINEL)) {
                c.enabledApps = Collections.emptySet();
            }
        }
        return c;
    }

    /** Synthetic-entry count the given config allows, for the log line only. */
    private static int syntheticFilterSize(Config c) {
        if (c == null) {
            return 0;
        }
        if (c.enabledApps == null) {
            return -1;
        }
        return c.enabledApps.size();
    }

    private static List<String> launcherPackages(PackageManager pm) {
        Set<String> pkgs = new HashSet<>();
        String[] categories = {Intent.CATEGORY_LAUNCHER, Intent.CATEGORY_LEANBACK_LAUNCHER};
        for (String category : categories) {
            Intent intent = new Intent(Intent.ACTION_MAIN);
            intent.addCategory(category);
            List<ResolveInfo> resolved = pm.queryIntentActivities(intent, 0);
            if (resolved == null) {
                continue;
            }
            for (ResolveInfo ri : resolved) {
                if (ri.activityInfo != null && ri.activityInfo.packageName != null) {
                    pkgs.add(ri.activityInfo.packageName);
                }
            }
        }
        // TreeSet: deterministic (sorted) order so appId = 2000+i matches the
        // TreeMap iteration order of the synthetics and stays stable across
        // processes and app installs (HashSet iteration order is not).
        return new ArrayList<>(new TreeSet<>(pkgs));
    }

    private static String appName(PackageManager pm, String pkg) {
        try {
            CharSequence label = pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0));
            return label != null ? label.toString() : pkg;
        } catch (Throwable t) {
            return pkg;
        }
    }

    // ------------------------------------------------------------- utilities

    @SuppressWarnings("unchecked")
    private static List<Object> asList(Object result) {
        return result instanceof List ? (List<Object>) result : null;
    }

    private static String pkgOf(Object item) {
        try {
            Object pkg = XposedHelpers.callMethod(item, "getPackageName");
            return pkg != null ? pkg.toString() : null;
        } catch (Throwable t) {
            return null;
        }
    }

    private static String describe(Bundle bundle) {
        if (bundle == null) {
            return "null";
        }
        StringBuilder sb = new StringBuilder("Bundle{");
        for (String key : bundle.keySet()) {
            Object value = bundle.get(key);
            sb.append(key).append('=').append(value instanceof List
                    ? summarize((List<?>) value) : value).append(", ");
        }
        return sb.append('}').toString();
    }

    private static String summarize(List<?> list) {
        if (list == null) {
            return "null";
        }
        int shown = Math.min(list.size(), 8);
        return "size=" + list.size() + " " + list.subList(0, shown);
    }

    private static void log(String msg) {
        XposedBridge.log(TAG + ": " + msg);
    }
}
