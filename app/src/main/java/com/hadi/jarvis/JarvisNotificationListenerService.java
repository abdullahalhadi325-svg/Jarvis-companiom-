package com.hadi.jarvis;

import android.app.Notification;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.os.Bundle;
import android.service.notification.NotificationListenerService;
import android.service.notification.StatusBarNotification;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Notification triage (v28): every notification goes to the digest
 * (Store "notifDigest", newest first, max 50); important ones also go
 * to "notifImportant" (max 30) and can alert immediately. OTP codes are
 * detected and masked everywhere — the code itself is never stored,
 * shown or spoken.
 *
 * Settings (Store keys, defaults only when unset):
 *  notif_triage_enabled(T) notif_important_alert(T)
 *  notif_important_speak(F) notif_alert_gap_sec(60)
 *  notif_important_apps(csv of package fragments)
 *  notif_important_keywords(csv) notif_important_senders(csv)
 *  otp_alert_enabled(T)
 *
 * Manifest service declaration already exists (BIND_NOTIFICATION_LISTENER_SERVICE).
 */
public final class JarvisNotificationListenerService
        extends NotificationListenerService {

    public static final String KEY_DIGEST = "notifDigest";
    public static final String KEY_IMPORTANT = "notifImportant";
    private static final int MAX_LINES = 50;
    private static final int MAX_IMPORTANT = 30;
    private static final String IMPORTANT_CHANNEL = "jarvis_important_v28";
    private static final int IMPORTANT_NOTIF_ID = 2500;

    private static final Pattern OTP_WORD = Pattern.compile(
            "(?i)\\b(otp|one[- ]?time|verification code|verify code|"
                    + "security code|login code|pin code|code is|code:)"
                    + "|ওটিপি|ভেরিফিকেশন কোড|কোডটি|কোড হলো");
    private static final Pattern CODE_DIGITS = Pattern.compile(
            "(?<![0-9])([0-9]{4,8})(?![0-9])");

    @Override
    public void onListenerConnected() {
        super.onListenerConnected();
        Store.putB(this, "notifListenerOn", true);
    }

    @Override
    public void onListenerDisconnected() {
        Store.putB(this, "notifListenerOn", false);
        super.onListenerDisconnected();
    }

    @Override
    public void onNotificationPosted(StatusBarNotification sbn) {
        if (sbn == null) return;
        String pkg = sbn.getPackageName();
        if (pkg == null || pkg.equals(getPackageName())) return;
        if (pkg.equals("android") || pkg.equals("com.android.systemui")) return;

        Notification n = sbn.getNotification();
        if (n == null) return;
        if ((n.flags & Notification.FLAG_GROUP_SUMMARY) != 0) return;
        if (sbn.isOngoing()) return;

        Bundle extras = n.extras;
        String title = "";
        String text = "";
        if (extras != null) {
            CharSequence t = extras.getCharSequence(Notification.EXTRA_TITLE);
            if (t != null) title = t.toString();
            CharSequence big = extras.getCharSequence(Notification.EXTRA_BIG_TEXT);
            CharSequence txt = extras.getCharSequence(Notification.EXTRA_TEXT);
            if (big != null && big.length() > 0) text = big.toString();
            else if (txt != null) text = txt.toString();
        }
        title = clean(title);
        text = clean(text);
        if (title.isEmpty() && text.isEmpty()) return;

        // OTP: mask the code before anything is stored or shown.
        boolean otp = isOtp(title, text);
        if (otp) {
            title = maskCodes(title);
            text = maskCodes(text);
        }
        title = Reflex.stripEmoji(title);
        text = Reflex.stripEmoji(text);

        String app = appLabel(pkg);
        String stamp = new SimpleDateFormat("dd MMM HH:mm", Locale.US)
                .format(new Date(sbn.getPostTime()));
        StringBuilder line = new StringBuilder();
        line.append(stamp).append(" · ").append(app);
        if (otp) line.append(" [OTP masked]");
        if (!title.isEmpty()) line.append(" — ").append(title);
        if (!text.isEmpty() && !text.equals(title)) {
            line.append(": ").append(truncate(text, 180));
        }
        addToList(KEY_DIGEST, line.toString(), MAX_LINES);
        Store.putL(this, "notifDigestAt", System.currentTimeMillis());

        boolean important = otp
                || isImportant(pkg, app, title, text, n.category);
        if (!important || !Store.b(this, "notif_triage_enabled", true)) return;

        addToList(KEY_IMPORTANT, line.toString(), MAX_IMPORTANT);
        bumpImportantCount();
        Store.history(this, "Important notification: " + app
                + (otp ? " (OTP masked)" : " — " + truncate(title, 60)));

        if (otp && !Store.b(this, "otp_alert_enabled", true)) return;
        if (!Store.b(this, "notif_important_alert", true)) return;
        // Throttle alerts per app so a burst does not spam Hadi.
        String gapKey = "notif_alert_at_" + pkg.replace('.', '_');
        long now = System.currentTimeMillis();
        long gapMs = Schedule.clamp(
                Store.i(this, "notif_alert_gap_sec", 60), 0, 3600) * 1000L;
        if (now - Store.l(this, gapKey, 0L) < gapMs) return;
        Store.putL(this, gapKey, now);

        String alertTitle = otp ? "Jarvis — OTP esheche" : "Jarvis — important";
        String alertBody = otp
                ? app + " theke OTP esheche, boss. Code ta lukiye rekhechi — "
                        + "app-e giye dekho."
                : app + (title.isEmpty() ? "" : " — " + title)
                        + (text.isEmpty() ? "" : ": " + truncate(text, 140));
        Notification.Builder b = ReminderReceiver.builder(this,
                IMPORTANT_CHANNEL, "Jarvis important alerts",
                "Important notification triage alerts");
        b.setSmallIcon(android.R.drawable.ic_dialog_alert)
                .setContentTitle(alertTitle)
                .setContentText(alertBody)
                .setStyle(new Notification.BigTextStyle().bigText(alertBody))
                .setCategory(Notification.CATEGORY_MESSAGE)
                .setAutoCancel(true)
                .setVisibility(Notification.VISIBILITY_PRIVATE);
        ReminderReceiver.notify(this,
                IMPORTANT_NOTIF_ID + Math.abs(pkg.hashCode() % 100), b.build());
        if (Store.b(this, "notif_important_speak", false)) {
            Reflex.speak(this, alertBody);
        }
    }

    // =====================================================================
    // Triage rules
    // =====================================================================

    private boolean isImportant(String pkg, String app, String title,
                                String text, String category) {
        if (category != null) {
            if (Notification.CATEGORY_CALL.equals(category)
                    || Notification.CATEGORY_ALARM.equals(category)
                    || Notification.CATEGORY_EVENT.equals(category)
                    || Notification.CATEGORY_REMINDER.equals(category)) {
                return true;
            }
        }
        String apps = Store.s(this, "notif_important_apps",
                "com.facebook.orca,com.whatsapp,com.google.android.gm,"
                        + "org.telegram,com.instagram.android,"
                        + "com.bKash,com.android.mms,com.google.android.apps.messaging");
        String p = pkg.toLowerCase(Locale.US);
        for (String a : apps.split(",")) {
            String key = a.trim().toLowerCase(Locale.US);
            if (!key.isEmpty() && p.contains(key)) return true;
        }
        String hay = (app + " " + title + " " + text).toLowerCase(Locale.US);
        String keywords = Store.s(this, "notif_important_keywords",
                "urgent,emergency,fbvs,payment,bank,bkash,deadline,"
                        + "জরুরি,টাকা পাঠিয়েছে,পেমেন্ট");
        for (String k : keywords.split(",")) {
            String key = k.trim().toLowerCase(Locale.US);
            if (!key.isEmpty() && hay.contains(key)) return true;
        }
        String senders = Store.s(this, "notif_important_senders", "");
        String t = title.toLowerCase(Locale.US);
        for (String s : senders.split(",")) {
            String key = s.trim().toLowerCase(Locale.US);
            if (!key.isEmpty() && t.contains(key)) return true;
        }
        return false;
    }

    static boolean isOtp(String title, String text) {
        String hay = title + " " + text;
        return OTP_WORD.matcher(hay).find()
                && CODE_DIGITS.matcher(hay).find();
    }

    /** Replace every 4-8 digit code with ****. Never returns the code. */
    static String maskCodes(String s) {
        if (s == null) return "";
        Matcher m = CODE_DIGITS.matcher(s);
        StringBuffer sb = new StringBuffer();
        while (m.find()) {
            m.appendReplacement(sb, "****");
        }
        m.appendTail(sb);
        return sb.toString();
    }

    // =====================================================================
    // Storage helpers
    // =====================================================================

    /** Prepend, dedupe identical content (ignoring timestamp), cap lines. */
    private void addToList(String key, String line, int max) {
        String old = Store.s(this, key, "");
        String content = contentOf(line);
        StringBuilder sb = new StringBuilder(line);
        int kept = 1;
        if (!old.trim().isEmpty()) {
            for (String prev : old.split("\n")) {
                if (kept >= max) break;
                String p = prev.trim();
                if (p.isEmpty()) continue;
                if (contentOf(p).equals(content)) continue;
                sb.append('\n').append(p);
                kept++;
            }
        }
        Store.put(this, key, sb.toString());
    }

    private void bumpImportantCount() {
        String today = Schedule.dateKey(System.currentTimeMillis());
        if (!today.equals(Store.s(this, "notif_important_date", ""))) {
            Store.put(this, "notif_important_date", today);
            Store.putI(this, "notif_important_count", 0);
        }
        Store.putI(this, "notif_important_count",
                Store.i(this, "notif_important_count", 0) + 1);
    }

    /** Important notifications counted today (0 after midnight rollover). */
    public static int importantCount(android.content.Context c) {
        String today = Schedule.dateKey(System.currentTimeMillis());
        if (!today.equals(Store.s(c, "notif_important_date", ""))) return 0;
        return Store.i(c, "notif_important_count", 0);
    }

    /** Line without its leading "dd MMM HH:mm · " stamp, for dedupe. */
    private static String contentOf(String line) {
        int idx = line.indexOf(" · ");
        return idx >= 0 ? line.substring(idx + 3).trim() : line.trim();
    }

    private String appLabel(String pkg) {
        try {
            PackageManager pm = getPackageManager();
            ApplicationInfo ai = pm.getApplicationInfo(pkg, 0);
            CharSequence label = pm.getApplicationLabel(ai);
            if (label != null && label.length() > 0) return label.toString();
        } catch (Exception ignored) {}
        return pkg;
    }

    private static String clean(String s) {
        if (s == null) return "";
        return s.replace('\n', ' ').replace('\r', ' ')
                .replaceAll("\\s+", " ").trim();
    }

    private static String truncate(String s, int max) {
        return s.length() <= max ? s : s.substring(0, max - 1) + "...";
    }

    // =====================================================================
    // Text for UI / Reflex
    // =====================================================================

    /** Important first, then the general digest. */
    public static String digestText(android.content.Context c) {
        String important = Store.s(c, KEY_IMPORTANT, "");
        String digest = Store.s(c, KEY_DIGEST, "");
        if (digest.trim().isEmpty() && important.trim().isEmpty()) {
            return "কোনো notification জমা হয়নি। Notification access চালু আছে তো? "
                    + "Permissions থেকে check করো।";
        }
        StringBuilder sb = new StringBuilder();
        if (!important.trim().isEmpty()) {
            sb.append("Important notifications:\n").append(important).append('\n');
        }
        if (!digest.trim().isEmpty()) {
            sb.append("সাম্প্রতিক notifications:\n").append(digest);
        }
        return sb.toString().trim();
    }

    public static String importantText(android.content.Context c) {
        String important = Store.s(c, KEY_IMPORTANT, "");
        if (important.trim().isEmpty()) {
            return "Important notification কিছু জমা হয়নি, boss।";
        }
        return "Important notifications (আজ " + importantCount(c) + "টা):\n"
                + important;
    }
}
