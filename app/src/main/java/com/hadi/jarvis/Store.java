package com.hadi.jarvis;

import android.content.Context;
import android.content.SharedPreferences;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/**
 * Single SharedPreferences store ("jarvis") for the whole app.
 * Every module reads/writes through here so keys stay consistent:
 * theme, lat, lon, azanUri, focusUntil, passUntil, blocked,
 * notifDigest, schedules, history, ...
 * Framework only, no AndroidX.
 */
public final class Store {

    public static final String PREFS = "jarvis";

    private static final String KEY_HISTORY = "history";
    private static final int HISTORY_MAX_LINES = 200;
    private static final int HISTORY_MAX_CHARS = 24000;

    private Store() {}

    public static SharedPreferences prefs(Context c) {
        return c.getApplicationContext()
                .getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    // ---- String -------------------------------------------------------------
    public static String s(Context c, String key, String def) {
        if (c == null || key == null) return def;
        try {
            String v = prefs(c).getString(key, def);
            return v == null ? def : v;
        } catch (ClassCastException e) {
            return def;
        }
    }

    public static void put(Context c, String key, String value) {
        if (c == null || key == null) return;
        prefs(c).edit().putString(key, value == null ? "" : value).apply();
    }

    // ---- int ----------------------------------------------------------------
    public static int i(Context c, String key, int def) {
        if (c == null || key == null) return def;
        try {
            return prefs(c).getInt(key, def);
        } catch (ClassCastException e) {
            return def;
        }
    }

    public static void putI(Context c, String key, int value) {
        if (c == null || key == null) return;
        prefs(c).edit().putInt(key, value).apply();
    }

    // ---- boolean ------------------------------------------------------------
    public static boolean b(Context c, String key, boolean def) {
        if (c == null || key == null) return def;
        try {
            return prefs(c).getBoolean(key, def);
        } catch (ClassCastException e) {
            return def;
        }
    }

    public static void putB(Context c, String key, boolean value) {
        if (c == null || key == null) return;
        prefs(c).edit().putBoolean(key, value).apply();
    }

    // ---- long (extra helper: focusUntil / passUntil / schedules) ------------
    public static long l(Context c, String key, long def) {
        if (c == null || key == null) return def;
        try {
            return prefs(c).getLong(key, def);
        } catch (ClassCastException e) {
            return def;
        }
    }

    public static void putL(Context c, String key, long value) {
        if (c == null || key == null) return;
        prefs(c).edit().putLong(key, value).apply();
    }

    public static void remove(Context c, String key) {
        if (c == null || key == null) return;
        prefs(c).edit().remove(key).apply();
    }

    // ---- History --------------------------------------------------------------
    /** Appends one timestamped entry, newest at the bottom, capped. */
    public static void history(Context c, String entry) {
        if (c == null || entry == null) return;
        String clean = entry.trim();
        if (clean.isEmpty()) return;
        String stamp = new SimpleDateFormat("dd MMM HH:mm", Locale.US)
                .format(new Date());
        String line = stamp + "  " + clean.replace('\r', ' ');
        String old = s(c, KEY_HISTORY, "");
        String joined = old.isEmpty() ? line : old + "\n" + line;

        String[] lines = joined.split("\n");
        if (lines.length > HISTORY_MAX_LINES) {
            StringBuilder sb = new StringBuilder();
            for (int k = lines.length - HISTORY_MAX_LINES; k < lines.length; k++) {
                if (sb.length() > 0) sb.append('\n');
                sb.append(lines[k]);
            }
            joined = sb.toString();
        }
        if (joined.length() > HISTORY_MAX_CHARS) {
            joined = joined.substring(joined.length() - HISTORY_MAX_CHARS);
            int nl = joined.indexOf('\n');
            if (nl >= 0 && nl + 1 < joined.length()) joined = joined.substring(nl + 1);
        }
        put(c, KEY_HISTORY, joined);
    }

    public static String historyText(Context c) {
        String h = s(c, KEY_HISTORY, "");
        if (h.trim().isEmpty()) return "এখনো কোনো history নেই।";
        return h;
    }
}
