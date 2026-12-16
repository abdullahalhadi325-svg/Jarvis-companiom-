package com.hadi.jarvis;

import android.Manifest;
import android.animation.ObjectAnimator;
import android.animation.ValueAnimator;
import android.app.Activity;
import android.app.DatePickerDialog;
import android.app.TimePickerDialog;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.drawable.GradientDrawable;
import android.location.Location;
import android.location.LocationManager;
import android.media.MediaPlayer;
import android.media.RingtoneManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.provider.Settings;
import android.speech.RecognitionListener;
import android.speech.RecognizerIntent;
import android.speech.SpeechRecognizer;
import android.speech.tts.TextToSpeech;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.animation.DecelerateInterpolator;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Jarvis v29 design — native Java, framework only (no WebView/Capacitor/AndroidX).
 * Warm brown-black gradient, glossy cards, pill buttons, floating pill nav
 * with a raised centre mic button (tap = voice command).
 * English UI, Bangla voice/text replies. All heavy lifting lives in helper classes:
 * Reflex, Prayer, DeviceInfo, Perms, Models, Backend, Store, FocusStore,
 * Schedule, WakeService. This activity only renders and wires them.
 */
public class MainActivity extends Activity {

    private static final int REQ_MIC = 1001;
    private static final int REQ_LOCATION = 1002;
    private static final int REQ_RINGTONE = 7001;

    // Four tabs flank the raised centre mic button (2 + mic + 2), per the
    // v29 reference nav. The Phone screen stays fully reachable from Home
    // ("View phone details" / Phone status) and from More > Phone.
    private static final String[] TABS = {"home", "prayer", "focus", "more"};
    private static final String[] TAB_LABELS = {"Home", "Prayer", "Focus", "More"};
    // Real vector icons by name (Ui.icon / Ui.IconView when present,
    // canvas-drawn fallback otherwise) — no emoji, no glyph icons.
    private static final String[] TAB_ICONS = {"home", "prayer", "focus", "more"};

    private LinearLayout content;
    private ScrollView scroll;
    private LinearLayout[] navItems;
    private TextView[] navLabels;
    private View navMic;        // raised centre accent mic button in the nav pill
    private TextView navMicLabel;
    private String screen = "home";
    private String backTo = null;

    private EditText commandInput;
    private TextView replyView;
    private TextView micStatus;
    private View micButton;      // glossy orb + mic icon, tap to speak
    private View micOrb;
    private final java.util.List<ObjectAnimator> orbAnimators = new ArrayList<>();
    private String lastReply = "আসসালামু আলাইকুম, হাদি। আমি জার্ভিস — বলুন, আজ কী করব?";

    private TextToSpeech tts;
    private boolean ttsReady = false;
    private SpeechRecognizer recognizer;
    private boolean listening = false;
    private MediaPlayer player;

    private boolean ringtoneForAzan = false;
    private long schedAt = System.currentTimeMillis() + 60L * 60L * 1000L;
    private TextView schedLabel;
    private int schedWeekOffset = 0;     // 0 = week strip starting today
    private long schedSelectedDayMs = 0; // start-of-day millis, 0 = today

    // Fast poll while the app is open (foreground): pending commands every
    // 5s, heartbeat every 6th tick (30s). Background service stays at 30s.
    private final Handler pollHandler = new Handler(Looper.getMainLooper());
    private boolean foreground = false;
    private volatile boolean pollInFlight = false;
    private int pollTick = 0;
    private final Runnable fastPollRunnable = new Runnable() {
        @Override public void run() {
            if (!foreground) return;
            pollOnceFast();
            pollHandler.postDelayed(this, 5000L);
        }
    };

    private interface Str { String get(); }
    private interface OnToggle { void changed(boolean on); }

