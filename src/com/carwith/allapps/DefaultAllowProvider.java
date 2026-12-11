package com.carwith.allapps;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Context;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.net.Uri;
import android.os.Bundle;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Cross-process snapshot of CarWith's original default whitelist.
 *
 * MainHook runs inside com.miui.carlink, whose SELinux domain can neither read
 * nor write this app's private data dir; this exported provider is the only
 * bridge. The hook side sends the original (pre-merge) whitelist package names
 * through ContentResolver.call() with METHOD_SET; everything is persisted into
 * prefs "snapshot" / key "default_allow" so ConfigActivity can hide the
 * packages CarWith allows anyway.
 *
 * Unprotected (no read/write permission): the data is a package-name list
 * already visible to anyone; calls are only ever written, and every entry is
 * wrapped in try/catch so a malformed caller can never crash the provider
 * (and thereby the app) process.
 */
public class DefaultAllowProvider extends ContentProvider {

    public static final String AUTHORITY = "com.carwith.allapps.defaultallow";
    public static final String METHOD_SET = "set_default_allow";

    /** Read-back channel for MainHook when XSharedPreferences is unreadable. */
    public static final String METHOD_GET_CONFIG = "get_config";

    /** Prefs file and key the snapshot persists into (read by ConfigActivity). */
    public static final String SNAPSHOT_PREFS = "snapshot";
    public static final String SNAPSHOT_KEY = "default_allow";

    // Same persistence contract as ConfigActivity (MainHook's fallback reader
    // decodes these through METHOD_GET_CONFIG).
    private static final String CONFIG_PREFS = "config";
    private static final String KEY_MASTER_ENABLED = "master_enabled";
    private static final String KEY_ENABLED_APPS = "enabled_apps";
    /** enabled_apps sentinel: one fake member => everything unchecked in the UI. */
    private static final String NONE_SENTINEL = "com.carwith.allapps.none";

    @Override
    public boolean onCreate() {
        return true;
    }

    @Override
    public Bundle call(String method, String arg, Bundle extras) {
        if (METHOD_GET_CONFIG.equals(method)) {
            return getConfig();
        }
        if (!METHOD_SET.equals(method)) {
            return null;
        }
        List<String> pkgs = packagesFrom(extras);
        try {
            Context ctx = getContext();
            if (ctx == null) {
                return null;
            }
            SharedPreferences prefs =
                    ctx.getSharedPreferences(SNAPSHOT_PREFS, Context.MODE_PRIVATE);
            if (pkgs.isEmpty()) {
                // An empty report would otherwise erase a good snapshot; the
                // hook only reports real lists, so treat this as "unknown".
                return null;
            }
            prefs.edit().putStringSet(SNAPSHOT_KEY, new HashSet<>(pkgs)).apply();
        } catch (Throwable ignored) {
            // Persisting must never crash the provider process.
        }
        return null;
    }

    /**
     * Serves the UI's persisted config to the hook process over the same
     * exported provider. Empty enabled set is reported as an EMPTY list (not
     * omitted) so the reader can tell "unrestricted" (empty list) from a
     * broken read (ok=false).
     */
    private Bundle getConfig() {
        Bundle out = new Bundle();
        try {
            Context ctx = getContext();
            if (ctx == null) {
                return out;
            }
            SharedPreferences prefs =
                    ctx.getSharedPreferences(CONFIG_PREFS, Context.MODE_PRIVATE);
            out.putBoolean("ok", true);
            out.putBoolean("master", prefs.getBoolean(KEY_MASTER_ENABLED, true));
            Set<String> enabled = prefs.getStringSet(KEY_ENABLED_APPS, null);
            ArrayList<String> apps = new ArrayList<>();
            if (enabled != null) {
                for (String pkg : enabled) {
                    if (pkg != null && !pkg.isEmpty()) {
                        apps.add(pkg);
                    }
                }
            }
            out.putStringArrayList("enabled", apps);
        } catch (Throwable ignored) {
            // ok stays false: the hook reader falls back to its default.
        }
        return out;
    }

    private static List<String> packagesFrom(Bundle extras) {
        List<String> pkgs = new ArrayList<>();
        if (extras == null) {
            return pkgs;
        }
        try {
            ArrayList<String> list = extras.getStringArrayList("packages");
            if (list != null) {
                for (String pkg : list) {
                    if (pkg != null && !pkg.isEmpty()) {
                        pkgs.add(pkg);
                    }
                }
            }
        } catch (Throwable ignored) {
        }
        return pkgs;
    }

    // Reading is not part of the protocol: query/insert/update/delete/type
    // either reject or no-op; nothing here is worth serving cross-process.

    @Override
    public Cursor query(Uri uri, String[] projection, String selection,
            String[] selectionArgs, String sortOrder) {
        return null;
    }

    @Override
    public String getType(Uri uri) {
        return null;
    }

    @Override
    public Uri insert(Uri uri, ContentValues values) {
        return null;
    }

    @Override
    public int delete(Uri uri, String selection, String[] selectionArgs) {
        return 0;
    }

    @Override
    public int update(Uri uri, ContentValues values, String selection,
            String[] selectionArgs) {
        return 0;
    }
}
