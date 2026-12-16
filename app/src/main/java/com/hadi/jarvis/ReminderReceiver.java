package com.hadi.jarvis;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.media.AudioAttributes;
import android.media.Ringtone;
import android.media.RingtoneManager;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.Vibrator;

/**
 * Fires everything Schedule arms: user reminders, the azan ladder
 * (custom azan once, then voice steps), wake briefing / night plan /
 * review, no-response checks, and notification button actions
 * (OK / Snooze / qaza OK). No emoji in any notification text.
 *
 * Channels are silent on purpose: sound is played manually so the azan
 * plays exactly once at the configured volume and stops on OK, instead
 * of channel sound + ringtone doubling up.
 * Manifest: <receiver android:name=".ReminderReceiver" android:exported="false"/>
 */
public final class ReminderReceiver extends BroadcastReceiver {

    public static final String CHANNEL_ID = "jarvis_reminders_v28";
    public static final String CALL_CHANNEL_ID = "jarvis_call_v28";
    public static final int CALL_NOTIF_ID = 2200;
    public static final int QAZA_NOTIF_ID = 2400;
    public static final int BRIEFING_NOTIF_ID = 2301;
    public static final int NIGHT_NOTIF_ID = 2302;
    public static final int REVIEW_NOTIF_ID = 2303;

    private static Ringtone playing;
    private static final Handler HANDLER = new Handler(Looper.getMainLooper());
    private static Runnable stopTask;

    public static int azanNotifId(int idx) { return 2100 + idx; }

    @Override
    public void onReceive(Context context, Intent intent) {
        if (intent == null) return;
        String action = intent.getStringExtra(Schedule.EXTRA_ACTION);
        String kind = intent.getStringExtra(Schedule.EXTRA_KIND);
        int idx = intent.getIntExtra(Schedule.EXTRA_PRAYER, -1);
        String date = intent.getStringExtra(Schedule.EXTRA_DATE);
        if (date == null || date.isEmpty()) {
            date = Schedule.dateKey(System.currentTimeMillis());
        }

        if (Schedule.ACTION_ACK.equals(action)) {
            String reply = Schedule.ackPending(context, "notification OK");
            if (reply != null) Reflex.speak(context, reply);
            return;
        }
        if (Schedule.ACTION_SNOOZE.equals(action)) {
            Reflex.speak(context, Schedule.snoozeNoResponse(context));
            return;
        }
        if (Schedule.ACTION_QAZA_OK.equals(action)) {
            String reply = Schedule.ackQazaNote(context);
            if (reply != null) Reflex.speak(context, reply);
            return;
        }

        if (kind == null) kind = Schedule.KIND_REMINDER;
        switch (kind) {
            case Schedule.KIND_AZAN:
                onAzan(context, idx, date);
                break;
            case Schedule.KIND_AZAN_VOICE:
                onAzanVoice(context, idx, date,
                        intent.getIntExtra(Schedule.EXTRA_STEP, 1));
                break;
            case Schedule.KIND_BRIEFING:
            case Schedule.KIND_NIGHT:
            case Schedule.KIND_REVIEW:
                deliverDaily(context, kind);
                Schedule.armAll(context);
                break;
            case Schedule.KIND_NORESPONSE:
                Schedule.onNoResponseCheck(context);
                break;
            default:
                onReminder(context, intent);
                break;
        }
    }

    // =====================================================================
    // User reminder
    // =====================================================================

