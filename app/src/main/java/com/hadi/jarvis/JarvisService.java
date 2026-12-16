package com.hadi.jarvis;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.Build;
import android.os.IBinder;

import java.io.File;

/**
 * Always-on background service (v28):
 *  - Fast Muse command poll: every command_poll_sec (default 5s) while
 *    paired, heartbeat every heartbeat_interval_sec (default 30s),
 *    queued reports flushed when paired. Poll failures back off up to
 *    poll_backoff_max_sec (default 30s) so a dead network is not hammered.
 *  - Schedule.armAll() on start and every arm_interval_sec (default 60s)
 *    so azan ladder / briefing / night plan / review alarms stay armed
 *    after reboot, settings changes and exception expiry — paired or not.
 *  - Unlock (USER_PRESENT) receiver: qaza note + response detection.
 *  - Model downloads with notification progress (unchanged).
 */
public final class JarvisService extends Service {

    public static final String ACTION_SYNC = "com.hadi.jarvis.SYNC";
    public static final String ACTION_DOWNLOAD_MODEL = "com.hadi.jarvis.DL_MODEL";
    public static final String ACTION_DOWNLOAD_URL = "com.hadi.jarvis.DL_URL";
    private static final String CHANNEL = "jarvis_bg";
    private static final int NOTIF_ID = 4001;

    private volatile boolean syncRunning = false;
    private volatile boolean downloading = false;
    private BroadcastReceiver unlockReceiver;

    public static void startSync(Context c) {
        Intent i = new Intent(c, JarvisService.class).setAction(ACTION_SYNC);
        try {
            if (Build.VERSION.SDK_INT >= 26) c.startForegroundService(i);
            else c.startService(i);
        } catch (Throwable ignored) {}
    }

    public static void downloadModel(Context c, int idx) {
        Intent i = new Intent(c, JarvisService.class).setAction(ACTION_DOWNLOAD_MODEL);
        i.putExtra("idx", idx);
        try {
            if (Build.VERSION.SDK_INT >= 26) c.startForegroundService(i);
            else c.startService(i);
        } catch (Throwable ignored) {}
    }

    public static void downloadUrl(Context c, String url, String name) {
        Intent i = new Intent(c, JarvisService.class).setAction(ACTION_DOWNLOAD_URL);
        i.putExtra("url", url);
        i.putExtra("name", name);
        try {
            if (Build.VERSION.SDK_INT >= 26) c.startForegroundService(i);
            else c.startService(i);
        } catch (Throwable ignored) {}
    }

    @Override
    public void onCreate() {
        super.onCreate();
        ensureChannel();
        startForeground(NOTIF_ID, notif("Jarvis is running in the background", -1));
        registerUnlockReceiver();
        try { Schedule.armAll(this); } catch (Throwable ignored) {}
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        String action = intent == null ? ACTION_SYNC : intent.getAction();
        if (ACTION_DOWNLOAD_MODEL.equals(action)) {
            final int idx = intent.getIntExtra("idx", -1);
            if (idx >= 0 && !downloading) runModelDownload(idx);
        } else if (ACTION_DOWNLOAD_URL.equals(action)) {
            final String url = intent.getStringExtra("url");
            final String name = intent.getStringExtra("name");
            if (url != null && name != null && !downloading) runUrlDownload(url, name);
        }
        try { Schedule.armAll(this); } catch (Throwable ignored) {}
        startSyncLoop();
        return START_STICKY;
    }

    @Override
    public void onDestroy() {
        syncRunning = false;
        if (unlockReceiver != null) {
            try { unregisterReceiver(unlockReceiver); } catch (Throwable ignored) {}
            unlockReceiver = null;
        }
        super.onDestroy();
    }

    private void registerUnlockReceiver() {
        if (unlockReceiver != null) return;
        unlockReceiver = new BroadcastReceiver() {
            @Override public void onReceive(Context c, Intent intent) {
                try { Schedule.onUnlock(c); } catch (Throwable ignored) {}
            }
        };
        try {
            IntentFilter f = new IntentFilter(Intent.ACTION_USER_PRESENT);
            registerReceiver(unlockReceiver, f);
        } catch (Throwable ignored) {}
    }

