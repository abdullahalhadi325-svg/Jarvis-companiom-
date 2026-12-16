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
 * Fires a reminder: high-priority notification + ringtone.
 * Sound comes from Store "azanUri" when Hadi picked one (azan / custom),
 * otherwise the system alarm ringtone, then the notification default.
 * Manifest: <receiver android:name=".ReminderReceiver" android:exported="false"/>
 */
public final class ReminderReceiver extends BroadcastReceiver {

    public static final String CHANNEL_ID = "jarvis_reminders";

    private static Ringtone playing;

    @Override
    public void onReceive(Context context, Intent intent) {
        long id = intent == null ? 0L
                : intent.getLongExtra(Schedule.EXTRA_ID, 0L);
        String title = intent == null ? null
                : intent.getStringExtra(Schedule.EXTRA_TITLE);
        if (title == null || title.trim().isEmpty()) title = "Reminder";
        title = title.trim();

        Uri sound = soundUri(context);
        NotificationManager nm = (NotificationManager)
                context.getSystemService(Context.NOTIFICATION_SERVICE);
        // Channel sound is immutable once created, so key the channel by
        // the chosen sound: picking a new azan gets a fresh channel.
        String channelId = CHANNEL_ID + "_"
                + Math.abs(String.valueOf(sound).hashCode() % 100000);
        ensureChannel(context, nm, sound, channelId);

        // Tap opens Jarvis.
        PendingIntent tap = null;
        try {
            Intent launch = context.getPackageManager()
                    .getLaunchIntentForPackage(context.getPackageName());
            if (launch != null) {
                launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK
                        | Intent.FLAG_ACTIVITY_CLEAR_TOP);
                int flags = PendingIntent.FLAG_UPDATE_CURRENT;
                if (Build.VERSION.SDK_INT >= 23) flags |= PendingIntent.FLAG_IMMUTABLE;
                tap = PendingIntent.getActivity(context,
                        (int) (id & 0x7fffffff), launch, flags);
            }
        } catch (Exception ignored) {}

        Notification.Builder b;
        if (Build.VERSION.SDK_INT >= 26) {
            b = new Notification.Builder(context, channelId);
        } else {
            b = new Notification.Builder(context);
            b.setPriority(Notification.PRIORITY_HIGH);
            if (sound != null) b.setSound(sound);
            b.setVibrate(new long[]{0, 400, 200, 400});
        }
        b.setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
                .setContentTitle("⏰ " + title)
                .setContentText("Hadi, সময় হয়ে গেছে।")
                .setStyle(new Notification.BigTextStyle()
                        .bigText(title + "\nHadi, সময় হয়ে গেছে।"))
                .setCategory(Notification.CATEGORY_ALARM)
                .setAutoCancel(true)
                .setVisibility(Notification.VISIBILITY_PUBLIC);
        if (tap != null) {
            b.setContentIntent(tap);
            // Wake the screen like an alarm when allowed.
            try {
                b.setFullScreenIntent(tap, true);
            } catch (Exception ignored) {}
        }

        if (nm != null) {
            try {
                nm.notify((int) (2000 + (id & 0x3fffffff)), b.build());
            } catch (Exception ignored) {}
        }

        playRingtone(context, sound);
        vibrate(context);

        if (id != 0L) Schedule.remove(context, id);
        Store.history(context, "⏰ Reminder fired: " + title);
    }

    /** azanUri pref if set and parseable, else alarm ringtone, else default. */
    static Uri soundUri(Context c) {
        // Task key first, then the keys MainActivity's azan screen writes.
        String azan = Store.s(c, "azanUri", "").trim();
        if (azan.isEmpty()) azan = Store.s(c, "azan_ringtone_uri", "").trim();
        if (azan.isEmpty()) azan = Store.s(c, "ringtone_uri", "").trim();
        if (!azan.isEmpty()) {
            try {
                return Uri.parse(azan);
            } catch (Exception ignored) {}
        }
        Uri alarm = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM);
        if (alarm != null) return alarm;
        return RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION);
    }

    static void ensureChannel(Context c, NotificationManager nm, Uri sound,
                              String channelId) {
        if (nm == null || Build.VERSION.SDK_INT < 26) return;
        try {
            if (nm.getNotificationChannel(channelId) != null) return;
            NotificationChannel ch = new NotificationChannel(channelId,
                    "Jarvis reminders", NotificationManager.IMPORTANCE_HIGH);
            ch.setDescription("Reminder ও azan alert");
            ch.enableVibration(true);
            ch.setVibrationPattern(new long[]{0, 400, 200, 400});
            ch.setLockscreenVisibility(Notification.VISIBILITY_PUBLIC);
            if (sound != null) {
                AudioAttributes attrs = new AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_ALARM)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .build();
                ch.setSound(sound, attrs);
            }
            nm.createNotificationChannel(ch);
        } catch (Exception ignored) {}
    }

    private static void playRingtone(Context c, Uri sound) {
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
            playing = r;
            r.play();
            // Don't ring forever: stop after 60s if still going.
            new Handler(Looper.getMainLooper()).postDelayed(new Runnable() {
                @Override public void run() { stopRingtone(); }
            }, 60_000L);
        } catch (Exception ignored) {}
    }

    public static void stopRingtone() {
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
}