    private void onReminder(Context context, Intent intent) {
        long id = intent.getLongExtra(Schedule.EXTRA_ID, 0L);
        String title = intent.getStringExtra(Schedule.EXTRA_TITLE);
        if (title == null || title.trim().isEmpty()) title = "Reminder";
        title = title.trim();

        Uri sound = soundUri(context);
        Notification.Builder b = builder(context, CHANNEL_ID,
                "Jarvis reminders", "Reminder and azan alerts");
        b.setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
                .setContentTitle(title)
                .setContentText("Hadi, it's time.")
                .setStyle(new Notification.BigTextStyle()
                        .bigText(title + "\nHadi, it's time."))
                .setCategory(Notification.CATEGORY_ALARM)
                .setAutoCancel(true)
                .setVisibility(Notification.VISIBILITY_PUBLIC);
        PendingIntent tap = tapIntent(context, (int) (id & 0x7fffffff));
        if (tap != null) {
            b.setContentIntent(tap);
            try { b.setFullScreenIntent(tap, true); } catch (Exception ignored) {}
        }
        b.addAction(android.R.drawable.ic_menu_close_clear_cancel, "OK",
                actionIntent(context, Schedule.ACTION_ACK, 7101));
        b.addAction(android.R.drawable.ic_lock_idle_alarm, "Snooze",
                actionIntent(context, Schedule.ACTION_SNOOZE, 7102));
        notify(context, (int) (2000 + (id & 0x3fffffff)), b.build());

        playRingtone(context, sound,
                Schedule.clamp(Store.i(context, "reminder_play_sec", 60), 5, 600),
                Store.i(context, "azan_volume", 80));
        vibrate(context);
        Reflex.speak(context, "Boss, reminder: " + title);

        if (id != 0L) Schedule.remove(context, id);
        Store.history(context, "Reminder fired: " + title);
        Schedule.startNoResponse(context, Schedule.KIND_REMINDER,
                String.valueOf(id), title);
    }

    // =====================================================================
    // Azan ladder
    // =====================================================================

    private void onAzan(Context context, int idx, String date) {
        if (idx < 0 || idx >= Prayer.NAMES.length) return;
        if (!Store.b(context, "azan_enabled", true)
                || !Store.b(context, "azan_" + idx, true)
                || Schedule.exceptionActive(context, "azan")) {
            Schedule.armAll(context);
            return;
        }
        String bn = Prayer.NAMES_BN[idx];
        Notification.Builder b = builder(context, CHANNEL_ID,
                "Jarvis reminders", "Reminder and azan alerts");
        b.setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
                .setContentTitle(bn + " নামাজের সময় হয়েছে")
                .setContentText("Boss, নামাজে যাও। OK চাপলেই reminder বন্ধ।")
                .setStyle(new Notification.BigTextStyle().bigText(
                        bn + " নামাজের সময় হয়েছে, boss। নামাজে যাও — "
                                + "OK চাপলে আর মনে করিয়ে দেবো না।"))
                .setCategory(Notification.CATEGORY_ALARM)
                .setOngoing(true)
                .setVisibility(Notification.VISIBILITY_PUBLIC);
        PendingIntent tap = tapIntent(context, 7200 + idx);
        if (tap != null) {
            b.setContentIntent(tap);
            try { b.setFullScreenIntent(tap, true); } catch (Exception ignored) {}
        }
        b.addAction(android.R.drawable.ic_menu_close_clear_cancel,
                "OK, নামাজে যাচ্ছি",
                actionIntent(context, Schedule.ACTION_ACK, 7201));
        b.addAction(android.R.drawable.ic_lock_idle_alarm, "Snooze",
                actionIntent(context, Schedule.ACTION_SNOOZE, 7202));
        notify(context, azanNotifId(idx), b.build());

        // Custom azan, once, then it stops (ladder voice takes over).
        playRingtone(context, soundUri(context),
                Schedule.clamp(Store.i(context, "azan_play_sec", 90), 5, 900),
                Store.i(context, "azan_volume", 80));
        if (Store.b(context, "azan_vibrate", true)) vibrate(context);
        if (Store.b(context, "azan_voice_at_azan", false)) {
            Reflex.speak(context, "Boss, " + bn + " নামাজের সময় হয়ে গেছে, নামাজে যাও।");
        }
        Schedule.onAzanFired(context, idx, date);
    }

