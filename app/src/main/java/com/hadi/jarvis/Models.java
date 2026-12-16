package com.hadi.jarvis;

import android.app.Activity;
import android.app.ActivityManager;
import android.content.Context;
import android.content.Intent;
import android.database.Cursor;
import android.graphics.Typeface;
import android.net.Uri;
import android.provider.OpenableColumns;
import android.text.Editable;
import android.text.TextWatcher;
import android.util.TypedValue;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.security.MessageDigest;
import java.util.Arrays;
import java.util.Comparator;
import java.util.Locale;

/**
 * Models screen. The main view is deliberately plain: a short header and
 * one list row per bundled model (name, role and size, Ready / Not
 * downloaded, one Download / Re-download / Ready button, and small
 * Use / Delete text buttons once the model is ready). The progress bar
 * only appears while a download is running.
 *
 * Everything else - downloaded files, importing a file from the phone,
 * Hugging Face and custom-URL downloads, and the RAM / threads / context
 * settings - lives in a single "Advanced" section at the bottom that is
 * collapsed by default. All fields there stay editable; nothing is
 * hardcoded beyond the bundled defaults below.
 *
 * Selection is saved as Store "model_<role>" (absolute path of the main
 * file) plus "model_<role>_id".
 */
public final class Models {
    private static final int REQ_IMPORT = 9911;

    private static String pendingRole = "slm";
    private static TextView statusRef;
    private static ProgressBar progressRef;
    private static LinearLayout boxRef;
    /** Advanced section starts collapsed; kept across refreshes. */
    private static boolean advancedOpen = false;
    /** One-off message shown in the header on the next screen build. */
    private static String flash = null;

    public interface ProgressCb {
        void onProgress(long got, long total);
    }

    /**
     * Called by JarvisService while a download runs. pct 0-99 means
     * downloading, 100 means finished, -1 means failed (or the total
     * size is unknown, in which case msg still says "Downloading ...").
     */
    public static void notifyStatus(String msg, int pct) {
        try {
            final TextView t = statusRef;
            final ProgressBar pb = progressRef;
            final LinearLayout box = boxRef;
            if (t == null) return;
            t.post(() -> {
                if (pct >= 0 && pct < 100) {
                    t.setText("Downloading... " + pct + "%");
                    t.setVisibility(View.VISIBLE);
                    if (pb != null) {
                        pb.setVisibility(View.VISIBLE);
                        pb.setProgress(pct);
                    }
                } else if (pct >= 100) {
                    flash = null;
                    if (pb != null) pb.setVisibility(View.GONE);
                    t.setVisibility(View.GONE);
                    // Rebuild so rows flip to Ready / Use right away.
                    if (box != null && box.getParent() != null
                            && box.getContext() instanceof Activity) {
                        screen((Activity) box.getContext(), box);
                    }
                } else {
                    flash = null;
                    if (pb != null) pb.setVisibility(View.GONE);
                    t.setText(cleanStatus(msg));
                    t.setVisibility(View.VISIBLE);
                }
            });
        } catch (Throwable ignored) {
        }
    }

    /** Turns a stored service status into a short English line. */
    private static String cleanStatus(String msg) {
        if (msg == null) return "";
        if (msg.startsWith("Download error")) {
            String detail = msg.substring("Download error".length());
            if (detail.startsWith(":")) detail = detail.substring(1);
            int cut = detail.indexOf(" (");
            if (cut >= 0) detail = detail.substring(0, cut);
            detail = detail.trim();
            return "Download failed" + (detail.isEmpty() ? "" : ": " + detail)
                    + ". Tap Download to resume.";
        }
        return msg;
    }

