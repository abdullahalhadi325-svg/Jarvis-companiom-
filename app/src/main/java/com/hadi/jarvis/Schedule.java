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
import java.util.Calendar;
import java.util.Collections;
import java.util.Comparator;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * Reminders + routine engine (v28).
 *
 * User reminders: AlarmManager exact alarms + ReminderReceiver, stored in
 * Store key "schedules" as lines id|triggerMillis|title.
 *
 * Routine features, all driven by Store settings (nothing hardcoded —
 * every value below is only the default when the key is unset):
 *  - Azan ladder: custom azan once at prayer time, then varied voice
 *    reminders at intervals until OK / prayer logged / max count, then a
 *    qaza note on next unlock. Keys: azan_enabled(T) azan_<i>(T)
 *    azan_pre(0) azan_vibrate(T) azan_volume(80) azan_play_sec(90)
 *    azan_ladder_enabled(T) azan_voice_interval_min(5)
 *    azan_voice_intervals("" csv, overrides interval) azan_voice_max(6)
 *    azan_voice_phrases("" pipe-separated, {prayer} placeholder)
 *    azan_voice_at_azan(F) azan_qaza_note_enabled(T)
 *  - Protected rules: core routine (azan / wake / study focus / protected
 *    reminder titles) cannot be cancelled by a casual command; the
 *    request is logged and forwarded to Muse, who may grant a one-time
 *    exception (Backend command "routine_exception"). Keys:
 *    protected_enabled(T) protected_focus(T) protected_keywords(csv)
 *  - No-response protocol: no OK within the delay -> report to Muse,
 *    call-style full-screen Jarvis screen + ringtone, repeated up to a
 *    ceiling, then stop and flag possible illness/emergency. Keys:
 *    noresponse_enabled(T) noresponse_kinds("azan,reminder")
 *    noresponse_delay_min(2) noresponse_call_interval_min(3)
 *    noresponse_max_calls(3) noresponse_ring_sec(30)
 *    noresponse_snooze_min(10) noresponse_max_snooze(3)
 *    noresponse_ringtone_uri("")
 *  - Wake briefing / night plan / end-of-day review, generated locally.
 *    Keys: briefing_enabled(T) briefing_time("07:00") briefing_speak(T)
 *    briefing_on_unlock(F) night_plan_enabled(T) night_plan_time("22:00")
 *    night_plan_speak(T) review_enabled(T) review_time("21:00")
 *    review_speak(T)
 *
 * armAll() is idempotent and is called by JarvisService on start and
 * periodically, so alarms survive reboot (BootReceiver starts the
 * service) and settings changes take effect without reopening the app.
 */
public final class Schedule {

    public static final String KEY = "schedules";
    public static final String EXTRA_ID = "scheduleId";
    public static final String EXTRA_TITLE = "scheduleTitle";
    public static final String EXTRA_KIND = "kind";
    public static final String EXTRA_PRAYER = "prayerIdx";
    public static final String EXTRA_STEP = "step";
    public static final String EXTRA_DATE = "dateKey";
    public static final String EXTRA_ACTION = "action";

    public static final String KIND_REMINDER = "reminder";
    public static final String KIND_AZAN = "azan";
    public static final String KIND_AZAN_VOICE = "azan_voice";
    public static final String KIND_BRIEFING = "briefing";
    public static final String KIND_NIGHT = "night_plan";
    public static final String KIND_REVIEW = "review";
    public static final String KIND_NORESPONSE = "noresponse";
    public static final String ACTION_ACK = "ack";
    public static final String ACTION_SNOOZE = "snooze";
    public static final String ACTION_QAZA_OK = "qaza_ok";

    /** Loggable prayer indices (skip Sunrise = 1). */
    static final int[] PRAYERS = {0, 2, 3, 4, 5};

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

    // =====================================================================
    // User reminders (existing API, unchanged behaviour)
    // =====================================================================

    /** Schedule a reminder. Returns the id, or -1 if the time is past. */
    public static long add(Activity a, String title, long triggerMillis) {
        if (a == null) return -1L;
        String clean = title == null || title.trim().isEmpty()
                ? "Reminder" : title.trim();
        long now = System.currentTimeMillis();
        if (triggerMillis <= now) {
            Toast.makeText(a, "That time has already passed, Hadi.",
                    Toast.LENGTH_SHORT).show();
            return -1L;
        }
        long id = now % 1000000000L;
        List<Item> items = load(a);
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

    /** All reminders for card UI, soonest first. Never null. */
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
        StringBuilder sb = new StringBuilder("Reminders:\n");
        SimpleDateFormat fmt = new SimpleDateFormat("EEE dd MMM, hh:mm a", Locale.US);
        for (Item it : keep) {
            sb.append(it.at > now ? "- " : "  ")
                    .append(fmt.format(new Date(it.at)))
                    .append(" — ").append(it.title);
            if (it.at > now) {
                sb.append(" (আর ").append(gap(it.at - now)).append(")");
            }
            if (isProtectedTitle(c, it.title)) sb.append(" [protected]");
            sb.append('\n');
        }
        return sb.toString().trim();
    }

