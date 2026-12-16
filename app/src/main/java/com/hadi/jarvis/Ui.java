package com.hadi.jarvis;

import android.content.Context;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.text.InputType;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * Minimal professional programmatic UI kit (ChatGPT/Gemini/Drive style). Framework only, no AndroidX.
 * Theme is real: Store "theme" = "dark" | "light" | "system" (default).
 * Every colour below resolves against the active theme at call time, so a
 * theme change + Activity.recreate() re-skins the whole app.
 */
public final class Ui {

    private Ui() {}

    // ---- Brand constants (theme-independent accents) -----------------------
    public static final int ACCENT = 0xFF0F766E;      // one calm teal accent
    public static final int ACCENT_2 = 0xFF0F766E;
    public static final int ACCENT_3 = 0xFF0F766E;
    public static final int SUCCESS = 0xFF15803D;
    public static final int WARNING = 0xFFB45309;
    public static final int DANGER = 0xFFB91C1C;
    public static final int ON_ACCENT = 0xFFFFFFFF;

    /** Palette snapshot for callers that prefer a struct over methods. */
    public static final class Colors {
        public final boolean dark;
        public final int bgTop, bgMid, bgBottom, surface, surfaceStrong, stroke;
        public final int text, muted, faint, accent, accent2, onAccent;
        public final int success, warning, danger, inputFill, navFill;

        Colors(Context c) {
            dark = isDark(c);
            if (dark) {
                bgTop = 0xFF111111; bgMid = 0xFF111111; bgBottom = 0xFF111111;
                surface = 0xFF1C1C1E; surfaceStrong = 0xFF1C1C1E; stroke = 0xFF2C2C2E;
                text = 0xFFF5F5F4; muted = 0xFFA8A29E; faint = 0xFF78716C;
                inputFill = 0xFF262626; navFill = 0xFF1C1C1E;
            } else {
                bgTop = 0xFFFAFAF9; bgMid = 0xFFFAFAF9; bgBottom = 0xFFFAFAF9;
                surface = 0xFFFFFFFF; surfaceStrong = 0xFFFFFFFF; stroke = 0xFFE7E5E4;
                text = 0xFF1C1917; muted = 0xFF57534E; faint = 0xFFA8A29E;
                inputFill = 0xFFF5F5F4; navFill = 0xFFFFFFFF;
            }
            accent = ACCENT; accent2 = ACCENT_2; onAccent = ON_ACCENT;
            success = SUCCESS; warning = WARNING; danger = DANGER;
        }
    }

    public static Colors colors(Context c) { return new Colors(c); }

    // ---- Theme -------------------------------------------------------------
    public static boolean isDark(Context c) {
        if (c == null) return false;
        String t = "system";
        try { t = Store.s(c, "theme", "system"); } catch (Throwable ignored) {}
        if ("dark".equals(t)) return true;
        if ("light".equals(t)) return false;
        int mode = c.getResources().getConfiguration().uiMode
                & Configuration.UI_MODE_NIGHT_MASK;
        return mode == Configuration.UI_MODE_NIGHT_YES;
    }

    public static int bgTop(Context c)    { return colors(c).bgTop; }
    public static int surface(Context c)  { return colors(c).surface; }
    public static int stroke(Context c)   { return colors(c).stroke; }
    public static int textColor(Context c){ return colors(c).text; }
    public static int muted(Context c)    { return colors(c).muted; }
    public static int accent(Context c)   { return ACCENT; }

