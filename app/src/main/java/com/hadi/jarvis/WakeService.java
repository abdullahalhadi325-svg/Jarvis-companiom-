package com.hadi.jarvis;

import android.Manifest;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.speech.RecognitionListener;
import android.speech.RecognizerIntent;
import android.speech.SpeechRecognizer;

import java.util.ArrayList;
import java.util.Locale;

/**
 * "Jarvis" wake-word foreground service. Loops SpeechRecognizer; when it
 * hears jarvis / জার্ভিস it shows the floating orb overlay
 * (OrbOverlayService, when enabled + permitted) and pauses its own
 * recognizer while the orb listens; otherwise it launches the app,
 * bumps the notification and answers out loud. Start/stop via the
 * static helpers.
 *
 * Honest limits: this uses the system recognizer in a loop (no always-on
 * DSP), so it costs battery and needs the mic permission + a recognizer
 * on the phone. The persistent notification says so while it runs.
 *
 * Manifest:
 *   <service android:name=".WakeService" android:exported="false"*       android:foregroundServiceType="microphone"/>
 * (foregroundServiceType matters on API 29+; microphone type on 34+ also
 * needs FOREGROUND_SERVICE_MICROPHONE permission.)
 */
public final class WakeService extends Service {

    public static final String CHANNEL_ID = "jarvis_wake";
    private static final int NOTIF_ID = 3001;

    private static volatile boolean running = false;

    private SpeechRecognizer recognizer;
    private Handler main;
    private boolean listening = false;
    private boolean destroyed = false;
    private long lastLaunchAt = 0L;
    private int errorStreak = 0;

    public static void start(Context c) {
        Intent i = new Intent(c, WakeService.class);
        try {
            if (Build.VERSION.SDK_INT >= 26) c.startForegroundService(i);
            else c.startService(i);
        } catch (Exception ignored) {}
    }

    public static void stop(Context c) {
        try {
            c.stopService(new Intent(c, WakeService.class));
        } catch (Exception ignored) {}
    }

    public static boolean isRunning() {
        return running;
    }