    /**
     * Cancel one reminder by id. This is the deliberate in-app path (UI
     * tap); casual voice/text cancellation is gated in Reflex by the
     * protected-rules check before it ever reaches here.
     */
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
        // If this reminder was in the no-response protocol, stand down.
        String[] nr = noResponseState(c);
        if (nr != null && nr[1].equals(String.valueOf(id))) {
            clearNoResponse(c, "reminder cancelled");
        }
    }

    // =====================================================================
    // Arming everything (idempotent)
    // =====================================================================

    /** Re-arm user reminders, azan, briefing/night/review. Safe anytime. */
    public static void armAll(Context c) {
        if (c == null) return;
        try {
            long now = System.currentTimeMillis();
            for (Item it : load(c)) {
                if (it.at > now) armAt(c, pending(c, it.id, it.title), it.at);
            }
            armAzan(c);
            armDaily(c, KIND_BRIEFING, "briefing_enabled", true,
                    "briefing_time", "07:00", 5301);
            armDaily(c, KIND_NIGHT, "night_plan_enabled", true,
                    "night_plan_time", "22:00", 5302);
            armDaily(c, KIND_REVIEW, "review_enabled", true,
                    "review_time", "21:00", 5303);
            recoverPending(c);
        } catch (Throwable ignored) {}
    }

    private static void armAzan(Context c) {
        if (!Store.b(c, "azan_enabled", true)) return;
        // A Muse-granted azan exception pauses azan until it expires;
        // armAll runs periodically, so azan resumes on its own after.
        if (exceptionActive(c, "azan")) return;
        double[] ll = latLon(c);
        int pre = clamp(Store.i(c, "azan_pre", 0), 0, 60);
        long now = System.currentTimeMillis();
        for (int idx : PRAYERS) {
            if (!Store.b(c, "azan_" + idx, true)) continue;
            long prayerAt = nextPrayerMillis(ll, idx, now);
            if (prayerAt <= 0) continue;
            long at = prayerAt - pre * 60_000L;
            // Inside the early-reminder window already: fire at prayer
            // time itself rather than replacing today with tomorrow.
            if (at <= now) at = prayerAt;
            Intent i = routineIntent(c, KIND_AZAN, idx, 0, dateKey(at));
            armAt(c, PendingIntent.getBroadcast(c, 5000 + idx, i, piFlags()), at);
        }
    }

    private static void armDaily(Context c, String kind, String enabledKey,
                                 boolean defEnabled, String timeKey,
                                 String defTime, int requestCode) {
        if (!Store.b(c, enabledKey, defEnabled)) return;
        long at = nextDailyMillis(Store.s(c, timeKey, defTime));
        if (at <= 0) return;
        Intent i = routineIntent(c, kind, -1, 0, dateKey(at));
        armAt(c, PendingIntent.getBroadcast(c, requestCode, i, piFlags()), at);
    }

    /** After reboot/process death, resume a ladder that was mid-flight. */
    private static void recoverPending(Context c) {
        String[] p = azanPending(c);
        if (p == null) return;
        int idx = parseInt(p[0], -1);
        if (idx < 0 || prayerDone(c, idx, p[1])) {
            Store.put(c, "azan_pending", "");
            return;
        }
        long firedAt = parseLong(p[3], 0L);
        long now = System.currentTimeMillis();
        // Only recover if the next step is overdue (alarm lost), never
        // reset a step that is still legitimately counting down.
        int step = parseInt(p[2], 0);
        long due = firedAt + voiceIntervalMin(c, step) * 60_000L;
        if (due > now + 30_000L) return;
        long last = Store.l(c, "azan_recover_at", 0L);
        if (now - last < 60_000L) return;
        Store.putL(c, "azan_recover_at", now);
        // Refresh firedAt so periodic armAll does not keep deferring
        // the recovered step.
        Store.put(c, "azan_pending", idx + "|" + p[1] + "|" + step + "|" + now);
        armLadderStep(c, idx, p[1], step + 1, now + 60_000L);
    }

    static Intent routineIntent(Context c, String kind, int prayerIdx,
                                int step, String date) {
        Intent i = new Intent(c, ReminderReceiver.class);
        i.setData(Uri.parse("jarvis://" + kind + "/" + prayerIdx + "/" + date));
        i.putExtra(EXTRA_KIND, kind);
        i.putExtra(EXTRA_PRAYER, prayerIdx);
        i.putExtra(EXTRA_STEP, step);
        i.putExtra(EXTRA_DATE, date);
        return i;
    }

    static int piFlags() {
        int flags = PendingIntent.FLAG_UPDATE_CURRENT;
        if (Build.VERSION.SDK_INT >= 23) flags |= PendingIntent.FLAG_IMMUTABLE;
        return flags;
    }

    /** Exact alarm if allowed, inexact fallback; never opens UI. */
    static void armAt(Context c, PendingIntent pi, long triggerMillis) {
        try {
            AlarmManager am = (AlarmManager) c.getSystemService(Context.ALARM_SERVICE);
            if (am == null || pi == null) return;
            boolean exact = true;
            if (Build.VERSION.SDK_INT >= 31) {
                try { exact = am.canScheduleExactAlarms(); }
                catch (Exception e) { exact = false; }
            }
            if (exact && Build.VERSION.SDK_INT >= 23) {
                am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerMillis, pi);
            } else if (Build.VERSION.SDK_INT >= 23) {
                am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerMillis, pi);
            } else {
                am.set(AlarmManager.RTC_WAKEUP, triggerMillis, pi);
            }
        } catch (SecurityException e) {
            try {
                AlarmManager am = (AlarmManager) c.getSystemService(Context.ALARM_SERVICE);
                if (am != null) am.set(AlarmManager.RTC_WAKEUP, triggerMillis, pi);
            } catch (Exception ignored) {}
        } catch (Exception ignored) {}
    }

    static void cancelAlarm(Context c, PendingIntent pi) {
        try {
            AlarmManager am = (AlarmManager) c.getSystemService(Context.ALARM_SERVICE);
            if (am != null && pi != null) am.cancel(pi);
        } catch (Exception ignored) {}
    }

    // =====================================================================
    // Azan ladder
    // =====================================================================

    /** Azan just fired: remember pending, arm voice step 1, no-response. */
    public static void onAzanFired(Context c, int idx, String date) {
        // A previous prayer's qaza note still unacknowledged: count it
        // now so accounting is never lost, then replace the note.
        countPendingQaza(c, "auto-counted at next azan");
        Store.put(c, "azan_pending",
                idx + "|" + date + "|0|" + System.currentTimeMillis());
        Store.history(c, "Azan: " + Prayer.NAMES[idx]);
        if (Store.b(c, "azan_ladder_enabled", true)
                && Store.i(c, "azan_voice_max", 6) > 0) {
            armLadderStep(c, idx, date, 1,
                    System.currentTimeMillis() + voiceIntervalMin(c, 0) * 60_000L);
        }
        startNoResponse(c, KIND_AZAN, String.valueOf(idx),
                Prayer.NAMES_BN[idx] + " নামাজের সময় হয়েছে");
        armAll(c); // arm tomorrow's azan etc.
    }

    static void armLadderStep(Context c, int idx, String date, int step, long at) {
        Intent i = routineIntent(c, KIND_AZAN_VOICE, idx, step, date);
        armAt(c, PendingIntent.getBroadcast(c, 5200 + idx, i, piFlags()), at);
    }

    /**
     * One voice-reminder step fired.
     * @return phrase to speak/notify, or null if the ladder is finished
     *         (acked, logged, or max reached — qaza note set here).
     */
    public static String onAzanVoiceStep(Context c, int idx, String date, int step) {
        if (prayerDone(c, idx, date)) {
            finishLadder(c, idx, date, "acknowledged");
            return null;
        }
        int max = clamp(Store.i(c, "azan_voice_max", 6), 0, 30);
        if (step > max) {
            missPrayer(c, idx, date);
            return null;
        }
        Store.put(c, "azan_pending",
                idx + "|" + date + "|" + step + "|" + System.currentTimeMillis());
        String phrase = voicePhrase(c, idx, step);
        Store.history(c, "Azan voice reminder " + step + "/" + max
                + ": " + Prayer.NAMES[idx]);
        // Next step (or, past max, the qaza-accounting check) after one
        // more interval unless he acknowledges in between.
        armLadderStep(c, idx, date, step + 1,
                System.currentTimeMillis() + voiceIntervalMin(c, step) * 60_000L);
        return phrase;
    }

    /** OK / "namaje jacchi" / logged in UI: stop ladder + no-response. */
    public static void ackPrayer(Context c, int idx, String date, String how) {
        if (idx < 0 || idx >= Prayer.NAMES.length) return;
        if (date == null || date.isEmpty()) date = dateKey(System.currentTimeMillis());
        Store.putB(c, "azan_ack_" + date + "_" + idx, true);
        finishLadder(c, idx, date, how);
        String[] nr = noResponseState(c);
        if (nr != null && KIND_AZAN.equals(nr[0])
                && nr[1].equals(String.valueOf(idx))) {
            clearNoResponse(c, "prayer acknowledged");
        }
        ReminderReceiver.stopRingtone();
        ReminderReceiver.cancelNotif(c, ReminderReceiver.azanNotifId(idx));
        ReminderReceiver.cancelNotif(c, ReminderReceiver.CALL_NOTIF_ID);
        Store.history(c, "Prayer acknowledged: " + Prayer.NAMES[idx]
                + " (" + how + ")");
    }

    private static void finishLadder(Context c, int idx, String date, String why) {
        String[] p = azanPending(c);
        if (p != null && parseInt(p[0], -1) == idx && p[1].equals(date)) {
            Store.put(c, "azan_pending", "");
        }
        Intent i = routineIntent(c, KIND_AZAN_VOICE, idx, 0, date);
        cancelAlarm(c, PendingIntent.getBroadcast(c, 5200 + idx, i, piFlags()));
    }

    /** Ladder exhausted with no OK: missed -> qaza note for next unlock. */
    private static void missPrayer(Context c, int idx, String date) {
        finishLadder(c, idx, date, "missed");
        if (Store.b(c, "azan_qaza_note_enabled", true)) {
            Store.put(c, "qaza_note_pending", idx + "|" + date);
        } else {
            countQaza(c, idx, date);
        }
        Store.history(c, "Prayer missed (no response): " + Prayer.NAMES[idx]
                + " — qaza note pending");
        Backend.report(c, "prayer_missed",
                Prayer.NAMES[idx] + " prayer got no acknowledgement after the "
                        + "full reminder ladder. Qaza note is pending for Hadi. "
                        + "Phone: " + DeviceInfo.phoneState(c));
    }

    /** He tapped OK on the qaza note: note it in the accounting. */
    public static String ackQazaNote(Context c) {
        String raw = Store.s(c, "qaza_note_pending", "");
        if (raw.trim().isEmpty()) return null;
        String[] p = raw.split("\\|", 2);
        int idx = parseInt(p[0], -1);
        String date = p.length > 1 ? p[1] : dateKey(System.currentTimeMillis());
        Store.put(c, "qaza_note_pending", "");
        if (idx < 0) return null;
        countQaza(c, idx, date);
        ReminderReceiver.cancelNotif(c, ReminderReceiver.QAZA_NOTIF_ID);
        return Prayer.NAMES_BN[idx] + " কাযা হিসেবে নোট করে রাখলাম, boss। "
                + "সুযোগমতো পড়ে নিও। মোট কাযা এখন "
                + qazaTotal(c) + " ওয়াক্ত।";
    }

    private static void countPendingQaza(Context c, String why) {
        String raw = Store.s(c, "qaza_note_pending", "");
        if (raw.trim().isEmpty()) return;
        String[] p = raw.split("\\|", 2);
        int idx = parseInt(p[0], -1);
        if (idx >= 0) {
            countQaza(c, idx, p.length > 1 ? p[1] : dateKey(System.currentTimeMillis()));
            Store.history(c, "Qaza " + why + ": " + Prayer.NAMES[idx]);
        }
        Store.put(c, "qaza_note_pending", "");
    }

    private static void countQaza(Context c, int idx, String date) {
        String guard = "qaza_counted_" + date + "_" + idx;
        if (Store.b(c, guard, false)) return;
        Store.putB(c, guard, true);
        Store.putI(c, "qaza_" + idx, Store.i(c, "qaza_" + idx, 0) + 1);
    }

    public static int qazaTotal(Context c) {
        int total = 0;
        for (int idx : PRAYERS) total += Store.i(c, "qaza_" + idx, 0);
        return total;
    }

    /** Acked via OK or logged as prayed in the UI. */
    public static boolean prayerDone(Context c, int idx, String date) {
        return Store.b(c, "azan_ack_" + date + "_" + idx, false)
                || Store.b(c, "prayer_" + date + "_" + idx, false);
    }

    /** @return {idx, date, step, firedAt} or null. */
    public static String[] azanPending(Context c) {
        String raw = Store.s(c, "azan_pending", "");
        if (raw.trim().isEmpty()) return null;
        String[] p = raw.split("\\|", 4);
        return p.length == 4 ? p : null;
    }

    static int voiceIntervalMin(Context c, int step) {
        String csv = Store.s(c, "azan_voice_intervals", "").trim();
        if (!csv.isEmpty()) {
            String[] parts = csv.split(",");
            int v = parseInt(parts[Math.min(step, parts.length - 1)].trim(), 0);
            if (v > 0) return clamp(v, 1, 120);
        }
        return clamp(Store.i(c, "azan_voice_interval_min", 5), 1, 120);
    }

    static String voicePhrase(Context c, int idx, int step) {
        String bn = Prayer.NAMES_BN[idx];
        String custom = Store.s(c, "azan_voice_phrases", "").trim();
        if (!custom.isEmpty()) {
            String[] parts = custom.split("\\|");
            String p = parts[(step - 1) % parts.length].trim();
            if (!p.isEmpty()) return p.replace("{prayer}", bn);
        }
        String[] defaults = {
                "Boss, " + bn + " নামাজের সময় হয়ে গেছে। নামাজে যাও।",
                "Hadi, উঠেছো? " + bn + " নামাজ পড়েছো তো?",
                "Boss, " + bn + " ওয়াক্ত চলে যাচ্ছে। এখনই উঠে পড়ো।",
                "শোনো boss, নামাজটা আগে। " + bn + " পড়ে তারপর বাকি কাজ।",
                "Hadi, আমি কিন্তু আবার মনে করিয়ে দিচ্ছি — " + bn + " নামাজ।",
                "Boss, শেষবারের মতো বলছি, " + bn + " নামাজটা পড়ে নাও।"
        };
        return defaults[(step - 1) % defaults.length];
    }

    // =====================================================================
    // Protected rules
    // =====================================================================

    public static boolean protectedEnabled(Context c) {
        return Store.b(c, "protected_enabled", true);
    }

    /** Reminder titles that count as core routine. */
    public static boolean isProtectedTitle(Context c, String title) {
        if (title == null) return false;
        String t = title.toLowerCase(Locale.US);
        String csv = Store.s(c, "protected_keywords",
                "wake,alarm,azan,prayer,namaz,study,focus,routine,"
                        + "নামাজ,আজান,অ্যালার্ম,পড়া,ফজর");
        for (String k : csv.split(",")) {
            String key = k.trim().toLowerCase(Locale.US);
            if (!key.isEmpty() && t.contains(key)) return true;
        }
        return false;
    }

    /** Muse granted a one-time exception for this scope (or "all")? */
    public static boolean exceptionActive(Context c, String scope) {
        long until = Store.l(c, "protected_exception_until", 0L);
        if (until <= System.currentTimeMillis()) return false;
        String granted = Store.s(c, "protected_exception_scope", "");
        return "all".equals(granted) || granted.equals(scope);
    }

    public static String exceptionText(Context c) {
        long until = Store.l(c, "protected_exception_until", 0L);
        if (until <= System.currentTimeMillis()) return "কোনো exception চালু নেই।";
        return "Exception চালু আছে: " + Store.s(c, "protected_exception_scope", "")
                + " — " + new SimpleDateFormat("hh:mm a", Locale.US)
                .format(new Date(until)) + " পর্যন্ত। "
                + Store.s(c, "protected_exception_note", "");
    }

    /** Muse's decision arrives as a Backend command; log + apply here. */
    public static String grantException(Context c, String scope, int minutes,
                                        String note) {
        String s = scope == null || scope.trim().isEmpty()
                ? "all" : scope.trim().toLowerCase(Locale.US);
        int mins = clamp(minutes <= 0 ? 60 : minutes, 1, 24 * 60);
        long until = System.currentTimeMillis() + mins * 60_000L;
        Store.putL(c, "protected_exception_until", until);
        Store.put(c, "protected_exception_scope", s);
        Store.put(c, "protected_exception_note", note == null ? "" : note.trim());
        protectedLog(c, "Exception granted by Muse: scope=" + s
                + " minutes=" + mins + " note=" + (note == null ? "" : note.trim()));
        if ((s.equals("azan") || s.equals("all")) && azanPending(c) != null) {
            String[] p = azanPending(c);
            ackPrayer(c, parseInt(p[0], -1), p[1], "Muse exception");
        }
        armAll(c);
        return "Muse exception দিয়েছে boss — " + s + " routine "
                + mins + " মিনিটের জন্য ছাড়। তারপর আবার আগের নিয়ম।"
                + (note == null || note.trim().isEmpty() ? "" : " " + note.trim());
    }

    /**
     * Casual cancellation of core routine: refuse, log, forward to Muse.
     * @return reply for Hadi.
     */
    public static String protectedRefusal(Context c, String scope, String words) {
        protectedLog(c, "Casual cancel refused: scope=" + scope
                + " words=\"" + words + "\"");
        Backend.report(c, "protected_exception_request",
                "Hadi casually asked Jarvis to cancel core routine (scope="
                        + scope + "): \"" + words + "\". Jarvis refused and "
                        + "kept the routine. Decide: if laziness/sleepiness, "
                        + "routine stays; if genuine emergency/illness/travel, "
                        + "send command routine_exception {scope, minutes, note}. "
                        + "Phone: " + DeviceInfo.phoneState(c));
        return "Boss, এটা core routine — casual কথায় আমি বন্ধ করতে পারি না। "
                + "তোমার কথাটা Muse-কে পাঠিয়ে দিয়েছি, Muse সিদ্ধান্ত দিলে "
                + "সেই অনুযায়ী হবে। সত্যিকারের জরুরি কিছু হলে Muse-কে সরাসরি বুঝিয়ে বলো।";
    }

    static void protectedLog(Context c, String line) {
        String old = Store.s(c, "protected_log", "");
        String stamp = new SimpleDateFormat("dd MMM HH:mm", Locale.US)
                .format(new Date());
        String joined = old.isEmpty() ? stamp + " · " + line
                : old + "\n" + stamp + " · " + line;
        String[] lines = joined.split("\n");
        if (lines.length > 100) {
            StringBuilder sb = new StringBuilder();
            for (int k = lines.length - 100; k < lines.length; k++) {
                if (sb.length() > 0) sb.append('\n');
                sb.append(lines[k]);
            }
            joined = sb.toString();
        }
        Store.put(c, "protected_log", joined);
        Store.history(c, line);
    }

    // =====================================================================
    // No-response protocol
    // =====================================================================

    /** Begin watching for a response to an important reminder. */
    public static void startNoResponse(Context c, String kind, String ref,
                                       String title) {
        if (!Store.b(c, "noresponse_enabled", true)) return;
        String kinds = Store.s(c, "noresponse_kinds", "azan,reminder");
        boolean wanted = false;
        for (String k : kinds.split(",")) {
            if (k.trim().equals(kind)) { wanted = true; break; }
        }
        if (!wanted) return;
        long now = System.currentTimeMillis();
        // kind|ref|title|startedAt|stage|snoozes  (title may contain |)
        Store.put(c, "noresponse_pending", kind + "|" + ref + "|"
                + title.replace("|", "/") + "|" + now + "|0|0");
        int delay = clamp(Store.i(c, "noresponse_delay_min", 2), 1, 120);
        armNoResponseCheck(c, now + delay * 60_000L);
    }

    private static void armNoResponseCheck(Context c, long at) {
        Intent i = routineIntent(c, KIND_NORESPONSE, -1, 0,
                dateKey(System.currentTimeMillis()));
        armAt(c, PendingIntent.getBroadcast(c, 5400, i, piFlags()), at);
    }

    /** @return {kind, ref, title, startedAt, stage, snoozes} or null. */
    public static String[] noResponseState(Context c) {
        String raw = Store.s(c, "noresponse_pending", "");
        if (raw.trim().isEmpty()) return null;
        String[] p = raw.split("\\|", 6);
        return p.length == 6 ? p : null;
    }

    /** Any sign of life (command, unlock, OK) stands the protocol down. */
    public static void noteResponse(Context c, String how) {
        String[] nr = noResponseState(c);
        if (nr == null) return;
        // Azan still needs its own OK; a random command only proves he
        // is awake, so the call escalation stops but the ladder goes on.
        clearNoResponse(c, "responded (" + how + ")");
        ReminderReceiver.stopRingtone();
        ReminderReceiver.cancelNotif(c, ReminderReceiver.CALL_NOTIF_ID);
    }

    static void clearNoResponse(Context c, String why) {
        String[] nr = noResponseState(c);
        if (nr == null) return;
        Store.put(c, "noresponse_pending", "");
        Intent i = routineIntent(c, KIND_NORESPONSE, -1, 0,
                dateKey(System.currentTimeMillis()));
        cancelAlarm(c, PendingIntent.getBroadcast(c, 5400, i, piFlags()));
        Store.history(c, "No-response protocol closed: " + nr[2]
                + " — " + why);
    }

    /**
     * A no-response check fired. Escalates: report to Muse, then
     * call-style full-screen Jarvis screen + ringtone, up to the ceiling.
     * ReminderReceiver does the actual ringing/notification via callbacks
     * here to keep all state transitions in one place.
     */
    public static void onNoResponseCheck(Context c) {
        String[] nr = noResponseState(c);
        if (nr == null) return;
        String kind = nr[0], ref = nr[1], title = nr[2];
        long startedAt = parseLong(nr[3], System.currentTimeMillis());
        int stage = parseInt(nr[4], 0);
        int snoozes = parseInt(nr[5], 0);
        long now = System.currentTimeMillis();
        long waitedMin = Math.max(1L, (now - startedAt) / 60_000L);

        // Resolved in the meantime?
        if (KIND_AZAN.equals(kind)
                && prayerDone(c, parseInt(ref, -1), dateKey(startedAt))) {
            clearNoResponse(c, "prayer acknowledged");
            return;
        }

        int maxCalls = clamp(Store.i(c, "noresponse_max_calls", 3), 0, 10);
        if (stage >= maxCalls) {
            // Ceiling reached: stop ringing, flag it, log it. Never endless.
            Store.put(c, "noresponse_pending", "");
            ReminderReceiver.stopRingtone();
            ReminderReceiver.cancelNotif(c, ReminderReceiver.CALL_NOTIF_ID);
            Store.history(c, "No-response ceiling reached: " + title
                    + " (" + waitedMin + " min, " + stage + " calls)");
            Backend.report(c, "no_response_ceiling",
                    "Hadi has not responded to \"" + title + "\" for "
                            + waitedMin + " minutes despite " + stage
                            + " Jarvis call-style alerts. Escalation stopped "
                            + "at the ceiling. Possible sleep, illness or "
                            + "emergency — please check on him. Phone: "
                            + DeviceInfo.phoneState(c));
            return;
        }

        stage++;
        Store.put(c, "noresponse_pending", kind + "|" + ref + "|"
                + title.replace("|", "/") + "|" + startedAt + "|"
                + stage + "|" + snoozes);
        Store.history(c, "No response " + waitedMin + " min: " + title
                + " — Jarvis call " + stage + "/" + maxCalls);
        Backend.report(c, "no_response",
                "Hadi response dicche na: \"" + title + "\" — no response for "
                        + waitedMin + " minutes. Jarvis call-style alert "
                        + stage + "/" + maxCalls + " now. Phone: "
                        + DeviceInfo.phoneState(c));
        ReminderReceiver.postCallStyle(c, title,
                "Jarvis reminder — this is Jarvis, not a real call. "
                        + waitedMin + " minute dhore response pacchi na, boss.");
        ReminderReceiver.playCallRingtone(c);
        Reflex.speak(c, "Boss, " + title + "। Response dao, "
                + waitedMin + " minute hoye gelo।");
        int interval = clamp(Store.i(c, "noresponse_call_interval_min", 3), 1, 60);
        armNoResponseCheck(c, now + interval * 60_000L);
    }

    /** Snooze button on the call screen / reminder. */
    public static String snoozeNoResponse(Context c) {
        String[] nr = noResponseState(c);
        if (nr == null) return "Snooze করার মতো কিছু নেই, boss।";
        int snoozes = parseInt(nr[5], 0);
        int maxSnooze = clamp(Store.i(c, "noresponse_max_snooze", 3), 0, 10);
        ReminderReceiver.stopRingtone();
        ReminderReceiver.cancelNotif(c, ReminderReceiver.CALL_NOTIF_ID);
        if (snoozes >= maxSnooze) {
            Store.history(c, "Snooze refused (max reached): " + nr[2]);
            return "Boss, snooze-এর limit শেষ। এবার উঠতেই হবে।";
        }
        int mins = clamp(Store.i(c, "noresponse_snooze_min", 10), 1, 120);
        Store.put(c, "noresponse_pending", nr[0] + "|" + nr[1] + "|"
                + nr[2].replace("|", "/") + "|" + nr[3] + "|" + nr[4]
                + "|" + (snoozes + 1));
        armNoResponseCheck(c, System.currentTimeMillis() + mins * 60_000L);
        Store.history(c, "Snoozed " + mins + " min: " + nr[2]);
        return "ঠিক আছে boss, " + mins + " মিনিট পরে আবার মনে করিয়ে দেবো।";
    }

    /** OK button: acknowledge whatever is pending (azan/reminder/call). */
    public static String ackPending(Context c, String how) {
        String[] p = azanPending(c);
        if (p != null) {
            int idx = parseInt(p[0], -1);
            if (idx < 0 || idx >= Prayer.NAMES.length) {
                Store.put(c, "azan_pending", "");
            } else {
                ackPrayer(c, idx, p[1], how);
                return "ঠিক আছে boss, " + Prayer.NAMES_BN[idx]
                        + " নামাজে যাচ্ছো — নোট করে রাখলাম।";
            }
        }
        String[] nr = noResponseState(c);
        if (nr != null) {
            String title = nr[2];
            clearNoResponse(c, "acknowledged (" + how + ")");
            ReminderReceiver.stopRingtone();
            ReminderReceiver.cancelNotif(c, ReminderReceiver.CALL_NOTIF_ID);
            return "ঠিক আছে boss, বুঝেছি — " + title;
        }
        String qaza = ackQazaNote(c);
        if (qaza != null) return qaza;
        return null;
    }

    public static boolean anythingPending(Context c) {
        return azanPending(c) != null || noResponseState(c) != null
                || !Store.s(c, "qaza_note_pending", "").trim().isEmpty();
    }

    // =====================================================================
    // Unlock: qaza note + optional briefing-on-unlock
    // =====================================================================

    public static void onUnlock(Context c) {
        try {
            noteResponse(c, "unlock");
            String raw = Store.s(c, "qaza_note_pending", "");
            if (!raw.trim().isEmpty()
                    && Store.b(c, "azan_qaza_note_enabled", true)) {
                String[] p = raw.split("\\|", 2);
                int idx = parseInt(p[0], -1);
                if (idx >= 0) {
                    String msg = "Boss, " + Prayer.NAMES_BN[idx]
                            + " নামাজটা কাযা হয়ে গেছে। OK বললেই কাযা "
                            + "হিসেবে নোট করে রাখবো।";
                    ReminderReceiver.postQazaNote(c, msg);
                    Reflex.speak(c, msg);
                }
            }
            if (Store.b(c, "briefing_on_unlock", false)
                    && Store.b(c, "briefing_enabled", true)) {
                String today = dateKey(System.currentTimeMillis());
                long due = todayMillis(Store.s(c, "briefing_time", "07:00"));
                if (due > 0 && System.currentTimeMillis() >= due
                        && !today.equals(Store.s(c, "briefing_last_date", ""))) {
                    ReminderReceiver.deliverDaily(c, KIND_BRIEFING);
                }
            }
        } catch (Throwable ignored) {}
    }

    // =====================================================================
    // Briefing / night plan / review (local generated)
    // =====================================================================

    public static String briefingText(Context c) {
        StringBuilder sb = new StringBuilder();
        sb.append("শুভ সকাল, Hadi। ").append(dateLine()).append('\n');
        double[] ll = latLon(c);
        Calendar now = Calendar.getInstance();
        sb.append("নামাজ: ").append(Prayer.summary(ll[0], ll[1], now)).append('\n');
        sb.append("পরের নামাজ: ").append(Prayer.next(ll[0], ll[1], now)).append('\n');
        int qaza = qazaTotal(c);
        if (qaza > 0) sb.append("কাযা বাকি: ").append(qaza).append(" ওয়াক্ত।\n");
        List<Item> today = todaysReminders(c);
        if (today.isEmpty()) {
            sb.append("আজ কোনো reminder set করা নেই।\n");
        } else {
            sb.append("আজকের reminder:\n");
            SimpleDateFormat fmt = new SimpleDateFormat("hh:mm a", Locale.US);
            for (Item it : today) {
                sb.append("- ").append(fmt.format(new Date(it.at)))
                        .append(" ").append(it.title).append('\n');
            }
        }
        int important = JarvisNotificationListenerService.importantCount(c);
        if (important > 0) {
            sb.append("Important notification জমেছে ").append(important)
                    .append("টা — \"important notifications\" বললেই দেখাচ্ছি।\n");
        }
        sb.append("ফোন: ").append(DeviceInfo.phoneState(c)).append('\n');
        sb.append(FocusStore.state(c));
        if (Store.l(c, "protected_exception_until", 0L)
                > System.currentTimeMillis()) {
            sb.append('\n').append(exceptionText(c));
        }
        return sb.toString().trim();
    }

    public static String nightPlanText(Context c) {
        StringBuilder sb = new StringBuilder();
        sb.append("রাতের প্ল্যান, boss। ").append(dateLine()).append('\n');
        double[] ll = latLon(c);
        Calendar tomorrow = Calendar.getInstance();
        tomorrow.add(Calendar.DAY_OF_MONTH, 1);
        String fajr = Prayer.times(ll[0], ll[1], tomorrow)[0];
        sb.append("কাল ফজর ").append(fajr)
                .append(" — azan ladder চালু থাকবে।\n");
        List<Item> upcoming = new ArrayList<>();
        long now = System.currentTimeMillis();
        for (Item it : items(c)) if (it.at > now) upcoming.add(it);
        if (upcoming.isEmpty()) {
            sb.append("কালকের জন্য কোনো reminder নেই। কিছু set করতে চাইলে বলো।\n");
        } else {
            sb.append("সামনের reminder:\n");
            SimpleDateFormat fmt = new SimpleDateFormat("EEE hh:mm a", Locale.US);
            int shown = 0;
            for (Item it : upcoming) {
                if (shown++ >= 5) break;
                sb.append("- ").append(fmt.format(new Date(it.at)))
                        .append(" ").append(it.title).append('\n');
            }
        }
        int[] prayer = prayerCount(c, Calendar.getInstance());
        sb.append("আজ নামাজ log হয়েছে ").append(prayer[0]).append("/")
                .append(prayer[1]).append(" ওয়াক্ত।");
        int qaza = qazaTotal(c);
        if (qaza > 0) sb.append(" কাযা বাকি ").append(qaza).append(" ওয়াক্ত।");
        sb.append('\n').append("ফোন: ").append(DeviceInfo.phoneState(c));
        sb.append("\nএবার ঘুমের প্রস্তুতি নাও, boss। শুভ রাত্রি।");
        return sb.toString().trim();
    }

    public static String reviewText(Context c) {
        StringBuilder sb = new StringBuilder();
        sb.append("দিনের হিসাব, boss। ").append(dateLine()).append('\n');
        int[] prayer = prayerCount(c, Calendar.getInstance());
        sb.append("নামাজ: ").append(prayer[0]).append("/").append(prayer[1])
                .append(" ওয়াক্ত log হয়েছে।");
        int qaza = qazaTotal(c);
        if (qaza > 0) sb.append(" কাযা বাকি ").append(qaza).append(" ওয়াক্ত।");
        sb.append('\n');
        int fired = 0;
        for (String line : Store.historyText(c).split("\n")) {
            if (line.contains("Reminder fired")) fired++;
        }
        sb.append("Reminder fired (recent history): ").append(fired).append('\n');
        int important = JarvisNotificationListenerService.importantCount(c);
        sb.append("Important notification আজ: ").append(important).append("টা।\n");
        sb.append("ফোন: ").append(DeviceInfo.phoneState(c)).append('\n');
        sb.append(FocusStore.state(c));
        String log = Store.s(c, "protected_log", "");
        if (!log.trim().isEmpty()) {
            String[] lines = log.split("\n");
            sb.append("\nRoutine log (সর্বশেষ): ").append(lines[lines.length - 1]);
        }
        sb.append("\nকালকের প্ল্যান রাতে ").append(Store.s(c, "night_plan_time", "22:00"))
                .append("-এ দিচ্ছি।");
        return sb.toString().trim();
    }

    /** {loggedOrAcked, total} prayers for a day. */
    static int[] prayerCount(Context c, Calendar day) {
        String date = dateKey(day.getTimeInMillis());
        int done = 0;
        for (int idx : PRAYERS) if (prayerDone(c, idx, date)) done++;
        return new int[]{done, PRAYERS.length};
    }

    private static List<Item> todaysReminders(Context c) {
        List<Item> out = new ArrayList<>();
        Calendar start = Calendar.getInstance();
        start.set(Calendar.HOUR_OF_DAY, 0);
        start.set(Calendar.MINUTE, 0);
        start.set(Calendar.SECOND, 0);
        long dayStart = start.getTimeInMillis();
        long dayEnd = dayStart + 24L * 3600_000L;
        for (Item it : items(c)) {
            if (it.at >= dayStart && it.at < dayEnd) out.add(it);
        }
        return out;
    }

    private static String dateLine() {
        return new SimpleDateFormat("EEEE, dd MMM yyyy", Locale.US)
                .format(new Date());
    }

    // =====================================================================
    // Alarm arming helpers (existing reminder path)
    // =====================================================================

    private static void arm(Activity a, long id, String title,
                            long triggerMillis, boolean tellUser) {
        PendingIntent pi = pending(a, id, title);
        boolean exactAllowed = true;
        if (Build.VERSION.SDK_INT >= 31) {
            try {
                AlarmManager am = (AlarmManager) a.getSystemService(Context.ALARM_SERVICE);
                exactAllowed = am != null && am.canScheduleExactAlarms();
            } catch (Exception e) {
                exactAllowed = false;
            }
        }
        armAt(a, pi, triggerMillis);
        if (!exactAllowed && tellUser) {
            Toast.makeText(a, "Allow exact alarms so reminders fire on time.",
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

    private static PendingIntent pending(Context c, long id, String title) {
        Intent i = new Intent(c, ReminderReceiver.class);
        i.setData(Uri.parse("jarvis://" + KIND_REMINDER + "/" + id));
        i.putExtra(EXTRA_ID, id);
        i.putExtra(EXTRA_TITLE, title);
        i.putExtra(EXTRA_KIND, KIND_REMINDER);
        return PendingIntent.getBroadcast(c, (int) (id & 0x7fffffff), i, piFlags());
    }

    // =====================================================================
    // Storage + small helpers
    // =====================================================================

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

    static String dateKey(long millis) {
        return new SimpleDateFormat("yyyyMMdd", Locale.US).format(new Date(millis));
    }

    static double[] latLon(Context c) {
        double lat = parseDouble(Store.s(c, "lat",
                Store.s(c, "latitude", "")), 23.8103);
        double lon = parseDouble(Store.s(c, "lon",
                Store.s(c, "longitude", "")), 90.4125);
        return new double[]{lat, lon};
    }

    private static long nextPrayerMillis(double[] ll, int idx, long after) {
        for (int add = 0; add <= 2; add++) {
            Calendar day = Calendar.getInstance();
            day.setTimeInMillis(after);
            day.add(Calendar.DAY_OF_MONTH, add);
            String hhmm = Prayer.times(ll[0], ll[1], day)[idx];
            long at = atTime(day, hhmm);
            if (at > after) return at;
        }
        return -1L;
    }

    private static long nextDailyMillis(String hhmm) {
        long today = todayMillis(hhmm);
        if (today <= 0) return -1L;
        return today > System.currentTimeMillis()
                ? today : today + 24L * 3600_000L;
    }

    static long todayMillis(String hhmm) {
        return atTime(Calendar.getInstance(), hhmm);
    }

    private static long atTime(Calendar day, String hhmm) {
        try {
            String[] p = hhmm.trim().split(":");
            Calendar c = (Calendar) day.clone();
            c.set(Calendar.HOUR_OF_DAY, Integer.parseInt(p[0].trim()));
            c.set(Calendar.MINUTE, Integer.parseInt(p[1].trim()));
            c.set(Calendar.SECOND, 0);
            c.set(Calendar.MILLISECOND, 0);
            return c.getTimeInMillis();
        } catch (Exception e) {
            return -1L;
        }
    }

    static int clamp(int v, int min, int max) {
        return Math.max(min, Math.min(max, v));
    }

    static int parseInt(String s, int def) {
        try { return Integer.parseInt(s.trim()); }
        catch (Exception e) { return def; }
    }

    static long parseLong(String s, long def) {
        try { return Long.parseLong(s.trim()); }
        catch (Exception e) { return def; }
    }

    private static double parseDouble(String s, double def) {
        try {
            if (s == null || s.trim().isEmpty()) return def;
            return Double.parseDouble(s.trim());
        } catch (NumberFormatException e) {
            return def;
        }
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
