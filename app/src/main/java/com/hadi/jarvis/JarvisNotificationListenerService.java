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

/**
 * Keeps a deduped digest of incoming notifications in Store "notifDigest"
 * (newest first, max 50 lines) so Jarvis can answer "কী কী notification
 * আসছে?" without Hadi opening every app. Own notifications, group
 * summaries and empty/ongoing system noise are skipped.
 *
 * Manifest:
 *   <service android:name=".JarvisNotificationListenerService"
 *       android:exported="true"
 *       android:label="Jarvis Notifications"
 *       android:permission="android.permission.BIND_NOTIFICATION_LISTENER_SERVICE">
 *     <intent-filter>
 *       <action android:name="android.service.notification.NotificationListenerService"/>
 *     </intent-filter>
 *   </service>
 */
public final class JarvisNotificationListenerService
        extends NotificationListenerService {

    public static final String KEY_DIGEST = "notifDigest";
    private static final int MAX_LINES = 50;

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

        String app = appLabel(pkg);
        String stamp = new SimpleDateFormat("dd MMM HH:mm", Locale.US)
                .format(new Date(sbn.getPostTime()));
        StringBuilder line = new StringBuilder();
        line.append(stamp).append(" · ").append(app);
        if (!title.isEmpty()) line.append(" — ").append(title);
        if (!text.isEmpty() && !text.equals(title)) {
            line.append(": ").append(truncate(text, 180));
        }
        addToDigest(line.toString());
    }

    /** Prepend, dedupe identical content (ignoring timestamp), cap at 50. */
    private void addToDigest(String line) {
        String old = Store.s(this, KEY_DIGEST, "");
        String content = contentOf(line);
        StringBuilder sb = new StringBuilder(line);
        int kept = 1;
        if (!old.trim().isEmpty()) {
            for (String prev : old.split("\n")) {
                if (kept >= MAX_LINES) break;
                String p = prev.trim();
                if (p.isEmpty()) continue;
                if (contentOf(p).equals(content)) continue; // duplicate
                sb.append('\n').append(p);
                kept++;
            }
        }
        Store.put(this, KEY_DIGEST, sb.toString());
        Store.putL(this, "notifDigestAt", System.currentTimeMillis());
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
        return s.length() <= max ? s : s.substring(0, max - 1) + "…";
    }

    /** Digest text for the UI / Reflex (extra helper). */
    public static String digestText(android.content.Context c) {
        String d = Store.s(c, KEY_DIGEST, "");
        if (d.trim().isEmpty()) {
            return "কোনো notification জমা হয়নি। Notification access চালু আছে তো? "
                    + "Permissions থেকে check করো।";
        }
        return "🔔 সাম্প্রতিক notifications:\n" + d;
    }
}
