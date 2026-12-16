package com.hadi.jarvis;

import android.Manifest;
import android.animation.ValueAnimator;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.RadialGradient;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.provider.Settings;
import android.speech.RecognitionListener;
import android.speech.RecognizerIntent;
import android.speech.SpeechRecognizer;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;
import android.view.animation.AccelerateInterpolator;
import android.view.animation.DecelerateInterpolator;
import android.view.animation.OvershootInterpolator;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.ArrayList;

/**
 * Floating orb overlay (v29): a transparent WindowManager window that
 * slides in from the top (camera/notch side), shows the glossy orange
 * orb beating with the voice level, and a deck below it with what was
 * heard (STT partial + final, bn-BD) and Jarvis's Bangla reply.
 *
 * Gestures:
 *  - swipe the deck sideways  -> deck flies off, orb stays
 *  - tap the orb              -> listen again (deck comes back)
 *  - tap the orb while listening -> stop listening
 *  - long-press the orb       -> hide everything
 *  - touches outside pass through to the app underneath
 *
 * The whole overlay auto-hides after {@link #KEY_AUTOHIDE_SEC} seconds
 * of inactivity (never mid-speech; a Muse escalation waits up to
 * {@link #KEY_ESCALATE_WAIT_SEC} for the answer).
 *
 * Entry points: {@link #show(Context)} (explicit; used by the Settings
 * test button) and the wake word in WakeService, which checks
 * {@link #KEY_ENABLED} first and falls back to opening the app when the
 * overlay permission is missing. Commands run through
 * Reflex.execute(Context, ...) and replies are spoken with the existing
 * Reflex.speak TTS path when Store "tts_reply" is on.
 *
 * Store keys (all configurable, no hardcoding):
 *  orb_overlay           boolean, default true  - wake word shows orb
 *  orb_autohide_sec      int,     default 12    - idle auto-hide
 *  orb_escalate_wait_sec int,     default 180   - wait for Muse answer
 *  orb_top_dp            int,     default 6     - gap below screen top
 *  orb_size_dp           int,     default 148   - orb diameter
 *  orb_retry             int,     default 1     - silent auto-retries
 *
 * Manifest:
 *   <service android:name=".OrbOverlayService" android:exported="false"
 *       android:foregroundServiceType="microphone"/>
 * Needs SYSTEM_ALERT_WINDOW ("Draw over other apps") + RECORD_AUDIO.
 * Framework only, no AndroidX, API 29 safe (minSdk 26).
 */
public final class OrbOverlayService extends Service {

    public static final String KEY_ENABLED = "orb_overlay";
    public static final String KEY_AUTOHIDE_SEC = "orb_autohide_sec";
    public static final String KEY_ESCALATE_WAIT_SEC = "orb_escalate_wait_sec";
    public static final String KEY_TOP_DP = "orb_top_dp";
    public static final String KEY_ORB_DP = "orb_size_dp";
    public static final String KEY_RETRY = "orb_retry";

    public static final String ACTION_SHOW = "com.hadi.jarvis.ORB_SHOW";
    public static final String ACTION_HIDE = "com.hadi.jarvis.ORB_HIDE";

    private static final String CHANNEL_ID = "jarvis_orb";
    private static final int NOTIF_ID = 3002;

    private static final int STATE_IDLE = 0;
    private static final int STATE_LISTENING = 1;
    private static final int STATE_THINKING = 2;
    private static final int STATE_SPEAKING = 3;

    private static volatile boolean showing = false;
    private static volatile long showRequestedAt = 0L;
    private static volatile OrbOverlayService instance = null;

    private Handler main;
    private WindowManager wm;
    private LinearLayout root;
    private OrbCanvasView orb;
    private LinearLayout deck;
    private TextView statusText;
    private TextView heardText;
    private TextView replyText;
    private boolean attached = false;
    private boolean hiding = false;
    private boolean justCreated = false;
    private int hideGeneration = 0;
    private boolean deckDismissed = false;

    private SpeechRecognizer recognizer;
    private boolean listening = false;
    private int state = STATE_IDLE;
    private int retriesLeft = 0;
    private boolean heardFinal = false;
    private long hideDeadlineAt = 0L;

    // ---- Static API -----------------------------------------------------------

    /** True when the "Draw over other apps" permission is granted. */
    public static boolean canShow(Context c) {
        if (c == null) return false;
        return Build.VERSION.SDK_INT < 23 || Settings.canDrawOverlays(c);
    }

    public static boolean isShowing() {
        // The brief window between show() and onCreate counts too, so
        // WakeService does not re-grab the mic before the orb is up.
        return showing
                || System.currentTimeMillis() - showRequestedAt < 2500L;
    }

