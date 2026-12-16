package com.hadi.jarvis;

import android.app.Activity;
import android.app.AlarmManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Build;
import android.provider.Settings;
import android.widget.Toast;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * Reminders backed by AlarmManager exact alarms + ReminderReceiver.
 * Stored in Store key "schedules" as lines: id|triggerMillis|title
 * (title escaped for | and newlines). API 31+ exact-alarm permission
 * is checked; without it we fall back to an inexact alarm and open
 * the system setting so Hadi can allow exact alarms.
 */
public final class Schedule {

    public static final String KEY = "schedules";
    public static final String EXTRA_ID = "scheduleId";
    public static final String EXTRA_TITLE = "scheduleTitle";

    private Schedule() {}

    /** One reminder for card UI: cancel with {@link #cancel(Context, long)}. */
    public static final class Item {
        public final long id;
        public final String title;
        /** Trigger time, epoch millis. {@code at <= now} means already fired. */
        public final long at;

        public Item(long id, String title, long at) {
            this.id = id;
            this.title = title == null ? "" : title;
            this.at = at;
        }
    }

    /** Schedule a reminder. Returns the id, or -1 if the time is past. */
    public static long add(Activity a, String title, long triggerMillis) {
        if (a == null) return -1L;
        String clean = title == null || title.trim().isEmpty()
                ? "Reminder" : title.trim();
        long now = System.currentTimeMillis();
        if (triggerMillis <= now) {
            Toast.makeText(a, "ওই সময়টা তো পেরিয়ে গেছে, Hadi।",
                    Toast.LENGTH_SHORT).show();
            return -1L;
        }
        long id = now % 1000000000L;
        List<Item> items = load(a);
        // Avoid id collision with an existing reminder.
        boolean clash = true;
        while (clash) {
            clash = false;
            for (Item it : items) if (it.id == id) { clash = true; id++; break; }
        }
        items.add(new Item(id, clean, triggerMillis));
        save(a, items);
        arm(a, id, clean, triggerMillis, true);
        return id;
    }

    /**
     * All reminders for card UI, soonest first. Same set {@link #text}
     * shows: upcoming ones plus any that fired within the last 24h
     * ({@code at <= now}); older ones are pruned from storage.
     * Filter {@code at > System.currentTimeMillis()} for upcoming only.
     * Never null; empty when nothing is set (or context is null).
     */
    public static List<Item> items(Context c) {
        if (c == null) return new ArrayList<>();
        List<Item> loaded = load(c);
        long now = System.currentTimeMillis();
        List<Item> keep = new ArrayList<>();
        for (Item it : loaded) {
            if (it.at > now - 24L * 60 * 60 * 1000) keep.add(it);
        }
        if (keep.size() != loaded.size()) save(c, keep);
        Collections.sort(keep, new Comparator<Item>() {
            @Override public int compare(Item x, Item y) {
                return Long.compare(x.at, y.at);
            }
        });
        return keep;
    }

    /** All reminders, soonest first, past ones marked done and pruned after a day. */
    public static String text(Context c) {
        List<Item> keep = items(c);
        long now = System.currentTimeMillis();
        if (keep.isEmpty()) return "কোনো reminder set করা নেই।";
        StringBuilder sb = new StringBuilder("⏰ Reminders:\n");
        SimpleDateFormat fmt = new SimpleDateFormat("EEE dd MMM, hh:mm a", Locale.US);
        for (Item it : keep) {
            sb.append(it.at > now ? "• " : " ")
                    .append(fmt.format(new Date(it.at)))
                    .append(" — ").append(it.title);
            if (it.at > now) {
                sb.append(" (আর ").append(gap(it.at - now)).append(")");
            }
            sb.append('\n');
        }
        return sb.toString().trim();
    }

    /** Cancel one reminder by id (extra helper for the UI). */
    public static void cancel(Context c, long id) {
        List<Item> items = load(c);
        List<Item> keep = new ArrayList<>();
        String title = "";
        for (Item it : items) {
            if (it.id == id) title = it.title;
            else keep.add(it);
        }
        save(c, keep);
        try {
            AlarmManager am = (AlarmManager) c.getSystemService(Context.ALARM_SERVICE);
            if (am != null) am.cancel(pending(c, id, title));
        } catch (Exception ignored) {}
    }

    // ---- Alarm arming ---------------------------------------------------------