    private void onAzanVoice(Context context, int idx, String date, int step) {
        if (idx < 0 || idx >= Prayer.NAMES.length) return;
        String phrase = Schedule.onAzanVoiceStep(context, idx, date, step);
        if (phrase == null) {
            // Acked/logged, or ladder exhausted -> qaza note is pending.
            cancelNotif(context, azanNotifId(idx));
            stopRingtone();
            return;
        }
        Notification.Builder b = builder(context, CHANNEL_ID,
                "Jarvis reminders", "Reminder and azan alerts");
        b.setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
                .setContentTitle(Prayer.NAMES_BN[idx] + " নামাজ — reminder " + step)
                .setContentText(phrase)
                .setStyle(new Notification.BigTextStyle().bigText(phrase))
                .setCategory(Notification.CATEGORY_ALARM)
                .setOngoing(true)
                .setVisibility(Notification.VISIBILITY_PUBLIC);
        PendingIntent tap = tapIntent(context, 7200 + idx);
        if (tap != null) b.setContentIntent(tap);
        b.addAction(android.R.drawable.ic_menu_close_clear_cancel,
                "OK, নামাজে যাচ্ছি",
                actionIntent(context, Schedule.ACTION_ACK, 7201));
        b.addAction(android.R.drawable.ic_lock_idle_alarm, "Snooze",
                actionIntent(context, Schedule.ACTION_SNOOZE, 7202));
        notify(context, azanNotifId(idx), b.build());
        if (Store.b(context, "azan_vibrate", true)) vibrate(context);
        Reflex.speak(context, phrase);
    }

    // =====================================================================
    // Briefing / night plan / review
    // =====================================================================

    /** Generate + notify + (optionally) speak one daily text. */
    public static void deliverDaily(Context context, String kind) {
        String title;
        String body;
        int notifId;
        boolean speak;
        String lastKey;
        if (Schedule.KIND_NIGHT.equals(kind)) {
            title = "Jarvis night plan";
            body = Schedule.nightPlanText(context);
            notifId = NIGHT_NOTIF_ID;
            speak = Store.b(context, "night_plan_speak", true);
            lastKey = "night_plan_last_date";
        } else if (Schedule.KIND_REVIEW.equals(kind)) {
            title = "Jarvis end-of-day review";
            body = Schedule.reviewText(context);
            notifId = REVIEW_NOTIF_ID;
            speak = Store.b(context, "review_speak", true);
            lastKey = "review_last_date";
        } else {
            title = "Jarvis wake briefing";
            body = Schedule.briefingText(context);
            notifId = BRIEFING_NOTIF_ID;
            speak = Store.b(context, "briefing_speak", true);
            lastKey = "briefing_last_date";
        }
        body = Reflex.stripEmoji(body);
        Store.put(context, lastKey,
                Schedule.dateKey(System.currentTimeMillis()));
        Store.put(context, kind + "_last_text", body);

        Notification.Builder b = builder(context, CHANNEL_ID,
                "Jarvis reminders", "Reminder and azan alerts");
        b.setSmallIcon(android.R.drawable.ic_dialog_info)
                .setContentTitle(title)
                .setContentText(firstLine(body))
                .setStyle(new Notification.BigTextStyle().bigText(body))
                .setCategory(Notification.CATEGORY_REMINDER)
                .setAutoCancel(true)
                .setVisibility(Notification.VISIBILITY_PUBLIC);
        PendingIntent tap = tapIntent(context, notifId);
        if (tap != null) b.setContentIntent(tap);
        notify(context, notifId, b.build());
        if (speak) Reflex.speak(context, body);
        Store.history(context, title + " delivered");
    }

    // =====================================================================
    // No-response call-style screen + qaza note
    // =====================================================================