    private void startSyncLoop() {
        if (syncRunning) return;
        syncRunning = true;
        new Thread(() -> {
            long lastHeartbeat = 0L;
            long lastArm = 0L;
            int failures = 0;
            while (syncRunning) {
                long now = System.currentTimeMillis();
                long sleepMs;
                try {
                    int armSec = Schedule.clamp(
                            Store.i(this, "arm_interval_sec", 60), 15, 3600);
                    if (now - lastArm >= armSec * 1000L) {
                        lastArm = now;
                        Schedule.armAll(this);
                    }
                    if (Backend.paired(this)) {
                        int pollSec = Schedule.clamp(
                                Store.i(this, "command_poll_sec", 5), 3, 300);
                        int heartbeatSec = Schedule.clamp(
                                Store.i(this, "heartbeat_interval_sec", 30), 10, 3600);
                        try {
                            if (now - lastHeartbeat >= heartbeatSec * 1000L) {
                                lastHeartbeat = now;
                                Backend.heartbeatSync(this);
                                Backend.flushReports(this);
                            }
                            Backend.pollOnceSync(this, msg -> {});
                            failures = 0;
                            sleepMs = pollSec * 1000L;
                        } catch (Throwable e) {
                            failures++;
                            int backoffMax = Schedule.clamp(
                                    Store.i(this, "poll_backoff_max_sec", 30), pollSec, 600);
                            long backoff = Math.min(backoffMax,
                                    pollSec * (1L << Math.min(failures, 4)));
                            sleepMs = backoff * 1000L;
                        }
                    } else {
                        // Unpaired: azan/routine still run via armAll above;
                        // just re-check pairing periodically.
                        sleepMs = 10_000L;
                    }
                } catch (Throwable e) {
                    sleepMs = 10_000L;
                }
                try { Thread.sleep(sleepMs); } catch (Throwable ignored) {}
            }
        }, "jarvis-sync").start();
    }

    private void runModelDownload(final int idx) {
        downloading = true;
        new Thread(() -> {
            try {
                long total = 0, done = 0;
                for (String[] f : Models.FILES[idx]) total += Long.parseLong(f[2]);
                for (String[] f : Models.FILES[idx]) {
                    final long before = done, tot = total;
                    done += Models.fetchResume(this, f[1],
                            new File(Models.dir(this), Models.MODELS[idx][0] + "__" + f[0]),
                            f[3], (got, len) -> progress(Models.MODELS[idx][2], before + got, tot));
                }
                setStatus(Models.MODELS[idx][2] + " ready — SHA verified", 100);
                notifyDone(Models.MODELS[idx][2] + " download finished");
            } catch (Throwable t) {
                setStatus("Download error: " + t.getMessage() + " (tap again to resume)", -1);
                notifyDone("Download stopped — tap again to resume");
            } finally {
                downloading = false;
            }
        }).start();
    }

    private void runUrlDownload(final String url, final String name) {
        downloading = true;
        new Thread(() -> {
            try {
                Models.fetchResume(this, url, new File(Models.dir(this), name), null,
                        (got, len) -> progress(name, got, len));
                setStatus("Downloaded: " + name, 100);
                notifyDone(name + " download finished");
            } catch (Throwable t) {
                setStatus("Download error: " + t.getMessage(), -1);
                notifyDone("Download stopped — tap again to resume");
            } finally {
                downloading = false;
            }
        }).start();
    }

    private void progress(String label, long got, long total) {
        int pct = total > 0 ? (int) Math.min(100, got * 100 / total) : -1;
        setStatus("Downloading " + label + "... " + (got / 1048576) + " MB"
                + (pct >= 0 ? " (" + pct + "%)" : ""), pct);
        NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        if (nm != null) nm.notify(NOTIF_ID, notif("Downloading " + label, pct));
    }

    private void setStatus(String msg, int pct) {
        Store.put(this, "download_status", msg);
        Store.putI(this, "download_pct", pct);
        Models.notifyStatus(msg, pct);
    }

    private void notifyDone(String msg) {
        NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        if (nm != null) nm.notify(NOTIF_ID, notif(msg, -1));
    }

    private Notification notif(String text, int pct) {
        Intent open = new Intent(this, MainActivity.class);
        PendingIntent pi = PendingIntent.getActivity(this, 0, open,
                PendingIntent.FLAG_UPDATE_CURRENT
                        | (Build.VERSION.SDK_INT >= 23 ? PendingIntent.FLAG_IMMUTABLE : 0));
        Notification.Builder b = Build.VERSION.SDK_INT >= 26
                ? new Notification.Builder(this, CHANNEL)
                : new Notification.Builder(this);
        b.setContentTitle("Jarvis")
                .setContentText(Reflex.stripEmoji(text))
                .setSmallIcon(android.R.drawable.stat_sys_download)
                .setContentIntent(pi)
                .setOngoing(true);
        if (pct >= 0) b.setProgress(100, pct, false);
        return b.build();
    }

    private void ensureChannel() {
        if (Build.VERSION.SDK_INT < 26) return;
        NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        if (nm == null) return;
        NotificationChannel ch = new NotificationChannel(CHANNEL,
                "Jarvis background", NotificationManager.IMPORTANCE_LOW);
        nm.createNotificationChannel(ch);
    }

    @Override
    public IBinder onBind(Intent intent) { return null; }
}
