package com.hadi.jarvis;

import android.content.Context;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/**
 * Focus-lock state shared with JarvisAccessibilityService via Store keys:
 *   focusUntil (long, epoch ms) — lock ends here
 *   passUntil  (long, epoch ms) — emergency pass ends here
 *   blocked    (String, csv)    — package names / keywords to block,
 *                                 written by the UI, read by the service
 */
public final class FocusStore {

    public static final String KEY_UNTIL = "focusUntil";
    public static final String KEY_PASS = "passUntil";
    public static final String KEY_BLOCKED = "blocked";

    /** Emergency pass length granted by {@link #pass(Context)}. */
    public static final int PASS_MINUTES = 5;

    private FocusStore() {}

    /** Start (or move) the focus lock to end at {@code untilMillis}; 0 clears. */
    public static void set(Context c, long untilMillis) {
        Store.putL(c, KEY_UNTIL, Math.max(0L, untilMillis));
        if (untilMillis <= System.currentTimeMillis()) {
            Store.putL(c, KEY_PASS, 0L);
        }
    }

    /** Grant a short emergency pass; blocked apps open until it expires. */
    public static void pass(Context c) {
        Store.putL(c, KEY_PASS,
                System.currentTimeMillis() + PASS_MINUTES * 60_000L);
    }

    public static boolean active(Context c) {
        return Store.l(c, KEY_UNTIL, 0L) > System.currentTimeMillis();
    }

    public static boolean passActive(Context c) {
        return Store.l(c, KEY_PASS, 0L) > System.currentTimeMillis();
    }

    /** Human state line for voice/text replies, Bangla. */
    public static String state(Context c) {
        long now = System.currentTimeMillis();
        long until = Store.l(c, KEY_UNTIL, 0L);
        long passUntil = Store.l(c, KEY_PASS, 0L);
        if (until <= now) return "Focus lock বন্ধ আছে।";

        String clock = new SimpleDateFormat("hh:mm a", Locale.US)
                .format(new Date(until));
        StringBuilder sb = new StringBuilder();
        sb.append("Focus lock চলছে — আর ").append(gap(until - now))
                .append(" (").append(clock).append(" পর্যন্ত)");
        if (passUntil > now) {
            sb.append(", emergency pass আর ").append(gap(passUntil - now));
        }
        String blocked = Store.s(c, KEY_BLOCKED, "").trim();
        if (blocked.isEmpty()) {
            sb.append("। Blocked app বাছাই করা হয়নি — Settings থেকে বাছাই করো।");
        } else {
            int count = 0;
            for (String p : blocked.split(",")) {
                if (!p.trim().isEmpty()) count++;
            }
            sb.append("। ").append(count).append("টা app blocked।");
        }
        return sb.toString();
    }

    /** English state line for the UI (Home / Focus screens). */
    public static String stateEn(Context c) {
        long now = System.currentTimeMillis();
        long until = Store.l(c, KEY_UNTIL, 0L);
        long passUntil = Store.l(c, KEY_PASS, 0L);
        if (until <= now) return "Focus lock is off.";

        String clock = new SimpleDateFormat("hh:mm a", Locale.US)
                .format(new Date(until));
        StringBuilder sb = new StringBuilder();
        sb.append("Focus lock on — ").append(gapEn(until - now))
                .append(" left (until ").append(clock).append(")");
        if (passUntil > now) {
            sb.append(", emergency pass ").append(gapEn(passUntil - now))
                    .append(" left");
        }
        String blocked = Store.s(c, KEY_BLOCKED, "").trim();
        if (blocked.isEmpty()) {
            sb.append(". No blocked apps chosen — pick some below.");
        } else {
            int count = 0;
            for (String p : blocked.split(",")) {
                if (!p.trim().isEmpty()) count++;
            }
            sb.append(". ").append(count)
                    .append(count == 1 ? " app blocked." : " apps blocked.");
        }
        return sb.toString();
    }

    private static String gapEn(long millis) {
        long minutes = Math.max(1L, Math.round(millis / 60000.0));
        if (minutes < 60) return minutes + (minutes == 1 ? " minute" : " minutes");
        long h = minutes / 60;
        long m = minutes % 60;
        String hs = h + (h == 1 ? " hour" : " hours");
        return m == 0 ? hs : hs + " " + m + (m == 1 ? " minute" : " minutes");
    }

    private static String gap(long millis) {
        long minutes = Math.max(1L, Math.round(millis / 60000.0));
        if (minutes < 60) return minutes + " মিনিট";
        long h = minutes / 60;
        long m = minutes % 60;
        return m == 0 ? h + " ঘণ্টা" : h + " ঘণ্টা " + m + " মিনিট";
    }
}