    /**
     * Call-style full-screen Jarvis screen (via full-screen intent
     * notification, the only route without a new manifest activity).
     * Clearly labelled as Jarvis, never disguised as a real caller.
     */
    public static void postCallStyle(Context context, String title, String body) {
        Notification.Builder b = builder(context, CALL_CHANNEL_ID,
                "Jarvis call alerts", "Jarvis call-style reminder screen");
        b.setSmallIcon(android.R.drawable.ic_dialog_alert)
                .setContentTitle("Jarvis calling — " + Reflex.stripEmoji(title))
                .setContentText(Reflex.stripEmoji(body))
                .setStyle(new Notification.BigTextStyle()
                        .bigText(Reflex.stripEmoji(title) + "\n"
                                + Reflex.stripEmoji(body)
                                + "\nOK চাপলেই বন্ধ হবে, boss।"))
                .setCategory(Notification.CATEGORY_CALL)
                .setOngoing(true)
                .setVisibility(Notification.VISIBILITY_PUBLIC);
        PendingIntent tap = tapIntent(context, CALL_NOTIF_ID);
        if (tap != null) {
            b.setContentIntent(tap);
            try { b.setFullScreenIntent(tap, true); } catch (Exception ignored) {}
        }
        b.addAction(android.R.drawable.ic_menu_close_clear_cancel,
                "OK, উঠেছি", actionIntent(context, Schedule.ACTION_ACK, 7301));
        b.addAction(android.R.drawable.ic_lock_idle_alarm, "Snooze",
                actionIntent(context, Schedule.ACTION_SNOOZE, 7302));
        notify(context, CALL_NOTIF_ID, b.build());
        vibrate(context);
    }

    public static void postQazaNote(Context context, String msg) {
        Notification.Builder b = builder(context, CHANNEL_ID,
                "Jarvis reminders", "Reminder and azan alerts");
        b.setSmallIcon(android.R.drawable.ic_dialog_info)
                .setContentTitle("Jarvis — qaza note")
                .setContentText(Reflex.stripEmoji(msg))
                .setStyle(new Notification.BigTextStyle()
                        .bigText(Reflex.stripEmoji(msg)))
                .setCategory(Notification.CATEGORY_REMINDER)
                .setOngoing(true)
                .setVisibility(Notification.VISIBILITY_PUBLIC);
        PendingIntent tap = tapIntent(context, QAZA_NOTIF_ID);
        if (tap != null) b.setContentIntent(tap);
        b.addAction(android.R.drawable.ic_menu_close_clear_cancel,
                "OK, নোট করো",
                actionIntent(context, Schedule.ACTION_QAZA_OK, 7401));
        notify(context, QAZA_NOTIF_ID, b.build());
    }

    // =====================================================================
    // Sound / vibration / notification plumbing
    // =====================================================================

