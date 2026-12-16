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
 * Bangla-primary minimal professional UI. All heavy lifting lives in helper classes:
 * Reflex, Prayer, DeviceInfo, Perms, Models, Backend, Store, FocusStore,
 * Schedule, WakeService. This activity only renders and wires them.
 */
public class MainActivity extends Activity {

    private static final int REQ_MIC = 1001;
    private static final int REQ_LOCATION = 1002;
    private static final int REQ_RINGTONE = 7001;

    private static final String[] TABS = {"home", "prayer", "focus", "phone", "more"};
    private static final String[] TAB_LABELS = {"হোম", "নামাজ", "ফোকাস", "ফোন", "আরও"};

    private LinearLayout content;
    private ScrollView scroll;
    private Button[] navButtons;
    private String screen = "home";
    private String backTo = null;

    private EditText commandInput;
    private TextView replyView;
    private TextView micStatus;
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
            title.setText("জার্ভিস চালু হতে সমস্যা হয়েছে");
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
        root.setBackground(Ui.background(this));
        root.setPadding(Ui.dp(this, 16), Ui.dp(this, 14), Ui.dp(this, 16), Ui.dp(this, 10));

        // Header
        LinearLayout header = Ui.row(this);
        LinearLayout titles = new LinearLayout(this);
        titles.setOrientation(LinearLayout.VERTICAL);
        titles.setLayoutParams(Ui.weight(1f));
        titles.addView(Ui.text(this, "জার্ভিস", 26f, true));
        String date = new SimpleDateFormat("EEEE, d MMMM", new Locale("bn", "BD"))
                .format(Calendar.getInstance().getTime());
        titles.addView(Ui.mutedText(this, date + "•  Jarvis", 13f));
        header.addView(titles);
        Button themeBtn = Ui.ghostButton(this, "থিম", v -> cycleTheme());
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

