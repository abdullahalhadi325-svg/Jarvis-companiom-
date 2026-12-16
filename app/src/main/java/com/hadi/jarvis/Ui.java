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

import java.util.Locale;

/**
 * Dark premium AI-assistant UI kit. Framework only, no AndroidX, API 29 safe.
 *
 * Design language: near-black background, subtle flat cards with a hairline
 * stroke and generous 20dp corners, comfortable spacing, and exactly ONE
 * accent — indigo — reserved for the primary action, on-state chips,
 * selection and focus. No gradients, no glass, no shiny clutter; everything
 * else stays neutral. Light theme is the same system on clean white.
 *
 * Theme is real: Store "theme" = "dark" | "light" | "system" (default).
 * Every colour resolves against the active theme at call time, so a theme
 * change + Activity.recreate() re-skins the whole app.
 */
public final class Ui {

    private Ui() {}

    // ---- Brand constants ----------------------------------------------------
    // The single accent: indigo. ACCENT_2/3 kept for API compatibility and
    // deliberately identical — there is no second brand colour.
    public static final int ACCENT = 0xFF6366F1;
    public static final int ACCENT_2 = 0xFF6366F1;
    public static final int ACCENT_3 = 0xFF6366F1;
    // Semantic status colours only; never decorative.
    public static final int SUCCESS = 0xFF4C7A57;
    public static final int WARNING = 0xFF9A6B2F;
    public static final int DANGER = 0xFFA4443C;
    public static final int ON_ACCENT = 0xFFFFFFFF;

    /** Palette snapshot for callers that prefer a struct over methods. */
    public static final class Colors {
        public final boolean dark;
        public final int bgTop, bgMid, bgBottom, surface, surfaceStrong, stroke;
        public final int text, muted, faint, accent, accent2, onAccent;
        public final int success, warning, danger, inputFill, navFill;
        /** Primary button: solid accent, white label, calm in both themes. */
        public final int primaryFill, primaryText;
        /** Very quiet indigo tint (avatar circles); accent text sits on it. */
        public final int accentSoft;