    /** azanUri pref if set and parseable, else alarm ringtone, else default. */
    static Uri soundUri(Context c) {
        String azan = Store.s(c, "azanUri", "").trim();
        if (azan.isEmpty()) azan = Store.s(c, "azan_ringtone_uri", "").trim();
        if (azan.isEmpty()) azan = Store.s(c, "ringtone_uri", "").trim();
        if (!azan.isEmpty()) {
            try { return Uri.parse(azan); } catch (Exception ignored) {}
        }
        Uri alarm = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM);
        if (alarm != null) return alarm;
        return RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION);
    }

    /** Call ringtone for the no-response screen (custom or system). */
    public static void playCallRingtone(Context c) {
        Uri sound = null;
        String custom = Store.s(c, "noresponse_ringtone_uri", "").trim();
        if (!custom.isEmpty()) {
            try { sound = Uri.parse(custom); } catch (Exception ignored) {}
        }
        if (sound == null) {
            sound = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE);
        }
        if (sound == null) sound = soundUri(c);
        playRingtone(c, sound,
                Schedule.clamp(Store.i(c, "noresponse_ring_sec", 30), 5, 300),
                Store.i(c, "noresponse_volume", 100));
    }

    private static void playRingtone(Context c, Uri sound, int maxSec,
                                     int volumePct) {
        if (sound == null) return;
        try {
            stopRingtone();
            Ringtone r = RingtoneManager.getRingtone(c.getApplicationContext(), sound);
            if (r == null) return;
            if (Build.VERSION.SDK_INT >= 21) {
                r.setAudioAttributes(new AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_ALARM)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .build());
            }
            if (Build.VERSION.SDK_INT >= 28) {
                try {
                    r.setVolume(Schedule.clamp(volumePct, 0, 100) / 100f);
                } catch (Exception ignored) {}
            }
            playing = r;
            r.play();
            stopTask = new Runnable() {
                @Override public void run() { stopRingtone(); }
            };
            HANDLER.postDelayed(stopTask, maxSec * 1000L);
        } catch (Exception ignored) {}
    }

    public static void stopRingtone() {
        try {
            if (stopTask != null) HANDLER.removeCallbacks(stopTask);
        } catch (Exception ignored) {}
        stopTask = null;
        try {
            if (playing != null && playing.isPlaying()) playing.stop();
        } catch (Exception ignored) {}
        playing = null;
    }

    private static void vibrate(Context c) {
        try {
            Vibrator v = (Vibrator) c.getSystemService(Context.VIBRATOR_SERVICE);
            if (v == null || !v.hasVibrator()) return;
            if (Build.VERSION.SDK_INT >= 26) {
                v.vibrate(android.os.VibrationEffect.createWaveform(
                        new long[]{0, 400, 200, 400}, -1));
            } else {
                v.vibrate(new long[]{0, 400, 200, 400}, -1);
            }
        } catch (Exception ignored) {}
    }

    static Notification.Builder builder(Context c, String channelId,
                                        String channelName, String channelDesc) {
        ensureChannel(c, channelId, channelName, channelDesc);
        Notification.Builder b = Build.VERSION.SDK_INT >= 26
                ? new Notification.Builder(c, channelId)
                : new Notification.Builder(c);
        if (Build.VERSION.SDK_INT < 26) {
            b.setPriority(Notification.PRIORITY_HIGH);
            b.setVibrate(new long[]{0, 400, 200, 400});
        }
        return b;
    }

    static void ensureChannel(Context c, String channelId,
                              String name, String desc) {
        if (Build.VERSION.SDK_INT < 26) return;
        try {
            NotificationManager nm = (NotificationManager)
                    c.getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm == null || nm.getNotificationChannel(channelId) != null) return;
            NotificationChannel ch = new NotificationChannel(channelId, name,
                    NotificationManager.IMPORTANCE_HIGH);
            ch.setDescription(desc);
            ch.enableVibration(true);
            ch.setVibrationPattern(new long[]{0, 400, 200, 400});
            ch.setLockscreenVisibility(Notification.VISIBILITY_PUBLIC);
            // Silent channel: sound is manual (once, volume, stop on OK).
            ch.setSound(null, null);
            nm.createNotificationChannel(ch);
        } catch (Exception ignored) {}
    }

    static void notify(Context c, int id, Notification n) {
        try {
            NotificationManager nm = (NotificationManager)
                    c.getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm != null) nm.notify(id, n);
        } catch (Exception ignored) {}
    }

    public static void cancelNotif(Context c, int id) {
        try {
            NotificationManager nm = (NotificationManager)
                    c.getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm != null) nm.cancel(id);
        } catch (Exception ignored) {}
    }

    private static PendingIntent tapIntent(Context c, int requestCode) {
        try {
            Intent launch = c.getPackageManager()
                    .getLaunchIntentForPackage(c.getPackageName());
            if (launch == null) return null;
            launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK
                    | Intent.FLAG_ACTIVITY_CLEAR_TOP);
            return PendingIntent.getActivity(c, requestCode, launch,
                    Schedule.piFlags());
        } catch (Exception e) {
            return null;
        }
    }

    private static PendingIntent actionIntent(Context c, String action,
                                              int requestCode) {
        Intent i = new Intent(c, ReminderReceiver.class);
        i.setData(Uri.parse("jarvis://action/" + action));
        i.putExtra(Schedule.EXTRA_ACTION, action);
        return PendingIntent.getBroadcast(c, requestCode, i, Schedule.piFlags());
    }

    private static String firstLine(String s) {
        int nl = s.indexOf('\n');
        return nl >= 0 ? s.substring(0, nl) : s;
    }
}