        // Bottom navigation — floating glass bar
        LinearLayout nav = Ui.row(this);
        Ui.glassify(this, nav, 28);
        nav.setPadding(Ui.dp(this, 8), Ui.dp(this, 6), Ui.dp(this, 8), Ui.dp(this, 6));
        navButtons = new Button[TABS.length];
        for (int i = 0; i < TABS.length; i++) {
            final String tab = TABS[i];
            Button b = new Button(this);
            b.setText(TAB_LABELS[i]);
            b.setAllCaps(false);
            b.setTextSize(12.5f);
            b.setBackgroundColor(Color.TRANSPARENT);
            b.setStateListAnimator(null);
            b.setMinHeight(Ui.dp(this, 56));
            b.setPadding(0, Ui.dp(this, 4), 0, Ui.dp(this, 4));
            b.setLayoutParams(new LinearLayout.LayoutParams(0,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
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
        toast("থিম: " + themeName(next));
        recreate();
    }

    private String themeName(String t) {
        return "dark".equals(t) ? "ডার্ক" : "light".equals(t) ? "লাইট" : "সিস্টেম";
    }

    private void go(String target, String back) {
        backTo = back;
        show(target);
    }

    private void show(String target) {
        screen = target;
        commandInput = null; replyView = null; micStatus = null;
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
            err.addView(Ui.text(this, "এই পর্দাটি লোড করা গেল না", 18f, true));
            err.addView(Ui.mutedText(this,"জার্ভিস চালু আছে — হোমে ফিরে আবার চেষ্টা করুন।", 14f));
            if (!"home".equals(target)) {
                err.addView(Ui.button(this, "হোমে ফিরুন", v -> {
                    backTo = null;
                    show("home");
                }));
            }
            content.addView(err);
        }
        for (int i = 0; i < TABS.length; i++) {
            boolean sel = TABS[i].equals(target)
                    || (backTo != null && TABS[i].equals(backTo));
            navButtons[i].setTextColor(sel ? Ui.ACCENT : Ui.colors(this).muted);
            navButtons[i].setTypeface(android.graphics.Typeface.create("sans", sel ? android.graphics.Typeface.BOLD
                            : android.graphics.Typeface.NORMAL));
        }
        if (scroll != null) scroll.post(() -> scroll.scrollTo(0, 0));
    }

    private void addTitle(String title, String subtitle) {
        if (backTo != null) {
            Button back = Ui.ghostButton(this, "‹  ফিরে যান", v -> {
                String b = backTo; backTo = null; show(b);
            });
            back.setLayoutParams(Ui.wrapWrap());
            content.addView(back);
        }
        content.addView(Ui.text(this, title, 24f, true));
        if (subtitle != null) content.addView(Ui.mutedText(this, subtitle, 14f));
        content.addView(Ui.spacer(this, 12));
    }

    // ------------------------------------------------------------------ home
    private void screenHome() {
        LinearLayout helloCard = Ui.card(this);
        helloCard.addView(Ui.text(this, greeting() + ", হাদি", 24f, true));
        helloCard.addView(Ui.mutedText(this,
                "আমি জার্ভিস। বলুন বা লিখুন — কাজটা করে দিচ্ছি।", 14.5f));
        micStatus = Ui.mutedText(this, "ভয়েস কমান্ড দিতে নিচের বাটন চাপুন", 13.5f);
        helloCard.addView(micStatus);
        helloCard.addView(Ui.button(this, "ভয়েস কমান্ড বলুন", v -> startListening()));
        content.addView(helloCard);

        // Reply card
        LinearLayout replyCard = Ui.card(this);
        replyCard.addView(Ui.section(this, "জার্ভিস"));
        replyView = Ui.text(this, lastReply, 16.5f, false);
        replyView.setTextIsSelectable(true);
        replyCard.addView(replyView);
        content.addView(replyCard);

        // Command card
        LinearLayout cmd = Ui.card(this);
        commandInput = Ui.input(this, "কমান্ড লিখুন… যেমন: কাল সকাল ৭টায় মনে করিয়ে দাও");
        cmd.addView(commandInput);
        LinearLayout actions = Ui.row(this);
        Button mic = Ui.ghostButton(this, "বলুন", v -> startListening());
        mic.setLayoutParams(Ui.weight(1f));
        Button send = Ui.button(this, "পাঠান", v -> {
            String t = commandInput.getText().toString();
            commandInput.setText("");
            submitCommand(t, false);
        });
        LinearLayout.LayoutParams sendLp = Ui.weight(1.4f);
        sendLp.setMargins(Ui.dp(this, 10), 0, 0, 0);
        send.setLayoutParams(sendLp);
        actions.addView(mic);
        actions.addView(send);
        cmd.addView(actions);
        content.addView(cmd);

        // Quick chips
        content.addView(Ui.section(this, "দ্রুত কমান্ড"));
        String[][] chips = {
                {"নামাজের সময়", "আজকের নামাজের সময় বলো"},
                {"ফোকাস শুরু", "২৫ মিনিট ফোকাস শুরু করো"},
                {"ফোনের অবস্থা", "আমার ফোনের অবস্থা বলো"},
                {"আজকের পরিকল্পনা", "আজকের দিনটা গুছিয়ে দাও"}};
        for (int r = 0; r < chips.length; r += 2) {
            LinearLayout row = Ui.row(this);
            for (int k = r; k < Math.min(r + 2, chips.length); k++) {
                final String cmdText = chips[k][1];
                Button chip = Ui.ghostButton(this, chips[k][0],
                        v -> submitCommand(cmdText, false));
                LinearLayout.LayoutParams lp = Ui.weight(1f);
                lp.setMargins(k == r ? 0 : Ui.dp(this, 10), Ui.dp(this, 4), 0, Ui.dp(this, 4));
                chip.setLayoutParams(lp);
                row.addView(chip);
            }
            content.addView(row);
        }

        // Models — prominent, one tap from home (download STT/TTS/SLM here).
        LinearLayout models = Ui.card(this);
        LinearLayout modelsRow = Ui.row(this);
        LinearLayout modelsTexts = new LinearLayout(this);
        modelsTexts.setOrientation(LinearLayout.VERTICAL);
        modelsTexts.setLayoutParams(Ui.weight(1f));
        modelsTexts.addView(Ui.text(this, "মডেল ডাউনলোড", 17f, true));
        modelsTexts.addView(Ui.mutedText(this,"STT • TTS • SLM — সাইজ দেখে নিজে ডাউনলোড করুন", 13.5f));
        modelsRow.addView(modelsTexts);
        Button modelsBtn = Ui.button(this, "খুলুন ›", v -> go("models", "home"));
        modelsBtn.setLayoutParams(Ui.wrapWrap());
        modelsRow.addView(modelsBtn);
        models.addView(modelsRow);
        content.addView(models);

        // Status snapshot — heavy reads off the UI thread (smooth on the P30).
        content.addView(Ui.section(this, "এক নজরে"));
        LinearLayout status = Ui.card(this);
        TextView summaryText = Ui.text(this, "লোড হচ্ছে…", 14.5f, false);
        status.addView(summaryText);
        status.addView(Ui.divider(this));
        TextView focusText = Ui.mutedText(this, "ফোকাস: …", 14f);
        status.addView(focusText);
        status.addView(Ui.ghostButton(this, "ফোনের বিস্তারিত দেখুন",
                v -> { backTo = null; show("phone"); }));
        content.addView(status);
        loadTextAsync(summaryText, () -> {
            java.util.List<String[]> r = DeviceInfo.rows(this);
            StringBuilder sb = new StringBuilder();
            for (String[] row : r) {
                if (sb.length() > 0) sb.append("\n");
                sb.append(row[0]).append(": ").append(row[1]);
            }
            return sb.toString();
        }, "ফোনের তথ্য পাওয়া যায়নি");
        loadTextAsync(focusText, () -> FocusStore.state(this), "ফোকাস: বন্ধ");
    }

    private String greeting() {
        int h = Calendar.getInstance().get(Calendar.HOUR_OF_DAY);
        if (h < 5) return "গভীর রাত";
        if (h < 12) return "শুভ সকাল";
        if (h < 16) return "শুভ দুপুর";
        if (h < 19) return "শুভ বিকেল";
        return "শুভ সন্ধ্যা";
    }

    private void submitCommand(String raw, boolean fromVoice) {
        final String text = raw == null ? "" : raw.trim();
        if (text.isEmpty()) { toast("কিছু লিখুন বা বলুন"); return; }
        setReply("ভাবছি…");
        Store.history(this, "আপনি: " + text);
        try {
            Reflex.handle(this, text, reply -> runOnUiThread(() -> {
                String r = (reply == null || reply.trim().isEmpty())
                        ? "বুঝতে পারিনি, আরেকবার বলবেন?" : reply.trim();
                setReply(r);
                Store.history(this, "জার্ভিস: " + r);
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
            toast("এই ফোনে ভয়েস রিকগনিশন নেই — লিখে কমান্ড দিন");
            return;
        }
        if (recognizer == null) {
            recognizer = SpeechRecognizer.createSpeechRecognizer(this);
            recognizer.setRecognitionListener(new RecognitionListener() {
                public void onReadyForSpeech(Bundle p) { setListeningUi(true, "শুনছি… বলুন"); }
                public void onBeginningOfSpeech() { setListeningUi(true, "শুনছি…"); }
                public void onRmsChanged(float db) {}
                public void onBufferReceived(byte[] b) {}
                public void onEndOfSpeech() { setListeningUi(false, "বুঝে নিচ্ছি…"); }
                public void onError(int error) {
                    setListeningUi(false, "শোনা যায়নি — আবার চেষ্টা করুন");
                }
                public void onResults(Bundle results) {
                    setListeningUi(false, "ভয়েস কমান্ড দিতে বাটন চাপুন");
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
        intent.putExtra(RecognizerIntent.EXTRA_PROMPT, "বলুন…");
        buzz();
        recognizer.startListening(intent);
    }

    private void setListeningUi(boolean on, String status) {
        listening = on;
        if (micStatus != null) micStatus.setText(status);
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
            else toast("মাইক্রোফোন অনুমতি ছাড়া ভয়েস চলবে না");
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
        addTitle("নামাজ", "সময়, লগ, স্ট্রিক ও কাজা — সব এক জায়গায়");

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
        summary.addView(Ui.section(this, "পরবর্তী নামাজ"));
        summary.addView(Ui.text(this,
                next != null ? next : "আজকের সব ওয়াক্ত শেষ", 26f, true));
        int doneToday = 0, loggableCount = 0, qazaTotal = 0;
        Calendar today = Calendar.getInstance();
        for (int i = 0; i < total; i++) {
            qazaTotal += Store.i(this, "qaza_" + i, 0);
            if (loggable(i, total)) {
                loggableCount++;
                if (Store.b(this, prayerKey(today, i), false)) doneToday++;
            }
        }
        summary.addView(Ui.mutedText(this,"আজ " + doneToday + "/" + loggableCount + " ওয়াক্ত লগ হয়েছে  •"+ "স্ট্রিক " + streakDays(Math.max(total, 6)) + " দিন  •"+ "মোট কাজা " + qazaTotal, 14.5f));
        content.addView(summary);

        if (total == 0) {
            LinearLayout err = Ui.card(this);
            err.addView(Ui.text(this, "নামাজের সময় হিসাব করা গেল না। "+ "নিচে অবস্থান ঠিক করে আবার চেষ্টা করুন।", 15f, false));
            content.addView(err);
        }

        // Times + log + qaza — each waqt its own clear card
        String nextName = next == null ? "" : next.split(" ")[0];
        for (int i = 0; i < total; i++) {
            final int idx = i;
            boolean isNext = prayerNameBn(names[i], i).equals(nextName);
            LinearLayout card = Ui.card(this);
            if (isNext) {
                card.setBackground(Ui.outline(this, 20));
                card.addView(Ui.chip(this, "পরবর্তী নামাজ", true));
            }
            LinearLayout row = Ui.row(this);
            LinearLayout texts = new LinearLayout(this);
            texts.setOrientation(LinearLayout.VERTICAL);
            texts.setLayoutParams(Ui.weight(1f));
            texts.addView(Ui.text(this, prayerNameBn(names[i], i), 20f, true));
            texts.addView(Ui.mutedText(this,
                    loggable(i, total) ? "নামাজের সময়" : "সূর্যোদয় — নামাজের ওয়াক্ত নয়", 13f));
            row.addView(texts);
            TextView time = Ui.text(this, times[i], 24f, true);
            time.setLayoutParams(Ui.wrapWrap());
            row.addView(time);
            card.addView(row);
            if (loggable(i, total)) {
                boolean done = Store.b(this, prayerKey(today, i), false);
                card.addView(done
                        ? Ui.button(this, "পড়েছি — লগ হয়েছে (বাতিল করতে চাপুন)",
                                v -> togglePrayerLog(idx))
                        : Ui.ghostButton(this, "নামাজ পড়েছি — লগ করুন",
                                v -> togglePrayerLog(idx)));
                LinearLayout qaza = Ui.row(this);
                TextView qLabel = Ui.mutedText(this,
                        "কাজা বাকি: " + Store.i(this, "qaza_" + i, 0) + " ওয়াক্ত", 14f);
                qLabel.setLayoutParams(Ui.weight(1f));
                qaza.addView(qLabel);
                qaza.addView(Ui.smallButton(this, "কাজা −১", false,
                        v -> changeQaza(idx, -1)));
                qaza.addView(Ui.smallButton(this, "কাজা +১", false,
                        v -> changeQaza(idx, 1)));
                card.addView(qaza);
            }
            content.addView(card);
        }

        // Location
        content.addView(Ui.section(this, "অবস্থান"));
        LinearLayout loc = Ui.card(this);
        loc.addView(Ui.mutedText(this,"বর্তমান: " + lat() + ", " + lon() + " (ডিফল্ট ঢাকা)", 13.5f));
        LinearLayout coords = Ui.row(this);
        final EditText latIn = Ui.input(this, "অক্ষাংশ (lat)");
        latIn.setInputType(InputType.TYPE_CLASS_NUMBER
                | InputType.TYPE_NUMBER_FLAG_DECIMAL | InputType.TYPE_NUMBER_FLAG_SIGNED);
        latIn.setText(Store.s(this, "lat", "23.8103"));
        latIn.setLayoutParams(Ui.weight(1f));
        final EditText lonIn = Ui.input(this, "দ্রাঘিমাংশ (lon)");
        lonIn.setInputType(InputType.TYPE_CLASS_NUMBER
                | InputType.TYPE_NUMBER_FLAG_DECIMAL | InputType.TYPE_NUMBER_FLAG_SIGNED);
        lonIn.setText(Store.s(this, "lon", "90.4125"));
        LinearLayout.LayoutParams lonLp = Ui.weight(1f);
        lonLp.setMargins(Ui.dp(this, 10), 0, 0, 0);
        lonIn.setLayoutParams(lonLp);
        coords.addView(latIn);
        coords.addView(lonIn);
        loc.addView(coords);
        loc.addView(Ui.button(this, "অবস্থান সেভ করুন", v -> {
            Store.put(this, "lat", latIn.getText().toString().trim());
            Store.put(this, "lon", lonIn.getText().toString().trim());
            toast("অবস্থান সেভ হয়েছে");
            show("prayer");
        }));
        loc.addView(Ui.ghostButton(this, " বর্তমান অবস্থান ব্যবহার করুন",
                v -> useCurrentLocation()));
        content.addView(loc);

        content.addView(Ui.ghostButton(this, " আজান সেটিংস",
                v -> go("azan", "prayer")));
    }

    /** Bangla display name for Prayer.NAMES entries (Fajr..Isha). */
    private String prayerNameBn(String name, int index) {
        String[] bn = {"ফজর", "সূর্যোদয়", "যোহর", "আসর", "মাগরিব", "এশা"};
        if (index >= 0 && index < bn.length) return bn[index];
        return name == null ? "" : name;
    }

    private void togglePrayerLog(int index) {
        String key = prayerKey(Calendar.getInstance(), index);
        boolean now = !Store.b(this, key, false);
        Store.putB(this, key, now);
        buzz();
        if (now) toast("আলহামদুলিল্লাহ, লগ হয়েছে");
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
                return prayerNameBn(names[i], i) + " " + times[i] + " (আর "+ (left / 60 > 0 ? (left / 60) + " ঘণ্টা " : "")
                        + (left % 60) + " মিনিট)";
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
                toast("অবস্থান পাওয়া গেছে");
                if ("prayer".equals(screen)) show("prayer");
            } else {
                toast("অবস্থান পাওয়া যায়নি — GPS চালু করে আবার চেষ্টা করুন");
            }
        } catch (Throwable e) {
            toast("অবস্থান পড়া গেল না");
        }
    }

    // ----------------------------------------------------------------- focus
    private void screenFocus() {
        addTitle("ফোকাস", "মনোযোগের সময় — ফোনটা একটু দূরে থাকুক");

        LinearLayout state = Ui.card(this);
        state.addView(Ui.section(this, "বর্তমান অবস্থা"));
        state.addView(Ui.text(this,
                safe(() -> FocusStore.state(this), "ফোকাস বন্ধ আছে"), 17f, true));
        content.addView(state);

        content.addView(Ui.section(this, "সময় বেছে নিন"));
        LinearLayout durations = Ui.card(this);
        int[] mins = {15, 25, 45, 60, 90, 120};
        for (int r = 0; r < mins.length; r += 3) {
            LinearLayout row = Ui.row(this);
            for (int k = r; k < Math.min(r + 3, mins.length); k++) {
                final int m = mins[k];
                Button b = Ui.ghostButton(this, m + " মিনিট", v -> startFocus(m));
                LinearLayout.LayoutParams lp = Ui.weight(1f);
                lp.setMargins(k == r ? 0 : Ui.dp(this, 8), Ui.dp(this, 4), 0, Ui.dp(this, 4));
                b.setLayoutParams(lp);
                row.addView(b);
            }
            durations.addView(row);
        }
        final EditText custom = Ui.input(this, "নিজের মতো মিনিট (যেমন 40)");
        custom.setInputType(InputType.TYPE_CLASS_NUMBER);
        durations.addView(custom);
        durations.addView(Ui.button(this, "▶  ফোকাস শুরু করুন", v -> {
            String s = custom.getText().toString().trim();
            if (s.isEmpty()) { toast("আগে মিনিট লিখুন, অথবা উপরের বাটন চাপুন"); return; }
            try { startFocus(Long.parseLong(s)); }
            catch (NumberFormatException e) { toast("সঠিক সংখ্যা লিখুন"); }
        }));
        content.addView(durations);

        LinearLayout rules = Ui.card(this);
        rules.addView(Ui.text(this, "নিয়ম", 16f, true));
        rules.addView(Ui.mutedText(this,"ফোকাস চলাকালে অপ্রয়োজনীয় নোটিফিকেশন ও অ্যাপ থেকে দূরে থাকুন। "+ "জরুরি দরকার হলে ইমার্জেন্সি পাস ব্যবহার করা যাবে — "+ "তবে সেটা হিসেবে থেকে যাবে।", 14f));
        final EditText blocked = Ui.input(this,"ব্লক করা অ্যাপ (কমা দিয়ে): facebook, youtube, game");
        blocked.setText(Store.s(this, "blocked", ""));
        rules.addView(blocked);
        rules.addView(Ui.ghostButton(this, "ব্লক তালিকা সেভ করুন", v -> {
            Store.put(this, "blocked", blocked.getText().toString().trim());
            toast("ব্লক তালিকা সেভ হয়েছে");
        }));
        rules.addView(Ui.ghostButton(this, "ইমার্জেন্সি পাস", v -> {
            try { FocusStore.pass(this); } catch (Throwable ignored) {}
            toast("পাস ব্যবহার হয়েছে");
            show("focus");
        }));
        content.addView(rules);
    }

    private void startFocus(long minutes) {
        if (minutes <= 0) { toast("সময় শূন্যের বেশি হতে হবে"); return; }
        try {
            // FocusStore.set takes the end time (epoch ms), not a duration.
            FocusStore.set(this, System.currentTimeMillis() + minutes * 60_000L);
            buzz();
            toast(minutes + " মিনিটের ফোকাস শুরু");
            Store.history(this, "ফোকাস শুরু: " + minutes + " মিনিট");
        } catch (Throwable e) {
            toast("ফোকাস শুরু করা গেল না");
        }
        show("focus");
    }

    // ----------------------------------------------------------------- phone
    private void screenPhone() {
        addTitle("ফোন", "ডিভাইসের অবস্থা ও ব্যবস্থাপনা");

        content.addView(Ui.section(this, "ডিভাইসের অবস্থা"));
        final LinearLayout stats = new LinearLayout(this);
        stats.setOrientation(LinearLayout.VERTICAL);
        stats.addView(Ui.statCard(this, "অবস্থা", "লোড হচ্ছে…", ""));
        content.addView(stats);

        content.addView(Ui.section(this, "ব্যবহার"));
        final LinearLayout usageBox = new LinearLayout(this);
        usageBox.setOrientation(LinearLayout.VERTICAL);
        usageBox.addView(Ui.statCard(this, "ব্যবহার", "লোড হচ্ছে…", ""));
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
                    stats.addView(Ui.statCard(this, "ডিভাইস", "তথ্য পাওয়া যায়নি", ""));
                } else {
                    for (String[] r : fr) {
                        LinearLayout card = Ui.statCard(this, r[0], r[1],
                                r.length > 2 ? r[2] : "");
                        card.addView(phoneActionFor(r[0]));
                        stats.addView(card);
                    }
                }
                usageBox.removeAllViews();
                if (fu == null || fu.isEmpty()) {
                    LinearLayout c = Ui.statCard(this, "ব্যবহার",
                            "তথ্য পাওয়া যায়নি",
                            "Usage access অনুমতি দিলে অ্যাপভিত্তিক হিসাব দেখা যাবে");
                    c.addView(Ui.button(this, "অনুমতি দিন",
                            v -> go("permissions", "phone")));
                    usageBox.addView(c);
                } else {
                    for (String[] r : fu) {
                        usageBox.addView(Ui.statCard(this, r[0], r[1],
                                r.length > 2 ? r[2] : ""));
                    }
                }
            });
        }, "jarvis-phone").start();

        content.addView(Ui.button(this, "রিফ্রেশ করুন", v -> show("phone")));

        content.addView(Ui.section(this, "ব্যবস্থাপনা"));
        LinearLayout menu = Ui.card(this);
        menu.addView(Ui.menuRow(this, "", "কন্ট্যাক্টস", "নাম খুঁজুন, কল বা মেসেজ করুন",
                v -> go("contacts", "phone")));
        menu.addView(Ui.divider(this));
        menu.addView(Ui.menuRow(this, "", "অর্গানাইজার", "ফাইল, বড় ফাইল ও ডুপ্লিকেট",
                v -> go("organizer", "phone")));
        menu.addView(Ui.divider(this));
        menu.addView(Ui.menuRow(this, "", "অনুমতি", "কোন অনুমতি দেওয়া আছে",
                v -> go("permissions", "phone")));
        menu.addView(Ui.divider(this));
        menu.addView(Ui.menuRow(this, "", "নোটিফিকেশন", "নোটিফিকেশন অ্যাক্সেস ও নিয়ম",
                v -> go("notifications", "phone")));
        menu.addView(Ui.divider(this));
        menu.addView(Ui.menuRow(this, "", "স্টোরেজ সেটিংস", "ফোনের স্টোরেজ ব্যবস্থাপনা খুলুন",
                v -> openSettings(Settings.ACTION_INTERNAL_STORAGE_SETTINGS)));
        menu.addView(Ui.divider(this));
        menu.addView(Ui.menuRow(this, "", "ব্যাটারি সেটিংস", "ব্যাটারি ও পাওয়ার সেটিংস খুলুন",
                v -> openSettings(Settings.ACTION_BATTERY_SAVER_SETTINGS)));
        content.addView(menu);
    }

    private Button phoneActionFor(String label) {
        String l = label == null ? "" : label.toLowerCase(Locale.ROOT);
        if (l.contains("storage") || l.contains("স্টোরেজ")) {
            return Ui.ghostButton(this, "স্টোরেজ খুলুন",
                    v -> openSettings(Settings.ACTION_INTERNAL_STORAGE_SETTINGS));
        }
        if (l.contains("battery") || l.contains("ব্যাটারি")) {
            return Ui.ghostButton(this, "ব্যাটারি সেটিংস",
                    v -> openSettings(Settings.ACTION_BATTERY_SAVER_SETTINGS));
        }
        if (l.contains("network") || l.contains("নেটওয়ার্ক") || l.contains("wi")) {
            return Ui.ghostButton(this, "নেটওয়ার্ক সেটিংস",
                    v -> openSettings(Settings.ACTION_WIRELESS_SETTINGS));
        }
        return Ui.ghostButton(this, "ফোন সেটিংস",
                v -> openSettings(Settings.ACTION_SETTINGS));
    }

    private void openSettings(String action) {
        try { startActivity(new Intent(action)); }
        catch (Throwable e) { toast("সেটিংস খোলা গেল না"); }
    }

    // ------------------------------------------------------------------ more
    private void screenMore() {
        addTitle("আরও", "সব ফিচার এক জায়গায়");
        LinearLayout menu = Ui.card(this);
        menu.addView(Ui.menuRow(this, "", "মডেল ডাউনলোড","অন-ডিভাইস STT / TTS / SLM — সাইজ ও অগ্রগতিসহ",
                v -> go("models", "more")));
        menu.addView(Ui.divider(this));
        menu.addView(Ui.menuRow(this, "", "অনুমতি উইজার্ড", "ধাপে ধাপে সব অনুমতি",
                v -> go("permissions", "more")));
        menu.addView(Ui.divider(this));
        menu.addView(Ui.menuRow(this, "", "কন্ট্যাক্টস", "নাম ও নম্বর খুঁজুন",
                v -> go("contacts", "more")));
        menu.addView(Ui.divider(this));
        menu.addView(Ui.menuRow(this, "", "অর্গানাইজার", "ফাইল ও স্টোরেজ",
                v -> go("organizer", "more")));
        menu.addView(Ui.divider(this));
        menu.addView(Ui.menuRow(this, "", "নোটিফিকেশন", "অ্যাক্সেস ও পছন্দ",
                v -> go("notifications", "more")));
        menu.addView(Ui.divider(this));
        menu.addView(Ui.menuRow(this, "⏰", "শিডিউল", "রিমাইন্ডার ও নির্ধারিত কাজ",
                v -> go("schedule", "more")));
        menu.addView(Ui.divider(this));
        menu.addView(Ui.menuRow(this, "", "ইতিহাস", "আগের কমান্ড ও উত্তর",
                v -> go("history", "more")));
        menu.addView(Ui.divider(this));
        menu.addView(Ui.menuRow(this, "", "আজান সেটিংস", "ওয়াক্ত অনুযায়ী আজান ও রিংটোন",
                v -> go("azan", "more")));
        menu.addView(Ui.divider(this));
        menu.addView(Ui.menuRow(this, "", "Muse পেয়ারিং", "ব্যাকএন্ডের সাথে সংযোগ",
                v -> go("pairing", "more")));
        menu.addView(Ui.divider(this));
        menu.addView(Ui.menuRow(this, "", "সেটিংস", "থিম, ভয়েস, ওয়েক ওয়ার্ড ও আরও",
                v -> go("settings", "more")));
        content.addView(menu);
    }

    // ----------------------------------------------------------- sub-screens
    private void screenPermissions() {
        addTitle("অনুমতি উইজার্ড", "জার্ভিসের যা যা লাগবে, ধাপে ধাপে দিন — সব আপনার হাতে");
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        content.addView(box);
        try {
            Perms.list(this, box, () -> runOnUiThread(
                    () -> toast("অনুমতি আপডেট হয়েছে")));
        } catch (Throwable e) {
            box.addView(Ui.text(this, "অনুমতির তালিকা লোড করা গেল না।", 15f, false));
        }
        content.addView(Ui.ghostButton(this, "অ্যাপ সেটিংস খুলুন", v -> {
            Intent i = new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    Uri.parse("package:" + getPackageName()));
            startActivity(i);
        }));
    }