    /**
     * Show the orb + deck and start listening. Explicit call: ignores
     * KEY_ENABLED (the wake hook checks that itself), but returns false
     * when the overlay permission is missing so the caller can fall back
     * (WakeService opens the app instead). Safe to call while already
     * showing: the deck comes back and listening restarts.
     */
    public static boolean show(Context c) {
        if (c == null || !canShow(c)) return false;
        try {
            Intent i = new Intent(c, OrbOverlayService.class)
                    .setAction(ACTION_SHOW);
            showRequestedAt = System.currentTimeMillis();
            if (Build.VERSION.SDK_INT >= 26) c.startForegroundService(i);
            else c.startService(i);
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    /** Hide the overlay if it is up; no-op otherwise. */
    public static void hide(Context c) {
        OrbOverlayService s = instance;
        if (s != null && s.main != null) {
            s.main.post(new Runnable() {
                @Override public void run() { s.hideNow(); }
            });
        }
    }

    // ---- Lifecycle --------------------------------------------------------------

    @Override
    public void onCreate() {
        super.onCreate();
        instance = this;
        main = new Handler(Looper.getMainLooper());
        wm = (WindowManager) getSystemService(Context.WINDOW_SERVICE);
        ensureChannel();
        // Foreground (microphone type in the manifest) so the recognizer
        // keeps mic access over other apps on Android 10.
        startForeground(NOTIF_ID, buildNotification());
        buildViews();
        if (!attachWindow()) {
            // Permission revoked between check and addView: fall back to
            // opening the app so the wake word still does something.
            launchAppFallback();
            stopSelf();
            return;
        }
        showing = true;
        justCreated = true; // onStartCommand follows; don't present twice
        slideIn();
        present();
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        String action = intent == null ? ACTION_SHOW : intent.getAction();
        if (ACTION_HIDE.equals(action)) {
            hideNow();
            return START_NOT_STICKY;
        }
        if (!canShow(this)) {
            launchAppFallback();
            stopSelf();
            return START_NOT_STICKY;
        }
        if (justCreated) {
            justCreated = false;
            return START_NOT_STICKY;
        }
        if (attached && hiding) {
            // Re-show landed mid hide-animation: cancel the teardown
            // (generation bump neuters its end action) and slide back in.
            hideGeneration++;
            hiding = false;
            showing = true;
            root.animate().cancel();
            slideIn();
            present();
        } else if (attached) {
            // Already up (second wake / test tap): deck back, listen again.
            present();
        }
        return START_NOT_STICKY;
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    @Override
    public void onDestroy() {
        cleanup();
        if (instance == this) instance = null;
        super.onDestroy();
    }

    private void cleanup() {
        showing = false;
        if (main != null) main.removeCallbacksAndMessages(null);
        stopRecognizer(true);
        if (attached && wm != null && root != null) {
            try { wm.removeView(root); } catch (Throwable ignored) {}
        }
        attached = false;
    }

    // ---- Window + views -----------------------------------------------------------

    private boolean attachWindow() {
        if (wm == null || root == null) return false;
        int type = Build.VERSION.SDK_INT >= 26
                ? WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                : WindowManager.LayoutParams.TYPE_PHONE;
        int screenW = getResources().getDisplayMetrics().widthPixels;
        int width = Math.min(screenW - Ui.dp(this, 24), Ui.dp(this, 380));
        WindowManager.LayoutParams lp = new WindowManager.LayoutParams(
                width, WindowManager.LayoutParams.WRAP_CONTENT, type,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
                        | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT);
        // Top-centre: the camera/notch side it slides in from.
        lp.gravity = Gravity.TOP | Gravity.CENTER_HORIZONTAL;
        lp.x = 0;
        lp.y = Ui.dp(this, clamp(Store.i(this, KEY_TOP_DP, 6), 0, 120));
        try {
            wm.addView(root, lp);
            attached = true;
            return true;
        } catch (Throwable t) {
            attached = false;
            return false;
        }
    }

    private void buildViews() {
        Ui.Colors col = Ui.colors(this);
        root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setGravity(Gravity.CENTER_HORIZONTAL);
        root.setBackgroundColor(Color.TRANSPARENT);
        // Parked above the screen until slideIn() runs.
        root.setTranslationY(-Ui.dp(this, 340));
        root.setAlpha(0f);

        int orbDp = clamp(Store.i(this, KEY_ORB_DP, 148), 96, 210);
        orb = new OrbCanvasView(this);
        LinearLayout.LayoutParams orbLp = new LinearLayout.LayoutParams(
                Ui.dp(this, orbDp), Ui.dp(this, orbDp));
        orbLp.gravity = Gravity.CENTER_HORIZONTAL;
        orb.setLayoutParams(orbLp);
        orb.setContentDescription("Jarvis orb — tap to talk, long-press to hide");
        orb.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { onOrbTap(); }
        });
        orb.setOnLongClickListener(new View.OnLongClickListener() {
            @Override public boolean onLongClick(View v) {
                buzz();
                hideNow();
                return true;
            }
        });
        root.addView(orb);

        deck = new LinearLayout(this);
        deck.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable bg = new GradientDrawable();
        bg.setShape(GradientDrawable.RECTANGLE);
        bg.setCornerRadius(Ui.dp(this, 24));
        bg.setColor(withAlpha(col.surface, col.dark ? 242 : 246));
        bg.setStroke(Math.max(1, Ui.dp(this, 1)), col.stroke);
        deck.setBackground(bg);
        int pad = Ui.dp(this, 18);
        deck.setPadding(pad, Ui.dp(this, 14), pad, Ui.dp(this, 14));
        LinearLayout.LayoutParams deckLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        deckLp.topMargin = Ui.dp(this, 2);
        deck.setLayoutParams(deckLp);
        deck.setOnTouchListener(new DeckSwipeListener());

        statusText = new TextView(this);
        statusText.setTextColor(Ui.ACCENT);
        statusText.setTextSize(12f);
        statusText.setTypeface(Typeface.DEFAULT_BOLD);
        if (Build.VERSION.SDK_INT >= 21) statusText.setLetterSpacing(0.08f);
        deck.addView(statusText);

        heardText = new TextView(this);
        heardText.setTextColor(col.muted);
        heardText.setTextSize(14.5f);
        heardText.setMaxLines(2);
        heardText.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams heardLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        heardLp.topMargin = Ui.dp(this, 6);
        heardText.setLayoutParams(heardLp);
        deck.addView(heardText);

        replyText = new TextView(this);
        replyText.setTextColor(col.text);
        replyText.setTextSize(16.5f);
        replyText.setLineSpacing(0f, 1.18f);
        replyText.setMaxLines(6);
        replyText.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams replyLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        replyLp.topMargin = Ui.dp(this, 4);
        replyText.setLayoutParams(replyLp);
        deck.addView(replyText);

        TextView hint = new TextView(this);
        hint.setTextColor(col.faint);
        hint.setTextSize(11.5f);
        hint.setText("Deck পাশে swipe করলে লুকাবে · orb-এ tap করলে আবার শুনব · "
                + "long-press করলে বন্ধ");
        LinearLayout.LayoutParams hintLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        hintLp.topMargin = Ui.dp(this, 10);
        hint.setLayoutParams(hintLp);
        deck.addView(hint);

        root.addView(deck);
    }

    /** Slide down from the top/camera side with a soft overshoot. */
    private void slideIn() {
        root.animate().cancel();
        root.setTranslationY(-Ui.dp(this, 340));
        root.setAlpha(0f);
        orb.setScaleX(0.65f);
        orb.setScaleY(0.65f);
        root.post(new Runnable() {
            @Override public void run() {
                root.animate().translationY(0f).alpha(1f)
                        .setDuration(460L)
                        .setInterpolator(new OvershootInterpolator(0.9f))
                        .start();
                orb.animate().scaleX(1f).scaleY(1f)
                        .setDuration(520L)
                        .setInterpolator(new OvershootInterpolator(1.4f))
                        .start();
            }
        });
    }

    /** Fresh presentation: deck back, greeting up, then listen. */
    private void present() {
        hiding = false;
        deckDismissed = false;
        deck.animate().cancel();
        deck.setVisibility(View.VISIBLE);
        deck.setTranslationX(0f);
        deck.setAlpha(1f);
        heardFinal = false;
        retriesLeft = clamp(Store.i(this, KEY_RETRY, 1), 0, 3);
        setStatus("জার্ভিস শুনছে");
        heardText.setText("");
        heardText.setVisibility(View.GONE);
        replyText.setText("বলো Hadi, শুনছি…");
        setState(STATE_IDLE);
        buzz();
        armAutoHide(autohideSec());
        // Let the slide-in land and WakeService's recognizer release the
        // mic before ours grabs it.
        main.postDelayed(new Runnable() {
            @Override public void run() { startListening(); }
        }, 420L);
    }

    private void onOrbTap() {
        buzz();
        if (listening) {
            stopRecognizer(false);
            setState(STATE_IDLE);
            setStatus("থামলাম");
            replyText.setText("ঠিক আছে, থামলাম। আবার বলতে orb-এ tap করো।");
            armAutoHide(autohideSec());
            return;
        }
        if (deckDismissed) showDeck();
        heardFinal = false;
        retriesLeft = clamp(Store.i(this, KEY_RETRY, 1), 0, 3);
        startListening();
    }

    private void showDeck() {
        deckDismissed = false;
        deck.animate().cancel();
        deck.setVisibility(View.VISIBLE);
        deck.setTranslationX(0f);
        deck.setAlpha(0f);
        deck.animate().alpha(1f).setDuration(220L)
                .setInterpolator(new DecelerateInterpolator()).start();
    }

    private void dismissDeck(float direction) {
        deckDismissed = true;
        float off = direction * (deck.getWidth() + Ui.dp(this, 48));
        deck.animate().cancel();
        deck.animate().translationX(off).alpha(0f).setDuration(240L)
                .setInterpolator(new AccelerateInterpolator())
                .withEndAction(new Runnable() {
                    @Override public void run() {
                        deck.setVisibility(View.GONE);
                        deck.setTranslationX(0f);
                        deck.setAlpha(1f);
                    }
                }).start();
        // Orb alone from here; it still auto-hides on the same timer.
        armAutoHide(autohideSec());
    }

    /** Slide back up out of the top, then tear the window down. */
    private void hideNow() {
        if (hiding) return;
        hiding = true;
        final int gen = ++hideGeneration;
        showing = false;
        stopRecognizer(false);
        if (main != null) main.removeCallbacks(autoHideCheck);
        if (!attached || root == null) {
            finishHide();
            return;
        }
        root.animate().cancel();
        root.animate()
                .translationY(-Ui.dp(this, 340)).alpha(0f)
                .setDuration(300L)
                .setInterpolator(new AccelerateInterpolator())
                .withEndAction(new Runnable() {
                    @Override public void run() {
                        if (gen == hideGeneration) finishHide();
                    }
                }).start();
        // Safety net if the animation end action never fires.
        main.postDelayed(new Runnable() {
            @Override public void run() {
                if (hiding && gen == hideGeneration) finishHide();
            }
        }, 600L);
    }

    private void finishHide() {
        cleanup();
        try { stopForeground(true); } catch (Throwable ignored) {}
        stopSelf();
    }

    // ---- Deck swipe ---------------------------------------------------------------

    private final class DeckSwipeListener implements View.OnTouchListener {
        private float downX;
        private float downY;
        private long downAt;
        private boolean swiping;

        @Override
        public boolean onTouch(View v, MotionEvent e) {
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    downX = e.getRawX();
                    downY = e.getRawY();
                    downAt = System.currentTimeMillis();
                    swiping = false;
                    deck.animate().cancel();
                    return true;
                case MotionEvent.ACTION_MOVE: {
                    float dx = e.getRawX() - downX;
                    float dy = e.getRawY() - downY;
                    if (!swiping && Math.abs(dx) > Ui.dp(OrbOverlayService.this, 14)
                            && Math.abs(dx) > Math.abs(dy) * 1.4f) {
                        swiping = true;
                    }
                    if (swiping) {
                        deck.setTranslationX(dx);
                        float w = Math.max(1f, deck.getWidth());
                        deck.setAlpha(Math.max(0.15f,
                                1f - Math.abs(dx) / w * 0.85f));
                    }
                    return true;
                }
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL: {
                    float dx = e.getRawX() - downX;
                    float threshold = Math.max(Ui.dp(OrbOverlayService.this, 90),
                            deck.getWidth() * 0.32f);
                    if (swiping && Math.abs(dx) > threshold) {
                        dismissDeck(dx > 0 ? 1f : -1f);
                    } else if (swiping) {
                        deck.animate().translationX(0f).alpha(1f)
                                .setDuration(200L)
                                .setInterpolator(new DecelerateInterpolator())
                                .start();
                        armAutoHide(autohideSec());
                    } else if (System.currentTimeMillis() - downAt < 300L
                            && !listening) {
                        // Plain tap on the deck: talk again.
                        heardFinal = false;
                        retriesLeft = clamp(Store.i(OrbOverlayService.this,
                                KEY_RETRY, 1), 0, 3);
                        startListening();
                    }
                    swiping = false;
                    return true;
                }
                default:
                    return true;
            }
        }
    }