    // ------------------------------------------------------------------ life
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        try {
            getWindow().setStatusBarColor(Color.TRANSPARENT);
            getWindow().setNavigationBarColor(Ui.colors(this).bgBottom);
            if (!Ui.isDark(this) && Build.VERSION.SDK_INT >= 23) {
                getWindow().getDecorView().setSystemUiVisibility(
                        View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR);
            }
            try { initTts(); } catch (Throwable ignored) {}
            setContentView(buildScaffold());
            if (!Store.b(this, "perm_wizard_done", false)) {
                Store.putB(this, "perm_wizard_done", true);
                backTo = "home";
                show("permissions");
            } else {
                show("home");
            }
            try { startPoll(); } catch (Throwable ignored) {}
        } catch (Throwable t) {
            showFatal(t);
        }
    }

    /** Last-resort error screen: never crash on launch, show the trace. */
    private void showFatal(Throwable t) {
        try {
            java.io.StringWriter sw = new java.io.StringWriter();
            t.printStackTrace(new java.io.PrintWriter(sw));
            ScrollView sv = new ScrollView(this);
            LinearLayout box = new LinearLayout(this);
            box.setOrientation(LinearLayout.VERTICAL);
            int pad = Ui.dp(this, 20);
            box.setPadding(pad, pad, pad, pad);
            TextView title = new TextView(this);
            title.setText("Jarvis couldn't start");
            title.setTextSize(20f);
            box.addView(title);
            TextView body = new TextView(this);
            body.setText(sw.toString());
            body.setTextSize(12f);
            body.setTextIsSelectable(true);
            box.addView(body);
            sv.addView(box);
            setContentView(sv);
        } catch (Throwable ignored) {
            TextView tv = new TextView(this);
            tv.setText("Jarvis error: " + t);
            setContentView(tv);
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        foreground = true;
        pollHandler.removeCallbacks(fastPollRunnable);
        pollHandler.post(fastPollRunnable); // immediate check, then every 5s
    }

    @Override
    protected void onPause() {
        foreground = false;
        pollHandler.removeCallbacks(fastPollRunnable);
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        foreground = false;
        pollHandler.removeCallbacks(fastPollRunnable);
        stopOrbPulse();
        if (recognizer != null) { recognizer.destroy(); recognizer = null; }
        if (tts != null) { tts.stop(); tts.shutdown(); tts = null; }
        if (player != null) { player.release(); player = null; }
        super.onDestroy();
    }

    @Override
    public void onBackPressed() {
        if (backTo != null) { String b = backTo; backTo = null; show(b); }
        else if (!"home".equals(screen)) show("home");
        else super.onBackPressed();
    }

    // -------------------------------------------------------------- scaffold
    private View buildScaffold() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        // v29 warm gradient: #120603 -> #1E0A04 -> #0A0302 (dark).
        root.setBackground(Ui.background(this));
        root.setPadding(Ui.dp(this, 16), Ui.dp(this, 14), Ui.dp(this, 16), Ui.dp(this, 8));

        // Header: avatar circle + title/date + theme pill.
        LinearLayout header = Ui.row(this);
        header.addView(Ui.avatarWithStatus(this, "Hadi"));
        LinearLayout titles = new LinearLayout(this);
        titles.setOrientation(LinearLayout.VERTICAL);
        titles.setLayoutParams(Ui.weight(1f));
        titles.addView(Ui.text(this, "Jarvis", 20f, true));
        String date = new SimpleDateFormat("EEEE, d MMMM", Locale.US)
                .format(Calendar.getInstance().getTime());
        titles.addView(Ui.mutedText(this, date, 13f));
        header.addView(titles);
        LinearLayout themeBtn = Ui.row(this);
        themeBtn.setBackground(Ui.outline(this, 999));
        themeBtn.setPadding(Ui.dp(this, 12), Ui.dp(this, 8),
                Ui.dp(this, 14), Ui.dp(this, 8));
        themeBtn.setLayoutParams(Ui.wrapWrap());
        themeBtn.setClickable(true);
        themeBtn.setFocusable(true);
        themeBtn.setContentDescription("Change theme");
        themeBtn.addView(iconView("theme", Ui.colors(this).muted, 18));
        TextView themeLabel = Ui.text(this, "Theme", 13.5f, true);
        LinearLayout.LayoutParams themeLp = Ui.wrapWrap();
        themeLp.setMargins(Ui.dp(this, 7), 0, 0, 0);
        themeLabel.setLayoutParams(themeLp);
        themeBtn.addView(themeLabel);
        themeBtn.setOnClickListener(v -> cycleTheme());
        pressScale(themeBtn);
        header.addView(themeBtn);
        root.addView(header);
        root.addView(Ui.spacer(this, 10));

        // Scrolling content
        scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setVerticalScrollBarEnabled(false);
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f);
        scroll.setLayoutParams(slp);
        content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(0, Ui.dp(this, 2), 0, Ui.dp(this, 16));
        // Buttons/cards added later (async loads, Backend/Models/Perms
        // screens) get the same press-scale as everything else.
        content.setOnHierarchyChangeListener(
                new ViewGroup.OnHierarchyChangeListener() {
            public void onChildViewAdded(View parent, View child) {
                child.post(() -> applyPressScaleRecursive(child));
            }
            public void onChildViewRemoved(View parent, View child) {}
        });
        scroll.addView(content);
        root.addView(scroll);

        // Bottom navigation — floating glossy pill bar, 2 tabs + raised
        // centre accent mic button + 2 tabs. Tap the mic = voice command.
        FrameLayout navWrap = new FrameLayout(this);
        LinearLayout.LayoutParams navWrapLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this, 92));
        navWrapLp.setMargins(0, Ui.dp(this, 4), 0, Ui.dp(this, 2));
        navWrap.setLayoutParams(navWrapLp);
        // Let the raised mic and the pill shadow draw outside their bounds.
        navWrap.setClipChildren(false);
        navWrap.setClipToPadding(false);

        LinearLayout nav = Ui.navBar(this);
        FrameLayout.LayoutParams navLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this, 66),
                Gravity.BOTTOM);
        navLp.setMargins(Ui.dp(this, 2), 0, Ui.dp(this, 2), Ui.dp(this, 4));
        nav.setLayoutParams(navLp);
        navItems = new LinearLayout[TABS.length];
        navLabels = new TextView[TABS.length];
        for (int i = 0; i < TABS.length; i++) {
            if (i == TABS.length / 2) {
                // Centre slot: spacer under the raised mic, "Voice" label
                // sits inside the pill below the button.
                LinearLayout centre = new LinearLayout(this);
                centre.setOrientation(LinearLayout.VERTICAL);
                centre.setGravity(Gravity.CENTER);
                centre.setLayoutParams(new LinearLayout.LayoutParams(0,
                        ViewGroup.LayoutParams.MATCH_PARENT, 1f));
                centre.addView(Ui.spacer(this, 30));
                navMicLabel = Ui.text(this, "Voice", 11f, false);
                navMicLabel.setGravity(Gravity.CENTER);
                navMicLabel.setTextColor(Ui.colors(this).muted);
                navMicLabel.setLayoutParams(Ui.wrapWrap());
                centre.addView(navMicLabel);
                nav.addView(centre);
            }
            final String tab = TABS[i];
            LinearLayout item = new LinearLayout(this);
            item.setOrientation(LinearLayout.VERTICAL);
            item.setGravity(Gravity.CENTER);
            item.setContentDescription(TAB_LABELS[i]);
            item.setClickable(true);
            item.setFocusable(true);
            item.setPadding(0, Ui.dp(this, 6), 0, Ui.dp(this, 6));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0,
                    ViewGroup.LayoutParams.MATCH_PARENT, 1f);
            lp.setMargins(Ui.dp(this, 2), 0, Ui.dp(this, 2), 0);
            item.setLayoutParams(lp);
            item.addView(iconView(TAB_ICONS[i], Ui.colors(this).muted, 23));
            TextView label = Ui.text(this, TAB_LABELS[i], 11f, false);
            label.setGravity(Gravity.CENTER);
            LinearLayout.LayoutParams llp = Ui.wrapWrap();
            llp.setMargins(0, Ui.dp(this, 3), 0, 0);
            label.setLayoutParams(llp);
            item.addView(label);
            item.setOnClickListener(v -> { backTo = null; show(tab); });
            pressScale(item);
            navItems[i] = item;
            navLabels[i] = label;
            nav.addView(item);
        }
        navWrap.addView(nav);

        // Raised centre mic/orb button, overlapping the pill's top edge.
        navMic = Ui.centerMicButton(this, v -> onCenterMic());
        FrameLayout.LayoutParams micLp = new FrameLayout.LayoutParams(
                Ui.dp(this, 62), Ui.dp(this, 62),
                Gravity.TOP | Gravity.CENTER_HORIZONTAL);
        navMic.setLayoutParams(micLp);
        navWrap.addView(navMic);
        root.addView(navWrap);
        return root;
    }

    private void cycleTheme() {
        String cur = Store.s(this, "theme", "system");
        String next = "system".equals(cur) ? "dark" : "dark".equals(cur) ? "light" : "system";
        Store.put(this, "theme", next);
        toast("Theme: " + themeName(next));
        recreate();
    }

    private String themeName(String t) {
        return "dark".equals(t) ? "Dark" : "light".equals(t) ? "Light" : "System";
    }

    private void go(String target, String back) {
        backTo = back;
        show(target);
    }

    private void show(String target) {
        String previous = screen;
        screen = target;
        stopOrbPulse(); // home re-creates its pulse; other screens stay still
        commandInput = null; replyView = null; micStatus = null;
        micButton = null; micOrb = null;
        if (content == null) return;
        content.removeAllViews();
        try {
        switch (target) {
            case "prayer": screenPrayer(); break;
            case "focus": screenFocus(); break;
            case "phone": screenPhone(); break;
            case "more": screenMore(); break;
            case "permissions": screenPermissions(); break;
            case "models": screenModels(); break;
            case "contacts": screenContacts(); break;
            case "organizer": screenOrganizer(); break;
            case "notifications": screenNotifications(); break;
            case "schedule": screenSchedule(); break;
            case "history": screenHistory(); break;
            case "settings": screenSettings(); break;
            case "azan": screenAzan(); break;
            case "pairing": screenPairing(); break;
            default: screenHome(); break;
        }
        } catch (Throwable e) {
            // A broken helper/screen must never take the whole app down.
            content.removeAllViews();
            LinearLayout err = Ui.card(this);
            err.addView(Ui.text(this, "This screen couldn't load", 17f, true));
            err.addView(Ui.mutedText(this, "Jarvis is still running — go back Home and try again.", 14f));
            if (!"home".equals(target)) {
                err.addView(Ui.button(this, "Back to Home", v -> {
                    backTo = null;
                    show("home");
                }));
            }
            content.addView(err);
        }
        for (int i = 0; i < TABS.length; i++) {
            boolean sel = TABS[i].equals(target)
                    || (backTo != null && TABS[i].equals(backTo));
            int color = sel ? Ui.colors(this).accent : Ui.colors(this).muted;
            // Selected tab: quiet accent-tint pill, accent icon + label.
            navItems[i].setBackground(sel
                    ? Ui.solid(this, Ui.colors(this).accentSoft, 999)
                    : Ui.solid(this, Color.TRANSPARENT, 999));
            navItems[i].removeViewAt(0);
            navItems[i].addView(iconView(TAB_ICONS[i], color, 23), 0);
            navLabels[i].setTextColor(color);
            navLabels[i].setTypeface(android.graphics.Typeface.create(
                    sel ? "sans-medium" : "sans",
                    android.graphics.Typeface.NORMAL));
        }
        applyPressScaleRecursive(content);
        if (!target.equals(previous)) fadeSlideIn();
        if (scroll != null) scroll.post(() -> scroll.scrollTo(0, 0));
    }

    private void addTitle(String title, String subtitle) {
        if (backTo != null) {
            LinearLayout back = Ui.row(this);
            back.setBackground(Ui.outline(this, 999));
            back.setPadding(Ui.dp(this, 10), Ui.dp(this, 7),
                    Ui.dp(this, 14), Ui.dp(this, 7));
            back.setLayoutParams(Ui.wrapWrap());
            back.setClickable(true);
            back.setFocusable(true);
            back.setContentDescription("Back");
            back.addView(iconView("back", Ui.colors(this).text, 18));
            TextView backLabel = Ui.text(this, "Back", 13.5f, true);
            LinearLayout.LayoutParams blp = Ui.wrapWrap();
            blp.setMargins(Ui.dp(this, 5), 0, 0, 0);
            backLabel.setLayoutParams(blp);
            back.addView(backLabel);
            back.setOnClickListener(v -> {
                String b = backTo; backTo = null; show(b);
            });
            content.addView(back);
            content.addView(Ui.spacer(this, 10));
        }
        content.addView(Ui.text(this, title, 21f, true));
        if (subtitle != null) content.addView(Ui.mutedText(this, subtitle, 13.5f));
        content.addView(Ui.spacer(this, 12));
    }

    // ------------------------------------------------------------------ home
    private void screenHome() {
        // Greeting, then the glossy orb — tap it and speak.
        content.addView(Ui.spacer(this, 14));
        TextView hello = Ui.text(this, greeting() + ", Hadi", 26f, true);
        hello.setGravity(Gravity.CENTER);
        content.addView(hello);
        TextView sub = Ui.mutedText(this,
                "I'm Jarvis. Speak or type — I'll get it done.", 14.5f);
        sub.setGravity(Gravity.CENTER);
        content.addView(sub);

        FrameLayout orbWrap = new FrameLayout(this);
        int wrapSize = Ui.dp(this, 180);
        LinearLayout.LayoutParams wrapLp = new LinearLayout.LayoutParams(
                wrapSize, wrapSize);
        wrapLp.gravity = Gravity.CENTER_HORIZONTAL;
        wrapLp.setMargins(0, Ui.dp(this, 18), 0, Ui.dp(this, 6));
        orbWrap.setLayoutParams(wrapLp);
        orbWrap.setContentDescription("Speak a command");
        orbWrap.setClickable(true);
        orbWrap.setFocusable(true);
        // Two soft pulse rings behind the orb.
        for (int i = 0; i < 2; i++) {
            View ring = new View(this);
            GradientDrawable rd = new GradientDrawable();
            rd.setShape(GradientDrawable.OVAL);
            rd.setColor(Color.TRANSPARENT);
            rd.setStroke(Math.max(1, Ui.dp(this, 2)),
                    Ui.withAlpha(Ui.colors(this).accent, 110));
            ring.setBackground(rd);
            int ringSize = Ui.dp(this, 150);
            FrameLayout.LayoutParams rlp = new FrameLayout.LayoutParams(
                    ringSize, ringSize, Gravity.CENTER);
            ring.setLayoutParams(rlp);
            orbWrap.addView(ring);
            startRingPulse(ring, i * 900L);
        }
        micOrb = orbView(172);
        FrameLayout.LayoutParams orbLp = new FrameLayout.LayoutParams(
                Ui.dp(this, 172), Ui.dp(this, 172), Gravity.CENTER);
        micOrb.setLayoutParams(orbLp);
        orbWrap.addView(micOrb);
        View micIcon = iconView("mic", Color.WHITE, 46);
        FrameLayout.LayoutParams micLp = new FrameLayout.LayoutParams(
                Ui.dp(this, 46), Ui.dp(this, 46), Gravity.CENTER);
        micIcon.setLayoutParams(micLp);
        orbWrap.addView(micIcon);
        micButton = orbWrap;
        orbWrap.setOnClickListener(v -> startListening());
        pressScale(orbWrap);
        startOrbPulse(false);
        content.addView(orbWrap);

        micStatus = Ui.mutedText(this, listening
                ? "Listening… speak now"
                : "Tap the orb — or the mic below — for a voice command", 13.5f);
        micStatus.setGravity(Gravity.CENTER);
        content.addView(micStatus);
        content.addView(Ui.spacer(this, 16));

        // Reply card (Bangla replies land here)
        LinearLayout replyCard = Ui.card(this);
        TextView replyLabel = Ui.section(this, "Jarvis");
        LinearLayout.LayoutParams rlLp = Ui.matchWrap();
        rlLp.setMargins(0, 0, 0, Ui.dp(this, 6));
        replyLabel.setLayoutParams(rlLp);
        replyCard.addView(replyLabel);
        replyView = Ui.text(this, lastReply, 16f, false);
        replyView.setTextIsSelectable(true);
        replyCard.addView(replyView);
        content.addView(replyCard);

        // Command card — typing alternative to the mic above: pill input
        // with the orange Send pill beside it.
        LinearLayout cmd = Ui.card(this);
        int cmdPad = Ui.dp(this, 14);
        cmd.setPadding(cmdPad, cmdPad, cmdPad, cmdPad);
        LinearLayout cmdRow = Ui.row(this);
        commandInput = Ui.input(this, "Type a command… e.g. remind me in 10 minutes");
        LinearLayout.LayoutParams inputLp = Ui.weight(1f);
        inputLp.setMargins(0, 0, Ui.dp(this, 10), 0);
        commandInput.setLayoutParams(inputLp);
        cmdRow.addView(commandInput);
        Button sendBtn = Ui.button(this, "Send", v -> {
            String t = commandInput.getText().toString();
            commandInput.setText("");
            submitCommand(t, false);
        });
        LinearLayout.LayoutParams sendLp = Ui.wrapWrap();
        sendLp.setMargins(0, 0, 0, 0);
        sendBtn.setLayoutParams(sendLp);
        sendBtn.setPadding(Ui.dp(this, 22), Ui.dp(this, 10),
                Ui.dp(this, 22), Ui.dp(this, 10));
        cmdRow.addView(sendBtn);
        cmd.addView(cmdRow);
        content.addView(cmd);

        // Quick commands — 2-column dashboard cards
        content.addView(Ui.section(this, "Quick commands"));
        java.util.List<LinearLayout> quick = new ArrayList<>();
        quick.add(statCellIcon("prayer", "Prayer times", "Today's waqt",
                v -> submitCommand("prayer times", false)));
        quick.add(statCellIcon("focus", "Start focus", "25 minutes",
                v -> submitCommand("focus 25 minutes", false)));
        quick.add(statCellIcon("phone", "Phone status", "Battery & storage",
                v -> submitCommand("phone info", false)));
        quick.add(statCellIcon("plan", "Plan my day", "Ask Jarvis",
                v -> submitCommand("Plan my day", false)));
        addStatGrid(content, quick);

        // Models — prominent, one tap from home (download STT/TTS/SLM here).
        LinearLayout models = Ui.card(this);
        LinearLayout modelsRow = Ui.row(this);
        modelsRow.addView(iconBadge("models", 42));
        LinearLayout modelsTexts = new LinearLayout(this);
        modelsTexts.setOrientation(LinearLayout.VERTICAL);
        modelsTexts.setLayoutParams(Ui.weight(1f));
        modelsTexts.addView(Ui.text(this, "Download models", 16f, true));
        modelsTexts.addView(Ui.mutedText(this, "STT / TTS / SLM — check the size, download yourself", 13.5f));
        modelsRow.addView(modelsTexts);
        Button modelsBtn = Ui.button(this, "Open", v -> go("models", "home"));
        modelsBtn.setLayoutParams(Ui.wrapWrap());
        modelsBtn.setPadding(Ui.dp(this, 22), Ui.dp(this, 8),
                Ui.dp(this, 22), Ui.dp(this, 8));
        modelsRow.addView(modelsBtn);
        models.addView(modelsRow);
        content.addView(models);

        // Status snapshot — 2-column stat cards, heavy reads off the UI thread.
        content.addView(Ui.section(this, "At a glance"));
        final LinearLayout statusGrid = new LinearLayout(this);
        statusGrid.setOrientation(LinearLayout.VERTICAL);
        java.util.List<LinearLayout> loading = new ArrayList<>();
        loading.add(statCell("Focus", "Loading…", "", null));
        loading.add(statCell("Phone", "Loading…", "", null));
        addStatGrid(statusGrid, loading);
        content.addView(statusGrid);
        content.addView(Ui.ghostButton(this, "View phone details",
                v -> { backTo = null; show("phone"); }));
        new Thread(() -> {
            java.util.List<String[]> rows;
            try { rows = DeviceInfo.rows(this); } catch (Throwable e) { rows = null; }
            String focus = safe(() -> FocusStore.stateEn(this), "Focus is off");
            final java.util.List<String[]> fr = rows;
            runOnUiThread(() -> {
                if (statusGrid.getParent() == null) return;
                statusGrid.removeAllViews();
                java.util.List<LinearLayout> cells = new ArrayList<>();
                cells.add(statCell("Focus", focus, "Tap to open Focus",
                        v -> { backTo = null; show("focus"); }));
                if (fr == null || fr.isEmpty()) {
                    cells.add(statCell("Phone", "Info unavailable", "", null));
                } else {
                    for (String[] r : fr) {
                        cells.add(statCell(r[0], r[1],
                                r.length > 2 ? r[2] : "Tap for phone details",
                                v -> { backTo = null; show("phone"); }));
                    }
                }
                addStatGrid(statusGrid, cells);
            });
        }, "jarvis-home-status").start();
    }

    /** One dashboard stat card: small label, value, quiet detail. */
    private LinearLayout statCell(String label, String value, String detail,
                                  View.OnClickListener onClick) {
        LinearLayout card = Ui.card(this);
        int pad = Ui.dp(this, 14);
        card.setPadding(pad, pad, pad, pad);
        card.setMinimumHeight(Ui.dp(this, 92));
        LinearLayout labelRow = Ui.row(this);
        View dot = new View(this);
        GradientDrawable dotBg = new GradientDrawable();
        dotBg.setShape(GradientDrawable.OVAL);
        dotBg.setColor(Ui.colors(this).accent);
        dot.setBackground(dotBg);
        LinearLayout.LayoutParams dotLp = new LinearLayout.LayoutParams(
                Ui.dp(this, 8), Ui.dp(this, 8));
        dotLp.setMargins(0, 0, Ui.dp(this, 8), 0);
        dot.setLayoutParams(dotLp);
        labelRow.addView(dot);
        TextView labelView = Ui.text(this,
                label == null ? "" : label.toUpperCase(Locale.ROOT), 11.5f, true);
        labelView.setTextColor(Ui.colors(this).muted);
        labelView.setLetterSpacing(0.08f);
        labelView.setLayoutParams(Ui.wrapWrap());
        labelRow.addView(labelView);
        card.addView(labelRow);
        card.addView(Ui.text(this, value == null ? "—" : value, 16.5f, true));
        if (detail != null && !detail.isEmpty()) {
            card.addView(Ui.mutedText(this, detail, 12.5f));
        }
        if (onClick != null) {
            card.setClickable(true);
            card.setFocusable(true);
            card.setOnClickListener(onClick);
        }
        return card;
    }

    /** Dashboard card headed by a real icon instead of a glyph. */
    private LinearLayout statCellIcon(String icon, String value, String detail,
                                      View.OnClickListener onClick) {
        LinearLayout card = Ui.card(this);
        int pad = Ui.dp(this, 14);
        card.setPadding(pad, pad, pad, pad);
        card.setMinimumHeight(Ui.dp(this, 92));
        card.addView(iconBadge(icon, 44));
        TextView v = Ui.text(this, value == null ? "—" : value, 16.5f, true);
        LinearLayout.LayoutParams vlp = Ui.matchWrap();
        vlp.setMargins(0, Ui.dp(this, 8), 0, 0);
        v.setLayoutParams(vlp);
        card.addView(v);
        if (detail != null && !detail.isEmpty()) {
            card.addView(Ui.mutedText(this, detail, 12.5f));
        }
        if (onClick != null) {
            card.setClickable(true);
            card.setFocusable(true);
            card.setOnClickListener(onClick);
        }
        return card;
    }

    /** Icon centred in a glossy warm circle (menu / list leading). */
    private FrameLayout iconBadge(String icon, int sizeDp) {
        FrameLayout badge = new FrameLayout(this);
        badge.setBackground(Ui.circleGloss(this));
        int size = Ui.dp(this, sizeDp);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(size, size);
        lp.setMargins(0, 0, Ui.dp(this, 14), 0);
        badge.setLayoutParams(lp);
        int iconSize = Math.max(16, sizeDp * 11 / 20);
        View iv = iconView(icon, Ui.colors(this).accent, iconSize);
        iv.setLayoutParams(new FrameLayout.LayoutParams(
                Ui.dp(this, iconSize), Ui.dp(this, iconSize), Gravity.CENTER));
        badge.addView(iv);
        return badge;
    }

    /** Menu row with a real leading icon and a drawn chevron. */
    private LinearLayout menuRowIcon(String icon, String title, String subtitle,
                                     View.OnClickListener onClick) {
        LinearLayout r = Ui.row(this);
        r.setBackground(Ui.pressedRow(this));
        r.setPadding(Ui.dp(this, 8), Ui.dp(this, 12), Ui.dp(this, 8), Ui.dp(this, 12));
        r.setMinimumHeight(Ui.dp(this, 66));
        r.setClickable(true);
        r.setFocusable(true);
        r.setContentDescription(title);
        r.setOnClickListener(onClick);
        r.addView(iconBadge(icon, 42));
        LinearLayout texts = new LinearLayout(this);
        texts.setOrientation(LinearLayout.VERTICAL);
        texts.setLayoutParams(Ui.weight(1f));
        texts.addView(Ui.text(this, title, 15.5f, true));
        if (subtitle != null && !subtitle.isEmpty()) {
            TextView sub = Ui.mutedText(this, subtitle, 13f);
            LinearLayout.LayoutParams slp = Ui.matchWrap();
            slp.setMargins(0, Ui.dp(this, 2), 0, 0);
            sub.setLayoutParams(slp);
            texts.addView(sub);
        }
        r.addView(texts);
        r.addView(iconView("chevron", Ui.colors(this).faint, 20));
        return r;
    }

    /** Lays stat cards out two per row, equal width, comfortable gaps. */
    private void addStatGrid(LinearLayout parent,
                             java.util.List<LinearLayout> cells) {
        for (int i = 0; i < cells.size(); i += 2) {
            LinearLayout row = Ui.row(this);
            row.setGravity(Gravity.TOP);
            for (int k = i; k < Math.min(i + 2, cells.size()); k++) {
                LinearLayout.LayoutParams lp = Ui.weight(1f);
                lp.setMargins(k == i ? 0 : Ui.dp(this, 5), 0,
                        k == i ? Ui.dp(this, 5) : 0, Ui.dp(this, 10));
                cells.get(k).setLayoutParams(lp);
                row.addView(cells.get(k));
            }
            if (i + 1 >= cells.size()) { // odd last card keeps half width
                View filler = new View(this);
                LinearLayout.LayoutParams flp = Ui.weight(1f);
                flp.setMargins(Ui.dp(this, 5), 0, 0, Ui.dp(this, 10));
                filler.setLayoutParams(flp);
                row.addView(filler);
            }
            parent.addView(row);
        }
    }

    private String greeting() {
        int h = Calendar.getInstance().get(Calendar.HOUR_OF_DAY);
        if (h < 5) return "Hello";
        if (h < 12) return "Good morning";
        if (h < 17) return "Good afternoon";
        return "Good evening";
    }

    private void submitCommand(String raw, boolean fromVoice) {
        final String text = raw == null ? "" : raw.trim();
        if (text.isEmpty()) { toast("Type or say something first"); return; }
        setReply("Thinking…");
        Store.history(this, "You: " + text);
        try {
            Reflex.handle(this, text, reply -> runOnUiThread(() -> {
                String r = (reply == null || reply.trim().isEmpty())
                        ? "বুঝতে পারিনি, আরেকবার বলবেন?" : reply.trim();
                setReply(r);
                Store.history(this, "Jarvis: " + r);
                if (fromVoice || Store.b(this, "tts_reply", true)) speak(r);
            }));
        } catch (Throwable e) {
            setReply("দুঃখিত, কমান্ডটি চালানো গেল না।");
        }
    }

    private void setReply(String r) {
        lastReply = r;
        if (replyView != null) replyView.setText(r);
    }

    // ------------------------------------------------------------ voice / TTS
    private void initTts() {
        tts = new TextToSpeech(this, status -> {
            if (status == TextToSpeech.SUCCESS && tts != null) {
                int res = tts.setLanguage(new Locale("bn", "BD"));
                if (res == TextToSpeech.LANG_MISSING_DATA
                        || res == TextToSpeech.LANG_NOT_SUPPORTED) {
                    tts.setLanguage(new Locale("bn"));
                }
                ttsReady = true;
            }
        });
    }

    private void speak(String text) {
        if (!ttsReady || tts == null || text == null) return;
        tts.setSpeechRate(Store.i(this, "voice_rate", 100) / 100f);
        tts.setPitch(Store.i(this, "voice_pitch", 100) / 100f);
        tts.speak(text, TextToSpeech.QUEUE_FLUSH, null, "jarvis-reply");
    }

    /** Centre nav mic: voice command from any screen (reply lands on Home). */
    private void onCenterMic() {
        if (!"home".equals(screen)) {
            backTo = null;
            show("home");
        }
        startListening();
    }

    private void startListening() {
        if (Build.VERSION.SDK_INT >= 23 && checkSelfPermission(Manifest.permission.RECORD_AUDIO)
                != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, REQ_MIC);
            return;
        }
        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            toast("No voice recognition on this phone — type your command");
            return;
        }
        if (recognizer == null) {
            recognizer = SpeechRecognizer.createSpeechRecognizer(this);
            recognizer.setRecognitionListener(new RecognitionListener() {
                public void onReadyForSpeech(Bundle p) { setListeningUi(true, "Listening… speak now"); }
                public void onBeginningOfSpeech() { setListeningUi(true, "Listening…"); }
                public void onRmsChanged(float db) {}
                public void onBufferReceived(byte[] b) {}
                public void onEndOfSpeech() { setListeningUi(false, "Processing…"); }
                public void onError(int error) {
                    setListeningUi(false, "Didn't catch that — try again");
                }
                public void onResults(Bundle results) {
                    setListeningUi(false, "Tap the orb for a voice command");
                    ArrayList<String> heard = results.getStringArrayList(
                            SpeechRecognizer.RESULTS_RECOGNITION);
                    if (heard != null && !heard.isEmpty()) {
                        if (commandInput != null) commandInput.setText(heard.get(0));
                        submitCommand(heard.get(0), true);
                    }
                }
                public void onPartialResults(Bundle partial) {
                    ArrayList<String> heard = partial.getStringArrayList(
                            SpeechRecognizer.RESULTS_RECOGNITION);
                    if (heard != null && !heard.isEmpty() && commandInput != null) {
                        commandInput.setText(heard.get(0));
                    }
                }
                public void onEvent(int type, Bundle params) {}
            });
        }
        Intent intent = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
        intent.putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL,
                RecognizerIntent.LANGUAGE_MODEL_FREE_FORM);
        intent.putExtra(RecognizerIntent.EXTRA_LANGUAGE, "bn-BD");
        intent.putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, "bn-BD");
        intent.putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true);
        intent.putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 3);
        intent.putExtra(RecognizerIntent.EXTRA_PROMPT, "Speak…");
        buzz();
        recognizer.startListening(intent);
    }

    private void setListeningUi(boolean on, String status) {
        listening = on;
        if (micStatus != null) micStatus.setText(status);
        if (navMic != null) {
            float target = on ? 1.10f : 1f;
            navMic.animate().scaleX(target).scaleY(target)
                    .setDuration(220L)
                    .setInterpolator(new DecelerateInterpolator())
                    .start();
        }
        if (navMicLabel != null) {
            navMicLabel.setText(on ? "Listening" : "Voice");
            navMicLabel.setTextColor(on ? Ui.colors(this).accent
                    : Ui.colors(this).muted);
        }
        if (micOrb != null) {
            // Listening: the orb breathes faster and bigger — state is
            // obvious without any label or colour flip.
            startOrbPulse(on);
            reflectCall(micOrb, "setPulsing", new Class<?>[]{boolean.class},
                    new Object[]{true});
        }
    }

    private void buzz() {
        if (!Store.b(this, "haptics", true)) return;
        Vibrator v = (Vibrator) getSystemService(VIBRATOR_SERVICE);
        if (v == null) return;
        if (Build.VERSION.SDK_INT >= 26) {
            v.vibrate(VibrationEffect.createOneShot(35, VibrationEffect.DEFAULT_AMPLITUDE));
        } else {
            v.vibrate(35);
        }
    }

    @Override
    public void onRequestPermissionsResult(int code, String[] perms, int[] grants) {
        super.onRequestPermissionsResult(code, perms, grants);
        boolean ok = grants != null && grants.length > 0 && grants[0] == PackageManager.PERMISSION_GRANTED;
        if (code == REQ_MIC) {
            if (ok) startListening();
            else toast("Voice needs microphone permission");
        } else if (code == REQ_LOCATION && ok) {
            useCurrentLocation();
        }
    }

    // ---------------------------------------------------------------- prayer
    private double lat() {
        try { return Double.parseDouble(Store.s(this, "lat", "23.8103")); }
        catch (Exception e) { return 23.8103; }
    }

    private double lon() {
        try { return Double.parseDouble(Store.s(this, "lon", "90.4125")); }
        catch (Exception e) { return 90.4125; }
    }

    private String prayerKey(Calendar day, int index) {
        return "prayer_" + new SimpleDateFormat("yyyyMMdd", Locale.US).format(day.getTime())
                + "_" + index;
    }

    /** Loggable indices: all except sunrise (index 1 in a 6-entry table). */
    private boolean loggable(int index, int total) {
        return !(total >= 6 && index == 1);
    }

    private int streakDays(int total) {
        Calendar day = Calendar.getInstance();
        if (!dayComplete(day, total)) day.add(Calendar.DAY_OF_YEAR, -1);
        int streak = 0;
        while (dayComplete(day, total) && streak < 3650) {
            streak++;
            day.add(Calendar.DAY_OF_YEAR, -1);
        }
        return streak;
    }

    private boolean dayComplete(Calendar day, int total) {
        boolean any = false;
        for (int i = 0; i < total; i++) {
            if (!loggable(i, total)) continue;
            any = true;
            if (!Store.b(this, prayerKey(day, i), false)) return false;
        }
        return any;
    }

    private void screenPrayer() {
        addTitle("Prayer", "Times, log, streak and qaza — all in one place");

        String[] times;
        try {
            times = Prayer.times(lat(), lon(), Calendar.getInstance());
        } catch (Throwable e) {
            times = null;
        }
        String[] names = Prayer.NAMES;
        int total = (times == null) ? 0 : Math.min(times.length, names.length);

        // Summary card: next prayer, streak, today's progress, qaza total
        LinearLayout summary = Ui.card(this);
        String next = nextPrayer(names, times, total);
        summary.addView(Ui.section(this, "Next prayer"));
        summary.addView(Ui.text(this,
                next != null ? next : "All prayers done for today", 22f, true));
        int doneToday = 0, loggableCount = 0, qazaTotal = 0;
        Calendar today = Calendar.getInstance();
        for (int i = 0; i < total; i++) {
            qazaTotal += Store.i(this, "qaza_" + i, 0);
            if (loggable(i, total)) {
                loggableCount++;
                if (Store.b(this, prayerKey(today, i), false)) doneToday++;
            }
        }
        summary.addView(Ui.mutedText(this, "Today " + doneToday + "/" + loggableCount + " logged  ·  Streak " + streakDays(Math.max(total, 6)) + " days  ·  Qaza total " + qazaTotal, 14.5f));
        content.addView(summary);

        if (total == 0) {
            LinearLayout err = Ui.card(this);
            err.addView(Ui.text(this, "Couldn't calculate prayer times. Fix the location below and try again.", 15f, false));
            content.addView(err);
        }

        // Times + log + qaza — each waqt its own clear card
        String nextName = next == null ? "" : next.split(" ")[0];
        for (int i = 0; i < total; i++) {
            final int idx = i;
            boolean isNext = prayerNameEn(names[i], i).equals(nextName);
            LinearLayout card = Ui.card(this);
            if (isNext) {
                card.setBackground(Ui.outline(this, 16));
                card.addView(Ui.chip(this, "Next prayer", true));
            }
            LinearLayout row = Ui.row(this);
            LinearLayout texts = new LinearLayout(this);
            texts.setOrientation(LinearLayout.VERTICAL);
            texts.setLayoutParams(Ui.weight(1f));
            texts.addView(Ui.text(this, prayerNameEn(names[i], i), 17f, true));
            texts.addView(Ui.mutedText(this,
                    loggable(i, total) ? "Prayer time" : "Sunrise — not a prayer time", 13f));
            row.addView(texts);
            TextView time = Ui.text(this, times[i], 20f, true);
            time.setLayoutParams(Ui.wrapWrap());
            row.addView(time);
            card.addView(row);
            if (loggable(i, total)) {
                boolean done = Store.b(this, prayerKey(today, i), false);
                card.addView(done
                        ? Ui.button(this, "Done — logged (tap to undo)",
                                v -> togglePrayerLog(idx))
                        : Ui.ghostButton(this, "I prayed — log it",
                                v -> togglePrayerLog(idx)));
                LinearLayout qaza = Ui.row(this);
                TextView qLabel = Ui.mutedText(this,
                        "Qaza left: " + Store.i(this, "qaza_" + i, 0), 14f);
                qLabel.setLayoutParams(Ui.weight(1f));
                qaza.addView(qLabel);
                qaza.addView(Ui.smallButton(this, "Qaza −1", false,
                        v -> changeQaza(idx, -1)));
                qaza.addView(Ui.smallButton(this, "Qaza +1", false,
                        v -> changeQaza(idx, 1)));
                card.addView(qaza);
            }
            content.addView(card);
        }

        // Location
        content.addView(Ui.section(this, "Location"));
        LinearLayout loc = Ui.card(this);
        loc.addView(Ui.mutedText(this, "Current: " + lat() + ", " + lon() + " (default: Dhaka)", 13.5f));
        LinearLayout coords = Ui.row(this);
        final EditText latIn = Ui.input(this, "Latitude (lat)");
        latIn.setInputType(InputType.TYPE_CLASS_NUMBER
                | InputType.TYPE_NUMBER_FLAG_DECIMAL | InputType.TYPE_NUMBER_FLAG_SIGNED);
        latIn.setText(Store.s(this, "lat", "23.8103"));
        latIn.setLayoutParams(Ui.weight(1f));
        final EditText lonIn = Ui.input(this, "Longitude (lon)");
        lonIn.setInputType(InputType.TYPE_CLASS_NUMBER
                | InputType.TYPE_NUMBER_FLAG_DECIMAL | InputType.TYPE_NUMBER_FLAG_SIGNED);
        lonIn.setText(Store.s(this, "lon", "90.4125"));
        LinearLayout.LayoutParams lonLp = Ui.weight(1f);
        lonLp.setMargins(Ui.dp(this, 10), 0, 0, 0);
        lonIn.setLayoutParams(lonLp);
        coords.addView(latIn);
        coords.addView(lonIn);
        loc.addView(coords);
        loc.addView(Ui.button(this, "Save location", v -> {
            Store.put(this, "lat", latIn.getText().toString().trim());
            Store.put(this, "lon", lonIn.getText().toString().trim());
            toast("Location saved");
            show("prayer");
        }));
        loc.addView(Ui.ghostButton(this, "Use current location",
                v -> useCurrentLocation()));
        content.addView(loc);

        content.addView(Ui.ghostButton(this, "Azan settings",
                v -> go("azan", "prayer")));
    }

    /** English display name for Prayer.NAMES entries (Fajr..Isha). */
    private String prayerNameEn(String name, int index) {
        if (index >= 0 && index < Prayer.NAMES.length) return Prayer.NAMES[index];
        return name == null ? "" : name;
    }

    private void togglePrayerLog(int index) {
        String key = prayerKey(Calendar.getInstance(), index);
        boolean now = !Store.b(this, key, false);
        Store.putB(this, key, now);
        buzz();
        if (now) toast("Logged — Alhamdulillah");
        show("prayer");
    }

    private void changeQaza(int index, int delta) {
        int v = Math.max(0, Store.i(this, "qaza_" + index, 0) + delta);
        Store.putI(this, "qaza_" + index, v);
        show("prayer");
    }

    private String nextPrayer(String[] names, String[] times, int total) {
        if (times == null) return null;
        Calendar now = Calendar.getInstance();
        int nowMin = now.get(Calendar.HOUR_OF_DAY) * 60 + now.get(Calendar.MINUTE);
        Pattern p = Pattern.compile("(\\d{1,2}):(\\d{2})");
        for (int i = 0; i < total; i++) {
            if (!loggable(i, total) || times[i] == null) continue;
            Matcher m = p.matcher(times[i]);
            if (!m.find()) continue;
            int t = Integer.parseInt(m.group(1)) * 60 + Integer.parseInt(m.group(2));
            if (t > nowMin) {
                int left = t - nowMin;
                return prayerNameEn(names[i], i) + " " + times[i] + " (in "
                        + (left / 60 > 0 ? (left / 60) + "h " : "")
                        + (left % 60) + "m)";
            }
        }
        return null;
    }

    private void useCurrentLocation() {
        if (Build.VERSION.SDK_INT >= 23
                && checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION)
                != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(
                    new String[]{Manifest.permission.ACCESS_FINE_LOCATION}, REQ_LOCATION);
            return;
        }
        try {
            LocationManager lm = (LocationManager) getSystemService(LOCATION_SERVICE);
            Location best = null;
            if (lm != null) {
                for (String provider : new String[]{
                        LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER}) {
                    Location l = lm.getLastKnownLocation(provider);
                    if (l != null && (best == null || l.getTime() > best.getTime())) best = l;
                }
            }
            if (best != null) {
                Store.put(this, "lat", String.valueOf(best.getLatitude()));
                Store.put(this, "lon", String.valueOf(best.getLongitude()));
                toast("Location found");
                if ("prayer".equals(screen)) show("prayer");
            } else {
                toast("Location not found — turn on GPS and try again");
            }
        } catch (Throwable e) {
            toast("Couldn't read location");
        }
    }

    // ----------------------------------------------------------------- focus
    private void screenFocus() {
        addTitle("Focus", "Focus time — keep the phone at a distance");

        LinearLayout state = Ui.card(this);
        state.addView(Ui.section(this, "Current status"));
        state.addView(Ui.text(this,
                safe(() -> FocusStore.stateEn(this), "Focus is off"), 16f, true));
        content.addView(state);

        content.addView(Ui.section(this, "Choose a duration"));
        LinearLayout durations = Ui.card(this);
        int[] mins = {15, 25, 45, 60, 90, 120};
        for (int r = 0; r < mins.length; r += 3) {
            LinearLayout row = Ui.row(this);
            for (int k = r; k < Math.min(r + 3, mins.length); k++) {
                final int m = mins[k];
                Button b = Ui.ghostButton(this, m + " min", v -> startFocus(m));
                LinearLayout.LayoutParams lp = Ui.weight(1f);
                lp.setMargins(k == r ? 0 : Ui.dp(this, 8), Ui.dp(this, 4), 0, Ui.dp(this, 4));
                b.setLayoutParams(lp);
                row.addView(b);
            }
            durations.addView(row);
        }
        final EditText custom = Ui.input(this, "Custom minutes (e.g. 40)");
        custom.setInputType(InputType.TYPE_CLASS_NUMBER);
        durations.addView(custom);
        durations.addView(Ui.button(this, "Start focus", v -> {
            String s = custom.getText().toString().trim();
            if (s.isEmpty()) { toast("Enter minutes first, or tap a button above"); return; }
            try { startFocus(Long.parseLong(s)); }
            catch (NumberFormatException e) { toast("Enter a valid number"); }
        }));
        content.addView(durations);

        LinearLayout rules = Ui.card(this);
        rules.addView(Ui.text(this, "Rules", 15.5f, true));
        rules.addView(Ui.mutedText(this, "During focus, stay away from unnecessary notifications and apps. " + "Use the emergency pass if you really need to — it stays on record.", 14f));
        final EditText blocked = Ui.input(this, "Blocked apps (comma-separated): facebook, youtube, game");
        blocked.setText(Store.s(this, "blocked", ""));
        rules.addView(blocked);
        rules.addView(Ui.ghostButton(this, "Save block list", v -> {
            Store.put(this, "blocked", blocked.getText().toString().trim());
            toast("Block list saved");
        }));
        rules.addView(Ui.ghostButton(this, "Emergency pass", v -> {
            try { FocusStore.pass(this); } catch (Throwable ignored) {}
            toast("Emergency pass used");
            show("focus");
        }));
        content.addView(rules);
    }

    private void startFocus(long minutes) {
        if (minutes <= 0) { toast("Duration must be more than zero"); return; }
        try {
            // FocusStore.set takes the end time (epoch ms), not a duration.
            FocusStore.set(this, System.currentTimeMillis() + minutes * 60_000L);
            buzz();
            toast("Focus started for " + minutes + " minutes");
            Store.history(this, "Focus started: " + minutes + " minutes");
        } catch (Throwable e) {
            toast("Couldn't start focus");
        }
        show("focus");
    }

    // ----------------------------------------------------------------- phone
    private void screenPhone() {
        addTitle("Phone", "Device status and management");

        content.addView(Ui.section(this, "Device status"));
        final LinearLayout stats = new LinearLayout(this);
        stats.setOrientation(LinearLayout.VERTICAL);
        java.util.List<LinearLayout> statsLoading = new ArrayList<>();
        statsLoading.add(statCell("Status", "Loading…", "", null));
        statsLoading.add(statCell("Device", "Loading…", "", null));
        addStatGrid(stats, statsLoading);
        content.addView(stats);

        content.addView(Ui.section(this, "Usage"));
        final LinearLayout usageBox = new LinearLayout(this);
        usageBox.setOrientation(LinearLayout.VERTICAL);
        java.util.List<LinearLayout> usageLoading = new ArrayList<>();
        usageLoading.add(statCell("Usage", "Loading…", "", null));
        usageLoading.add(statCell("Apps", "Loading…", "", null));
        addStatGrid(usageBox, usageLoading);
        content.addView(usageBox);

        new Thread(() -> {
            java.util.List<String[]> rows;
            java.util.List<String[]> urows;
            try { rows = DeviceInfo.rows(this); } catch (Throwable e) { rows = null; }
            try { urows = DeviceInfo.usageRows(this); } catch (Throwable e) { urows = null; }
            final java.util.List<String[]> fr = rows, fu = urows;
            runOnUiThread(() -> {
                if (stats.getParent() == null) return;
                stats.removeAllViews();
                if (fr == null || fr.isEmpty()) {
                    stats.addView(Ui.statCard(this, "Device", "Info unavailable", ""));
                } else {
                    java.util.List<LinearLayout> cells = new ArrayList<>();
                    for (String[] r : fr) {
                        LinearLayout card = statCell(r[0], r[1],
                                r.length > 2 ? r[2] : "", null);
                        card.addView(phoneActionFor(r[0]));
                        cells.add(card);
                    }
                    addStatGrid(stats, cells);
                }
                usageBox.removeAllViews();
                if (fu == null || fu.isEmpty()) {
                    LinearLayout c = Ui.statCard(this, "Usage",
                            "Info unavailable",
                            "Allow Usage access to see per-app usage");
                    c.addView(Ui.button(this, "Grant permission",
                            v -> go("permissions", "phone")));
                    usageBox.addView(c);
                } else {
                    java.util.List<LinearLayout> cells = new ArrayList<>();
                    for (String[] r : fu) {
                        cells.add(statCell(r[0], r[1],
                                r.length > 2 ? r[2] : "", null));
                    }
                    addStatGrid(usageBox, cells);
                }
            });
        }, "jarvis-phone").start();

        content.addView(Ui.button(this, "Refresh", v -> show("phone")));

        content.addView(Ui.section(this, "Manage"));
        LinearLayout menu = Ui.card(this);
        menu.addView(menuRowIcon("contacts", "Contacts", "Search a name, call or message",
                v -> go("contacts", "phone")));
        menu.addView(Ui.divider(this));
        menu.addView(menuRowIcon("organizer", "Organizer", "Files, large files and duplicates",
                v -> go("organizer", "phone")));
        menu.addView(Ui.divider(this));
        menu.addView(menuRowIcon("shield", "Permissions", "What is granted",
                v -> go("permissions", "phone")));
        menu.addView(Ui.divider(this));
        menu.addView(menuRowIcon("bell", "Notifications", "Notification access and rules",
                v -> go("notifications", "phone")));
        menu.addView(Ui.divider(this));
        menu.addView(menuRowIcon("storage", "Storage settings", "Open phone storage management",
                v -> openSettings(Settings.ACTION_INTERNAL_STORAGE_SETTINGS)));
        menu.addView(Ui.divider(this));
        menu.addView(menuRowIcon("battery", "Battery settings", "Open battery and power settings",
                v -> openSettings(Settings.ACTION_BATTERY_SAVER_SETTINGS)));
        content.addView(menu);
    }

    private Button phoneActionFor(String label) {
        String l = label == null ? "" : label.toLowerCase(Locale.ROOT);
        Button b;
        if (l.contains("storage")) {
            b = Ui.ghostButton(this, "Storage",
                    v -> openSettings(Settings.ACTION_INTERNAL_STORAGE_SETTINGS));
        } else if (l.contains("battery")) {
            b = Ui.ghostButton(this, "Battery",
                    v -> openSettings(Settings.ACTION_BATTERY_SAVER_SETTINGS));
        } else if (l.contains("network") || l.contains("wi")) {
            b = Ui.ghostButton(this, "Network",
                    v -> openSettings(Settings.ACTION_WIRELESS_SETTINGS));
        } else {
            b = Ui.ghostButton(this, "Settings",
                    v -> openSettings(Settings.ACTION_SETTINGS));
        }
        b.setTextSize(13f);
        b.setMinHeight(Ui.dp(this, 44));
        return b;
    }

    private void openSettings(String action) {
        try { startActivity(new Intent(action)); }
        catch (Throwable e) { toast("Couldn't open settings"); }
    }

    // ------------------------------------------------------------------ more
    private void screenMore() {
        addTitle("More", "Every feature in one place");
        LinearLayout menu = Ui.card(this);
        menu.addView(menuRowIcon("phone", "Phone", "Device status and management",
                v -> go("phone", "more")));
        menu.addView(Ui.divider(this));
        menu.addView(menuRowIcon("models", "Download models", "On-device STT / TTS / SLM — sizes and progress",
                v -> go("models", "more")));
        menu.addView(Ui.divider(this));
        menu.addView(menuRowIcon("shield", "Permissions", "Step by step, every permission",
                v -> go("permissions", "more")));
        menu.addView(Ui.divider(this));
        menu.addView(menuRowIcon("contacts", "Contacts", "Search names and numbers",
                v -> go("contacts", "more")));
        menu.addView(Ui.divider(this));
        menu.addView(menuRowIcon("organizer", "Organizer", "Files and storage",
                v -> go("organizer", "more")));
        menu.addView(Ui.divider(this));
        menu.addView(menuRowIcon("bell", "Notifications", "Access and preferences",
                v -> go("notifications", "more")));
        menu.addView(Ui.divider(this));
        menu.addView(menuRowIcon("calendar", "Schedule", "Reminders and scheduled tasks",
                v -> go("schedule", "more")));
        menu.addView(Ui.divider(this));
        menu.addView(menuRowIcon("history", "History", "Past commands and replies",
                v -> go("history", "more")));
        menu.addView(Ui.divider(this));
        menu.addView(menuRowIcon("azan", "Azan settings", "Azan and ringtone per prayer",
                v -> go("azan", "more")));
        menu.addView(Ui.divider(this));
        menu.addView(menuRowIcon("pairing", "Muse pairing", "Connection to the backend",
                v -> go("pairing", "more")));
        menu.addView(Ui.divider(this));
        menu.addView(menuRowIcon("settings", "Settings", "Theme, voice, wake word and more",
                v -> go("settings", "more")));
        content.addView(menu);
    }

    // ----------------------------------------------------------- sub-screens
    private void screenPermissions() {
        addTitle("Permissions", "Everything Jarvis needs, step by step — all in your hands");
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        content.addView(box);
        try {
            Perms.list(this, box, () -> runOnUiThread(
                    () -> toast("Permissions updated")));
        } catch (Throwable e) {
            box.addView(Ui.text(this, "Couldn't load the permission list.", 15f, false));
        }
        content.addView(Ui.ghostButton(this, "Open app settings", v -> {
            Intent i = new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    Uri.parse("package:" + getPackageName()));
            startActivity(i);
        }));
    }

    private void screenModels() {
        // Prominent by design: big header card, one tap from Home and More.
        addTitle("Models", "On-device brain — download and control it yourself");
        LinearLayout hero = Ui.card(this);
        hero.addView(Ui.text(this, "STT / TTS / SLM / LLM", 17f, true));
        hero.addView(Ui.mutedText(this, "Each model card shows its size, a Download button and progress. " + "Once downloaded, Jarvis responds fast even offline.", 14.5f));
        content.addView(hero);
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        content.addView(box);
        try {
            Models.screen(this, box);
        } catch (Throwable e) {
            LinearLayout err = Ui.card(this);
            err.addView(Ui.text(this, "Couldn't load the models screen. Try again.",
                    15f, false));
            err.addView(Ui.button(this, "Retry", v -> show("models")));
            box.addView(err);
        }
    }

    private java.util.List<DeviceInfo.Contact> contactsListCache = null;

    private void screenContacts() {
        addTitle("Contacts", "Search by name or number, then call or message");
        LinearLayout searchCard = Ui.card(this);
        final EditText search = Ui.input(this, "Search… e.g. Ammu or 017");
        searchCard.addView(search);
        searchCard.addView(Ui.ghostButton(this, "Reload", v -> {
            contactsListCache = null;
            show("contacts");
        }));
        content.addView(searchCard);

        final LinearLayout list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        list.addView(Ui.statCard(this, "Contacts", "Loading…", ""));
        content.addView(list);

        final Runnable render = () -> {
            list.removeAllViews();
            java.util.List<DeviceInfo.Contact> all = contactsListCache;
            if (all == null) {
                list.addView(Ui.statCard(this, "Contacts", "Loading…", ""));
                return;
            }
            String q = search.getText().toString().trim().toLowerCase(Locale.ROOT);
            int shown = 0;
            for (DeviceInfo.Contact ct : all) {
                if (!q.isEmpty()
                        && !ct.name.toLowerCase(Locale.ROOT).contains(q)
                        && !ct.number.toLowerCase(Locale.ROOT).contains(q)) continue;
                if (++shown > 100) break;
                LinearLayout card = Ui.listCard(this, ct.name, ct.number);
                LinearLayout actions = Ui.row(this);
                final String num = ct.number;
                Button call = Ui.button(this, "Call", v -> dial(num));
                call.setLayoutParams(Ui.weight(1f));
                Button msg = Ui.ghostButton(this, "Message", v -> sms(num));
                LinearLayout.LayoutParams mlp = Ui.weight(1f);
                mlp.setMargins(Ui.dp(this, 10), Ui.dp(this, 4), 0, Ui.dp(this, 4));
                msg.setLayoutParams(mlp);
                actions.addView(call);
                actions.addView(msg);
                card.addView(actions);
                list.addView(card);
            }
            if (shown == 0) {
                LinearLayout empty = Ui.card(this);
                empty.addView(Ui.text(this, all.isEmpty()
                        ? "No contacts found" : "No matches for your search", 15.5f, true));
                empty.addView(Ui.mutedText(this,
                        "Check that Contacts permission is granted", 13.5f));
                empty.addView(Ui.button(this, "View permissions",
                        v -> go("permissions", "contacts")));
                list.addView(empty);
            } else {
                list.addView(Ui.mutedText(this,
                        "Showing " + Math.min(shown, 100) + " contacts", 13f));
            }
        };
        search.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s2, int a, int b, int c) {}
            public void onTextChanged(CharSequence s2, int a, int b, int c) { render.run(); }
            public void afterTextChanged(Editable s2) {}
        });
        if (contactsListCache != null) {
            render.run();
        } else {
            new Thread(() -> {
                java.util.List<DeviceInfo.Contact> loaded;
                try { loaded = DeviceInfo.contactsList(this); }
                catch (Throwable e) { loaded = new ArrayList<>(); }
                contactsListCache = loaded == null ? new ArrayList<>() : loaded;
                runOnUiThread(render);
            }, "jarvis-contacts").start();
        }
    }

    private void dial(String number) {
        try {
            startActivity(new Intent(Intent.ACTION_DIAL,
                    Uri.parse("tel:" + Uri.encode(number))));
        } catch (Throwable e) { toast("Couldn't open the dialer"); }
    }

    private void sms(String number) {
        try {
            startActivity(new Intent(Intent.ACTION_SENDTO,
                    Uri.parse("smsto:" + Uri.encode(number))));
        } catch (Throwable e) { toast("Couldn't open the messaging app"); }
    }

    private void screenOrganizer() {
        addTitle("Organizer", "Files and storage — large files and duplicates at a glance");
        final LinearLayout list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        list.addView(Ui.statCard(this, "Organizer", "Scanning…", ""));
        content.addView(list);
        new Thread(() -> {
            java.util.List<String[]> rows;
            try { rows = DeviceInfo.organizerRows(this); }
            catch (Throwable e) { rows = null; }
            final java.util.List<String[]> fr = rows;
            runOnUiThread(() -> {
                if (list.getParent() == null) return;
                list.removeAllViews();
                if (fr == null || fr.isEmpty()) {
                    LinearLayout c = Ui.card(this);
                    c.addView(Ui.text(this, "No file summary available", 15.5f, true));
                    c.addView(Ui.mutedText(this,
                            "Grant Storage permission for a fuller summary", 13.5f));
                    c.addView(Ui.button(this, "View permissions",
                            v -> go("permissions", "organizer")));
                    list.addView(c);
                    return;
                }
                java.util.List<LinearLayout> cells = new ArrayList<>();
                for (String[] r : fr) {
                    cells.add(statCell(r[0], r[1],
                            r.length > 2 ? r[2] : "", null));
                }
                addStatGrid(list, cells);
            });
        }, "jarvis-organizer").start();
        content.addView(Ui.button(this, "Scan again", v -> show("organizer")));
        content.addView(Ui.ghostButton(this, "Open storage settings",
                v -> openSettings(Settings.ACTION_INTERNAL_STORAGE_SETTINGS)));
    }

    private void screenNotifications() {
        addTitle("Notifications", "You decide which notifications Jarvis sees");
        LinearLayout card = Ui.card(this);
        toggleRow(card, "Read notifications", "Jarvis will flag important notifications", "notif_enabled", false, null);
        card.addView(Ui.divider(this));
        toggleRow(card, "Announce by voice", "Urgent notifications are read aloud", "notif_voice", false, null);
        content.addView(card);

        LinearLayout access = Ui.card(this);
        access.addView(Ui.text(this, "Access", 15.5f, true));
        access.addView(Ui.mutedText(this, "Reading notifications needs permission from system settings. " + "You can turn it off from the same place any time.", 14f));
        access.addView(Ui.button(this, "Notification access settings", v -> {
            try {
                startActivity(new Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS));
            } catch (Throwable e) { toast("Couldn't open settings"); }
        }));
        access.addView(Ui.ghostButton(this, "Jarvis notification settings", v -> {
            try {
                Intent i;
                if (Build.VERSION.SDK_INT >= 26) {
                    i = new Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS);
                    i.putExtra(Settings.EXTRA_APP_PACKAGE, getPackageName());
                } else {
                    i = new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                            Uri.parse("package:" + getPackageName()));
                }
                startActivity(i);
            } catch (Throwable e) { toast("Couldn't open settings"); }
        }));
        access.addView(Ui.ghostButton(this, "Do Not Disturb access", v -> {
            try {
                startActivity(new Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS));
            } catch (Throwable e) { toast("Couldn't open settings"); }
        }));
        content.addView(access);
    }

    // -------------------------------------------------------------- schedule
    private long startOfDay(long ms) {
        Calendar c = Calendar.getInstance();
        c.setTimeInMillis(ms);
        c.set(Calendar.HOUR_OF_DAY, 0);
        c.set(Calendar.MINUTE, 0);
        c.set(Calendar.SECOND, 0);
        c.set(Calendar.MILLISECOND, 0);
        return c.getTimeInMillis();
    }

    private long selectedDayMs() {
        if (schedSelectedDayMs == 0) {
            schedSelectedDayMs = startOfDay(System.currentTimeMillis());
        }
        return schedSelectedDayMs;
    }

    /** Move schedAt onto the selected day, keeping its time of day. */
    private void syncSchedAtToSelectedDay() {
        Calendar at = Calendar.getInstance();
        at.setTimeInMillis(schedAt);
        Calendar day = Calendar.getInstance();
        day.setTimeInMillis(selectedDayMs());
        day.set(Calendar.HOUR_OF_DAY, at.get(Calendar.HOUR_OF_DAY));
        day.set(Calendar.MINUTE, at.get(Calendar.MINUTE));
        day.set(Calendar.SECOND, 0);
        schedAt = day.getTimeInMillis();
        // Today + a time that already passed: nudge an hour ahead.
        if (schedAt <= System.currentTimeMillis()
                && selectedDayMs() == startOfDay(System.currentTimeMillis())) {
            schedAt = System.currentTimeMillis() + 60L * 60L * 1000L;
        }
    }

    private void screenSchedule() {
        addTitle("Schedule", "Reminders and scheduled tasks");
        java.util.List<Schedule.Item> items;
        try { items = Schedule.items(this); } catch (Throwable e) { items = null; }
        if (items == null) items = new ArrayList<>();
        long todayMs = startOfDay(System.currentTimeMillis());
        long selMs = selectedDayMs();

        // Week strip: seven clean day cells, tap to select, dot = has items.
        LinearLayout stripCard = Ui.card(this);
        LinearLayout stripHead = Ui.row(this);
        TextView month = Ui.text(this, new SimpleDateFormat("MMMM yyyy", Locale.US)
                .format(new java.util.Date(selMs)), 16f, true);
        month.setLayoutParams(Ui.weight(1f));
        stripHead.addView(month);
        Button prevWeek = Ui.smallButton(this, "Prev", false, v -> {
            schedWeekOffset = Math.max(0, schedWeekOffset - 1);
            show("schedule");
        });
        prevWeek.setEnabled(schedWeekOffset > 0);
        stripHead.addView(prevWeek);
        stripHead.addView(Ui.smallButton(this, "Next", false, v -> {
            schedWeekOffset++;
            show("schedule");
        }));
        stripCard.addView(stripHead);
        stripCard.addView(Ui.spacer(this, 10));

        LinearLayout strip = Ui.row(this);
        strip.setGravity(Gravity.TOP);
        SimpleDateFormat dowFmt = new SimpleDateFormat("EEE", Locale.US);
        for (int i = 0; i < 7; i++) {
            Calendar dayCal = Calendar.getInstance();
            dayCal.setTimeInMillis(todayMs);
            dayCal.add(Calendar.DAY_OF_YEAR, schedWeekOffset * 7 + i);
            final long dayMs = dayCal.getTimeInMillis();
            boolean selected = dayMs == selMs;
            boolean hasItems = false;
            for (Schedule.Item it : items) {
                if (startOfDay(it.at) == dayMs) { hasItems = true; break; }
            }
            LinearLayout cell = new LinearLayout(this);
            cell.setOrientation(LinearLayout.VERTICAL);
            cell.setGravity(Gravity.CENTER);
            cell.setPadding(0, Ui.dp(this, 9), 0, Ui.dp(this, 9));
            cell.setClickable(true);
            cell.setFocusable(true);
            cell.setContentDescription(new SimpleDateFormat("EEEE, d MMMM", Locale.US)
                    .format(new java.util.Date(dayMs)));
            if (selected) {
                cell.setBackground(Ui.solid(this, Ui.colors(this).accent, 16));
            } else if (dayMs == todayMs) {
                cell.setBackground(Ui.outline(this, 16));
            }
            LinearLayout.LayoutParams clp = Ui.weight(1f);
            clp.setMargins(i == 0 ? 0 : Ui.dp(this, 4), 0, 0, 0);
            cell.setLayoutParams(clp);
            Calendar dc = Calendar.getInstance();
            dc.setTimeInMillis(dayMs);
            TextView dow = Ui.text(this, dowFmt.format(dc.getTime()), 11f, true);
            dow.setGravity(Gravity.CENTER);
            dow.setTextColor(selected ? Ui.colors(this).onAccent
                    : Ui.colors(this).muted);
            cell.addView(dow);
            TextView num = Ui.text(this,
                    String.valueOf(dc.get(Calendar.DAY_OF_MONTH)), 17f, true);
            num.setGravity(Gravity.CENTER);
            num.setTextColor(selected ? Ui.colors(this).onAccent
                    : Ui.colors(this).text);
            cell.addView(num);
            View dot = new View(this);
            GradientDrawable dotBg = new GradientDrawable();
            dotBg.setShape(GradientDrawable.OVAL);
            dotBg.setColor(hasItems
                    ? (selected ? Ui.colors(this).onAccent : Ui.colors(this).accent)
                    : Color.TRANSPARENT);
            dot.setBackground(dotBg);
            LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(
                    Ui.dp(this, 5), Ui.dp(this, 5));
            dlp.setMargins(0, Ui.dp(this, 4), 0, 0);
            dot.setLayoutParams(dlp);
            cell.addView(dot);
            cell.setOnClickListener(v -> {
                schedSelectedDayMs = dayMs;
                syncSchedAtToSelectedDay();
                show("schedule");
            });
            strip.addView(cell);
        }
        stripCard.addView(strip);
        content.addView(stripCard);

        // Selected day's list.
        String selTitle = selMs == todayMs ? "Today"
                : new SimpleDateFormat("EEEE, d MMMM", Locale.US)
                        .format(new java.util.Date(selMs));
        content.addView(Ui.section(this, selTitle));
        boolean anySelected = false;
        for (Schedule.Item it : items) {
            if (startOfDay(it.at) != selMs) continue;
            anySelected = true;
            content.addView(scheduleRow(it));
        }
        if (!anySelected) {
            LinearLayout empty = Ui.card(this);
            LinearLayout emptyRow = Ui.row(this);
            emptyRow.addView(iconBadge("calendar", 42));
            LinearLayout emptyTexts = new LinearLayout(this);
            emptyTexts.setOrientation(LinearLayout.VERTICAL);
            emptyTexts.setLayoutParams(Ui.weight(1f));
            emptyTexts.addView(Ui.text(this, "Nothing scheduled", 15.5f, true));
            emptyTexts.addView(Ui.mutedText(this,
                    "Add a reminder for this day below", 13f));
            emptyRow.addView(emptyTexts);
            empty.addView(emptyRow);
            content.addView(empty);
        }

        // Add form — clean card, date comes from the strip above.
        content.addView(Ui.section(this, "New reminder"));
        LinearLayout add = Ui.card(this);
        final EditText title = Ui.input(this, "What should I remind you about? e.g. Take medicine");
        add.addView(title);
        schedLabel = Ui.mutedText(this, "", 14.5f);
        LinearLayout.LayoutParams slp = Ui.matchWrap();
        slp.setMargins(0, Ui.dp(this, 6), 0, Ui.dp(this, 2));
        schedLabel.setLayoutParams(slp);
        add.addView(schedLabel);
        updateSchedLabel();
        LinearLayout pickers = Ui.row(this);
        Button dateBtn = Ui.ghostButton(this, "Date", v -> {
            Calendar c = Calendar.getInstance();
            c.setTimeInMillis(schedAt);
            new DatePickerDialog(this, (view, y, m, d) -> {
                Calendar picked = Calendar.getInstance();
                picked.setTimeInMillis(schedAt);
                picked.set(y, m, d);
                schedAt = picked.getTimeInMillis();
                schedSelectedDayMs = startOfDay(schedAt);
                long diffDays = (schedSelectedDayMs - todayMs)
                        / (24L * 60L * 60L * 1000L);
                schedWeekOffset = diffDays <= 0 ? 0 : (int) (diffDays / 7);
                show("schedule");
            }, c.get(Calendar.YEAR), c.get(Calendar.MONTH),
                    c.get(Calendar.DAY_OF_MONTH)).show();
        });
        dateBtn.setLayoutParams(Ui.weight(1f));
        Button timeBtn = Ui.ghostButton(this, "Time", v -> {
            Calendar c = Calendar.getInstance();
            c.setTimeInMillis(schedAt);
            new TimePickerDialog(this, (view, h, min) -> {
                Calendar picked = Calendar.getInstance();
                picked.setTimeInMillis(schedAt);
                picked.set(Calendar.HOUR_OF_DAY, h);
                picked.set(Calendar.MINUTE, min);
                picked.set(Calendar.SECOND, 0);
                schedAt = picked.getTimeInMillis();
                updateSchedLabel();
            }, c.get(Calendar.HOUR_OF_DAY), c.get(Calendar.MINUTE), false).show();
        });
        LinearLayout.LayoutParams timeLp = Ui.weight(1f);
        timeLp.setMargins(Ui.dp(this, 10), 0, 0, 0);
        timeBtn.setLayoutParams(timeLp);
        pickers.addView(dateBtn);
        pickers.addView(timeBtn);
        add.addView(pickers);
        add.addView(Ui.button(this, "Add to schedule", v -> {
            String t = title.getText().toString().trim();
            if (t.isEmpty()) { toast("Enter a task name first"); return; }
            if (schedAt <= System.currentTimeMillis()) {
                toast("That time is in the past — pick a future time");
                return;
            }
            try {
                Schedule.add(this, t, schedAt);
                Store.history(this, "Schedule: " + t);
                toast("Added");
                show("schedule");
            } catch (Throwable e) {
                toast("Couldn't add it");
            }
        }));
        content.addView(add);

        // Everything else coming up, soonest first.
        boolean anyUpcoming = false;
        for (Schedule.Item it : items) {
            if (it.at > System.currentTimeMillis()
                    && startOfDay(it.at) != selMs) { anyUpcoming = true; break; }
        }
        if (anyUpcoming) {
            content.addView(Ui.section(this, "Upcoming"));
            for (Schedule.Item it : items) {
                if (it.at <= System.currentTimeMillis()
                        || startOfDay(it.at) == selMs) continue;
                content.addView(scheduleRow(it));
            }
        }
    }

    /** One schedule list row: time, title, date, cancel. */
    private LinearLayout scheduleRow(Schedule.Item it) {
        final long id = it.id;
        boolean past = it.at <= System.currentTimeMillis();
        LinearLayout card = Ui.card(this);
        int pad = Ui.dp(this, 16);
        card.setPadding(pad, pad, pad, pad);
        LinearLayout row = Ui.row(this);
        TextView time = Ui.text(this, new SimpleDateFormat("h:mm a", Locale.US)
                .format(new java.util.Date(it.at)), 15.5f, true);
        time.setTextColor(past ? Ui.colors(this).faint : Ui.colors(this).accent);
        LinearLayout.LayoutParams tlp = Ui.wrapWrap();
        tlp.setMargins(0, 0, Ui.dp(this, 14), 0);
        time.setLayoutParams(tlp);
        row.addView(time);
        LinearLayout texts = new LinearLayout(this);
        texts.setOrientation(LinearLayout.VERTICAL);
        texts.setLayoutParams(Ui.weight(1f));
        texts.addView(Ui.text(this, it.title, 15.5f, true));
        texts.addView(Ui.mutedText(this, past ? "Done"
                : new SimpleDateFormat("EEEE, d MMMM", Locale.US)
                        .format(new java.util.Date(it.at)), 13f));
        row.addView(texts);
        if (!past) {
            row.addView(Ui.smallButton(this, "Cancel", false, v -> {
                try { Schedule.cancel(this, id); } catch (Throwable ignored) {}
                toast("Cancelled");
                show("schedule");
            }));
        } else {
            row.addView(iconView("check", Ui.colors(this).faint, 20));
        }
        card.addView(row);
        return card;
    }

    private void updateSchedLabel() {
        if (schedLabel == null) return;
        String when = new SimpleDateFormat("EEEE, d MMMM, h:mm a",
                Locale.US).format(new java.util.Date(schedAt));
        schedLabel.setText(when);
    }

    private void screenHistory() {
        addTitle("History", "Past commands and Jarvis replies");
        String all = safe(() -> Store.historyText(this), "");
        String[] lines = all == null ? new String[0] : all.split("\n");
        boolean any = false;
        for (String line : lines) {
            if (line == null || line.trim().isEmpty()) continue;
            any = true;
            String trimmed = line.trim();
            int sep = trimmed.indexOf(" · ");
            String body = sep >= 0 ? trimmed.substring(sep + 3) : trimmed;
            boolean mine = body.startsWith("You:") || body.startsWith("আপনি:");
            LinearLayout card = Ui.listCard(this,
                    mine ? "You" : "Jarvis", trimmed);
            content.addView(card);
        }
        if (!any) {
            content.addView(Ui.statCard(this, "History", "Nothing yet",
                    "Commands from Home will appear here"));
        }
        content.addView(Ui.button(this, "Refresh", v -> show("history")));
        content.addView(Ui.ghostButton(this, "Clear history", v -> {
            Store.remove(this, "history");
            toast("History cleared");
            show("history");
        }));
    }

    private void screenPairing() {
        addTitle("Muse pairing", "Connect Jarvis to Muse");
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        content.addView(box);
        try {
            Backend.screen(this, box);
        } catch (Throwable e) {
            LinearLayout err = Ui.card(this);
            err.addView(Ui.text(this, "Couldn't load the pairing screen.", 15f, false));
            box.addView(err);
        }
        content.addView(Ui.ghostButton(this, "Check messages now", v -> {
            startPoll();
            toast("Checking…");
        }));
    }

    // -------------------------------------------------------------- settings
    private void screenSettings() {
        addTitle("Settings", "Theme, voice, wake word and pairing");

        content.addView(Ui.section(this, "Theme"));
        LinearLayout theme = Ui.card(this);
        LinearLayout themeRow = Ui.row(this);
        String[][] themes = {{"dark", "Dark"}, {"light", "Light"}, {"system", "System"}};
        String current = Store.s(this, "theme", "system");
        for (int i = 0; i < themes.length; i++) {
            final String value = themes[i][0];
            Button b = value.equals(current)
                    ? Ui.button(this, themes[i][1], v -> applyTheme(value))
                    : Ui.ghostButton(this, themes[i][1], v -> applyTheme(value));
            LinearLayout.LayoutParams lp = Ui.weight(1f);
            lp.setMargins(i == 0 ? 0 : Ui.dp(this, 8), Ui.dp(this, 4), 0, Ui.dp(this, 4));
            b.setLayoutParams(lp);
            themeRow.addView(b);
        }
        theme.addView(themeRow);
        theme.addView(Ui.mutedText(this, "Current: " + themeName(current), 13.5f));
        content.addView(theme);

        content.addView(Ui.section(this, "Voice"));
        LinearLayout voice = Ui.card(this);
        sliderRow(voice, "Voice speed", "voice_rate", 50, 150, 100, "%");
        sliderRow(voice, "Voice pitch", "voice_pitch", 50, 150, 100, "%");
                voice.addView(Ui.ghostButton(this, "Test voice",
                v -> speak("আসসালামু আলাইকুম হাদি, আমি জার্ভিস। শুনতে পাচ্ছেন তো?")));
        content.addView(voice);

        content.addView(Ui.section(this, "Behavior"));
        LinearLayout behaviour = Ui.card(this);
        toggleRow(behaviour, "Read replies aloud", "Jarvis speaks its replies", "tts_reply", true, null);
        behaviour.addView(Ui.divider(this));
        toggleRow(behaviour, "Bangla replies", "Prefer answering in Bangla", "bangla_primary", true, null);
        behaviour.addView(Ui.divider(this));
        toggleRow(behaviour, "Haptic feedback", "A light vibration on tap", "haptics", true, null);
        behaviour.addView(Ui.divider(this));
        toggleRow(behaviour, "Wake word", "Wake on hearing \u201cJarvis\u201d (uses more battery)", "wake_enabled", false, on -> setWakeService(on));
        behaviour.addView(Ui.divider(this));
        toggleRow(behaviour, "Overlay orb", "Wake word shows the floating orb over other apps (needs Draw over other apps)", OrbOverlayService.KEY_ENABLED, true, on -> {
            if (on && !OrbOverlayService.canShow(this)) {
                toast("Allow Draw over other apps for the orb");
                openOverlayPermission();
            }
        });
        sliderRow(behaviour, "Orb auto-hide", OrbOverlayService.KEY_AUTOHIDE_SEC, 4, 60, 12, "s");
        behaviour.addView(Ui.ghostButton(this, "Test overlay orb", v -> {
            if (OrbOverlayService.show(this)) toast("Orb is up — say a command");
            else {
                toast("Allow Draw over other apps first");
                openOverlayPermission();
            }
        }));
        content.addView(behaviour);

        content.addView(Ui.section(this, "Ringtone"));
        LinearLayout ring = Ui.card(this);
        ring.addView(Ui.mutedText(this, "Current: " + ringtoneName("ringtone_uri"), 14f));
        ring.addView(Ui.button(this, "Choose ringtone", v -> pickRingtone(false)));
        LinearLayout ringActions = Ui.row(this);
        Button test = Ui.ghostButton(this, "Play",
                v -> playRingtone("ringtone_uri"));
        test.setLayoutParams(Ui.weight(1f));
        Button clear = Ui.ghostButton(this, "Clear", v -> {
            Store.put(this, "ringtone_uri", "");
            toast("Ringtone cleared");
            show("settings");
        });
        LinearLayout.LayoutParams clearLp = Ui.weight(1f);
        clearLp.setMargins(Ui.dp(this, 10), 0, 0, 0);
        clear.setLayoutParams(clearLp);
        ringActions.addView(test);
        ringActions.addView(clear);
        ring.addView(ringActions);
        content.addView(ring);

        content.addView(Ui.section(this, "Muse pairing"));
        LinearLayout pairBox = new LinearLayout(this);
        pairBox.setOrientation(LinearLayout.VERTICAL);
        content.addView(pairBox);
        try {
            Backend.screen(this, pairBox);
        } catch (Throwable e) {
            LinearLayout err = Ui.card(this);
            err.addView(Ui.text(this, "Couldn't load the pairing screen.", 15f, false));
            pairBox.addView(err);
        }

        LinearLayout about = Ui.card(this);
        about.addView(Ui.text(this, "Jarvis — native Java", 15f, true));
        about.addView(Ui.mutedText(this, "No WebView, fully native. English UI, Bangla replies, offline models supported.", 13.5f));
        content.addView(about);
    }

    private void applyTheme(String value) {
        Store.put(this, "theme", value);
        toast("Theme: " + themeName(value));
        recreate();
    }

    private void openOverlayPermission() {
        try {
            Intent i = new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    Uri.parse("package:" + getPackageName()));
            startActivity(i);
        } catch (Throwable e) {
            toast("Open Settings > Draw over other apps for Jarvis");
        }
    }

    private void setWakeService(boolean on) {
        try {
            Intent i = new Intent(this, WakeService.class);
            if (on) {
                if (Build.VERSION.SDK_INT >= 26) startForegroundService(i);
                else startService(i);
                toast("Wake word on");
            } else {
                stopService(i);
                toast("Wake word off");
            }
        } catch (Throwable e) {
            toast("Couldn't start the wake service");
        }
    }

    // ------------------------------------------------------------------ azan
    private void screenAzan() {
        addTitle("Azan settings", "Azan, sound and ringtone per prayer");
        String[] names = Prayer.NAMES;
        int total = names == null ? 0 : names.length;

        LinearLayout master = Ui.card(this);
        toggleRow(master, "Azan on", "Azan plays at every prayer", "azan_enabled", true, null);
        master.addView(Ui.divider(this));
        toggleRow(master, "Vibration", "Vibrate with the azan", "azan_vibrate", true, null);
        sliderRow(master, "Azan volume", "azan_volume", 0, 100, 80, "%");
        sliderRow(master, "Early reminder", "azan_pre", 0, 30, 0, " min before");
        content.addView(master);

        content.addView(Ui.section(this, "By prayer"));
        LinearLayout per = Ui.card(this);
        boolean first = true;
        for (int i = 0; i < total; i++) {
            if (!loggable(i, total)) continue;
            if (!first) per.addView(Ui.divider(this));
            first = false;
            toggleRow(per, prayerNameEn(names[i], i), null, "azan_" + i, true, null);
        }
        if (first) per.addView(Ui.mutedText(this, "Prayer list unavailable", 14f));
        content.addView(per);

        content.addView(Ui.section(this, "Azan ringtone"));
        LinearLayout ring = Ui.card(this);
        ring.addView(Ui.mutedText(this, "Current: " + ringtoneName("azan_ringtone_uri"), 14f));
        ring.addView(Ui.button(this, "Choose azan audio",
                v -> pickRingtone(true)));
        ring.addView(Ui.ghostButton(this, "Play",
                v -> playRingtone("azan_ringtone_uri")));
        content.addView(ring);
    }

    // -------------------------------------------------------------- ringtone
    private void pickRingtone(boolean forAzan) {
        ringtoneForAzan = forAzan;
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType("audio/*");
        i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION
                | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
        try {
            startActivityForResult(i, REQ_RINGTONE);
        } catch (Throwable e) {
            toast("Couldn't open the file picker");
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (Models.handleResult(this, requestCode, resultCode, data)) return;
        if (requestCode != REQ_RINGTONE || resultCode != RESULT_OK
                || data == null || data.getData() == null) return;
        Uri uri = data.getData();
        try {
            getContentResolver().takePersistableUriPermission(
                    uri, Intent.FLAG_GRANT_READ_URI_PERMISSION);
        } catch (Throwable ignored) {}
        Store.put(this, ringtoneForAzan ? "azan_ringtone_uri" : "ringtone_uri",
                uri.toString());
        toast("Ringtone saved");
        show(screen);
    }

    private String ringtoneName(String key) {
        String uri = Store.s(this, key, "");
        if (uri == null || uri.isEmpty()) return "Default";
        String tail = Uri.parse(uri).getLastPathSegment();
        return tail == null ? "Selected audio" : Uri.decode(tail);
    }

    private void playRingtone(String key) {
        try {
            if (player != null && player.isPlaying()) {
                player.stop();
                return;
            }
            if (player == null) player = new MediaPlayer();
            player.reset();
            String uri = Store.s(this, key, "");
            if (uri != null && !uri.isEmpty()) {
                player.setDataSource(this, Uri.parse(uri));
            } else {
                Uri def = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM);
                if (def == null) def = RingtoneManager.getDefaultUri(
                        RingtoneManager.TYPE_NOTIFICATION);
                player.setDataSource(this, def);
            }
            player.setOnCompletionListener(mp -> { /* done */ });
            player.prepare();
            player.start();
            toast("Playing — tap again to stop");
        } catch (Throwable e) {
            toast("Couldn't play audio");
        }
    }

    // ---------------------------------------------------------------- backend
    private void startPoll() {
        // Background service keeps its 30s loop; the foreground 5s fast
        // poll runs from onResume while the app is open.
        JarvisService.startSync(this);
        if (foreground) {
            pollHandler.removeCallbacks(fastPollRunnable);
            pollHandler.post(fastPollRunnable);
        }
    }

    /** One fast-poll tick: pending commands now, heartbeat every ~30s. */
    private void pollOnceFast() {
        if (pollInFlight) return;
        final boolean heartbeat = (pollTick++ % 6 == 0);
        pollInFlight = true;
        new Thread(() -> {
            try {
                if (Backend.paired(this)) {
                    if (heartbeat) {
                        try { Backend.heartbeatSync(this); }
                        catch (Throwable ignored) {}
                    }
                    Backend.pollOnceSync(this, msg -> {});
                }
            } catch (Throwable ignored) {
            } finally {
                pollInFlight = false;
            }
        }, "jarvis-fast-poll").start();
    }

    // ---------------------------------------------------------------- helpers
    private String safe(Str supplier, String fallback) {
        try {
            String s = supplier.get();
            return (s == null || s.trim().isEmpty()) ? fallback : s;
        } catch (Throwable e) {
            return fallback;
        }
    }

    /** Heavy text loads run off the UI thread; result lands only if still shown. */
    private void loadTextAsync(final TextView target, final Str supplier,
                               final String fallback) {
        new Thread(() -> {
            final String result = safe(supplier, fallback);
            runOnUiThread(() -> {
                if (target.getParent() != null) target.setText(result);
            });
        }, "jarvis-load").start();
    }

    private void toast(String msg) {
        Toast.makeText(this, msg, Toast.LENGTH_SHORT).show();
    }

    private void toggleRow(LinearLayout parent, String label, String subtitle,
                           final String key, boolean def, final OnToggle onToggle) {
        LinearLayout row = Ui.row(this);
        LinearLayout texts = new LinearLayout(this);
        texts.setOrientation(LinearLayout.VERTICAL);
        texts.setLayoutParams(Ui.weight(1f));
        texts.addView(Ui.text(this, label, 15.5f, true));
        if (subtitle != null) texts.addView(Ui.mutedText(this, subtitle, 13f));
        row.addView(texts);
        Switch sw = new Switch(this);
        sw.setChecked(Store.b(this, key, def));
        if (Build.VERSION.SDK_INT >= 23) {
            android.content.res.ColorStateList tint =
                    new android.content.res.ColorStateList(
                            new int[][]{{android.R.attr.state_checked}, {}},
                            new int[]{Ui.colors(this).accent,
                                    Ui.colors(this).faint});
            sw.setThumbTintList(tint);
            sw.setTrackTintList(tint);
        }
        sw.setLayoutParams(Ui.wrapWrap());
        sw.setOnCheckedChangeListener((button, checked) -> {
            Store.putB(this, key, checked);
            if (onToggle != null) onToggle.changed(checked);
        });
        row.addView(sw);
        parent.addView(row);
    }

    private void sliderRow(LinearLayout parent, final String label, final String key,
                           final int min, int max, int def, final String unit) {
        final TextView title = Ui.text(this, "", 15f, true);
        parent.addView(title);
        SeekBar bar = new SeekBar(this);
        if (Build.VERSION.SDK_INT >= 21) {
            bar.setProgressTintList(android.content.res.ColorStateList
                    .valueOf(Ui.colors(this).accent));
            bar.setThumbTintList(android.content.res.ColorStateList
                    .valueOf(Ui.colors(this).accent));
        }
        bar.setMax(max - min);
        int current = Math.max(min, Math.min(max, Store.i(this, key, def)));
        bar.setProgress(current - min);
        title.setText(label + ": " + current + unit);
        bar.setLayoutParams(Ui.matchWrap());
        bar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            public void onProgressChanged(SeekBar sb, int progress, boolean fromUser) {
                int value = min + progress;
                title.setText(label + ": " + value + unit);
                if (fromUser) Store.putI(MainActivity.this, key, value);
            }
            public void onStartTrackingTouch(SeekBar sb) {}
            public void onStopTrackingTouch(SeekBar sb) {}
        });
        parent.addView(bar);
        parent.addView(Ui.spacer(this, 8));
    }

    // ------------------------------------------- icons / orb / animation
    // Ui.java is gaining IconView/OrbView/animations in parallel. These
    // bridges use them when present (Ui.icon(c,"home",size,color) first) and
    // fall back to canvas-drawn equivalents, so this file compiles and
    // looks right either way — no emoji or glyph icons anywhere.

    private ObjectAnimator orbPulse;

    /** Real vector icon by name, tinted, sized in dp. */
    private View iconView(String name, int color, int sizeDp) {
        String type = "models".equals(name) ? "model" : name;
        View v = null;
        boolean knownByUi = true;
        try {
            Object known = Class.forName("com.hadi.jarvis.Ui$IconView")
                    .getMethod("isKnownType", String.class).invoke(null, type);
            knownByUi = Boolean.TRUE.equals(known);
        } catch (Throwable ignored) {}
        if (knownByUi) {
            try {
                Object r = Ui.class.getMethod("icon", Context.class, String.class,
                        int.class, int.class)
                        .invoke(null, this, type, sizeDp, color);
                if (r instanceof View) v = (View) r;
            } catch (Throwable ignored) {}
            if (v == null) {
                try {
                    Class<?> cls = Class.forName("com.hadi.jarvis.Ui$IconView");
                    v = (View) cls.getConstructor(Context.class, String.class)
                            .newInstance(this, type);
                    reflectCall(v, "setColor", new Class<?>[]{int.class},
                            new Object[]{color});
                } catch (Throwable ignored) {}
            }
        }
        if (v == null) v = new FallbackIconView(this, name, color);
        int size = Ui.dp(this, sizeDp);
        v.setLayoutParams(new LinearLayout.LayoutParams(size, size));
        v.setContentDescription(name);
        return v;
    }

    /** Glossy orb (Ui.orb / Ui.OrbView when present, drawn fallback else). */
    private View orbView(int sizeDp) {
        View v = null;
        try {
            Object r = Ui.class.getMethod("orb", Context.class, int.class)
                    .invoke(null, this, sizeDp);
            if (r instanceof View) v = (View) r;
        } catch (Throwable ignored) {}
        if (v == null) {
            try {
                Object r = Ui.class.getMethod("orb", Context.class)
                        .invoke(null, this);
                if (r instanceof View) v = (View) r;
            } catch (Throwable ignored) {}
        }
        if (v == null) {
            try {
                Class<?> cls = Class.forName("com.hadi.jarvis.Ui$OrbView");
                try {
                    v = (View) cls.getConstructor(Context.class).newInstance(this);
                } catch (Throwable e) {
                    v = (View) cls.getConstructor(Context.class, int.class)
                            .newInstance(this, sizeDp);
                }
            } catch (Throwable ignored) {}
        }
        if (v == null) v = new GlossyOrbView(this);
        int size = Ui.dp(this, sizeDp);
        v.setLayoutParams(new LinearLayout.LayoutParams(size, size));
        return v;
    }

    /** Best-effort reflective call; true when the method existed and ran. */
    private boolean reflectCall(Object target, String method,
                                Class<?>[] types, Object[] args) {
        if (target == null) return false;
        try {
            Object r = target.getClass().getMethod(method, types)
                    .invoke(target, args);
            return !Boolean.FALSE.equals(r);
        } catch (Throwable e) {
            return false;
        }
    }

    private boolean reflectStatic(String method, Class<?>[] types, Object[] args) {
        try {
            Object r = Ui.class.getMethod(method, types).invoke(null, args);
            return !Boolean.FALSE.equals(r);
        } catch (Throwable e) {
            return false;
        }
    }

    /** Button/card press feedback: scale to 0.96 while touched. */
    private void pressScale(final View v) {
        if (v == null || "jarvis_press".equals(v.getTag())) return;
        v.setTag("jarvis_press");
        if (reflectStatic("pressScale", new Class<?>[]{View.class},
                new Object[]{v})) return;
        if (reflectStatic("animatePress", new Class<?>[]{View.class},
                new Object[]{v})) return;
        v.setOnTouchListener((view, event) -> {
            int action = event.getActionMasked();
            if (action == MotionEvent.ACTION_DOWN) {
                view.animate().scaleX(0.96f).scaleY(0.96f)
                        .setDuration(90).start();
            } else if (action == MotionEvent.ACTION_UP
                    || action == MotionEvent.ACTION_CANCEL) {
                view.animate().scaleX(1f).scaleY(1f)
                        .setDuration(150)
                        .setInterpolator(new DecelerateInterpolator()).start();
            }
            return false; // never consume: clicks still fire normally
        });
    }

    private void applyPressScaleRecursive(View v) {
        if (v == null) return;
        if ((v instanceof Button || v.isClickable())
                && !(v instanceof Switch) && !(v instanceof EditText)
                && !(v instanceof SeekBar)) {
            pressScale(v);
        }
        if (v instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) v;
            for (int i = 0; i < group.getChildCount(); i++) {
                applyPressScaleRecursive(group.getChildAt(i));
            }
        }
    }

    /** Screen transition: fade + slide up, children staggered lightly. */
    private void fadeSlideIn() {
        if (content == null) return;
        float shift = Ui.dp(this, 16);
        for (int i = 0; i < content.getChildCount(); i++) {
            View child = content.getChildAt(i);
            long delay = Math.min(i * 40L, 280L);
            boolean done = false;
            try {
                Ui.class.getMethod("fadeSlideIn", View.class, long.class)
                        .invoke(null, child, delay);
                done = true;
            } catch (Throwable ignored) {}
            if (!done) {
                child.setAlpha(0f);
                child.setTranslationY(shift);
                child.animate().alpha(1f).translationY(0f)
                        .setStartDelay(delay)
                        .setDuration(300)
                        .setInterpolator(new DecelerateInterpolator())
                        .start();
            }
        }
    }

    private void startRingPulse(View ring, long delayMs) {
        ObjectAnimator sx = ObjectAnimator.ofFloat(ring, "scaleX", 1f, 1.34f);
        ObjectAnimator sy = ObjectAnimator.ofFloat(ring, "scaleY", 1f, 1.34f);
        ObjectAnimator alpha = ObjectAnimator.ofFloat(ring, "alpha", 0.55f, 0f);
        for (ObjectAnimator a : new ObjectAnimator[]{sx, sy, alpha}) {
            a.setDuration(1900);
            a.setStartDelay(delayMs);
            a.setRepeatCount(ValueAnimator.INFINITE);
            a.setRepeatMode(ValueAnimator.RESTART);
            a.setInterpolator(new DecelerateInterpolator());
            a.start();
            orbAnimators.add(a);
        }
    }

    /** Orb breathing; faster and deeper while listening. */
    private void startOrbPulse(boolean listeningNow) {
        if (micOrb == null) return;
        if (orbPulse != null) orbPulse.cancel();
        float peak = listeningNow ? 1.09f : 1.045f;
        long dur = listeningNow ? 620 : 1700;
        ObjectAnimator sx = ObjectAnimator.ofFloat(micOrb, "scaleX", 1f, peak);
        ObjectAnimator sy = ObjectAnimator.ofFloat(micOrb, "scaleY", 1f, peak);
        for (ObjectAnimator a : new ObjectAnimator[]{sx, sy}) {
            a.setDuration(dur);
            a.setRepeatCount(ValueAnimator.INFINITE);
            a.setRepeatMode(ValueAnimator.REVERSE);
            a.start();
        }
        orbPulse = sx;
        orbAnimators.add(sx);
        orbAnimators.add(sy);
        reflectCall(micOrb, "setPulsing", new Class<?>[]{boolean.class},
                new Object[]{true});
    }

    private void stopOrbPulse() {
        for (ObjectAnimator a : orbAnimators) {
            try { a.cancel(); } catch (Throwable ignored) {}
        }
        orbAnimators.clear();
        orbPulse = null;
    }

    /** Canvas-drawn stroke icons (24-unit grid), used until Ui.IconView lands. */
    private class FallbackIconView extends View {
        private final String name;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);

        FallbackIconView(Context c, String name, int color) {
            super(c);
            this.name = name == null ? "" : name;
            paint.setColor(color);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeCap(Paint.Cap.ROUND);
            paint.setStrokeJoin(Paint.Join.ROUND);
        }

        @Override protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            float size = Math.min(getWidth(), getHeight());
            if (size <= 0) return;
            canvas.save();
            canvas.translate((getWidth() - size) / 2f, (getHeight() - size) / 2f);
            canvas.scale(size / 24f, size / 24f);
            paint.setStrokeWidth(1.9f);
            switch (name) {
                case "home": {
                    path(canvas, false, 4,11, 12,4, 20,11);
                    path(canvas, false, 6.5f,9.5f, 6.5f,20, 17.5f,20, 17.5f,9.5f);
                    path(canvas, false, 10,20, 10,15, 14,15, 14,20);
                    break;
                }
                case "prayer": { // crescent moon + star
                    Path moon = new Path();
                    moon.arcTo(new RectF(4.5f, 3.5f, 19.5f, 20.5f), 55, 250);
                    moon.quadTo(9, 12, 16.8f, 5.2f);
                    canvas.drawPath(moon, paint);
                    dot(canvas, 18.5f, 5.5f, 1.1f);
                    break;
                }
                case "focus":
                    canvas.drawCircle(12, 12, 8.5f, paint);
                    canvas.drawCircle(12, 12, 4.5f, paint);
                    dot(canvas, 12, 12, 1.3f);
                    break;
                case "phone":
                    canvas.drawRoundRect(new RectF(7, 3, 17, 21), 2.5f, 2.5f, paint);
                    line(canvas, 10.5f, 18, 13.5f, 18);
                    break;
                case "more":
                    canvas.drawRoundRect(new RectF(4, 4, 10.5f, 10.5f), 2, 2, paint);
                    canvas.drawRoundRect(new RectF(13.5f, 4, 20, 10.5f), 2, 2, paint);
                    canvas.drawRoundRect(new RectF(4, 13.5f, 10.5f, 20), 2, 2, paint);
                    canvas.drawRoundRect(new RectF(13.5f, 13.5f, 20, 20), 2, 2, paint);
                    break;
                case "mic":
                    canvas.drawRoundRect(new RectF(9, 3, 15, 14), 3, 3, paint);
                    canvas.drawArc(new RectF(5.5f, 7.5f, 18.5f, 18.5f),
                            0, 180, false, paint);
                    line(canvas, 12, 18.5f, 12, 21);
                    line(canvas, 8.5f, 21, 15.5f, 21);
                    break;
                case "calendar": case "schedule":
                    canvas.drawRoundRect(new RectF(4, 5.5f, 20, 20), 2, 2, paint);
                    line(canvas, 4, 10, 20, 10);
                    line(canvas, 8, 3.5f, 8, 7);
                    line(canvas, 16, 3.5f, 16, 7);
                    dot(canvas, 8, 14, 1f); dot(canvas, 12, 14, 1f);
                    dot(canvas, 16, 14, 1f); dot(canvas, 8, 17.5f, 1f);
                    break;
                case "clock":
                    canvas.drawCircle(12, 12, 8.5f, paint);
                    path(canvas, false, 12,7.5f, 12,12, 15.5f,14);
                    break;
                case "history":
                    canvas.drawArc(new RectF(4, 4, 20, 20), 40, 300, false, paint);
                    path(canvas, false, 20.5f,4, 20.5f,8.5f, 16,8.5f);
                    path(canvas, false, 12,8, 12,12, 15,14);
                    break;
                case "plan": // compass
                    canvas.drawCircle(12, 12, 8.5f, paint);
                    path(canvas, true, 15.5f,8.5f, 13.5f,13.5f, 8.5f,15.5f, 10.5f,10.5f);
                    break;
                case "models": // download
                    line(canvas, 12, 4, 12, 14.5f);
                    path(canvas, false, 7.5f,10.5f, 12,15, 16.5f,10.5f);
                    path(canvas, false, 5,17, 5,20, 19,20, 19,17);
                    break;
                case "contacts":
                    canvas.drawCircle(12, 8.5f, 3.5f, paint);
                    canvas.drawArc(new RectF(5, 13.5f, 19, 23), 180, 180, false, paint);
                    break;
                case "organizer": // folder
                    path(canvas, false, 3.5f,6, 9.5f,6, 11.5f,8.5f, 20.5f,8.5f,
                            20.5f,18.5f, 3.5f,18.5f, 3.5f,6);
                    break;
                case "shield":
                    path(canvas, false, 12,3.5f, 19,6, 19,12, 12,20.5f, 5,12, 5,6, 12,3.5f);
                    path(canvas, false, 9,12, 11.2f,14.2f, 15,9.8f);
                    break;
                case "bell":
                    path(canvas, false, 6,16, 6,11, 12,4.5f, 18,11, 18,16, 4.5f,16, 19.5f,16);
                    dot(canvas, 12, 19.5f, 1.2f);
                    break;
                case "storage": // database
                    canvas.drawOval(new RectF(5, 4, 19, 9), paint);
                    path(canvas, false, 5,6.5f, 5,17.5f);
                    path(canvas, false, 19,6.5f, 19,17.5f);
                    canvas.drawArc(new RectF(5, 15, 19, 20), 0, 180, false, paint);
                    canvas.drawArc(new RectF(5, 9.5f, 19, 14.5f), 0, 180, false, paint);
                    break;
                case "battery":
                    canvas.drawRoundRect(new RectF(3, 8.5f, 18, 15.5f), 2, 2, paint);
                    line(canvas, 21, 11, 21, 13);
                    paint.setStyle(Paint.Style.FILL);
                    canvas.drawRoundRect(new RectF(5.5f, 11, 11, 13), 1, 1, paint);
                    paint.setStyle(Paint.Style.STROKE);
                    break;
                case "chevron":
                    path(canvas, false, 9,5, 16,12, 9,19);
                    break;
                case "back":
                    path(canvas, false, 15,5, 8,12, 15,19);
                    break;
                case "check":
                    path(canvas, false, 5,12.5f, 10,17.5f, 19,7);
                    break;
                case "send":
                    path(canvas, true, 20.5f,3.5f, 10.5f,13.5f, 13.5f,20.5f,
                            16,15, 20.5f,3.5f);
                    line(canvas, 10.5f, 13.5f, 20.5f, 3.5f);
                    break;
                case "settings": {
                    canvas.drawCircle(12, 12, 3.4f, paint);
                    for (int i = 0; i < 8; i++) {
                        double a = Math.PI * i / 4;
                        line(canvas,
                                12 + (float) (Math.cos(a) * 6.2),
                                12 + (float) (Math.sin(a) * 6.2),
                                12 + (float) (Math.cos(a) * 8.6),
                                12 + (float) (Math.sin(a) * 8.6));
                    }
                    break;
                }
                case "theme": { // sun
                    canvas.drawCircle(12, 12, 4.2f, paint);
                    for (int i = 0; i < 8; i++) {
                        double a = Math.PI * i / 4;
                        line(canvas,
                                12 + (float) (Math.cos(a) * 6.8),
                                12 + (float) (Math.sin(a) * 6.8),
                                12 + (float) (Math.cos(a) * 8.8),
                                12 + (float) (Math.sin(a) * 8.8));
                    }
                    break;
                }
                case "azan": // speaker + sound arcs
                    path(canvas, true, 4,10, 8,10, 13,5.5f, 13,18.5f, 8,14, 4,14, 4,10);
                    canvas.drawArc(new RectF(12.5f, 8.5f, 19.5f, 15.5f),
                            -55, 110, false, paint);
                    canvas.drawArc(new RectF(14.5f, 6, 22.5f, 18),
                            -55, 110, false, paint);
                    break;
                case "pairing": // link
                    canvas.drawRoundRect(new RectF(3.5f, 9.5f, 13, 14.5f),
                            2.5f, 2.5f, paint);
                    canvas.drawRoundRect(new RectF(11, 9.5f, 20.5f, 14.5f),
                            2.5f, 2.5f, paint);
                    break;
                default:
                    canvas.drawCircle(12, 12, 8.5f, paint);
                    dot(canvas, 12, 12, 1.4f);
                    break;
            }
            canvas.restore();
        }

        private void line(Canvas c, float x1, float y1, float x2, float y2) {
            c.drawLine(x1, y1, x2, y2, paint);
        }

        private void dot(Canvas c, float x, float y, float r) {
            Paint.Style old = paint.getStyle();
            paint.setStyle(Paint.Style.FILL);
            c.drawCircle(x, y, r, paint);
            paint.setStyle(old);
        }

        private void path(Canvas c, boolean close, float... pts) {
            Path p = new Path();
            p.moveTo(pts[0], pts[1]);
            for (int i = 2; i + 1 < pts.length; i += 2) p.lineTo(pts[i], pts[i + 1]);
            if (close) p.close();
            c.drawPath(p, paint);
        }
    }

    /** Glossy accent orb: radial light, specular highlight, soft rim. */
    private class GlossyOrbView extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);

        GlossyOrbView(Context c) { super(c); }

        @Override protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            float w = getWidth(), h = getHeight();
            if (w <= 0 || h <= 0) return;
            float cx = w / 2f, cy = h / 2f;
            float r = Math.min(w, h) / 2f - 1f;
            // Body: light from upper-left, deep indigo at the edge.
            paint.setStyle(Paint.Style.FILL);
            paint.setShader(new RadialGradient(
                    cx - r * 0.38f, cy - r * 0.42f, r * 1.55f,
                    new int[]{0xFFFFE3D3, 0xFFFF9A66, 0xFFFF5A1F, 0xFFB53A0E},
                    new float[]{0f, 0.34f, 0.72f, 1f},
                    Shader.TileMode.CLAMP));
            canvas.drawCircle(cx, cy, r, paint);
            paint.setShader(null);
            // Specular highlight.
            canvas.save();
            canvas.rotate(-24, cx - r * 0.36f, cy - r * 0.48f);
            paint.setShader(new RadialGradient(
                    cx - r * 0.36f, cy - r * 0.48f, r * 0.52f,
                    new int[]{0xB8FFFFFF, 0x00FFFFFF},
                    new float[]{0f, 1f}, Shader.TileMode.CLAMP));
            canvas.drawOval(new RectF(cx - r * 0.78f, cy - r * 0.72f,
                    cx + r * 0.06f, cy - r * 0.24f), paint);
            canvas.restore();
            paint.setShader(null);
            // Bottom bounce light + rim.
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(Math.max(1f, r * 0.035f));
            paint.setColor(0x66FFC4A3);
            canvas.drawArc(new RectF(cx - r * 0.92f, cy - r * 0.92f,
                    cx + r * 0.92f, cy + r * 0.92f), 25, 130, false, paint);
            paint.setColor(0x40FFFFFF);
            canvas.drawCircle(cx, cy, r - paint.getStrokeWidth() / 2f, paint);
        }
    }
}