    private void screenModels() {
        // Prominent by design: big header card, one tap from Home and More.
        addTitle("মডেল", "অন-ডিভাইস মস্তিষ্ক — নিজে ডাউনলোড করুন, নিজে নিয়ন্ত্রণ করুন");
        LinearLayout hero = Ui.card(this);
        hero.addView(Ui.text(this, "STT • TTS • SLM / LLM", 19f, true));
        hero.addView(Ui.mutedText(this,"প্রতিটি মডেলের কার্ডে সাইজ, Download বাটন ও অগ্রগতি দেখা যাবে। "+ "ডাউনলোড শেষ হলে জার্ভিস অফলাইনেও দ্রুত সাড়া দেবে।", 14.5f));
        content.addView(hero);
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        content.addView(box);
        try {
            Models.screen(this, box);
        } catch (Throwable e) {
            LinearLayout err = Ui.card(this);
            err.addView(Ui.text(this, "মডেলের পর্দা লোড করা গেল না। আবার চেষ্টা করুন।",
                    15f, false));
            err.addView(Ui.button(this, "↻  আবার চেষ্টা", v -> show("models")));
            box.addView(err);
        }
    }

    private java.util.List<DeviceInfo.Contact> contactsListCache = null;

    private void screenContacts() {
        addTitle("কন্ট্যাক্টস", "নাম বা নম্বর লিখে খুঁজুন, তারপর কল বা মেসেজ করুন");
        LinearLayout searchCard = Ui.card(this);
        final EditText search = Ui.input(this, "খুঁজুন… যেমন: আম্মু বা 017");
        searchCard.addView(search);
        searchCard.addView(Ui.ghostButton(this, "আবার লোড করুন", v -> {
            contactsListCache = null;
            show("contacts");
        }));
        content.addView(searchCard);

        final LinearLayout list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        list.addView(Ui.statCard(this, "কন্ট্যাক্টস", "লোড হচ্ছে…", ""));
        content.addView(list);

        final Runnable render = () -> {
            list.removeAllViews();
            java.util.List<DeviceInfo.Contact> all = contactsListCache;
            if (all == null) {
                list.addView(Ui.statCard(this, "কন্ট্যাক্টস", "লোড হচ্ছে…", ""));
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
                Button call = Ui.button(this, "কল করুন", v -> dial(num));
                call.setLayoutParams(Ui.weight(1f));
                Button msg = Ui.ghostButton(this, "মেসেজ", v -> sms(num));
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
                        ? "কোনো কন্ট্যাক্ট পাওয়া যায়নি" : "খোঁজে কিছু মেলেনি", 16f, true));
                empty.addView(Ui.mutedText(this,
                        "Contacts অনুমতি দেওয়া আছে কিনা দেখুন", 13.5f));
                empty.addView(Ui.button(this, "অনুমতি দেখুন",
                        v -> go("permissions", "contacts")));
                list.addView(empty);
            } else {
                list.addView(Ui.mutedText(this,
                        "দেখানো হচ্ছে " + Math.min(shown, 100) + "টি কন্ট্যাক্ট", 13f));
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
        } catch (Throwable e) { toast("ডায়ালার খোলা গেল না"); }
    }

    private void sms(String number) {
        try {
            startActivity(new Intent(Intent.ACTION_SENDTO,
                    Uri.parse("smsto:" + Uri.encode(number))));
        } catch (Throwable e) { toast("মেসেজ অ্যাপ খোলা গেল না"); }
    }

    private void screenOrganizer() {
        addTitle("অর্গানাইজার", "ফাইল ও স্টোরেজ — বড় ফাইল ও ডুপ্লিকেট এক নজরে");
        final LinearLayout list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        list.addView(Ui.statCard(this, "অর্গানাইজার", "স্ক্যান হচ্ছে…", ""));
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
                    c.addView(Ui.text(this, "ফাইলের হিসাব পাওয়া যায়নি", 16f, true));
                    c.addView(Ui.mutedText(this,
                            "Storage অনুমতি দিলে আরও ভালো হিসাব পাওয়া যাবে", 13.5f));
                    c.addView(Ui.button(this, "অনুমতি দেখুন",
                            v -> go("permissions", "organizer")));
                    list.addView(c);
                    return;
                }
                for (String[] r : fr) {
                    list.addView(Ui.statCard(this, r[0], r[1],
                            r.length > 2 ? r[2] : ""));
                }
            });
        }, "jarvis-organizer").start();
        content.addView(Ui.button(this, "আবার স্ক্যান করুন", v -> show("organizer")));
        content.addView(Ui.ghostButton(this, "স্টোরেজ সেটিংস খুলুন",
                v -> openSettings(Settings.ACTION_INTERNAL_STORAGE_SETTINGS)));
    }

    private void screenNotifications() {
        addTitle("নোটিফিকেশন", "জার্ভিস কোন নোটিফিকেশন দেখবে, সেটা আপনি ঠিক করুন");
        LinearLayout card = Ui.card(this);
        toggleRow(card, "নোটিফিকেশন পড়া", "গুরুত্বপূর্ণ নোটিফিকেশন জার্ভিস জানাবে","notif_enabled", false, null);
        card.addView(Ui.divider(this));
        toggleRow(card, "ভয়েসে জানানো", "জরুরি নোটিফিকেশন পড়ে শোনাবে","notif_voice", false, null);
        content.addView(card);

        LinearLayout access = Ui.card(this);
        access.addView(Ui.text(this, "অ্যাক্সেস", 16f, true));
        access.addView(Ui.mutedText(this,"নোটিফিকেশন পড়তে সিস্টেম সেটিংস থেকে জার্ভিসকে অনুমতি দিতে হয়। "+ "কখনো বন্ধ করতে চাইলে একই জায়গা থেকে বন্ধ করা যাবে।", 14f));
        access.addView(Ui.button(this, "নোটিফিকেশন অ্যাক্সেস সেটিংস", v -> {
            try {
                startActivity(new Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS));
            } catch (Throwable e) { toast("সেটিংস খোলা গেল না"); }
        }));
        access.addView(Ui.ghostButton(this, "জার্ভিসের নোটিফিকেশন সেটিংস", v -> {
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
            } catch (Throwable e) { toast("সেটিংস খোলা গেল না"); }
        }));
        access.addView(Ui.ghostButton(this, "Do Not Disturb অ্যাক্সেস", v -> {
            try {
                startActivity(new Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS));
            } catch (Throwable e) { toast("সেটিংস খোলা গেল না"); }
        }));
        content.addView(access);
    }

    private void screenSchedule() {
        addTitle("শিডিউল", "রিমাইন্ডার ও নির্ধারিত কাজ");
        LinearLayout add = Ui.card(this);
        final EditText title = Ui.input(this, "কী মনে করিয়ে দেব? যেমন: ওষুধ খাওয়া");
        add.addView(title);
        schedLabel = Ui.mutedText(this, "", 14.5f);
        updateSchedLabel();
        add.addView(schedLabel);
        LinearLayout pickers = Ui.row(this);
        Button dateBtn = Ui.ghostButton(this, " তারিখ", v -> {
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
        Button timeBtn = Ui.ghostButton(this, " সময়", v -> {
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
        add.addView(Ui.button(this, "＋  শিডিউলে যোগ করুন", v -> {
            String t = title.getText().toString().trim();
            if (t.isEmpty()) { toast("আগে কাজের নাম লিখুন"); return; }
            if (schedAt <= System.currentTimeMillis()) {
                toast("সময়টা অতীতে — ভবিষ্যতের সময় বেছে নিন");
                return;
            }
            try {
                Schedule.add(this, t, schedAt);
                Store.history(this, "শিডিউল: " + t);
                toast("যোগ হয়েছে");
                show("schedule");
            } catch (Throwable e) {
                toast("যোগ করা গেল না");
            }
        }));
        content.addView(add);

        content.addView(Ui.section(this, "নির্ধারিত কাজ"));
        java.util.List<Schedule.Item> items;
        try { items = Schedule.items(this); } catch (Throwable e) { items = null; }
        if (items == null || items.isEmpty()) {
            content.addView(Ui.statCard(this, "শিডিউল", "কিছু নির্ধারিত নেই",
                    "উপরে কাজের নাম ও সময় দিয়ে যোগ করুন"));
        } else {
            for (Schedule.Item it : items) {
                final long id = it.id;
                String when = new SimpleDateFormat("EEEE, d MMMM, h:mm a",
                        new Locale("bn", "BD")).format(new java.util.Date(it.at));
                LinearLayout card = Ui.listCard(this, it.title, when);
                card.addView(Ui.ghostButton(this, "বাতিল করুন", v -> {
                    try { Schedule.cancel(this, id); } catch (Throwable ignored) {}
                    toast("বাতিল হয়েছে");
                    show("schedule");
                }));
                content.addView(card);
            }
        }
    }

    private void updateSchedLabel() {
        if (schedLabel == null) return;
        String when = new SimpleDateFormat("EEEE, d MMMM yyyy, h:mm a",
                new Locale("bn", "BD")).format(new java.util.Date(schedAt));
        schedLabel.setText("সময়: " + when);
    }

    private void screenHistory() {
        addTitle("ইতিহাস", "আগের কমান্ড ও জার্ভিসের উত্তর");
        String all = safe(() -> Store.historyText(this), "");
        String[] lines = all == null ? new String[0] : all.split("\n");
        boolean any = false;
        for (String line : lines) {
            if (line == null || line.trim().isEmpty()) continue;
            any = true;
            boolean mine = line.trim().startsWith("আপনি:");
            LinearLayout card = Ui.listCard(this,
                    mine ? "আপনি" : "জার্ভিস", line.trim());
            content.addView(card);
        }
        if (!any) {
            content.addView(Ui.statCard(this, "ইতিহাস", "এখনো কিছু নেই",
                    "হোম থেকে কমান্ড দিলে এখানে জমা হবে"));
        }
        content.addView(Ui.button(this, "রিফ্রেশ করুন", v -> show("history")));
        content.addView(Ui.ghostButton(this, "ইতিহাস মুছে ফেলুন", v -> {
            Store.remove(this, "history");
            toast("ইতিহাস মুছে গেছে");
            show("history");
        }));
    }

    private void screenPairing() {
        addTitle("Muse পেয়ারিং", "জার্ভিসকে Muse-এর সাথে যুক্ত করুন");
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        content.addView(box);
        try {
            Backend.screen(this, box);
        } catch (Throwable e) {
            LinearLayout err = Ui.card(this);
            err.addView(Ui.text(this, "পেয়ারিং পর্দা লোড করা গেল না।", 15f, false));
            box.addView(err);
        }
        content.addView(Ui.ghostButton(this, "এখনই মেসেজ চেক করুন", v -> {
            startPoll();
            toast("চেক করা হচ্ছে…");
        }));
    }

    // -------------------------------------------------------------- settings
    private void screenSettings() {
        addTitle("সেটিংস", "থিম, ভয়েস, ওয়েক ওয়ার্ড ও পেয়ারিং");

        content.addView(Ui.section(this, "থিম"));
        LinearLayout theme = Ui.card(this);
        LinearLayout themeRow = Ui.row(this);
        String[][] themes = {{"dark", " ডার্ক"}, {"light", " লাইট"}, {"system", "◐ সিস্টেম"}};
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
        theme.addView(Ui.mutedText(this, "বর্তমান: " + themeName(current), 13.5f));
        content.addView(theme);

        content.addView(Ui.section(this, "ভয়েস"));
        LinearLayout voice = Ui.card(this);
        sliderRow(voice, "কণ্ঠের গতি", "voice_rate", 50, 150, 100, "%");
        sliderRow(voice, "কণ্ঠের পিচ", "voice_pitch", 50, 150, 100, "%");
                voice.addView(Ui.ghostButton(this, " কণ্ঠ পরীক্ষা করুন",
                v -> speak("আসসালামু আলাইকুম হাদি, আমি জার্ভিস। শুনতে পাচ্ছেন তো?")));
        content.addView(voice);

        content.addView(Ui.section(this, "আচরণ"));
        LinearLayout behaviour = Ui.card(this);
        toggleRow(behaviour, "উত্তর পড়ে শোনানো", "জার্ভিসের উত্তর ভয়েসে বলবে","tts_reply", true, null);
        behaviour.addView(Ui.divider(this));
        toggleRow(behaviour, "বাংলা প্রধান", "বাংলায় সাড়া দেওয়াকে প্রাধান্য দেবে","bangla_primary", true, null);
        behaviour.addView(Ui.divider(this));
        toggleRow(behaviour, "হ্যাপটিক ফিডব্যাক", "ট্যাপে হালকা ভাইব্রেশন","haptics", true, null);
        behaviour.addView(Ui.divider(this));
        toggleRow(behaviour, "ওয়েক ওয়ার্ড", "“জার্ভিস” শুনলেই জেগে উঠবে (ব্যাটারি বেশি লাগতে পারে)","wake_enabled", false, on -> setWakeService(on));
        content.addView(behaviour);

        content.addView(Ui.section(this, "রিংটোন"));
        LinearLayout ring = Ui.card(this);
        ring.addView(Ui.mutedText(this,"বর্তমান: " + ringtoneName("ringtone_uri"), 14f));
        ring.addView(Ui.button(this, " রিংটোন বেছে নিন", v -> pickRingtone(false)));
        LinearLayout ringActions = Ui.row(this);
        Button test = Ui.ghostButton(this, "▶ শুনুন",
                v -> playRingtone("ringtone_uri"));
        test.setLayoutParams(Ui.weight(1f));
        Button clear = Ui.ghostButton(this, "মুছে ফেলুন", v -> {
            Store.put(this, "ringtone_uri", "");
            toast("রিংটোন মুছে গেছে");
            show("settings");
        });
        LinearLayout.LayoutParams clearLp = Ui.weight(1f);
        clearLp.setMargins(Ui.dp(this, 10), 0, 0, 0);
        clear.setLayoutParams(clearLp);
        ringActions.addView(test);
        ringActions.addView(clear);
        ring.addView(ringActions);
        content.addView(ring);

        content.addView(Ui.section(this, "Muse পেয়ারিং"));
        LinearLayout pairBox = new LinearLayout(this);
        pairBox.setOrientation(LinearLayout.VERTICAL);
        content.addView(pairBox);
        try {
            Backend.screen(this, pairBox);
        } catch (Throwable e) {
            LinearLayout err = Ui.card(this);
            err.addView(Ui.text(this, "পেয়ারিং পর্দা লোড করা গেল না।", 15f, false));
            pairBox.addView(err);
        }

        LinearLayout about = Ui.card(this);
        about.addView(Ui.text(this, "জার্ভিস — নেটিভ জাভা", 15f, true));
        about.addView(Ui.mutedText(this,"WebView নয়, খাঁটি নেটিভ। বাংলা প্রধান, অফলাইন মডেল সমর্থিত।", 13.5f));
        content.addView(about);
    }

    private void applyTheme(String value) {
        Store.put(this, "theme", value);
        toast("থিম: " + themeName(value));
        recreate();
    }

    private void setWakeService(boolean on) {
        try {
            Intent i = new Intent(this, WakeService.class);
            if (on) {
                if (Build.VERSION.SDK_INT >= 26) startForegroundService(i);
                else startService(i);
                toast("ওয়েক ওয়ার্ড চালু");
            } else {
                stopService(i);
                toast("ওয়েক ওয়ার্ড বন্ধ");
            }
        } catch (Throwable e) {
            toast("ওয়েক সার্ভিস চালু করা গেল না");
        }
    }

    // ------------------------------------------------------------------ azan
    private void screenAzan() {
        addTitle("আজান সেটিংস", "ওয়াক্ত অনুযায়ী আজান, শব্দ ও রিংটোন");
        String[] names = Prayer.NAMES;
        int total = names == null ? 0 : names.length;

        LinearLayout master = Ui.card(this);
        toggleRow(master, "আজান চালু", "সব ওয়াক্তে আজান বাজবে","azan_enabled", true, null);
        master.addView(Ui.divider(this));
        toggleRow(master, "ভাইব্রেশন", "আজানের সাথে ভাইব্রেট করবে","azan_vibrate", true, null);
        sliderRow(master, "আজানের ভলিউম", "azan_volume", 0, 100, 80, "%");
        sliderRow(master, "আগাম সতর্কতা", "azan_pre", 0, 30, 0, " মিনিট আগে");
        content.addView(master);

        content.addView(Ui.section(this, "ওয়াক্ত অনুযায়ী"));
        LinearLayout per = Ui.card(this);
        boolean first = true;
        for (int i = 0; i < total; i++) {
            if (!loggable(i, total)) continue;
            if (!first) per.addView(Ui.divider(this));
            first = false;
            toggleRow(per, prayerNameBn(names[i], i), null, "azan_" + i, true, null);
        }
        if (first) per.addView(Ui.mutedText(this, "ওয়াক্তের তালিকা পাওয়া যায়নি", 14f));
        content.addView(per);

        content.addView(Ui.section(this, "আজানের রিংটোন"));
        LinearLayout ring = Ui.card(this);
        ring.addView(Ui.mutedText(this,"বর্তমান: " + ringtoneName("azan_ringtone_uri"), 14f));
        ring.addView(Ui.button(this, " আজানের অডিও বেছে নিন",
                v -> pickRingtone(true)));
        ring.addView(Ui.ghostButton(this, "▶ শুনুন",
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
            toast("ফাইল বাছাই খোলা গেল না");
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
        toast("রিংটোন সেভ হয়েছে");
        show(screen);
    }

    private String ringtoneName(String key) {
        String uri = Store.s(this, key, "");
        if (uri == null || uri.isEmpty()) return "ডিফল্ট";
        String tail = Uri.parse(uri).getLastPathSegment();
        return tail == null ? "নির্বাচিত অডিও" : Uri.decode(tail);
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
            toast("বাজছে — থামাতে আবার চাপুন");
        } catch (Throwable e) {
            toast("অডিও বাজানো গেল না");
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
        texts.addView(Ui.text(this, label, 16f, true));
        if (subtitle != null) texts.addView(Ui.mutedText(this, subtitle, 13f));
        row.addView(texts);
        Switch sw = new Switch(this);
        sw.setChecked(Store.b(this, key, def));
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
        final TextView title = Ui.text(this, "", 15.5f, true);
        parent.addView(title);
        SeekBar bar = new SeekBar(this);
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