    private static void arm(Activity a, long id, String title,
                            long triggerMillis, boolean tellUser) {
        AlarmManager am = (AlarmManager) a.getSystemService(Context.ALARM_SERVICE);
        if (am == null) return;
        PendingIntent pi = pending(a, id, title);
        boolean exactAllowed = true;
        if (Build.VERSION.SDK_INT >= 31) {
            try {
                exactAllowed = am.canScheduleExactAlarms();
            } catch (Exception e) {
                exactAllowed = false;
            }
        }
        try {
            if (exactAllowed) {
                if (Build.VERSION.SDK_INT >= 23) {
                    am.setExactAndAllowWhileIdle(
                            AlarmManager.RTC_WAKEUP, triggerMillis, pi);
                } else {
                    am.setExact(AlarmManager.RTC_WAKEUP, triggerMillis, pi);
                }
            } else {
                // Inexact fallback so the reminder still fires (roughly),
                // then send Hadi to the exact-alarm setting.
                if (Build.VERSION.SDK_INT >= 23) {
                    am.setAndAllowWhileIdle(
                            AlarmManager.RTC_WAKEUP, triggerMillis, pi);
                } else {
                    am.set(AlarmManager.RTC_WAKEUP, triggerMillis, pi);
                }
                if (tellUser) {
                    Toast.makeText(a,"Exact alarm permission দিলে reminder ঠিক সময়ে বাজবে।",
                            Toast.LENGTH_LONG).show();
                    try {
                        Intent i = new Intent("android.settings.REQUEST_SCHEDULE_EXACT_ALARM",
                                Uri.parse("package:" + a.getPackageName()));
                        a.startActivity(i);
                    } catch (Exception e) {
                        try {
                            a.startActivity(new Intent(
                                    Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                    Uri.parse("package:" + a.getPackageName())));
                        } catch (Exception ignored) {}
                    }
                }
            }
        } catch (SecurityException e) {
            // Permission revoked between check and arm: inexact fallback.
            try {
                am.set(AlarmManager.RTC_WAKEUP, triggerMillis, pi);
            } catch (Exception ignored) {}
        }
    }

    private static PendingIntent pending(Context c, long id, String title) {
        Intent i = new Intent(c, ReminderReceiver.class);
        i.putExtra(EXTRA_ID, id);
        i.putExtra(EXTRA_TITLE, title);
        int flags = PendingIntent.FLAG_UPDATE_CURRENT;
        if (Build.VERSION.SDK_INT >= 23) flags |= PendingIntent.FLAG_IMMUTABLE;
        return PendingIntent.getBroadcast(c, (int) (id & 0x7fffffff), i, flags);
    }

    // ---- Storage ----------------------------------------------------------------

    static List<Item> load(Context c) {
        List<Item> out = new ArrayList<>();
        String raw = Store.s(c, KEY, "");
        if (raw.trim().isEmpty()) return out;
        for (String line : raw.split("\n")) {
            String[] parts = line.split("\\|", 3);
            if (parts.length < 3) continue;
            try {
                out.add(new Item(Long.parseLong(parts[0].trim()),
                        unescape(parts[2]), Long.parseLong(parts[1].trim())));
            } catch (NumberFormatException ignored) {}
        }
        return out;
    }

    static void save(Context c, List<Item> items) {
        StringBuilder sb = new StringBuilder();
        for (Item it : items) {
            if (sb.length() > 0) sb.append('\n');
            sb.append(it.id).append('|').append(it.at).append('|')
                    .append(escape(it.title));
        }
        Store.put(c, KEY, sb.toString());
    }

    /** Called by ReminderReceiver after firing: drop the item. */
    static void remove(Context c, long id) {
        List<Item> keep = new ArrayList<>();
        for (Item it : load(c)) if (it.id != id) keep.add(it);
        save(c, keep);
    }

    private static String escape(String s) {
        return s.replace("\\", "\\\\").replace("|", "\\p")
                .replace("\n", " ").replace("\r", " ");
    }

    private static String unescape(String s) {
        return s.replace("\\p", "|").replace("\\\\", "\\");
    }

    private static String gap(long millis) {
        long minutes = Math.max(1L, Math.round(millis / 60000.0));
        if (minutes < 60) return minutes + " মিনিট";
        long h = minutes / 60;
        long m = minutes % 60;
        if (h < 24) return m == 0 ? h + " ঘণ্টা" : h + " ঘণ্টা " + m + " মিনিট";
        long d = h / 24;
        return d + " দিন " + (h % 24) + " ঘণ্টা";
    }
}
