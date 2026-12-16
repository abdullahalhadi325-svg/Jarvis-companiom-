package com.hadi.jarvis;

import android.Manifest;
import android.app.Activity;
import android.app.DatePickerDialog;
import android.app.TimePickerDialog;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.location.Location;
import android.location.LocationManager;
import android.media.MediaPlayer;
import android.media.RingtoneManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.provider.Settings;
import android.speech.RecognitionListener;
import android.speech.RecognizerIntent;
import android.speech.SpeechRecognizer;
import android.speech.tts.TextToSpeech;
import android.text.Editable;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.style.RelativeSizeSpan;
import android.text.InputType;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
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
 * Jarvis — native Java, framework only (no WebView/Capacitor/AndroidX).
 * English UI, Bangla voice/text replies. All heavy lifting lives in helper classes:
 * Reflex, Prayer, DeviceInfo, Perms, Models, Backend, Store, FocusStore,
 * Schedule, WakeService. This activity only renders and wires them.
 */
public class MainActivity extends Activity {

    private static final int REQ_MIC = 1001;
    private static final int REQ_LOCATION = 1002;
    private static final int REQ_RINGTONE = 7001;

    private static final String[] TABS = {"home", "prayer", "focus", "phone", "more"};
    private static final String[] TAB_LABELS = {"Home", "Prayer", "Focus", "Phone", "More"};
    // Simple geometric glyphs — no icon font, no emoji in the nav bar.
    private static final String[] TAB_ICONS = {"\u2302", "\u25F7", "\u25CE", "\u25A6", "\u2261"};

    private LinearLayout content;
    private ScrollView scroll;
    private Button[] navButtons;
    private String screen = "home";
    private String backTo = null;

    private EditText commandInput;
    private TextView replyView;
    private TextView micStatus;
    private Button micButton;
    private String lastReply = "আসসালামু আলাইকুম, হাদি। আমি জার্ভিস — বলুন, আজ কী করব?";

    private TextToSpeech tts;
    private boolean ttsReady = false;
    private SpeechRecognizer recognizer;
    private boolean listening = false;
    private MediaPlayer player;

    private boolean ringtoneForAzan = false;
    private long schedAt = System.currentTimeMillis() + 60L * 60L * 1000L;
    private TextView schedLabel;

    private interface Str { String get(); }
    private interface OnToggle { void changed(boolean on); }