    // ---- Auto-hide ------------------------------------------------------------------

    private int autohideSec() {
        return clamp(Store.i(this, KEY_AUTOHIDE_SEC, 12), 4, 300);
    }

    private void armAutoHide(int seconds) {
        hideDeadlineAt = System.currentTimeMillis() + seconds * 1000L;
        main.removeCallbacks(autoHideCheck);
        main.postDelayed(autoHideCheck, seconds * 1000L);
    }

    private final Runnable autoHideCheck = new Runnable() {
        @Override public void run() {
            if (hiding) return;
            if (listening) {
                // Never vanish mid-speech; the recognizer will end or
                // error out on its own, then the timer bites.
                hideDeadlineAt = System.currentTimeMillis() + 4000L;
                main.postDelayed(autoHideCheck, 4000L);
                return;
            }
            long remain = hideDeadlineAt - System.currentTimeMillis();
            if (remain > 400L) {
                main.postDelayed(autoHideCheck, remain);
                return;
            }
            hideNow();
        }
    };

    // ---- Speech recognition -----------------------------------------------------------

    private void startListening() {
        if (hiding || listening) return;
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO)
                != PackageManager.PERMISSION_GRANTED) {
            showReply("মাইকের permission নেই boss — Permissions থেকে দিলে "
                    + "আমি শুনতে পারব।", true);
            return;
        }
        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            showReply("এই ফোনে voice recognition নেই, তাই শুনতে পারছি না।", true);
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
            i.putExtra(RecognizerIntent.EXTRA_LANGUAGE, "bn-BD");
            i.putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, "bn-BD");
            i.putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true);
            i.putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 3);
            i.putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, getPackageName());
            i.putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS,
                    2600L);
            i.putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS,
                    1800L);
            i.putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_MINIMUM_LENGTH_MILLIS,
                    1200L);
            listening = true;
            setState(STATE_LISTENING);
            setStatus("শুনছি…");
            recognizer.startListening(i);
        } catch (Throwable t) {
            listening = false;
            showReply("শোনা শুরু করতে পারলাম না। orb-এ tap করে আবার চেষ্টা করো।",
                    false);
        }
    }

    private void stopRecognizer(boolean destroy) {
        listening = false;
        if (orb != null) orb.setLevel(0f);
        if (recognizer != null) {
            try { recognizer.cancel(); } catch (Throwable ignored) {}
            if (destroy) {
                try { recognizer.destroy(); } catch (Throwable ignored) {}
                recognizer = null;
            }
        }
    }

    private final RecognitionListener listener = new RecognitionListener() {
        @Override public void onReadyForSpeech(Bundle params) {
            setStatus("শুনছি… বলো");
        }

        @Override public void onBeginningOfSpeech() {
            setStatus("শুনছি…");
        }

        @Override public void onRmsChanged(float rmsdB) {
            // rmsdB typically runs about -2 (silence) to 10 (loud).
            float level = (rmsdB + 2f) / 11f;
            if (level < 0f) level = 0f;
            if (level > 1f) level = 1f;
            orb.setLevel(level);
        }

        @Override public void onBufferReceived(byte[] buffer) {}

        @Override public void onEndOfSpeech() {
            orb.setLevel(0f);
            if (!heardFinal) setStatus("বুঝছি…");
        }

        @Override public void onError(int error) {
            listening = false;
            orb.setLevel(0f);
            if (hiding) return;
            if (error == SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS) {
                showReply("মাইকের permission নেই boss — Permissions থেকে দাও।",
                        true);
                return;
            }
            if (error == SpeechRecognizer.ERROR_RECOGNIZER_BUSY) {
                // WakeService may still be releasing the mic; one retry.
                if (retriesLeft > 0) {
                    retriesLeft--;
                    main.postDelayed(new Runnable() {
                        @Override public void run() { startListening(); }
                    }, 700L);
                    return;
                }
            }
            if ((error == SpeechRecognizer.ERROR_NO_MATCH
                    || error == SpeechRecognizer.ERROR_SPEECH_TIMEOUT)
                    && !heardFinal && retriesLeft > 0) {
                retriesLeft--;
                setStatus("আবার বলো…");
                replyText.setText("শুনতে পাইনি, আরেকবার বলো তো।");
                main.postDelayed(new Runnable() {
                    @Override public void run() { startListening(); }
                }, 450L);
                return;
            }
            if (error == SpeechRecognizer.ERROR_NETWORK
                    || error == SpeechRecognizer.ERROR_NETWORK_TIMEOUT
                    || error == SpeechRecognizer.ERROR_SERVER) {
                showReply("নেটওয়ার্কে সমস্যা হচ্ছে, voice recognition আটকে "
                        + "গেছে। একটু পরে আবার বলো।", true);
                return;
            }
            showReply("কিছু শুনতে পাইনি Hadi। orb-এ tap করে আবার বলো।", true);
        }

        @Override public void onResults(Bundle results) {
            listening = false;
            orb.setLevel(0f);
            String text = firstResult(results);
            if (text == null || text.trim().isEmpty()) {
                // Treat like a no-match so the retry path runs.
                onError(SpeechRecognizer.ERROR_NO_MATCH);
                return;
            }
            heardFinal = true;
            showHeard(text.trim());
            execute(text.trim());
        }

        @Override public void onPartialResults(Bundle partialResults) {
            String text = firstResult(partialResults);
            if (text != null && !text.trim().isEmpty()) {
                showHeard(text.trim());
            }
        }

        @Override public void onEvent(int eventType, Bundle params) {}
    };

    private String firstResult(Bundle b) {
        if (b == null) return null;
        ArrayList<String> heard = b.getStringArrayList(
                SpeechRecognizer.RESULTS_RECOGNITION);
        return heard == null || heard.isEmpty() ? null : heard.get(0);
    }

    private void showHeard(String text) {
        heardText.setVisibility(View.VISIBLE);
        heardText.setText("তুমি: " + text);
    }

    // ---- Command + reply ----------------------------------------------------------------

    private void execute(final String text) {
        setState(STATE_THINKING);
        setStatus("ভাবছি…");
        replyText.setText("এক মুহূর্ত…");
        Store.history(this, "You: " + text);
        // Local reflexes answer instantly; an escalation may reply twice
        // (interim + Muse's answer), so the deck stays up for both.
        armAutoHide(clamp(Store.i(this, KEY_ESCALATE_WAIT_SEC, 180), 15, 600));
        try {
            Reflex.execute(this, text, new Reflex.Cb() {
                @Override public void reply(final String reply) {
                    main.post(new Runnable() {
                        @Override public void run() { onReply(reply); }
                    });
                }
            });
        } catch (Throwable t) {
            onReply("দুঃখিত Hadi, কমান্ডটা চালাতে পারলাম না। আবার বলো তো।");
        }
    }

    private void onReply(String reply) {
        if (hiding) return;
        String r = reply == null || reply.trim().isEmpty()
                ? "বুঝতে পারিনি, আরেকবার বলবে?" : reply.trim();
        Store.history(this, "Jarvis: " + r);
        if (deckDismissed) showDeck();
        boolean escalating = r.contains("পাঠাচ্ছি") || r.contains("পাঠিয়েছি");
        if (escalating) {
            // Interim line only: keep thinking, keep the deck up until
            // Muse's real answer lands (or the wait cap expires).
            setState(STATE_THINKING);
            setStatus("Muse-এর উত্তরের অপেক্ষায়…");
            replyText.setText(r);
            if (Store.b(this, "tts_reply", true)) Reflex.speak(this, r);
            armAutoHide(clamp(Store.i(this, KEY_ESCALATE_WAIT_SEC, 180),
                    15, 600));
            return;
        }
        showReply(r, true);
    }

    /** Final reply on the deck, spoken via the existing TTS path. */
    private void showReply(String r, boolean speak) {
        setState(STATE_SPEAKING);
        setStatus("জার্ভিস");
        replyText.setText(r);
        if (speak && Store.b(this, "tts_reply", true)) {
            Reflex.speak(this, r);
        }
        // Stay up long enough to read/hear it, then idle auto-hide.
        int readSec = autohideSec() + Math.min(24, r.length() / 16);
        armAutoHide(readSec);
        final long speakMs = Math.min(20000L, 900L + r.length() * 55L);
        main.postDelayed(new Runnable() {
            @Override public void run() {
                if (state == STATE_SPEAKING) setState(STATE_IDLE);
            }
        }, speakMs);
    }

    // ---- Small helpers ----------------------------------------------------------------------

    private void setState(int s) {
        state = s;
        if (orb != null) orb.setOrbState(s);
    }

    private void setStatus(String s) {
        if (statusText != null) statusText.setText(s);
    }

    private void buzz() {
        try {
            if (!Store.b(this, "haptics", true)) return;
            Vibrator v = (Vibrator) getSystemService(Context.VIBRATOR_SERVICE);
            if (v == null) return;
            if (Build.VERSION.SDK_INT >= 26) {
                v.vibrate(VibrationEffect.createOneShot(
                        30L, VibrationEffect.DEFAULT_AMPLITUDE));
            } else {
                v.vibrate(30L);
            }
        } catch (Throwable ignored) {}
    }

    private void launchAppFallback() {
        try {
            Intent launch = getPackageManager()
                    .getLaunchIntentForPackage(getPackageName());
            if (launch == null) return;
            launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK
                    | Intent.FLAG_ACTIVITY_CLEAR_TOP
                    | Intent.FLAG_ACTIVITY_SINGLE_TOP);
            launch.putExtra("wake", true);
            startActivity(launch);
        } catch (Throwable ignored) {}
    }

    private static int clamp(int v, int lo, int hi) {
        return Math.max(lo, Math.min(hi, v));
    }

    private static int withAlpha(int color, int alpha) {
        return Color.argb(clamp(alpha, 0, 255), Color.red(color),
                Color.green(color), Color.blue(color));
    }

    private static int blend(int a, int b, float t) {
        return Color.rgb(
                Math.round(Color.red(a) + (Color.red(b) - Color.red(a)) * t),
                Math.round(Color.green(a) + (Color.green(b) - Color.green(a)) * t),
                Math.round(Color.blue(a) + (Color.blue(b) - Color.blue(a)) * t));
    }

    // ---- Notification ---------------------------------------------------------------------------

    private void ensureChannel() {
        if (Build.VERSION.SDK_INT < 26) return;
        try {
            NotificationManager nm = (NotificationManager)
                    getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm == null || nm.getNotificationChannel(CHANNEL_ID) != null) return;
            NotificationChannel ch = new NotificationChannel(CHANNEL_ID,
                    "Jarvis orb", NotificationManager.IMPORTANCE_LOW);
            ch.setDescription("Floating orb shown while Jarvis listens");
            ch.setShowBadge(false);
            nm.createNotificationChannel(ch);
        } catch (Throwable ignored) {}
    }

    private Notification buildNotification() {
        PendingIntent tap = null;
        try {
            Intent launch = getPackageManager()
                    .getLaunchIntentForPackage(getPackageName());
            if (launch != null) {
                launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK
                        | Intent.FLAG_ACTIVITY_CLEAR_TOP);
                int flags = PendingIntent.FLAG_UPDATE_CURRENT;
                if (Build.VERSION.SDK_INT >= 23) flags |= PendingIntent.FLAG_IMMUTABLE;
                tap = PendingIntent.getActivity(this, NOTIF_ID, launch, flags);
            }
        } catch (Throwable ignored) {}
        Notification.Builder b;
        if (Build.VERSION.SDK_INT >= 26) {
            b = new Notification.Builder(this, CHANNEL_ID);
        } else {
            b = new Notification.Builder(this);
            b.setPriority(Notification.PRIORITY_LOW);
        }
        b.setSmallIcon(android.R.drawable.ic_btn_speak_now)
                .setContentTitle("Jarvis orb")
                .setContentText("শুনছি…")
                .setOngoing(true)
                .setCategory(Notification.CATEGORY_SERVICE)
                .setVisibility(Notification.VISIBILITY_PUBLIC);
        if (tap != null) b.setContentIntent(tap);
        return b.build();
    }

    // ---- Orb canvas --------------------------------------------------------------------------------

    /**
     * Glossy orange sphere + particle ring, drawn on Canvas in the same
     * recipe as Ui.OrbView (single accent #FF5A1F) plus a voice-level
     * beat: setLevel(0..1) from SpeechRecognizer RMS swells the sphere,
     * pushes the particle ring out and brightens the glow. Thinking
     * spins the ring faster; speaking beats gently on its own.
     */
    static final class OrbCanvasView extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private ValueAnimator ticker;
        private float level = 0f;        // smoothed, drawn
        private float targetLevel = 0f;  // from RMS
        private int orbState = STATE_IDLE;

        OrbCanvasView(Context c) {
            super(c);
            setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        }

        void setLevel(float l) {
            targetLevel = Math.max(0f, Math.min(1f, l));
        }

        void setOrbState(int s) {
            orbState = s;
            if (s != STATE_LISTENING) targetLevel = 0f;
        }

        @Override
        protected void onAttachedToWindow() {
            super.onAttachedToWindow();
            if (ticker == null) {
                ticker = ValueAnimator.ofFloat(0f, 1f);
                ticker.setDuration(1000L);
                ticker.setRepeatCount(ValueAnimator.INFINITE);
                ticker.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
                    @Override public void onAnimationUpdate(ValueAnimator a) {
                        stepLevel();
                        invalidate();
                    }
                });
            }
            if (!ticker.isRunning()) ticker.start();
        }

        @Override
        protected void onDetachedFromWindow() {
            if (ticker != null) ticker.cancel();
            super.onDetachedFromWindow();
        }

        private void stepLevel() {
            float target = targetLevel;
            if (orbState == STATE_SPEAKING) {
                double t = System.currentTimeMillis() / 110.0;
                target = 0.30f + 0.22f * (float) Math.abs(Math.sin(t))
                        + 0.10f * (float) Math.abs(Math.sin(t * 2.7));
            }
            // Fast attack, slower release: beats with the voice, no jitter.
            float k = target > level ? 0.45f : 0.16f;
            level += (target - level) * k;
            if (level < 0.001f) level = 0f;
            // RMS callbacks keep refreshing targetLevel while listening;
            // decay it so pauses in speech visibly settle the orb.
            targetLevel *= 0.90f;
        }

        @Override
        protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            int w = getWidth();
            int h = getHeight();
            if (w <= 0 || h <= 0) return;
            float cx = w / 2f;
            float cy = h / 2f;
            float maxR = Math.min(w, h) / 2f;
            long now = System.currentTimeMillis();
            float pulse = (float) Math.sin(now / 420.0); // slow breathing
            float r = maxR * 0.64f
                    * (1f + 0.030f * pulse + 0.10f * level);
            if (r <= 1f) return;
            int accent = Ui.ACCENT;

            // Outer glow, brighter and wider with the voice.
            float glowR = Math.max(1f, r * (1.42f + 0.30f * level
                    + 0.05f * pulse));
            paint.setStyle(Paint.Style.FILL);
            paint.setShader(new RadialGradient(cx, cy, glowR,
                    new int[]{
                            withAlpha(accent, 80 + Math.round(90f * level)
                                    + Math.round(18f * pulse)),
                            withAlpha(accent, 26),
                            withAlpha(accent, 0)},
                    new float[]{0f, 0.55f, 1f},
                    Shader.TileMode.CLAMP));
            canvas.drawCircle(cx, cy, glowR, paint);
            paint.setShader(null);

            // Particle ring: pushed out, bigger and brighter as level rises.
            double spinDiv = orbState == STATE_THINKING ? 650.0 : 2600.0;
            double rotation = now / spinDiv;
            int count = 34;
            float ringR = r * (1.16f + 0.24f * level);
            for (int i = 0; i < count; i++) {
                double angle = Math.PI * 2d * i / count + rotation;
                float wobble = 1f + 0.045f
                        * (float) Math.sin(i * 2.7d + now / 480.0);
                float px = cx + (float) Math.cos(angle) * ringR * wobble;
                float py = cy + (float) Math.sin(angle) * ringR * wobble;
                float pr = Math.max(0.8f, r * 0.021f
                        * (0.6f + 0.7f * (float) Math.abs(Math.sin(i * 1.93d)))
                        * (1f + 0.9f * level));
                int alpha = 65 + Math.round(110f
                        * (float) Math.abs(Math.sin(i * 1.31d + now / 700.0)))
                        + Math.round(70f * level);
                paint.setColor(withAlpha(i % 5 == 0 ? Color.WHITE : accent,
                        Math.min(255, alpha)));
                canvas.drawCircle(px, py, pr, paint);
            }

            // Voice ring hugging the sphere while listening/speaking.
            if (level > 0.02f) {
                paint.setStyle(Paint.Style.STROKE);
                paint.setStrokeWidth(Math.max(1f, r * 0.014f));
                paint.setColor(withAlpha(Color.WHITE,
                        Math.round(120f * level)));
                canvas.drawCircle(cx, cy, r * (1.07f + 0.10f * level), paint);
                paint.setStyle(Paint.Style.FILL);
            }

            // Sphere body: bright core top-left, deep burnt edge.
            float coreX = cx - r * 0.38f;
            float coreY = cy - r * 0.42f;
            paint.setShader(new RadialGradient(coreX, coreY,
                    Math.max(1f, r * 1.55f),
                    new int[]{
                            0xFFFFE3D3,
                            blend(accent, Color.WHITE, 0.35f),
                            accent,
                            blend(accent, Color.BLACK, 0.55f),
                            0xFF2A0E04},
                    new float[]{0f, 0.28f, 0.55f, 0.85f, 1f},
                    Shader.TileMode.CLAMP));
            canvas.drawCircle(cx, cy, r, paint);
            paint.setShader(null);

            // Rim light.
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(Math.max(1f, r * 0.012f));
            paint.setColor(withAlpha(Color.WHITE, 46));
            canvas.drawCircle(cx, cy,
                    Math.max(1f, r - paint.getStrokeWidth()), paint);
            paint.setStyle(Paint.Style.FILL);

            // Glossy highlight, top-left.
            float hx = cx - r * 0.36f;
            float hy = cy - r * 0.44f;
            float hr = Math.max(1f, r * 0.42f);
            paint.setShader(new RadialGradient(hx, hy, hr,
                    new int[]{withAlpha(Color.WHITE, 190),
                            withAlpha(Color.WHITE, 60),
                            withAlpha(Color.WHITE, 0)},
                    new float[]{0f, 0.45f, 1f},
                    Shader.TileMode.CLAMP));
            canvas.save();
            canvas.scale(1f, 0.72f, hx, hy);
            canvas.drawCircle(hx, hy, hr, paint);
            canvas.restore();
            paint.setShader(null);

            // Bounce light, bottom edge.
            float bx = cx + r * 0.30f;
            float by = cy + r * 0.62f;
            float br = Math.max(1f, r * 0.5f);
            paint.setShader(new RadialGradient(bx, by, br,
                    new int[]{withAlpha(blend(accent, Color.WHITE, 0.25f), 70),
                            withAlpha(accent, 0)},
                    new float[]{0f, 1f},
                    Shader.TileMode.CLAMP));
            canvas.drawCircle(bx, by, br, paint);
            paint.setShader(null);
        }
    }
}