        Colors(Context c) {
            dark = isDark(c);
            if (dark) {
                bgTop = 0xFF0A0A0A; bgMid = 0xFF0A0A0A; bgBottom = 0xFF0A0A0A;
                surface = 0xFF1A1A1A; surfaceStrong = 0xFF222222; stroke = 0xFF262626;
                text = 0xFFFAFAFA; muted = 0xFFA3A3A3; faint = 0xFF737373;
                inputFill = 0xFF121212; navFill = 0xFF111111;
                accentSoft = 0xFF1E1F3D;
            } else {
                bgTop = 0xFFFFFFFF; bgMid = 0xFFFFFFFF; bgBottom = 0xFFFFFFFF;
                surface = 0xFFFAFAFA; surfaceStrong = 0xFFF5F5F5; stroke = 0xFFE5E5E5;
                text = 0xFF0A0A0A; muted = 0xFF525252; faint = 0xFFA3A3A3;
                inputFill = 0xFFF5F5F5; navFill = 0xFFFFFFFF;
                accentSoft = 0xFFEEF2FF;
            }
            accent = ACCENT; accent2 = ACCENT; onAccent = ON_ACCENT;
            primaryFill = ACCENT; primaryText = ON_ACCENT;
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
    public static int accent(Context c)   { return colors(c).accent; }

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
    /** Flat full-screen background — one calm near-black (or white) colour. */
    public static GradientDrawable background(Context c) {
        GradientDrawable g = new GradientDrawable();
        g.setShape(GradientDrawable.RECTANGLE);
        g.setColor(colors(c).bgTop);
        return g;
    }

    /** Flat card surface with a hairline stroke (no gradient, no glass). */
    public static GradientDrawable glass(Context c, int radiusDp) {
        Colors col = colors(c);
        return shape(c, col.surface, radiusDp, col.stroke);
    }

    public static GradientDrawable pill(Context c, int fill) {
        return shape(c, fill, 999, 0);
    }

    public static GradientDrawable accentPill(Context c) {
        return pill(c, colors(c).accent);
    }

    public static GradientDrawable solid(Context c, int fill, int radiusDp) {
        return shape(c, fill, radiusDp, 0);
    }

    public static GradientDrawable outline(Context c, int radiusDp) {
        Colors col = colors(c);
        return shape(c, col.surface, radiusDp, col.stroke);
    }

    private static GradientDrawable shape(Context c, int fill, int radiusDp, int strokeColor) {
        GradientDrawable g = new GradientDrawable();
        g.setShape(GradientDrawable.RECTANGLE);
        g.setCornerRadius(dp(c, radiusDp));
        g.setColor(fill);
        if (strokeColor != 0) g.setStroke(Math.max(1, dp(c, 1)), strokeColor);
        return g;
    }

    // ---- Building blocks ---------------------------------------------------
    /** Flat card: 20dp corners, hairline stroke, comfortable 20dp padding. */
    public static LinearLayout card(Context c) {
        LinearLayout card = new LinearLayout(c);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(glass(c, 20));
        int p = dp(c, 20);
        card.setPadding(p, p, p, p);
        card.setElevation(0);
        LinearLayout.LayoutParams lp = matchWrap();
        lp.setMargins(0, 0, 0, dp(c, 14));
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
        // Titles are medium weight, never heavy bold.
        t.setTypeface(Typeface.create(bold ? "sans-medium" : "sans",
                Typeface.NORMAL));
        t.setLineSpacing(dp(c, 3), 1.15f);
        t.setIncludeFontPadding(true);
        t.setLayoutParams(matchWrap());
        return t;
    }

    public static TextView mutedText(Context c, String s, float sizeSp) {
        TextView t = text(c, s, sizeSp, false);
        t.setTextColor(colors(c).muted);
        return t;
    }

    /** Small quiet section label above a card. */
    public static TextView section(Context c, String s) {
        TextView t = text(c, s, 13f, true);
        t.setTextColor(colors(c).muted);
        t.setLetterSpacing(0.04f);
        LinearLayout.LayoutParams lp = matchWrap();
        lp.setMargins(dp(c, 4), dp(c, 20), 0, dp(c, 10));
        t.setLayoutParams(lp);
        return t;
    }

    /**
     * Avatar circle with an initial (or a short glyph): quiet indigo tint,
     * accent initial. Pass a full name and the first letter is used.
     */
    public static TextView avatar(Context c, String nameOrGlyph) {
        Colors col = colors(c);
        TextView t = text(c, initialOf(nameOrGlyph), 15f, true);
        t.setTextColor(col.accent);
        t.setGravity(Gravity.CENTER);
        t.setSingleLine(true);
        GradientDrawable g = new GradientDrawable();
        g.setShape(GradientDrawable.OVAL);
        g.setColor(col.accentSoft);
        t.setBackground(g);
        int size = dp(c, 42);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(size, size);
        lp.setMargins(0, 0, dp(c, 14), 0);
        t.setLayoutParams(lp);
        return t;
    }

    private static String initialOf(String s) {
        if (s == null) return "•";
        String t = s.trim();
        if (t.isEmpty()) return "•";
        if (t.length() <= 2) return t;
        for (int i = 0; i < t.length(); i++) {
            char ch = t.charAt(i);
            if (Character.isLetterOrDigit(ch)) {
                return String.valueOf(Character.toUpperCase(ch));
            }
        }
        return t.substring(0, 1);
    }

    /**
     * Primary button: solid indigo, white label, 16dp corners. This is the
     * one place the accent fills a large surface — calm, never shiny.
     */
    public static Button button(Context c, String label, View.OnClickListener onClick) {
        Colors col = colors(c);
        Button b = baseButton(c, label);
        b.setBackground(pressed(c, col.primaryFill,
                blend(col.primaryFill, Color.BLACK, 0.16f), 16, 0));
        b.setTextColor(col.primaryText);
        b.setOnClickListener(onClick);
        return b;
    }

    /** Quiet secondary button: transparent, hairline stroke, neutral label. */
    public static Button ghostButton(Context c, String label, View.OnClickListener onClick) {
        Colors col = colors(c);
        Button b = baseButton(c, label);
        b.setBackground(pressed(c, Color.TRANSPARENT, col.inputFill, 16, col.stroke));
        b.setTextColor(col.text);
        b.setOnClickListener(onClick);
        return b;
    }

    private static Button baseButton(Context c, String label) {
        Button b = new Button(c);
        b.setText(label);
        b.setAllCaps(false);
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f);
        b.setTypeface(Typeface.create("sans-medium", Typeface.NORMAL));
        b.setMinHeight(dp(c, 52));
        b.setSingleLine(true);
        b.setEllipsize(android.text.TextUtils.TruncateAt.END);
        b.setGravity(Gravity.CENTER);
        b.setPadding(dp(c, 20), dp(c, 10), dp(c, 20), dp(c, 10));
        b.setElevation(0);
        b.setStateListAnimator(null);
        LinearLayout.LayoutParams lp = matchWrap();
        lp.setMargins(0, dp(c, 5), 0, dp(c, 5));
        b.setLayoutParams(lp);
        return b;
    }