    public static final String[][] MODELS={{"stt-bn-zipformer","stt","Zipformer Bangla STT (streaming)","90"},
    {"stt-en-small","stt","English small STT","69"},
    {"slm-qwen25-05b","slm","Qwen2.5-0.5B-Instruct (quantized)","491"},
    {"tts-bn-mms","tts","MMS Bangla TTS (VITS)","114"}};
    public static final String[][][] FILES={{{"encoder.onnx","https://huggingface.co/csukuangfj2/sherpa-onnx-streaming-zipformer-bn-vosk-2026-02-09/resolve/a7c3c1547450a7c546c876be9ca8a6ab54464423/encoder.onnx","90994145","779f2412d6fa56f76be9fe71349cdf3edd10434ae9b1fc5e49834fb904320516"},{"decoder.onnx","https://huggingface.co/csukuangfj2/sherpa-onnx-streaming-zipformer-bn-vosk-2026-02-09/resolve/a7c3c1547450a7c546c876be9ca8a6ab54464423/decoder.onnx","2093080","fc03e8ca154593b95748198a56de115d4e6048d97c41692f93dfefb05f3693b4"},{"joiner.onnx","https://huggingface.co/csukuangfj2/sherpa-onnx-streaming-zipformer-bn-vosk-2026-02-09/resolve/a7c3c1547450a7c546c876be9ca8a6ab54464423/joiner.onnx","1026462","1df7319f4f9c36d7130cacaf629e1d52e904070e7a14bca9d4f209edeb162da6"},{"tokens.txt","https://huggingface.co/csukuangfj2/sherpa-onnx-streaming-zipformer-bn-vosk-2026-02-09/resolve/a7c3c1547450a7c546c876be9ca8a6ab54464423/tokens.txt","6252","6f3a4d64d7da07e7dd7f3fd679e07607be3ec149d1b807726dbb8bbcc80a9fe1"},{"bpe.model","https://huggingface.co/csukuangfj2/sherpa-onnx-streaming-zipformer-bn-vosk-2026-02-09/resolve/a7c3c1547450a7c546c876be9ca8a6ab54464423/bpe.model","8485","c0581bb51956c647018fc6c0d6b625e203ca7b6460ea054d76582dc8aee0c8ad"}},
    {{"encoder-epoch-99-avg-1-chunk-16-left-64.int8.onnx","https://huggingface.co/csukuangfj/sherpa-onnx-streaming-zipformer-en-2023-06-26/resolve/672fbf1b30579d6585301139bb363f42a0ad4a24/encoder-epoch-99-avg-1-chunk-16-left-64.int8.onnx","71082637","0d072fd4ef956294ba9db9e9a71a541ac70659095ec4934c8453d8b2fe740187"},{"decoder-epoch-99-avg-1-chunk-16-left-64.int8.onnx","https://huggingface.co/csukuangfj/sherpa-onnx-streaming-zipformer-en-2023-06-26/resolve/672fbf1b30579d6585301139bb363f42a0ad4a24/decoder-epoch-99-avg-1-chunk-16-left-64.int8.onnx","1307236","98da299f471e38bb4e1a8df579b8cc9122d6039576a77e357b3c60f17dd83b02"},{"joiner-epoch-99-avg-1-chunk-16-left-64.int8.onnx","https://huggingface.co/csukuangfj/sherpa-onnx-streaming-zipformer-en-2023-06-26/resolve/672fbf1b30579d6585301139bb363f42a0ad4a24/joiner-epoch-99-avg-1-chunk-16-left-64.int8.onnx","259335","d944208d660d67c8d72cd2acaeac971fa5ceb8c80e76c1968148846fedd6e297"},{"tokens.txt","https://huggingface.co/csukuangfj/sherpa-onnx-streaming-zipformer-en-2023-06-26/resolve/672fbf1b30579d6585301139bb363f42a0ad4a24/tokens.txt","5048","49e3c2646595fd907228b3c6787069658f67b17377c60aeb8619c4551b2316fb"},{"bpe.model","https://huggingface.co/csukuangfj/sherpa-onnx-streaming-zipformer-en-2023-06-26/resolve/672fbf1b30579d6585301139bb363f42a0ad4a24/bpe.model","244865","c53433de083c4a6ad12d034550ef22de68cec62c4f58932a7b6b8b2f1e743fa5"}},
    {{"qwen2.5-0.5b-instruct-q4_k_m.gguf","https://huggingface.co/Qwen/Qwen2.5-0.5B-Instruct-GGUF/resolve/9217f5db79a29953eb74d5343926648285ec7e67/qwen2.5-0.5b-instruct-q4_k_m.gguf","491400032","74a4da8c9fdbcd15bd1f6d01d621410d31c6fc00986f5eb687824e7b93d7a9db"}},
    {{"model.onnx","https://huggingface.co/sriram09764/itantra-tts-onnx/resolve/d1ab0f5bbebd864ddc754e3f28e51cae1fc28c44/bn/model.onnx","114417798","e59dbbb2c32aee0c1cdbf3bc4113e89761552c775090f8747fa1d11d7514b507"},{"tokens.txt","https://huggingface.co/sriram09764/itantra-tts-onnx/resolve/d1ab0f5bbebd864ddc754e3f28e51cae1fc28c44/bn/tokens.txt","554","dccea18a779700cf02507b18ae5a7c77f382a25802ed671bd9c28fa82635a031"},{"config.json","https://huggingface.co/sriram09764/itantra-tts-onnx/resolve/d1ab0f5bbebd864ddc754e3f28e51cae1fc28c44/bn/config.json","148","4b4d92ed839bbc1d810b5228b34f317a340e7a4fbfa504957ea9b14c53dd9d2e"}}};