    // ------------------------------------------------------------------ life
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        try {
            getWindow().setStatusBarColor(Color.TRANSPARENT);
            getWindow().setNavigationBarColor(Ui.colors(this).navFill);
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
    protected void onDestroy() {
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
        // Premium near-black in dark theme; light theme keeps its own bg.
        if (Ui.isDark(this)) root.setBackgroundColor(0xFF0A0A0A);
        else root.setBackground(Ui.background(this));
        root.setPadding(Ui.dp(this, 16), Ui.dp(this, 14), Ui.dp(this, 16), Ui.dp(this, 10));

        // Header
        LinearLayout header = Ui.row(this);
        LinearLayout titles = new LinearLayout(this);
        titles.setOrientation(LinearLayout.VERTICAL);
        titles.setLayoutParams(Ui.weight(1f));
        titles.addView(Ui.text(this, "Jarvis", 20f, true));
        String date = new SimpleDateFormat("EEEE, d MMMM", Locale.US)
                .format(Calendar.getInstance().getTime());
        titles.addView(Ui.mutedText(this, date, 13f));
        header.addView(titles);
        Button themeBtn = Ui.ghostButton(this, "Theme", v -> cycleTheme());
        themeBtn.setLayoutParams(Ui.wrapWrap());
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
        scroll.addView(content);
        root.addView(scroll);

        // Bottom navigation — floating rounded bar, icon above label.
        LinearLayout nav = Ui.row(this);
        Ui.glassify(this, nav, 24);
        nav.setPadding(Ui.dp(this, 6), Ui.dp(this, 6), Ui.dp(this, 6), Ui.dp(this, 6));
        navButtons = new Button[TABS.length];
        for (int i = 0; i < TABS.length; i++) {
            final String tab = TABS[i];
            Button b = new Button(this);
            // Icon line larger than the label line, in one button.
            SpannableString label = new SpannableString(
                    TAB_ICONS[i] + "\n" + TAB_LABELS[i]);
            label.setSpan(new RelativeSizeSpan(1.55f), 0, 1,
                    Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            b.setText(label);
            b.setContentDescription(TAB_LABELS[i]);
            b.setAllCaps(false);
            b.setTextSize(11f);
            b.setGravity(Gravity.CENTER);
            b.setLineSpacing(Ui.dp(this, 2), 1.0f);
            b.setIncludeFontPadding(false);
            b.setBackgroundColor(Color.TRANSPARENT);
            b.setStateListAnimator(null);
            b.setMinHeight(Ui.dp(this, 62));
            b.setMinWidth(0);
            b.setMinimumWidth(0);
            b.setPadding(0, Ui.dp(this, 6), 0, Ui.dp(this, 6));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            lp.setMargins(Ui.dp(this, 2), 0, Ui.dp(this, 2), 0);
            b.setLayoutParams(lp);
            b.setOnClickListener(v -> { backTo = null; show(tab); });
            navButtons[i] = b;
            nav.addView(b);
        }
        root.addView(nav);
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
        screen = target;
        commandInput = null; replyView = null; micStatus = null; micButton = null;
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
            // Selected tab: filled accent pill, contrasting icon + label.
            navButtons[i].setTextColor(sel ? Ui.colors(this).onAccent
                    : Ui.colors(this).muted);
            navButtons[i].setTypeface(android.graphics.Typeface.create(
                    sel ? "sans-medium" : "sans", android.graphics.Typeface.NORMAL));
            navButtons[i].setBackground(sel
                    ? Ui.solid(this, Ui.colors(this).accent, 999)
                    : Ui.solid(this, Color.TRANSPARENT, 999));
        }
        if (scroll != null) scroll.post(() -> scroll.scrollTo(0, 0));
    }

    private void addTitle(String title, String subtitle) {
        if (backTo != null) {
            Button back = Ui.ghostButton(this, "‹  Back", v -> {
                String b = backTo; backTo = null; show(b);
            });
            back.setLayoutParams(Ui.wrapWrap());
            content.addView(back);
        }
        content.addView(Ui.text(this, title, 21f, true));
        if (subtitle != null) content.addView(Ui.mutedText(this, subtitle, 13.5f));
        content.addView(Ui.spacer(this, 12));
    }

    // ------------------------------------------------------------------ home
    private void screenHome() {
        // Voice area: greeting, then one large circular mic button.
        content.addView(Ui.spacer(this, 10));
        TextView hello = Ui.text(this, greeting() + ", Hadi", 22f, true);
        hello.setGravity(Gravity.CENTER);
        content.addView(hello);
        TextView sub = Ui.mutedText(this,
                "I'm Jarvis. Speak or type — I'll get it done.", 14.5f);
        sub.setGravity(Gravity.CENTER);
        content.addView(sub);

        LinearLayout micWrap = new LinearLayout(this);
        micWrap.setOrientation(LinearLayout.HORIZONTAL);
        micWrap.setGravity(Gravity.CENTER);
        micWrap.setPadding(0, Ui.dp(this, 22), 0, Ui.dp(this, 10));
        micWrap.setLayoutParams(Ui.matchWrap());
        micButton = new Button(this);
        micButton.setText("\uD83C\uDF99"); // microphone glyph
        micButton.setContentDescription("Speak a command");
        micButton.setAllCaps(false);
        micButton.setTextSize(34f);
        micButton.setTextColor(Ui.colors(this).onAccent);
        micButton.setGravity(Gravity.CENTER);
        micButton.setIncludeFontPadding(false);
        micButton.setPadding(0, 0, 0, 0);
        micButton.setStateListAnimator(null);
        micButton.setElevation(Ui.dp(this, 6));
        // Square + fully-rounded corners = circle, in the accent colour.
        micButton.setBackground(Ui.solid(this, Ui.colors(this).accent, 999));
        int micSize = Ui.dp(this, 92);
        micButton.setLayoutParams(new LinearLayout.LayoutParams(micSize, micSize));
        micButton.setOnClickListener(v -> startListening());
        micWrap.addView(micButton);
        content.addView(micWrap);

        micStatus = Ui.mutedText(this, "Tap the mic for a voice command", 13.5f);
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

        // Command card — typing alternative to the mic above
        LinearLayout cmd = Ui.card(this);
        commandInput = Ui.input(this, "Type a command… e.g. remind me in 10 minutes");
        cmd.addView(commandInput);
        cmd.addView(Ui.button(this, "Send", v -> {
            String t = commandInput.getText().toString();
            commandInput.setText("");
            submitCommand(t, false);
        }));
        content.addView(cmd);

        // Quick commands — 2-column dashboard cards
        content.addView(Ui.section(this, "Quick commands"));
        java.util.List<LinearLayout> quick = new ArrayList<>();
        quick.add(statCell("◷", "Prayer times", "Today's waqt",
                v -> submitCommand("prayer times", false)));
        quick.add(statCell("◎", "Start focus", "25 minutes",
                v -> submitCommand("focus 25 minutes", false)));
        quick.add(statCell("▦", "Phone status", "Battery & storage",
                v -> submitCommand("phone info", false)));
        quick.add(statCell("⌂", "Plan my day", "Ask Jarvis",
                v -> submitCommand("Plan my day", false)));
        addStatGrid(content, quick);

        // Models — prominent, one tap from home (download STT/TTS/SLM here).
        LinearLayout models = Ui.card(this);
        LinearLayout modelsRow = Ui.row(this);
        LinearLayout modelsTexts = new LinearLayout(this);
        modelsTexts.setOrientation(LinearLayout.VERTICAL);
        modelsTexts.setLayoutParams(Ui.weight(1f));
        modelsTexts.addView(Ui.text(this, "Download models", 16f, true));
        modelsTexts.addView(Ui.mutedText(this, "STT • TTS • SLM — check the size, download yourself", 13.5f));
        modelsRow.addView(modelsTexts);
        Button modelsBtn = Ui.button(this, "Open ›", v -> go("models", "home"));
        modelsBtn.setLayoutParams(Ui.wrapWrap());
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

    /** One dashboard stat card: small label/icon, value, quiet detail. */
    private LinearLayout statCell(String label, String value, String detail,
                                  View.OnClickListener onClick) {
        LinearLayout card = Ui.card(this);
        int pad = Ui.dp(this, 14);
        card.setPadding(pad, pad, pad, pad);
        card.setMinimumHeight(Ui.dp(this, 92));
        boolean iconLabel = label != null && label.length() == 1;
        TextView labelView = Ui.text(this, label == null ? "" : label,
                iconLabel ? 17f : 12f, true);
        labelView.setTextColor(iconLabel ? Ui.colors(this).accent
                : Ui.colors(this).muted);
        if (!iconLabel) labelView.setLetterSpacing(0.04f);
        card.addView(labelView);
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
                    setListeningUi(false, "Tap the button for a voice command");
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
        if (micButton != null) {
            // Listening: mic flips to the primary surface so state is obvious.
            micButton.setBackground(Ui.solid(this, on
                    ? Ui.colors(this).primaryFill : Ui.colors(this).accent, 999));
            micButton.setTextColor(on ? Ui.colors(this).primaryText
                    : Ui.colors(this).onAccent);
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
        summary.addView(Ui.mutedText(this, "Today " + doneToday + "/" + loggableCount + " logged  •  Streak " + streakDays(Math.max(total, 6)) + " days  •  Qaza total " + qazaTotal, 14.5f));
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
        menu.addView(Ui.menuRow(this, "", "Contacts", "Search a name, call or message",
                v -> go("contacts", "phone")));
        menu.addView(Ui.divider(this));
        menu.addView(Ui.menuRow(this, "", "Organizer", "Files, large files and duplicates",
                v -> go("organizer", "phone")));
        menu.addView(Ui.divider(this));
        menu.addView(Ui.menuRow(this, "", "Permissions", "What is granted",
                v -> go("permissions", "phone")));
        menu.addView(Ui.divider(this));
        menu.addView(Ui.menuRow(this, "", "Notifications", "Notification access and rules",
                v -> go("notifications", "phone")));
        menu.addView(Ui.divider(this));
        menu.addView(Ui.menuRow(this, "", "Storage settings", "Open phone storage management",
                v -> openSettings(Settings.ACTION_INTERNAL_STORAGE_SETTINGS)));
        menu.addView(Ui.divider(this));
        menu.addView(Ui.menuRow(this, "", "Battery settings", "Open battery and power settings",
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
        menu.addView(Ui.menuRow(this, "", "Download models", "On-device STT / TTS / SLM — sizes and progress",
                v -> go("models", "more")));
        menu.addView(Ui.divider(this));
        menu.addView(Ui.menuRow(this, "", "Permissions", "Step by step, every permission",
                v -> go("permissions", "more")));
        menu.addView(Ui.divider(this));
        menu.addView(Ui.menuRow(this, "", "Contacts", "Search names and numbers",
                v -> go("contacts", "more")));
        menu.addView(Ui.divider(this));
        menu.addView(Ui.menuRow(this, "", "Organizer", "Files and storage",
                v -> go("organizer", "more")));
        menu.addView(Ui.divider(this));
        menu.addView(Ui.menuRow(this, "", "Notifications", "Access and preferences",
                v -> go("notifications", "more")));
        menu.addView(Ui.divider(this));
        menu.addView(Ui.menuRow(this, "", "Schedule", "Reminders and scheduled tasks",
                v -> go("schedule", "more")));
        menu.addView(Ui.divider(this));
        menu.addView(Ui.menuRow(this, "", "History", "Past commands and replies",
                v -> go("history", "more")));
        menu.addView(Ui.divider(this));
        menu.addView(Ui.menuRow(this, "", "Azan settings", "Azan and ringtone per prayer",
                v -> go("azan", "more")));
        menu.addView(Ui.divider(this));
        menu.addView(Ui.menuRow(this, "", "Muse pairing", "Connection to the backend",
                v -> go("pairing", "more")));
        menu.addView(Ui.divider(this));
        menu.addView(Ui.menuRow(this, "", "Settings", "Theme, voice, wake word and more",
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
        hero.addView(Ui.text(this, "STT • TTS • SLM / LLM", 17f, true));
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

    private void screenSchedule() {
        addTitle("Schedule", "Reminders and scheduled tasks");
        LinearLayout add = Ui.card(this);
        final EditText title = Ui.input(this, "What should I remind you about? e.g. Take medicine");
        add.addView(title);
        schedLabel = Ui.mutedText(this, "", 14.5f);
        updateSchedLabel();
        add.addView(schedLabel);
        LinearLayout pickers = Ui.row(this);
        Button dateBtn = Ui.ghostButton(this, "Date", v -> {
            Calendar c = Calendar.getInstance();
            c.setTimeInMillis(schedAt);
            new DatePickerDialog(this, (view, y, m, d) -> {
                Calendar picked = Calendar.getInstance();
                picked.setTimeInMillis(schedAt);
                picked.set(y, m, d);
                schedAt = picked.getTimeInMillis();
                updateSchedLabel();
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

        content.addView(Ui.section(this, "Scheduled"));
        java.util.List<Schedule.Item> items;
        try { items = Schedule.items(this); } catch (Throwable e) { items = null; }
        if (items == null || items.isEmpty()) {
            content.addView(Ui.statCard(this, "Schedule", "Nothing scheduled",
                    "Add a task name and time above"));
        } else {
            for (Schedule.Item it : items) {
                final long id = it.id;
                String when = new SimpleDateFormat("EEEE, d MMMM, h:mm a",
                        Locale.US).format(new java.util.Date(it.at));
                LinearLayout card = Ui.listCard(this, it.title, when);
                card.addView(Ui.ghostButton(this, "Cancel", v -> {
                    try { Schedule.cancel(this, id); } catch (Throwable ignored) {}
                    toast("Cancelled");
                    show("schedule");
                }));
                content.addView(card);
            }
        }
    }

    private void updateSchedLabel() {
        if (schedLabel == null) return;
        String when = new SimpleDateFormat("EEEE, d MMMM yyyy, h:mm a",
                Locale.US).format(new java.util.Date(schedAt));
        schedLabel.setText("Time: " + when);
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
        JarvisService.startSync(this);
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
}