    /** Normal + pressed fills, same shape and stroke. */
    private static StateListDrawable pressed(Context c, int fill, int pressedFill,
                                             int radiusDp, int strokeColor) {
        StateListDrawable s = new StateListDrawable();
        s.addState(new int[]{android.R.attr.state_pressed},
                shape(c, pressedFill, radiusDp, strokeColor));
        s.addState(new int[]{}, shape(c, fill, radiusDp, strokeColor));
        return s;
    }

    private static int blend(int from, int to, float f) {
        int r = Math.round(Color.red(from) + (Color.red(to) - Color.red(from)) * f);
        int g = Math.round(Color.green(from) + (Color.green(to) - Color.green(from)) * f);
        int b = Math.round(Color.blue(from) + (Color.blue(to) - Color.blue(from)) * f);
        return Color.rgb(r, g, b);
    }

    /** Flat text field; indigo stroke only while focused. */
    public static EditText input(Context c, String hint) {
        Colors col = colors(c);
        EditText e = new EditText(c);
        e.setHint(hint);
        e.setHintTextColor(col.faint);
        e.setTextColor(col.text);
        e.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15.5f);
        e.setTypeface(Typeface.create("sans", Typeface.NORMAL));
        e.setInputType(InputType.TYPE_CLASS_TEXT
                | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
                | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        e.setMinHeight(dp(c, 54));
        e.setGravity(Gravity.CENTER_VERTICAL);
        int p = dp(c, 16);
        e.setPadding(p, dp(c, 13), p, dp(c, 13));
        StateListDrawable bg = new StateListDrawable();
        bg.addState(new int[]{android.R.attr.state_focused},
                shape(c, col.inputFill, 16, col.accent));
        bg.addState(new int[]{}, shape(c, col.inputFill, 16, col.stroke));
        e.setBackground(bg);
        LinearLayout.LayoutParams lp = matchWrap();
        lp.setMargins(0, dp(c, 5), 0, dp(c, 5));
        e.setLayoutParams(lp);
        return e;
    }

    /**
     * Small status chip, e.g. "Granted" / "Not granted".
     * Accent fill only when on; off is a quiet outlined neutral.
     */
    public static TextView chip(Context c, String label, boolean on) {
        Colors col = colors(c);
        TextView t = text(c, label, 12f, true);
        t.setGravity(Gravity.CENTER);
        t.setTextColor(on ? col.onAccent : col.muted);
        t.setSingleLine(true);
        t.setBackground(on ? shape(c, col.accent, 999, 0)
                           : shape(c, Color.TRANSPARENT, 999, col.stroke));
        t.setPadding(dp(c, 12), dp(c, 6), dp(c, 12), dp(c, 6));
        t.setLayoutParams(wrapWrap());
        return t;
    }