    private Models() {
    }

    public static File dir(Context c) {
        File d = new File(c.getFilesDir(), "models");
        if (!d.exists()) d.mkdirs();
        return d;
    }

    public static long ramGb(Context c) {
        try {
            ActivityManager am = (ActivityManager) c.getSystemService(Context.ACTIVITY_SERVICE);
            ActivityManager.MemoryInfo mi = new ActivityManager.MemoryInfo();
            am.getMemoryInfo(mi);
            return Math.max(1, Math.round(mi.totalMem / 1073741824.0));
        } catch (Throwable t) {
            return 8;
        }
    }

    public static String tier(Context c) {
        long r = ramGb(c);
        if (r <= 4) return "4 GB tier: 0.5B model, 2 threads, 1024 context";
        if (r <= 8) return "8 GB tier: 0.5B-1.5B model, 4 threads, 2048 context";
        return "12 GB+ tier: up to 3B model, 6 threads, 4096 context";
    }

    private static void applyTier(Activity a) {
        long r = ramGb(a);
        Store.putI(a, "model_threads", r <= 4 ? 2 : r <= 8 ? 4 : 6);
        Store.putI(a, "model_context", r <= 4 ? 1024 : r <= 8 ? 2048 : 4096);
        Store.put(a, "model_tier", tier(a));
    }

    private static boolean ready(Context c, int i) {
        for (String[] f : FILES[i]) {
            File x = new File(dir(c), MODELS[i][0] + "__" + f[0]);
            if (!x.exists() || x.length() != Long.parseLong(f[2])) return false;
        }
        return true;
    }

    private static File mainFile(Context c, int i) {
        return new File(dir(c), MODELS[i][0] + "__" + FILES[i][0][0]);
    }

    private static boolean isSelected(Context c, int i) {
        String s = Store.s(c, "model_" + MODELS[i][1], "");
        return s != null && s.equals(mainFile(c, i).getAbsolutePath());
    }

    private static String fmt(long bytes) {
        if (bytes < 1024) return bytes + " B";
        if (bytes < 1048576) return String.format(Locale.US, "%.1f KB", bytes / 1024.0);
        if (bytes < 1073741824L) return String.format(Locale.US, "%.1f MB", bytes / 1048576.0);
        return String.format(Locale.US, "%.2f GB", bytes / 1073741824.0);
    }

    private static String normRole(String r) {
        if (r == null) return "slm";
        r = r.trim().toLowerCase(Locale.US).replaceAll("[^a-z0-9_-]", "");
        return r.isEmpty() ? "slm" : r;
    }

    private static String roleLabel(String role) {
        if ("stt".equals(role)) return "Speech to text";
        if ("tts".equals(role)) return "Text to speech";
        if ("slm".equals(role)) return "Small language model";
        if ("llm".equals(role)) return "Large language model";
        return role.toUpperCase(Locale.US);
    }

    private static String inferRole(Activity a, String name) {
        int ix = name.indexOf("__");
        String pre = ix > 0 ? name.substring(0, ix) : "";
        if ("stt".equals(pre) || "tts".equals(pre) || "slm".equals(pre) || "llm".equals(pre)) {
            return pre;
        }
        for (String[] m : MODELS) if (m[0].equals(pre)) return m[1];
        return normRole(Store.s(a, "hf_role", "slm"));
    }

    private static void setStatus(Activity a, String msg) {
        Store.put(a, "download_status", msg);
        flash = msg;
        final TextView t = statusRef;
        if (t != null) {
            t.post(() -> {
                t.setText(msg);
                t.setVisibility(msg == null || msg.isEmpty() ? View.GONE : View.VISIBLE);
            });
        }
    }

    private static void toast(Activity a, String msg) {
        Toast.makeText(a, msg, Toast.LENGTH_SHORT).show();
    }

    private static void refresh(Activity a) {
        if (boxRef != null && boxRef.getParent() != null) screen(a, boxRef);
    }