    // ---- Metrics -----------------------------------------------------------
    public static int dp(Context c, int v) {
        if (c == null) return v;
        return Math.round(TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_DIP, v, c.getResources().getDisplayMetrics()));
    }

    public static LinearLayout.LayoutParams matchWrap() {
        return new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
    }

    public static LinearLayout.LayoutParams wrapWrap() {
        return new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
    }

    public static LinearLayout.LayoutParams weight(float w) {
        return new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, w);
    }

    /** Vertical spacer of the given dp height. */
    public static View spacer(Context c, int heightDp) {
        View v = new View(c);
        v.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(c, heightDp)));
        return v;
    }

    // ---- Backgrounds -------------------------------------------------------
    /** Full-screen diagonal gradient the glass floats on. */
    public static GradientDrawable background(Context c) {
        Colors col = colors(c);
        GradientDrawable g = new GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                new int[]{col.bgTop, col.bgMid, col.bgBottom});
        g.setGradientType(GradientDrawable.LINEAR_GRADIENT);
        return g;
    }

    /** Translucent rounded glass fill with a hairline light stroke. */
    public static GradientDrawable glass(Context c, int radiusDp) {
        Colors col = colors(c);
        GradientDrawable g = new GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                new int[]{col.surfaceStrong, col.surface});
        g.setShape(GradientDrawable.RECTANGLE);
        g.setCornerRadius(dp(c, radiusDp));
        g.setStroke(Math.max(1, dp(c, 1)), col.stroke);
        return g;
    }

    public static GradientDrawable pill(Context c, int fill) {
        GradientDrawable g = new GradientDrawable();
        g.setShape(GradientDrawable.RECTANGLE);
        g.setCornerRadius(dp(c, 999));
        g.setColor(fill);
        return g;
    }

    public static GradientDrawable accentPill(Context c) {
        GradientDrawable g = new GradientDrawable(
                GradientDrawable.Orientation.LEFT_RIGHT,
                new int[]{ACCENT, ACCENT});
        g.setShape(GradientDrawable.RECTANGLE);
        g.setCornerRadius(dp(c, 999));
        return g;
    }

    // ---- Building blocks ---------------------------------------------------
    /** Glass card: vertical LinearLayout, padded, elevated, full width. */
    public static LinearLayout card(Context c) {
        LinearLayout card = new LinearLayout(c);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(glass(c, 20));
        int p = dp(c, 20);
        card.setPadding(p, p, p, p);
        card.setElevation(dp(c, 1));
        LinearLayout.LayoutParams lp = matchWrap();
        lp.setMargins(0, 0, 0, dp(c, 16));
        card.setLayoutParams(lp);
        return card;
    }

    /** Horizontal row, vertically centred. */
    public static LinearLayout row(Context c) {
        LinearLayout r = new LinearLayout(c);
        r.setOrientation(LinearLayout.HORIZONTAL);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setBaselineAligned(false);
        r.setLayoutParams(matchWrap());
        return r;
    }

    public static TextView text(Context c, String s, float sizeSp, boolean bold) {
        TextView t = new TextView(c);
        t.setText(s == null ? "" : s);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sizeSp);
        t.setTextColor(colors(c).text);
        t.setTypeface(Typeface.create("sans", bold ? Typeface.BOLD : Typeface.NORMAL));
        t.setLineSpacing(dp(c, 2), 1.12f);
        t.setIncludeFontPadding(true);
        t.setLayoutParams(matchWrap());
        return t;
    }

    public static TextView mutedText(Context c, String s, float sizeSp) {
        TextView t = text(c, s, sizeSp, false);
        t.setTextColor(colors(c).muted);
        return t;
    }

    /** Small uppercase-ish section label above a card. */
    public static TextView section(Context c, String s) {
        TextView t = text(c, s, 13f, true);
        t.setTextColor(colors(c).muted);
        t.setLetterSpacing(0.08f);
        LinearLayout.LayoutParams lp = matchWrap();
        lp.setMargins(dp(c, 4), dp(c, 10), 0, dp(c, 8));
        t.setLayoutParams(lp);
        return t;
    }

    /** Primary gradient pill button. */
    public static Button button(Context c, String label, View.OnClickListener onClick) {
        Button b = baseButton(c, label);
        b.setBackground(pressed(c, solid(c, ACCENT, 14)));
        b.setTextColor(ON_ACCENT);
        b.setOnClickListener(onClick);
        return b;
    }

    /** Quiet glass pill button for secondary actions. */
    public static Button ghostButton(Context c, String label, View.OnClickListener onClick) {
        Button b = baseButton(c, label);
        b.setBackground(pressed(c, outline(c, 14)));
        b.setTextColor(colors(c).text);
        b.setOnClickListener(onClick);
        return b;
    }

    public static GradientDrawable solid(Context c, int fill, int radiusDp) {
        GradientDrawable g = new GradientDrawable();
        g.setShape(GradientDrawable.RECTANGLE);
        g.setCornerRadius(dp(c, radiusDp));
        g.setColor(fill);
        return g;
    }

    public static GradientDrawable outline(Context c, int radiusDp) {
        Colors col = colors(c);
        GradientDrawable g = new GradientDrawable();
        g.setShape(GradientDrawable.RECTANGLE);
        g.setCornerRadius(dp(c, radiusDp));
        g.setColor(col.surface);
        g.setStroke(Math.max(1, dp(c, 1)), col.stroke);
        return g;
    }

    private static Button baseButton(Context c, String label) {
        Button b = new Button(c);
        b.setText(label);
        b.setAllCaps(false);
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14.5f);
        b.setTypeface(Typeface.create("sans-medium", Typeface.NORMAL));
        b.setMinHeight(dp(c, 48));
        b.setSingleLine(true);
        b.setEllipsize(android.text.TextUtils.TruncateAt.END);
        b.setGravity(Gravity.CENTER);
        b.setPadding(dp(c, 16), dp(c, 8), dp(c, 16), dp(c, 8));
        b.setElevation(dp(c, 0));
        b.setStateListAnimator(null);
        LinearLayout.LayoutParams lp = matchWrap();
        lp.setMargins(0, dp(c, 4), 0, dp(c, 4));
        b.setLayoutParams(lp);
        return b;
    }

    private static StateListDrawable pressed(Context c, GradientDrawable normal) {
        GradientDrawable down = normal; try { normal.mutate(); } catch (Throwable ignored) {}
        // Rebuild a dimmer copy for the pressed state.
        GradientDrawable dim = new GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                new int[]{0x66000000, 0x66000000});
        dim.setCornerRadius(dp(c, 14));
        StateListDrawable s = new StateListDrawable();
        s.addState(new int[]{android.R.attr.state_pressed}, dim);
        s.addState(new int[]{}, down);
        return s;
    }

    /** Glass text field with Bangla-friendly defaults. */
    public static EditText input(Context c, String hint) {
        Colors col = colors(c);
        EditText e = new EditText(c);
        e.setHint(hint);
        e.setHintTextColor(col.faint);
        e.setTextColor(col.text);
        e.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f);
        e.setTypeface(Typeface.create("sans", Typeface.NORMAL));
        e.setInputType(InputType.TYPE_CLASS_TEXT
                | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
                | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        e.setMinHeight(dp(c, 52));
        e.setGravity(Gravity.CENTER_VERTICAL);
        int p = dp(c, 16);
        e.setPadding(p, dp(c, 12), p, dp(c, 12));
        GradientDrawable g = new GradientDrawable();
        g.setShape(GradientDrawable.RECTANGLE);
        g.setCornerRadius(dp(c, 14));
        g.setColor(col.inputFill);
        g.setStroke(Math.max(1, dp(c, 1)), col.stroke);
        e.setBackground(g);
        LinearLayout.LayoutParams lp = matchWrap();
        lp.setMargins(0, dp(c, 4), 0, dp(c, 4));
        e.setLayoutParams(lp);
        return e;
    }

    /** Small status chip, e.g. "চালু" / "বন্ধ". */
    public static TextView chip(Context c, String label, boolean on) {
        TextView t = text(c, label, 12.5f, true);
        t.setGravity(Gravity.CENTER);
        t.setTextColor(on ? ON_ACCENT : colors(c).muted);
        t.setSingleLine(true);
        t.setBackground(solid(c, on ? ACCENT : colors(c).inputFill, 999));
        t.setPadding(dp(c, 12), dp(c, 5), dp(c, 12), dp(c, 5));
        t.setLayoutParams(wrapWrap());
        return t;
    }

    public static View divider(Context c) {
        View v = new View(c);
        v.setBackgroundColor(colors(c).stroke);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, dp(c, 1)));
        lp.setMargins(0, dp(c, 10), 0, dp(c, 10));
        v.setLayoutParams(lp);
        return v;
    }

    /** Tappable menu row: icon glyph + title + subtitle + chevron. */
    public static LinearLayout menuRow(Context c, String glyph, String title,
                                       String subtitle, View.OnClickListener onClick) {
        LinearLayout r = row(c);
        r.setBackground(outline(c, 14));
        LinearLayout.LayoutParams rlp = matchWrap();
        rlp.setMargins(0, dp(c, 4), 0, dp(c, 4));
        r.setLayoutParams(rlp);
        r.setPadding(dp(c, 16), dp(c, 14), dp(c, 16), dp(c, 14));
        r.setMinimumHeight(dp(c, 64));
        r.setClickable(true);
        r.setFocusable(true);
        r.setOnClickListener(onClick);


        LinearLayout texts = new LinearLayout(c);
        texts.setOrientation(LinearLayout.VERTICAL);
        texts.setLayoutParams(weight(1f));
        texts.addView(text(c, title, 16f, true));
        if (subtitle != null && !subtitle.isEmpty()) {
            texts.addView(mutedText(c, subtitle, 13f));
        }
        r.addView(texts);

        TextView chev = text(c, "›", 22f, false);
        chev.setTextColor(colors(c).faint);
        chev.setLayoutParams(wrapWrap());
        r.addView(chev);
        return r;
    }

    /** Applies a translucent glass look to any view (nav bar, header). */
    public static void glassify(Context c, View v, int radiusDp) {
        v.setBackground(glass(c, radiusDp));
        v.setElevation(dp(c, 2));
    }

    public static int withAlpha(int color, int alpha) {
        return Color.argb(alpha, Color.red(color), Color.green(color), Color.blue(color));
    }

    /** Small real button (solid bg) for list-row actions like Call/Delete. */
    public static Button smallButton(Context c, String label, boolean primary,
                                     View.OnClickListener onClick) {
        Button b = primary ? button(c, label, onClick) : ghostButton(c, label, onClick);
        b.setMinHeight(dp(c, 44));
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f);
        b.setPadding(dp(c, 14), dp(c, 6), dp(c, 14), dp(c, 6));
        LinearLayout.LayoutParams lp = wrapWrap();
        lp.setMargins(dp(c, 8), dp(c, 4), 0, dp(c, 4));
        b.setLayoutParams(lp);
        return b;
    }

    /** Stat card: label, big value, detail — Phone/Home dashboards. */
    public static LinearLayout statCard(Context c, String label, String value, String detail) {
        LinearLayout card = card(c);
        card.addView(section(c, label));
        TextView v = text(c, value == null ? "—" : value, 22f, true);
        card.addView(v);
        if (detail != null && !detail.isEmpty()) card.addView(mutedText(c, detail, 13.5f));
        return card;
    }

    /** Label/value row inside a card. */
    public static LinearLayout valueRow(Context c, String label, String value) {
        LinearLayout r = row(c);
        TextView l = mutedText(c, label, 14.5f);
        l.setLayoutParams(weight(1f));
        r.addView(l);
        TextView v = text(c, value == null ? "—" : value, 15f, true);
        v.setLayoutParams(wrapWrap());
        r.addView(v);
        return r;
    }

    /** List row card: title + subtitle + action buttons row. */
    public static LinearLayout listCard(Context c, String title, String subtitle) {
        LinearLayout card = card(c);
        card.addView(text(c, title == null ? "" : title, 16.5f, true));
        if (subtitle != null && !subtitle.isEmpty())
            card.addView(mutedText(c, subtitle, 13.5f));
        return card;
    }

    /** Horizontal progress bar, 0..100. */
    public static android.widget.ProgressBar progress(Context c, int pct) {
        android.widget.ProgressBar pb = new android.widget.ProgressBar(
                c, null, android.R.attr.progressBarStyleHorizontal);
        pb.setMax(100);
        pb.setProgress(Math.max(0, Math.min(100, pct)));
        LinearLayout.LayoutParams lp = matchWrap();
        lp.setMargins(0, dp(c, 8), 0, dp(c, 4));
        pb.setLayoutParams(lp);
        return pb;
    }
}
