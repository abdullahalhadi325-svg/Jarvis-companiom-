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
 * Premium liquid-glass programmatic UI kit. Framework only, no AndroidX.
 * Theme is real: Store "theme" = "dark" | "light" | "system" (default).
 * Every colour below resolves against the active theme at call time, so a
 * theme change + Activity.recreate() re-skins the whole app.
 */
public final class Ui {

    private Ui() {}

    // ---- Brand constants (theme-independent accents) -----------------------
    public static final int ACCENT = 0xFF2DD4BF;      // teal
    public static final int ACCENT_2 = 0xFF818CF8;    // indigo
    public static final int ACCENT_3 = 0xFFF472B6;    // pink, sparing use
    public static final int SUCCESS = 0xFF34D399;
    public static final int WARNING = 0xFFFBBF24;
    public static final int DANGER = 0xFFF87171;
    public static final int ON_ACCENT = 0xFF06251F;

    /** Palette snapshot for callers that prefer a struct over methods. */
    public static final class Colors {
        public final boolean dark;
        public final int bgTop, bgMid, bgBottom, surface, surfaceStrong, stroke;
        public final int text, muted, faint, accent, accent2, onAccent;
        public final int success, warning, danger, inputFill, navFill;

        Colors(Context c) {
            dark = isDark(c);
            if (dark) {
                bgTop = 0xFF0B1226; bgMid = 0xFF0A1F2E; bgBottom = 0xFF071018;
                surface = 0x2EFFFFFF; surfaceStrong = 0x47FFFFFF; stroke = 0x40FFFFFF;
                text = 0xFFF4F7FA; muted = 0xB8C7D4E0; faint = 0x8A9DB2C4;
                inputFill = 0x26000000; navFill = 0xD9142233;
            } else {
                bgTop = 0xFFE8F4F1; bgMid = 0xFFE3EAFB; bgBottom = 0xFFF6EFE9;
                surface = 0x8CFFFFFF; surfaceStrong = 0xB8FFFFFF; stroke = 0x66FFFFFF;
                text = 0xFF12222E; muted = 0xB83D5568; faint = 0x8A5E7688;
                inputFill = 0x40FFFFFF; navFill = 0xE6FFFFFF;
            }
            accent = ACCENT; accent2 = ACCENT_2; onAccent = ON_ACCENT;
            success = SUCCESS; warning = WARNING; danger = DANGER;
        }
    }

    public static Colors colors(Context c) { return new Colors(c); }

    // ---- Theme -------------------------------------------------------------
    public static boolean isDark(Context c) {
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
                new int[]{ACCENT, 0xFF38BDF8, ACCENT_2});
        g.setShape(GradientDrawable.RECTANGLE);
        g.setCornerRadius(dp(c, 999));
        return g;
    }

    // ---- Building blocks ---------------------------------------------------
    /** Glass card: vertical LinearLayout, padded, elevated, full width. */
    public static LinearLayout card(Context c) {
        LinearLayout card = new LinearLayout(c);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(glass(c, 26));
        int p = dp(c, 18);
        card.setPadding(p, p, p, p);
        card.setElevation(dp(c, 6));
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
        r.setLayoutParams(matchWrap());
        return r;
    }

    public static TextView text(Context c, String s, float sizeSp, boolean bold) {
        TextView t = new TextView(c);
        t.setText(s == null ? "" : s);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sizeSp);
        t.setTextColor(colors(c).text);
        t.setTypeface(Typeface.create("sans", bold ? Typeface.BOLD : Typeface.NORMAL));
        t.setLineSpacing(dp(c, 3), 1.08f);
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
        b.setBackground(pressed(c, accentPill(c)));
        b.setTextColor(ON_ACCENT);
        b.setOnClickListener(onClick);
        return b;
    }

    /** Quiet glass pill button for secondary actions. */
    public static Button ghostButton(Context c, String label, View.OnClickListener onClick) {
        Button b = baseButton(c, label);
        b.setBackground(pressed(c, glass(c, 999)));
        b.setTextColor(colors(c).text);
        b.setOnClickListener(onClick);
        return b;
    }

    private static Button baseButton(Context c, String label) {
        Button b = new Button(c);
        b.setText(label);
        b.setAllCaps(false);
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f);
        b.setTypeface(Typeface.create("sans", Typeface.BOLD));
        b.setMinHeight(dp(c, 48));
        b.setPadding(dp(c, 18), dp(c, 10), dp(c, 18), dp(c, 10));
        b.setElevation(dp(c, 3));
        b.setStateListAnimator(null);
        LinearLayout.LayoutParams lp = matchWrap();
        lp.setMargins(0, dp(c, 4), 0, dp(c, 4));
        b.setLayoutParams(lp);
        return b;
    }

    private static StateListDrawable pressed(Context c, GradientDrawable normal) {
        GradientDrawable down = (GradientDrawable) normal.mutate();
        // Rebuild a dimmer copy for the pressed state.
        GradientDrawable dim = new GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                new int[]{0x66000000, 0x66000000});
        dim.setCornerRadius(dp(c, 999));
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
        g.setCornerRadius(dp(c, 18));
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
        t.setBackground(pill(c, on ? ACCENT : colors(c).surface));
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
        r.setPadding(dp(c, 6), dp(c, 10), dp(c, 6), dp(c, 10));
        r.setClickable(true);
        r.setFocusable(true);
        r.setOnClickListener(onClick);

        TextView icon = text(c, glyph, 20f, false);
        icon.setGravity(Gravity.CENTER);
        icon.setBackground(pill(c, colors(c).surface));
        LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(dp(c, 46), dp(c, 46));
        ilp.setMargins(0, 0, dp(c, 14), 0);
        icon.setLayoutParams(ilp);
        r.addView(icon);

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
        v.setElevation(dp(c, 8));
    }

    public static int withAlpha(int color, int alpha) {
        return Color.argb(alpha, Color.red(color), Color.green(color), Color.blue(color));
    }
}