    @Override
    public void onCreate() {
        super.onCreate();
        destroyed = false;
        main = new Handler(Looper.getMainLooper());
        ensureChannel();
        startForeground(NOTIF_ID, buildNotification("Listening — say \"Jarvis\" and I'll be there."));
        running = true;
        Store.putB(this, "wakeOn", true);
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO)
                != PackageManager.PERMISSION_GRANTED) {
            notifyText("No microphone permission — wake word won't work. " + "Grant it in Permissions.");
            Store.putB(this, "wakeOn", false);
            stopSelf();
            return START_NOT_STICKY;
        }
        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            notifyText("No speech recognizer on this phone — " + "wake word won't work.");
            Store.putB(this, "wakeOn", false);
            stopSelf();
            return START_NOT_STICKY;
        }
        main.post(new Runnable() {
            @Override public void run() { startListening(); }
        });
        return START_STICKY;
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    @Override
    public void onDestroy() {
        destroyed = true;
        running = false;
        Store.putB(this, "wakeOn", false);
        if (main != null) main.removeCallbacksAndMessages(null);
        if (recognizer != null) {
            try { recognizer.cancel(); } catch (Exception ignored) {}
            try { recognizer.destroy(); } catch (Exception ignored) {}
            recognizer = null;
        }
        listening = false;
        super.onDestroy();
    }

    // ---- Recognizer loop ---------------------------------------------------------

    private void startListening() {
        if (destroyed || listening) return;
        if (OrbOverlayService.isShowing()) {
            // The orb owns the mic while it is up; keep deferring and
            // resume the wake loop once it auto-hides / is dismissed.
            scheduleRestart(1200L);
            return;
        }
        try {
            if (recognizer == null) {
                recognizer = SpeechRecognizer.createSpeechRecognizer(this);
                recognizer.setRecognitionListener(listener);
            }
            Intent i = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
            i.putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL,
                    RecognizerIntent.LANGUAGE_MODEL_FREE_FORM);
            i.putExtra(RecognizerIntent.EXTRA_LANGUAGE, "en-US");
            i.putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, "en-US");
            i.putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true);
            i.putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 5);
            i.putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, getPackageName());
            // Longer silences = fewer restart gaps where the word is missed.
            i.putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS,
                    4000L);
            i.putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS,
                    4000L);
            i.putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_MINIMUM_LENGTH_MILLIS,
                    3000L);
            listening = true;
            recognizer.startListening(i);
        } catch (Exception e) {
            listening = false;
            scheduleRestart(2000L);
        }
    }

    private void scheduleRestart(long delayMs) {
        if (destroyed) return;
        main.postDelayed(new Runnable() {
            @Override public void run() { startListening(); }
        }, delayMs);
    }

    private final RecognitionListener listener = new RecognitionListener() {
        @Override public void onReadyForSpeech(Bundle params) {}
        @Override public void onBeginningOfSpeech() {}
        @Override public void onRmsChanged(float rmsdB) {}
        @Override public void onBufferReceived(byte[] buffer) {}
        @Override public void onEndOfSpeech() {}

        @Override
        public void onError(int error) {
            listening = false;
            if (destroyed) return;
            if (error == SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS) {
                notifyText("No microphone permission — wake word off.");
                Store.putB(WakeService.this, "wakeOn", false);
                stopSelf();
                return;
            }
            errorStreak++;
            long delay;
            if (error == SpeechRecognizer.ERROR_RECOGNIZER_BUSY) delay = 1500L;
            else if (error == SpeechRecognizer.ERROR_NETWORK
                    || error == SpeechRecognizer.ERROR_NETWORK_TIMEOUT
                    || error == SpeechRecognizer.ERROR_SERVER) {
                delay = Math.min(30000L, 3000L * errorStreak);
            } else {
                delay = 600L; // no-match / speech-timeout: relisten fast
            }
            scheduleRestart(delay);
        }

        @Override
        public void onResults(Bundle results) {
            listening = false;
            errorStreak = 0;
            if (heardWakeWord(results)) onWake();
            scheduleRestart(400L);
        }

        @Override
        public void onPartialResults(Bundle partialResults) {
            if (heardWakeWord(partialResults)) onWake();
        }

        @Override public void onEvent(int eventType, Bundle params) {}
    };

    private boolean heardWakeWord(Bundle results) {
        if (results == null) return false;
        ArrayList<String> heard = results.getStringArrayList(
                SpeechRecognizer.RESULTS_RECOGNITION);
        if (heard == null) return false;
        for (String s : heard) {
            if (s == null) continue;
            String t = s.toLowerCase(Locale.US);
            if (t.contains("jarvis") || t.contains("jarves")
                    || t.contains("জার্ভিস") || t.contains("জারভিস")) {
                return true;
            }
        }
        return false;
    }

    private void onWake() {
        long now = System.currentTimeMillis();
        if (now - lastLaunchAt < 5000L) return; // partial+final double-fire
        lastLaunchAt = now;
        Store.history(this, "Wake word heard");
        notifyText("Heard you, Hadi — I'm here.");
        // Overlay orb first (v29): slides in over the current app and
        // listens for the command. No spoken greeting on this path —
        // TTS would echo into the orb's recognizer; the deck greets.
        boolean orbShown = Store.b(this, OrbOverlayService.KEY_ENABLED, true)
                && OrbOverlayService.show(this);
        if (orbShown) {
            // Free the mic for the orb; startListening() defers while
            // the orb is showing and resumes the loop after it hides.
            listening = false;
            if (recognizer != null) {
                try { recognizer.cancel(); } catch (Exception ignored) {}
            }
            scheduleRestart(1200L);
            return;
        }
        // Orb off or no "Draw over other apps" permission: old behaviour.
        Reflex.speak(this, "Yes Hadi, বলো।");
        launchApp();
    }

    private void launchApp() {
        try {
            Intent launch = getPackageManager()
                    .getLaunchIntentForPackage(getPackageName());
            if (launch == null) return;
            launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK
                    | Intent.FLAG_ACTIVITY_CLEAR_TOP
                    | Intent.FLAG_ACTIVITY_SINGLE_TOP);
            launch.putExtra("wake", true);
            startActivity(launch);
        } catch (Exception ignored) {
            // Background-launch blocked: the full-screen notification
            // below is the fallback path.
        }
    }

    // ---- Notification --------------------------------------------------------------

    private void ensureChannel() {
        if (Build.VERSION.SDK_INT < 26) return;
        try {
            NotificationManager nm = (NotificationManager)
                    getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm == null || nm.getNotificationChannel(CHANNEL_ID) != null) return;
            NotificationChannel ch = new NotificationChannel(CHANNEL_ID,"Jarvis wake word", NotificationManager.IMPORTANCE_LOW);
            ch.setDescription("Running service that listens for \"Jarvis\"");
            ch.setShowBadge(false);
            nm.createNotificationChannel(ch);
        } catch (Exception ignored) {}
    }

    private Notification buildNotification(String text) {
        PendingIntent tap = null;
        try {
            Intent launch = getPackageManager()
                    .getLaunchIntentForPackage(getPackageName());
            if (launch != null) {
                launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK
                        | Intent.FLAG_ACTIVITY_CLEAR_TOP);
                int flags = PendingIntent.FLAG_UPDATE_CURRENT;
                if (Build.VERSION.SDK_INT >= 23) flags |= PendingIntent.FLAG_IMMUTABLE;
                tap = PendingIntent.getActivity(this, 3001, launch, flags);
            }
        } catch (Exception ignored) {}

        Notification.Builder b;
        if (Build.VERSION.SDK_INT >= 26) {
            b = new Notification.Builder(this, CHANNEL_ID);
        } else {
            b = new Notification.Builder(this);
            b.setPriority(Notification.PRIORITY_LOW);
        }
        b.setSmallIcon(android.R.drawable.ic_btn_speak_now)
                .setContentTitle("Jarvis is listening")
                .setContentText(text)
                .setOngoing(true)
                .setCategory(Notification.CATEGORY_SERVICE)
                .setVisibility(Notification.VISIBILITY_PUBLIC);
        if (tap != null) {
            b.setContentIntent(tap);
            // Lets the wake launch through background restrictions.
            try {
                b.setFullScreenIntent(tap, true);
            } catch (Exception ignored) {}
        }
        return b.build();
    }

    private void notifyText(String text) {
        try {
            NotificationManager nm = (NotificationManager)
                    getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm != null) nm.notify(NOTIF_ID, buildNotification(text));
        } catch (Exception ignored) {}
    }
}