    public static View divider(Context c) {
        View v = new View(c);
        v.setBackgroundColor(colors(c).stroke);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, dp(c, 1)));
        lp.setMargins(0, dp(c, 12), 0, dp(c, 12));
        v.setLayoutParams(lp);
        return v;
    }

    /**
     * Tappable menu row: avatar circle (glyph, else title initial) + title +
     * subtitle + chevron. No card-in-card outline — rows sit cleanly inside a
     * card and only tint while pressed.
     */
    public static LinearLayout menuRow(Context c, String glyph, String title,
                                       String subtitle, View.OnClickListener onClick) {
        Colors col = colors(c);
        LinearLayout r = row(c);
        r.setBackground(pressed(c, Color.TRANSPARENT, col.inputFill, 16, 0));
        LinearLayout.LayoutParams rlp = matchWrap();
        rlp.setMargins(0, dp(c, 2), 0, dp(c, 2));
        r.setLayoutParams(rlp);
        r.setPadding(dp(c, 8), dp(c, 12), dp(c, 8), dp(c, 12));
        r.setMinimumHeight(dp(c, 66));
        r.setClickable(true);
        r.setFocusable(true);
        r.setOnClickListener(onClick);

        r.addView(avatar(c, glyph != null && !glyph.trim().isEmpty() ? glyph : title));

        LinearLayout texts = new LinearLayout(c);
        texts.setOrientation(LinearLayout.VERTICAL);
        texts.setLayoutParams(weight(1f));
        texts.addView(text(c, title, 15.5f, true));
        if (subtitle != null && !subtitle.isEmpty()) {
            TextView sub = mutedText(c, subtitle, 13f);
            LinearLayout.LayoutParams slp = matchWrap();
            slp.setMargins(0, dp(c, 2), 0, 0);
            sub.setLayoutParams(slp);
            texts.addView(sub);
        }
        r.addView(texts);

        TextView chev = text(c, "›", 20f, false);
        chev.setTextColor(col.faint);
        chev.setLayoutParams(wrapWrap());
        r.addView(chev);
        return r;
    }

    /** Applies the flat surface look to any view (nav bar, header). */
    public static void glassify(Context c, View v, int radiusDp) {
        v.setBackground(glass(c, radiusDp));
        v.setElevation(0);
    }

    public static int withAlpha(int color, int alpha) {
        return Color.argb(alpha, Color.red(color), Color.green(color), Color.blue(color));
    }

    /** Small real button for list-row actions like Call/Delete. */
    public static Button smallButton(Context c, String label, boolean primary,
                                     View.OnClickListener onClick) {
        Button b = primary ? button(c, label, onClick) : ghostButton(c, label, onClick);
        b.setMinHeight(dp(c, 44));
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f);
        b.setPadding(dp(c, 16), dp(c, 6), dp(c, 16), dp(c, 6));
        LinearLayout.LayoutParams lp = wrapWrap();
        lp.setMargins(dp(c, 8), dp(c, 4), 0, dp(c, 4));
        b.setLayoutParams(lp);
        return b;
    }

    /** Stat card: quiet uppercase label, clear value, muted detail. */
    public static LinearLayout statCard(Context c, String label, String value, String detail) {
        LinearLayout card = card(c);
        TextView l = text(c, label == null ? "" : label.toUpperCase(Locale.ROOT), 11.5f, true);
        l.setTextColor(colors(c).muted);
        l.setLetterSpacing(0.08f);
        card.addView(l);
        TextView v = text(c, value == null ? "—" : value, 21f, true);
        LinearLayout.LayoutParams vlp = matchWrap();
        vlp.setMargins(0, dp(c, 6), 0, 0);
        v.setLayoutParams(vlp);
        card.addView(v);
        if (detail != null && !detail.isEmpty()) {
            TextView d = mutedText(c, detail, 13.5f);
            LinearLayout.LayoutParams dlp = matchWrap();
            dlp.setMargins(0, dp(c, 4), 0, 0);
            d.setLayoutParams(dlp);
            card.addView(d);
        }
        return card;
    }

    /** Label/value row inside a card. */
    public static LinearLayout valueRow(Context c, String label, String value) {
        LinearLayout r = row(c);
        r.setPadding(0, dp(c, 7), 0, dp(c, 7));
        TextView l = mutedText(c, label, 14.5f);
        l.setLayoutParams(weight(1f));
        r.addView(l);
        TextView v = text(c, value == null ? "—" : value, 14.5f, true);
        v.setGravity(Gravity.END);
        v.setLayoutParams(wrapWrap());
        r.addView(v);
        return r;
    }

    /**
     * List row card: avatar initial + title + subtitle. Callers append their
     * action buttons below, inside the same card.
     */
    public static LinearLayout listCard(Context c, String title, String subtitle) {
        LinearLayout card = card(c);
        LinearLayout head = row(c);
        head.addView(avatar(c, title));
        LinearLayout texts = new LinearLayout(c);
        texts.setOrientation(LinearLayout.VERTICAL);
        texts.setLayoutParams(weight(1f));
        texts.addView(text(c, title == null ? "" : title, 15.5f, true));
        if (subtitle != null && !subtitle.isEmpty()) {
            TextView sub = mutedText(c, subtitle, 13.5f);
            LinearLayout.LayoutParams slp = matchWrap();
            slp.setMargins(0, dp(c, 2), 0, 0);
            sub.setLayoutParams(slp);
            texts.addView(sub);
        }
        head.addView(texts);
        card.addView(head);
        return card;
    }

    /** Horizontal progress bar, 0..100, indigo on a neutral track. */
    public static android.widget.ProgressBar progress(Context c, int pct) {
        android.widget.ProgressBar pb = new android.widget.ProgressBar(
                c, null, android.R.attr.progressBarStyleHorizontal);
        pb.setMax(100);
        pb.setProgress(Math.max(0, Math.min(100, pct)));
        if (android.os.Build.VERSION.SDK_INT >= 21) {
            pb.setProgressTintList(android.content.res.ColorStateList
                    .valueOf(colors(c).accent));
            pb.setProgressBackgroundTintList(android.content.res
                    .ColorStateList.valueOf(colors(c).stroke));
        }
        LinearLayout.LayoutParams lp = matchWrap();
        lp.setMargins(0, dp(c, 10), 0, dp(c, 4));
        pb.setLayoutParams(lp);
        return pb;
    }
}
