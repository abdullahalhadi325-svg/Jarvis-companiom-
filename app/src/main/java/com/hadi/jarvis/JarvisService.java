package com.hadi.jarvis;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.os.IBinder;

import java.io.File;

/**
 * Always-on background service: Muse sync (heartbeat + pending commands
 * every 30s) and model downloads with notification progress. Downloads
 * keep running when the app is closed; .part files resume via HTTP Range.
 */
public final class JarvisService extends Service {

    public static final String ACTION_SYNC = "com.hadi.jarvis.SYNC";
    public static final String ACTION_DOWNLOAD_MODEL = "com.hadi.jarvis.DL_MODEL";
    public static final String ACTION_DOWNLOAD_URL = "com.hadi.jarvis.DL_URL";
    private static final String CHANNEL = "jarvis_bg";
    private static final int NOTIF_ID = 4001;

    private volatile boolean syncRunning = false;
    private volatile boolean downloading = false;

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
        startForeground(NOTIF_ID, notif("জার্ভিস ব্যাকগ্রাউন্ডে আছে", -1));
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
        startSyncLoop();
        return START_STICKY;
    }

    private void startSyncLoop() {
        if (syncRunning) return;
        syncRunning = true;
        new Thread(() -> {
            while (syncRunning) {
                try {
                    if (Backend.paired(this)) {
                        Backend.heartbeatSync(this);
                        Backend.pollOnceSync(this, msg -> {});
                    }
                } catch (Throwable ignored) {}
                try { Thread.sleep(30000); } catch (Throwable ignored) {}
            }
        }).start();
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
                setStatus(Models.MODELS[idx][2] + " Ready — SHA verify হয়েছে", 100);
                notifyDone(Models.MODELS[idx][2] + " download শেষ");
            } catch (Throwable t) {
                setStatus("Download error: " + t.getMessage() + " (আবার চাপ দিলে resume হবে)", -1);
                notifyDone("Download থেমেছে — আবার চাপ দিলে resume হবে");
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
                setStatus("Download হয়েছে: " + name, 100);
                notifyDone(name + " download শেষ");
            } catch (Throwable t) {
                setStatus("Download error: " + t.getMessage(), -1);
                notifyDone("Download থেমেছে — আবার চাপ দিলে resume হবে");
            } finally {
                downloading = false;
            }
        }).start();
    }

    private void progress(String label, long got, long total) {
        int pct = total > 0 ? (int) Math.min(100, got * 100 / total) : -1;
        setStatus("Downloading " + label + "… " + (got / 1048576) + " MB"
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
                .setContentText(text)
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