    private static void select(Activity a, String role, File f, String id, String display) {
        Store.put(a, "model_" + role, f.getAbsolutePath());
        Store.put(a, "model_" + role + "_id", id);
        setStatus(a, "In use: " + display + " (" + roleLabel(role) + ")");
        refresh(a);
    }

    /** Quiet text-only button for row actions such as Use and Delete. */
    private static Button textButton(Activity a, String label, boolean danger,
                                     View.OnClickListener onClick) {
        Button b = new Button(a);
        b.setText(label);
        b.setAllCaps(false);
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f);
        b.setTypeface(Typeface.create("sans-medium", Typeface.NORMAL));
        b.setTextColor(danger ? Ui.DANGER : Ui.accent(a));
        b.setBackgroundColor(0);
        b.setStateListAnimator(null);
        b.setMinHeight(Ui.dp(a, 44));
        b.setMinWidth(0);
        b.setPadding(Ui.dp(a, 8), 0, Ui.dp(a, 8), 0);
        b.setLayoutParams(Ui.wrapWrap());
        b.setOnClickListener(onClick);
        return b;
    }

    private static TextView heading(Activity a, String s) {
        TextView t = Ui.text(a, s, 15f, true);
        LinearLayout.LayoutParams lp = Ui.matchWrap();
        lp.setMargins(0, Ui.dp(a, 4), 0, Ui.dp(a, 4));
        t.setLayoutParams(lp);
        return t;
    }

    private static TextView fieldLabel(Activity a, String s) {
        TextView t = Ui.text(a, s, 13f, true);
        t.setTextColor(Ui.muted(a));
        LinearLayout.LayoutParams lp = Ui.matchWrap();
        lp.setMargins(0, Ui.dp(a, 10), 0, 0);
        t.setLayoutParams(lp);
        return t;
    }

    /** Saves an Advanced field as it is typed, so refreshes keep it. */
    private static void watch(final Activity a, EditText e, final String key) {
        e.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
            }

            public void onTextChanged(CharSequence s, int start, int before, int count) {
            }

            public void afterTextChanged(Editable s) {
                Store.put(a, key, s.toString());
            }
        });
    }

    private static LinearLayout labelRow(Activity a, String label, TextView value) {
        LinearLayout r = Ui.row(a);
        TextView l = Ui.text(a, label, 14.5f, true);
        l.setLayoutParams(Ui.weight(1f));
        r.addView(l);
        value.setLayoutParams(Ui.wrapWrap());
        r.addView(value);
        return r;
    }

    private static void startBundled(Activity a, int idx, ProgressBar pb) {
        pb.setVisibility(View.VISIBLE);
        pb.setProgress(0);
        progressRef = pb;
        Store.putI(a, "download_pct", 0);
        setStatus(a, "Downloading " + MODELS[idx][2] + "...");
        JarvisService.downloadModel(a, idx);
    }

    private static void startUrl(Activity a, ProgressBar pb, String url,
                                 String saveName, String displayName) {
        pb.setVisibility(View.VISIBLE);
        pb.setProgress(0);
        progressRef = pb;
        Store.putI(a, "download_pct", 0);
        setStatus(a, "Downloading " + displayName + "...");
        JarvisService.downloadUrl(a, url, saveName);
    }

    public static void screen(final Activity a, LinearLayout box) {
        boxRef = box;
        box.removeAllViews();
        box.setOrientation(LinearLayout.VERTICAL);
        try {
            // ---- Short header ----
            box.addView(Ui.text(a, "Models", 22, true));
            box.addView(Ui.mutedText(a,
                    "Offline models for listening, speaking and thinking.", 13.5f));

            // Status line and progress bar: only while downloading, or
            // for a one-off message / a failed download.
            String stored = Store.s(a, "download_status", "");
            int pct = Store.i(a, "download_pct", -1);
            boolean downloading = stored != null
                    && stored.startsWith("Downloading") && pct < 100;
            final TextView st = Ui.mutedText(a, "", 13);
            LinearLayout.LayoutParams stLp = Ui.matchWrap();
            stLp.setMargins(0, Ui.dp(a, 6), 0, 0);
            st.setLayoutParams(stLp);
            statusRef = st;
            if (flash != null && !flash.isEmpty()) {
                st.setText(flash);
                flash = null;
            } else if (downloading) {
                st.setText(pct >= 0 ? "Downloading... " + pct + "%" : stored);
            } else if (pct == -1 && stored != null
                    && stored.startsWith("Download error")) {
                st.setText(cleanStatus(stored));
            } else {
                st.setVisibility(View.GONE);
            }
            box.addView(st);
            final ProgressBar pb = Ui.progress(a, Math.max(0, pct));
            progressRef = pb;
            pb.setVisibility(downloading && pct >= 0 ? View.VISIBLE : View.GONE);
            box.addView(pb);

            // ---- One simple list row per bundled model ----
            LinearLayout list = Ui.card(a);
            LinearLayout.LayoutParams listLp =
                    (LinearLayout.LayoutParams) list.getLayoutParams();
            listLp.setMargins(0, Ui.dp(a, 16), 0, Ui.dp(a, 16));
            list.setLayoutParams(listLp);
            for (int i = 0; i < MODELS.length; i++) {
                final int idx = i;
                final String role = MODELS[i][1];
                final boolean isReady = ready(a, i);
                final boolean selected = isSelected(a, i);
                if (i > 0) list.addView(Ui.divider(a));

                LinearLayout rowBox = new LinearLayout(a);
                rowBox.setOrientation(LinearLayout.VERTICAL);
                rowBox.setLayoutParams(Ui.matchWrap());

                LinearLayout top = Ui.row(a);
                TextView name = Ui.text(a, MODELS[i][2], 16, true);
                name.setLayoutParams(Ui.weight(1f));
                top.addView(name);
                if (!isReady) {
                    top.addView(Ui.smallButton(a, "Download", true,
                            v -> startBundled(a, idx, pb)));
                } else if (selected) {
                    top.addView(Ui.smallButton(a, "Ready", false,
                            v -> toast(a, "This model is in use")));
                } else {
                    top.addView(Ui.smallButton(a, "Re-download", false,
                            v -> startBundled(a, idx, pb)));
                }
                rowBox.addView(top);

                rowBox.addView(Ui.mutedText(a,
                        roleLabel(role) + " - " + MODELS[i][3] + " MB - "
                                + (isReady ? "Ready" : "Not downloaded")
                                + (selected ? " - In use" : ""), 13));

                if (isReady) {
                    LinearLayout actions = Ui.row(a);
                    Button use = textButton(a, selected ? "In use" : "Use", false,
                            v -> {
                                if (!selected) {
                                    select(a, role, mainFile(a, idx),
                                            MODELS[idx][0], MODELS[idx][2]);
                                }
                            });
                    if (selected) {
                        use.setEnabled(false);
                        use.setTextColor(Ui.muted(a));
                    }
                    actions.addView(use);
                    actions.addView(textButton(a, "Delete", true, v -> {
                        for (String[] f : FILES[idx]) {
                            new File(dir(a), MODELS[idx][0] + "__" + f[0]).delete();
                            new File(dir(a), MODELS[idx][0] + "__" + f[0] + ".part").delete();
                        }
                        if (isSelected(a, idx)) {
                            Store.put(a, "model_" + role, "");
                            Store.put(a, "model_" + role + "_id", "");
                        }
                        setStatus(a, "Deleted: " + MODELS[idx][2]);
                        refresh(a);
                    }));
                    rowBox.addView(actions);
                }
                list.addView(rowBox);
            }
            box.addView(list);

            // ---- Advanced: collapsed by default ----
            final LinearLayout adv = new LinearLayout(a);
            adv.setOrientation(LinearLayout.VERTICAL);
            adv.setLayoutParams(Ui.matchWrap());
            adv.setVisibility(advancedOpen ? View.VISIBLE : View.GONE);
            final Button advToggle = Ui.ghostButton(a,
                    advancedOpen ? "Hide advanced" : "Advanced", null);
            advToggle.setOnClickListener(v -> {
                advancedOpen = !advancedOpen;
                adv.setVisibility(advancedOpen ? View.VISIBLE : View.GONE);
                advToggle.setText(advancedOpen ? "Hide advanced" : "Advanced");
            });
            box.addView(advToggle);
            buildAdvanced(a, adv, pb);
            box.addView(adv);
        } catch (Throwable t) {
            LinearLayout err = Ui.card(a);
            err.addView(Ui.mutedText(a, "Models page error: " + t.getMessage(), 14));
            err.addView(Ui.button(a, "Try again", v -> refresh(a)));
            box.addView(err);
        }
    }

    /**
     * Everything that used to clutter the main screen: downloaded files,
     * import, Hugging Face, custom URL and device settings.
     */
    private static void buildAdvanced(final Activity a, LinearLayout adv,
                                      final ProgressBar pb) {
        LinearLayout card = Ui.card(a);
        LinearLayout.LayoutParams cardLp =
                (LinearLayout.LayoutParams) card.getLayoutParams();
        cardLp.setMargins(0, Ui.dp(a, 8), 0, Ui.dp(a, 16));
        card.setLayoutParams(cardLp);
        adv.addView(card);

        // ---- Downloaded files: simple name + size rows ----
        card.addView(heading(a, "Downloaded files"));
        File[] fs = dir(a).listFiles();
        if (fs == null || fs.length == 0) {
            card.addView(Ui.mutedText(a, "No files yet.", 13.5f));
        } else {
            Arrays.sort(fs, new Comparator<File>() {
                public int compare(File x, File y) {
                    return x.getName().compareToIgnoreCase(y.getName());
                }
            });
            boolean first = true;
            for (File f : fs) {
                if (!f.isFile()) continue;
                final File fileRef = f;
                final String role = inferRole(a, f.getName());
                final boolean part = f.getName().endsWith(".part");
                final boolean selected =
                        f.getAbsolutePath().equals(Store.s(a, "model_" + role, ""));
                if (!first) card.addView(Ui.divider(a));
                first = false;

                LinearLayout row = Ui.row(a);
                LinearLayout texts = new LinearLayout(a);
                texts.setOrientation(LinearLayout.VERTICAL);
                texts.setLayoutParams(Ui.weight(1f));
                TextView nm = Ui.text(a, f.getName(), 14, false);
                nm.setSingleLine(true);
                nm.setEllipsize(android.text.TextUtils.TruncateAt.END);
                texts.addView(nm);
                texts.addView(Ui.mutedText(a, fmt(f.length())
                        + (part ? " - Partial" : "")
                        + (selected ? " - In use" : ""), 12.5f));
                row.addView(texts);
                if (!part) {
                    Button use = textButton(a, selected ? "In use" : "Use", false,
                            v -> {
                                if (!selected) {
                                    select(a, role, fileRef,
                                            fileRef.getName(), fileRef.getName());
                                }
                            });
                    if (selected) {
                        use.setEnabled(false);
                        use.setTextColor(Ui.muted(a));
                    }
                    row.addView(use);
                }
                row.addView(textButton(a, "Delete", true, v -> {
                    if (fileRef.getAbsolutePath()
                            .equals(Store.s(a, "model_" + role, ""))) {
                        Store.put(a, "model_" + role, "");
                        Store.put(a, "model_" + role + "_id", "");
                    }
                    fileRef.delete();
                    new File(fileRef.getAbsolutePath() + ".part").delete();
                    setStatus(a, "Deleted: " + fileRef.getName());
                    refresh(a);
                }));
                card.addView(row);
            }
        }
        card.addView(textButton(a, "Refresh", false, v -> refresh(a)));

        // ---- Import a file from the phone ----
        card.addView(Ui.divider(a));
        card.addView(heading(a, "Import a file"));
        card.addView(Ui.mutedText(a,
                "Pick a model file from this phone. It will be used for the role below.",
                13));
        card.addView(fieldLabel(a, "Role (stt, tts, slm or llm)"));
        final EditText importRole = Ui.input(a, "slm");
        importRole.setText(Store.s(a, "import_role", "slm"));
        watch(a, importRole, "import_role");
        card.addView(importRole);
        card.addView(Ui.ghostButton(a, "Import file", v -> {
            String role = normRole(importRole.getText().toString());
            Store.put(a, "import_role", role);
            importFile(a, role);
        }));

        // ---- Hugging Face ----
        card.addView(Ui.divider(a));
        card.addView(heading(a, "Hugging Face"));
        card.addView(fieldLabel(a, "Repository (user/model)"));
        final EditText repo = Ui.input(a, "Qwen/Qwen2.5-0.5B-Instruct-GGUF");
        repo.setText(Store.s(a, "hf_repo", ""));
        watch(a, repo, "hf_repo");
        card.addView(repo);
        card.addView(fieldLabel(a, "File name"));
        final EditText file = Ui.input(a, "model.gguf");
        file.setText(Store.s(a, "hf_file", ""));
        watch(a, file, "hf_file");
        card.addView(file);
        card.addView(fieldLabel(a, "Revision"));
        final EditText rev = Ui.input(a, "main");
        rev.setText(Store.s(a, "hf_rev", "main"));
        watch(a, rev, "hf_rev");
        card.addView(rev);
        card.addView(fieldLabel(a, "Role (stt, tts, slm or llm)"));
        final EditText hfRole = Ui.input(a, "slm");
        hfRole.setText(Store.s(a, "hf_role", "slm"));
        watch(a, hfRole, "hf_role");
        card.addView(hfRole);
        card.addView(Ui.button(a, "Download from Hugging Face", v -> {
            String r = repo.getText().toString().trim();
            String f = file.getText().toString().trim();
            String rv = rev.getText().toString().trim();
            String role = normRole(hfRole.getText().toString());
            if (r.isEmpty() || f.isEmpty()) {
                toast(a, "Enter a repository and file name");
                return;
            }
            Store.put(a, "hf_repo", r);
            Store.put(a, "hf_file", f);
            Store.put(a, "hf_rev", rv.isEmpty() ? "main" : rv);
            Store.put(a, "hf_role", role);
            String url = "https://huggingface.co/" + r + "/resolve/"
                    + (rv.isEmpty() ? "main" : rv) + "/" + f.replace(" ", "%20");
            startUrl(a, pb, url, role + "__" + new File(f).getName(),
                    new File(f).getName());
        }));

        // ---- Custom direct URL ----
        card.addView(Ui.divider(a));
        card.addView(heading(a, "Custom URL"));
        card.addView(fieldLabel(a, "Direct download URL"));
        final EditText custom = Ui.input(a, "https://.../model.gguf");
        custom.setText(Store.s(a, "custom_url", ""));
        watch(a, custom, "custom_url");
        card.addView(custom);
        card.addView(fieldLabel(a, "Role (stt, tts, slm or llm)"));
        final EditText cuRole = Ui.input(a, "slm");
        cuRole.setText(Store.s(a, "custom_role", "slm"));
        watch(a, cuRole, "custom_role");
        card.addView(cuRole);
        card.addView(Ui.button(a, "Download from URL", v -> {
            String u = custom.getText().toString().trim();
            String role = normRole(cuRole.getText().toString());
            if (u.isEmpty() || !(u.startsWith("http://") || u.startsWith("https://"))) {
                toast(a, "Enter a valid http or https URL");
                return;
            }
            Store.put(a, "custom_url", u);
            Store.put(a, "custom_role", role);
            String path = Uri.parse(u).getPath();
            String name = path == null ? "" : new File(path).getName();
            if (name == null || name.isEmpty()) name = "custom-model";
            startUrl(a, pb, u, role + "__" + name, name);
        }));

        // ---- Device / RAM settings ----
        card.addView(Ui.divider(a));
        card.addView(heading(a, "Device"));
        card.addView(Ui.mutedText(a, "RAM " + ramGb(a) + " GB - " + tier(a), 13));
        card.addView(Ui.ghostButton(a, "Apply recommended settings", v -> {
            applyTier(a);
            toast(a, "Threads " + Store.i(a, "model_threads", 4)
                    + ", context " + Store.i(a, "model_context", 2048));
            refresh(a);
        }));

        final TextView thVal = Ui.text(a, "", 14.5f, true);
        card.addView(labelRow(a, "Threads", thVal));
        final SeekBar th = new SeekBar(a);
        th.setMax(8);
        th.setProgress(Math.max(1, Math.min(8, Store.i(a, "model_threads", 4))));
        thVal.setText(String.valueOf(th.getProgress()));
        card.addView(th);

        final TextView cxVal = Ui.text(a, "", 14.5f, true);
        card.addView(labelRow(a, "Context size", cxVal));
        final SeekBar cx = new SeekBar(a);
        cx.setMax(32);
        cx.setProgress(Math.max(1, Math.min(32,
                Math.round(Store.i(a, "model_context", 2048) / 256f))));
        cxVal.setText((cx.getProgress() * 256) + " tokens");
        card.addView(cx);

        th.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            public void onProgressChanged(SeekBar s, int p, boolean fromUser) {
                if (p < 1) {
                    s.setProgress(1);
                    p = 1;
                }
                thVal.setText(String.valueOf(p));
            }

            public void onStartTrackingTouch(SeekBar s) {
            }

            public void onStopTrackingTouch(SeekBar s) {
                Store.putI(a, "model_threads", Math.max(1, s.getProgress()));
                toast(a, "Threads saved: " + Math.max(1, s.getProgress()));
            }
        });
        cx.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            public void onProgressChanged(SeekBar s, int p, boolean fromUser) {
                if (p < 1) {
                    s.setProgress(1);
                    p = 1;
                }
                cxVal.setText((p * 256) + " tokens");
            }

            public void onStartTrackingTouch(SeekBar s) {
            }

            public void onStopTrackingTouch(SeekBar s) {
                int val = Math.max(1, s.getProgress()) * 256;
                Store.putI(a, "model_context", val);
                toast(a, "Context saved: " + val + " tokens");
            }
        });
        card.addView(Ui.ghostButton(a, "Save threads and context", v -> {
            Store.putI(a, "model_threads", Math.max(1, th.getProgress()));
            Store.putI(a, "model_context", Math.max(1, cx.getProgress()) * 256);
            toast(a, "Saved - threads " + Store.i(a, "model_threads", 4)
                    + ", context " + Store.i(a, "model_context", 2048) + " tokens");
        }));
    }

    private static void importFile(Activity a, String role) {
        pendingRole = normRole(role);
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType("*/*");
        i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        try {
            a.startActivityForResult(i, REQ_IMPORT);
        } catch (Throwable t) {
            setStatus(a, "Could not open the file picker");
        }
    }

    public static boolean handleResult(Activity a, int req, int res, Intent data) {
        if (req != REQ_IMPORT) return false;
        if (res != Activity.RESULT_OK || data == null || data.getData() == null) return true;
        final Uri uri = data.getData();
        final String role = pendingRole;
        new Thread(() -> {
            try {
                String name = "imported-model";
                Cursor cur = a.getContentResolver().query(uri, null, null, null, null);
                if (cur != null) {
                    if (cur.moveToFirst()) {
                        int ix = cur.getColumnIndex(OpenableColumns.DISPLAY_NAME);
                        if (ix >= 0 && cur.getString(ix) != null) name = cur.getString(ix);
                    }
                    cur.close();
                }
                name = name.replaceAll("[/\\\\]", "_");
                File out = new File(dir(a), role + "__" + name);
                InputStream in = a.getContentResolver().openInputStream(uri);
                if (in == null) throw new Exception("Could not read the file");
                OutputStream os = new FileOutputStream(out);
                byte[] buf = new byte[65536];
                int n;
                while ((n = in.read(buf)) > 0) os.write(buf, 0, n);
                in.close();
                os.close();
                Store.put(a, "model_" + role, out.getAbsolutePath());
                Store.put(a, "model_" + role + "_id", out.getName());
                Store.put(a, "download_status",
                        "Imported and in use: " + out.getName());
                a.runOnUiThread(() -> {
                    flash = "Imported and in use: " + out.getName();
                    toast(a, "Model imported");
                    refresh(a);
                });
            } catch (Throwable t) {
                a.runOnUiThread(() -> setStatus(a, "Import failed: " + t.getMessage()));
            }
        }).start();
        return true;
    }

    public static long fetchResume(Context c,String url,File out,String sha,ProgressCb cb)throws Exception{
     File part=new File(out.getAbsolutePath()+".part");
     long have=part.exists()?part.length():0;
     HttpURLConnection conn=(HttpURLConnection)new URL(url).openConnection();
     conn.setConnectTimeout(30000);conn.setReadTimeout(60000);conn.setInstanceFollowRedirects(true);
     if(have>0)conn.setRequestProperty("Range","bytes="+have+"-");
     int code=conn.getResponseCode();
     boolean append=(code==206&&have>0);
     if(!append)have=0;
     if(code>=400)throw new Exception("HTTP "+code);
     long len=conn.getContentLengthLong();long total=len>0?have+len:0;
     InputStream in=conn.getInputStream();
     OutputStream os=new FileOutputStream(part,append);
     byte[] buf=new byte[65536];int n;long got=have;long lastReport=0;
     while((n=in.read(buf))>0){os.write(buf,0,n);got+=n;
      if(cb!=null&&got-lastReport>524288){lastReport=got;cb.onProgress(got,total);}}
     in.close();os.close();
     if(cb!=null)cb.onProgress(got,total);
     if(sha!=null&&!sha.isEmpty()){
      MessageDigest md=MessageDigest.getInstance("SHA-256");
      InputStream fin=new FileInputStream(part);byte[] b2=new byte[65536];int m;
      while((m=fin.read(b2))>0)md.update(b2,0,m);fin.close();
      StringBuilder sb=new StringBuilder();for(byte b:md.digest())sb.append(String.format("%02x",b));
      if(!sb.toString().equalsIgnoreCase(sha)){part.delete();throw new Exception("SHA-256 mismatch, file deleted");}}
     if(out.exists())out.delete();
     if(!part.renameTo(out))throw new Exception("Could not save the file");
     return got;}
}
