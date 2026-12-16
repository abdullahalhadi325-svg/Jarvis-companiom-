package com.hadi.jarvis;

import android.animation.ValueAnimator;
import android.content.Context;
import android.content.res.Configuration;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorFilter;
import android.graphics.LinearGradient;
import android.graphics.Outline;
import android.graphics.PixelFormat;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.text.InputType;
import android.util.AttributeSet;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.DecelerateInterpolator;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.Locale;

/**
 * Jarvis design system v30. Pure framework Android, no AndroidX, no WebView,
 * API 29 safe. English UI.
 *
 * Clean near-black from Hadi's references: flat background #0B0B0D, flat
 * cards #17171A with a neutral hairline stroke #26262B, neutral text.
 * Exactly ONE accent - orange #FF5A1F - and it appears only on primary
 * buttons, the raised centre mic, selection and small highlights; it is
 * never a background or card tint. Buttons are pills (999 radius):
 * primary flat orange, ghost neutral outline. The bottom nav is a
 * floating pill bar with a raised circular accent mic in the centre.
 * The light theme is the same neutral system, same accent.
 *
 * Icons are real vectors drawn with Canvas/Path ({@link IconView}); there
 * are no emoji or text glyphs anywhere in this kit. The hero visual is
 * {@link OrbView} / {@link #drawOrb}: the approved shader-style orb - a
 * pale pink-white morphing shell ring around a golden flame ring with a
 * dark centre and dense dust, on a transparent background (no solid
 * ball). Motion helpers: {@link #fadeSlideIn(View)} and
 * {@link #pressScale(View)}.
 *
 * Theme is real: Store "theme" = "dark" | "light" | "system" (default).
 * Every colour resolves against the active theme at call time, so a theme
 * change + Activity.recreate() re-skins the whole app.
 *
 * All pre-v28 public signatures are kept compatible.
 */
public final class Ui {

    private Ui() {}

    // ---- Brand constants ----------------------------------------------------
    // The single accent: orange. ACCENT_2/3 kept for API compatibility
    // and deliberately identical - there is no second brand colour.
    public static final int ACCENT = 0xFFFF5A1F;
    public static final int ACCENT_2 = 0xFFFF5A1F;
    public static final int ACCENT_3 = 0xFFFF5A1F;
    // Semantic status colours only; never decorative.
    public static final int SUCCESS = 0xFF3FA46A;
    public static final int WARNING = 0xFFC98A2D;
    public static final int DANGER = 0xFFD9534A;
    public static final int ON_ACCENT = 0xFFFFFFFF;

    /** Palette snapshot for callers that prefer a struct over methods. */
    public static final class Colors {
        public final boolean dark;
        public final int bgTop, bgMid, bgBottom, surface, surfaceStrong, stroke;
        /** Card fill stops (flat: both stops equal) + top-edge colour. */
        public final int surfaceTop, surfaceBottom, highlight;
        /** Primary pill gradient stops (accent sits between them). */
        public final int accentTop, accentBottom;
        public final int text, muted, faint, accent, accent2, onAccent;
        public final int success, warning, danger, inputFill, navFill;
        /** Primary button: solid accent, white label, calm in both themes. */
        public final int primaryFill, primaryText;
        /** Very quiet neutral tint (icon tiles, avatar circles). */
        public final int accentSoft;

        Colors(Context c) {
            dark = isDark(c);
            if (dark) {
                // v30: near-black, flat, neutral. Orange is only the
                // accent (buttons / highlights), never the background.
                bgTop = 0xFF0B0B0D; bgMid = 0xFF0B0B0D; bgBottom = 0xFF0B0B0D;
                surfaceTop = 0xFF17171A; surfaceBottom = 0xFF17171A;
                surface = 0xFF17171A; surfaceStrong = 0xFF1F1F23;
                stroke = 0xFF26262B; highlight = 0xFFFFFFFF;
                text = 0xFFFAFAFA; muted = 0xFFA3A3AB; faint = 0xFF6E6E76;
                inputFill = 0xFF131316; navFill = 0xFF141417;
                accentSoft = 0xFF232328;
            } else {
                bgTop = 0xFFF7F7F8; bgMid = 0xFFF7F7F8; bgBottom = 0xFFF7F7F8;
                surfaceTop = 0xFFFFFFFF; surfaceBottom = 0xFFFFFFFF;
                surface = 0xFFFFFFFF; surfaceStrong = 0xFFF0F0F2;
                stroke = 0xFFE6E6E9; highlight = 0xFFFFFFFF;
                text = 0xFF141417; muted = 0xFF5C5C63; faint = 0xFF8A8A92;
                inputFill = 0xFFF0F0F2; navFill = 0xFFFFFFFF;
                accentSoft = 0xFFECECEF;
            }
            accentTop = ACCENT; accentBottom = ACCENT;
            accent = ACCENT; accent2 = ACCENT; onAccent = ON_ACCENT;
            primaryFill = ACCENT; primaryText = ON_ACCENT;
            success = SUCCESS; warning = WARNING; danger = DANGER;
        }
    }

    public static Colors colors(Context c) { return new Colors(c); }

    // ---- Theme -------------------------------------------------------------
    public static boolean isDark(Context c) {
        if (c == null) return true;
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
    public static int faint(Context c)    { return colors(c).faint; }
    public static int accent(Context c)   { return colors(c).accent; }
    public static int accentSoft(Context c){ return colors(c).accentSoft; }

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
    /**
     * Full-screen flat near-black background #0B0B0D in dark. Three-stop constructor is
     * API 16+, so this is safe on minSdk 26 / target 29.
     */
    public static GradientDrawable background(Context c) {
        Colors col = colors(c);
        GradientDrawable g = new GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{col.bgTop, col.bgMid, col.bgBottom});
        g.setShape(GradientDrawable.RECTANGLE);
        return g;
    }

    /**
     * Flat card surface #17171A, neutral hairline stroke #26262B.
     */
    public static Drawable glass(Context c, int radiusDp) {
        Colors col = colors(c);
        return new GlossyDrawable(c, col.surfaceTop, col.surfaceBottom,
                col.stroke, col.highlight, radiusDp);
    }

    /** Alias for the flat card surface. */
    public static Drawable glossy(Context c, int radiusDp) {
        return glass(c, radiusDp);
    }

    /** Flat neutral circle (avatar / icon-badge backing). */
    public static Drawable circleGloss(Context c) {
        Colors col = colors(c);
        return new GlossyDrawable(c, col.accentSoft, col.surfaceBottom,
                col.stroke, col.highlight, 999);
    }

    public static GradientDrawable pill(Context c, int fill) {
        return shape(c, fill, 999, 0);
    }

    /** Primary pill fill: flat orange #FF5A1F accent. */
    public static Drawable accentPill(Context c) {
        Colors col = colors(c);
        return gradientShape(c,
                new int[]{col.accentTop, col.accent, col.accentBottom},
                999, blend(col.accent, Color.WHITE, 0.18f));
    }

    public static GradientDrawable solid(Context c, int fill, int radiusDp) {
        return shape(c, fill, radiusDp, 0);
    }

    /** Ghost surface: flat neutral fill inside a neutral hairline outline. */
    public static Drawable outline(Context c, int radiusDp) {
        return glass(c, radiusDp);
    }

    /** Vertical-gradient rounded shape with an optional hairline stroke. */
    private static GradientDrawable gradientShape(Context c, int[] stops,
                                                  int radiusDp, int strokeColor) {
        GradientDrawable g = new GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM, stops);
        g.setShape(GradientDrawable.RECTANGLE);
        g.setCornerRadius(dp(c, radiusDp));
        if (strokeColor != 0) g.setStroke(Math.max(1, dp(c, 1)), strokeColor);
        return g;
    }

    /**
     * Flat surface drawable: solid fill, hairline stroke and a barely
     * visible top edge line. Pure Canvas; provides a rounded outline so
     * elevation shadows follow the corners.
     */
    private static final class GlossyDrawable extends Drawable {
        private final int top, bottom, strokeColor, highlightColor;
        private final float radiusPx, strokePx, highlightInsetPx;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF rect = new RectF();
        private int alpha = 255;

        GlossyDrawable(Context c, int top, int bottom, int strokeColor,
                       int highlightColor, int radiusDp) {
            this.top = top;
            this.bottom = bottom;
            this.strokeColor = strokeColor;
            this.highlightColor = highlightColor;
            this.radiusPx = dp(c, radiusDp);
            this.strokePx = Math.max(1f, dp(c, 1));
            this.highlightInsetPx = dp(c, 2);
        }

        @Override
        public void draw(Canvas canvas) {
            android.graphics.Rect b = getBounds();
            if (b.width() <= 0 || b.height() <= 0) return;
            float r = Math.min(radiusPx, Math.min(b.width(), b.height()) / 2f);
            float inset = strokePx / 2f;
            rect.set(b.left + inset, b.top + inset,
                    b.right - inset, b.bottom - inset);

            // Flat fill (both stops equal).
            paint.setStyle(Paint.Style.FILL);
            paint.setAlpha(alpha);
            paint.setShader(new LinearGradient(0f, b.top, 0f, b.bottom,
                    top, bottom, Shader.TileMode.CLAMP));
            canvas.drawRoundRect(rect, r, r, paint);
            paint.setShader(null);

            // Hairline neutral stroke.
            if (strokeColor != 0) {
                paint.setStyle(Paint.Style.STROKE);
                paint.setStrokeWidth(strokePx);
                paint.setColor(strokeColor);
                paint.setAlpha(alpha);
                canvas.drawRoundRect(rect, r, r, paint);
            }

            // Top highlight: fading line inside the top edge.
            float y = b.top + strokePx + highlightInsetPx;
            float x0 = b.left + Math.max(r * 0.55f, highlightInsetPx * 2f);
            float x1 = b.right - Math.max(r * 0.55f, highlightInsetPx * 2f);
            if (x1 > x0 && y < b.bottom - highlightInsetPx) {
                paint.setStyle(Paint.Style.STROKE);
                paint.setStrokeCap(Paint.Cap.ROUND);
                paint.setStrokeWidth(Math.max(1f, strokePx));
                paint.setShader(new LinearGradient(x0, y, x1, y,
                        new int[]{withAlpha(highlightColor, 0),
                                withAlpha(highlightColor, 26),
                                withAlpha(highlightColor, 0)},
                        new float[]{0f, 0.5f, 1f}, Shader.TileMode.CLAMP));
                paint.setAlpha(alpha);
                canvas.drawLine(x0, y, x1, y, paint);
                paint.setShader(null);
                paint.setStrokeCap(Paint.Cap.BUTT);
            }
        }

        @Override
        public void setAlpha(int alpha) {
            this.alpha = alpha;
            invalidateSelf();
        }

        @Override
        public void setColorFilter(ColorFilter colorFilter) {
            paint.setColorFilter(colorFilter);
            invalidateSelf();
        }

        @Override
        public int getOpacity() { return PixelFormat.TRANSLUCENT; }

        @Override
        public void getOutline(Outline outline) {
            android.graphics.Rect b = getBounds();
            float r = Math.min(radiusPx,
                    Math.min(b.width(), b.height()) / 2f);
            outline.setRoundRect(b, r);
        }
    }

    private static GradientDrawable shape(Context c, int fill, int radiusDp, int strokeColor) {
        GradientDrawable g = new GradientDrawable();
        g.setShape(GradientDrawable.RECTANGLE);
        g.setCornerRadius(dp(c, radiusDp));
        g.setColor(fill);
        if (strokeColor != 0) g.setStroke(Math.max(1, dp(c, 1)), strokeColor);
        return g;
    }

    // ---- Motion ------------------------------------------------------------
    /**
     * Entrance: fade in while sliding up 16dp, 420ms decelerate.
     * Safe to call before the view is attached; no-op on null.
     */
    public static void fadeSlideIn(View v) {
        fadeSlideIn(v, 0L);
    }

    /** {@link #fadeSlideIn(View)} with a start delay, for staggered lists. */
    public static void fadeSlideIn(final View v, long delayMs) {
        if (v == null) return;
        v.animate().cancel();
        v.setAlpha(0f);
        v.setTranslationY(dp(v.getContext(), 16));
        v.animate()
                .alpha(1f)
                .translationY(0f)
                .setStartDelay(Math.max(0L, delayMs))
                .setDuration(420L)
                .setInterpolator(new DecelerateInterpolator())
                .start();
    }

    /**
     * Press feedback: scale to 0.97 while touched, spring back on release.
     * Returns false from the touch listener so clicks keep working normally.
     * Note: this replaces any OnTouchListener already set on the view.
     */
    public static void pressScale(final View v) {
        if (v == null) return;
        v.setOnTouchListener(new View.OnTouchListener() {
            @Override
            public boolean onTouch(View view, MotionEvent event) {
                switch (event.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN:
                        view.animate().scaleX(0.97f).scaleY(0.97f)
                                .setDuration(110L)
                                .setInterpolator(new DecelerateInterpolator())
                                .start();
                        break;
                    case MotionEvent.ACTION_UP:
                    case MotionEvent.ACTION_CANCEL:
                        view.animate().scaleX(1f).scaleY(1f)
                                .setDuration(160L)
                                .setInterpolator(new DecelerateInterpolator())
                                .start();
                        break;
                    default:
                        break;
                }
                return false;
            }
        });
    }

    // ---- Building blocks ---------------------------------------------------
    /** Flat card: 24dp corners, solid fill + neutral hairline stroke. */
    public static LinearLayout card(Context c) {
        LinearLayout card = new LinearLayout(c);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(glass(c, 24));
        int p = dp(c, 20);
        card.setPadding(p, p, p, p);
        card.setElevation(dp(c, 4));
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

    /** Small quiet uppercase section label above a card. */
    public static TextView section(Context c, String s) {
        TextView t = text(c, s == null ? "" : s.toUpperCase(Locale.ROOT), 12.5f, true);
        t.setTextColor(colors(c).muted);
        t.setLetterSpacing(0.08f);
        LinearLayout.LayoutParams lp = matchWrap();
        lp.setMargins(dp(c, 4), dp(c, 20), 0, dp(c, 10));
        t.setLayoutParams(lp);
        return t;
    }

    /**
     * Avatar circle with an initial: quiet neutral tint, accent initial.
     * Pass a full name and the first letter is used.
     */
    public static TextView avatar(Context c, String nameOrGlyph) {
        Colors col = colors(c);
        TextView t = text(c, initialOf(nameOrGlyph), 15f, true);
        t.setTextColor(col.text);
        t.setGravity(Gravity.CENTER);
        t.setSingleLine(true);
        GradientDrawable g = new GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{col.accentSoft, col.surfaceBottom});
        g.setShape(GradientDrawable.OVAL);
        g.setStroke(Math.max(1, dp(c, 1)), col.stroke);
        t.setBackground(g);
        int size = dp(c, 42);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(size, size);
        lp.setMargins(0, 0, dp(c, 14), 0);
        t.setLayoutParams(lp);
        return t;
    }

    /**
     * Avatar circle with a status dot at its bottom-end corner (accent by
     * default; pass {@link #SUCCESS} for online, muted for away). The dot
     * is ringed in the background colour so it reads as cut into the circle.
     */
    public static FrameLayout avatarWithStatus(Context c, String name) {
        return avatarWithStatus(c, name, colors(c).accent);
    }

    public static FrameLayout avatarWithStatus(Context c, String name,
                                               int statusColor) {
        FrameLayout wrap = new FrameLayout(c);
        int size = dp(c, 46);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(size, size);
        lp.setMargins(0, 0, dp(c, 14), 0);
        wrap.setLayoutParams(lp);
        TextView av = avatar(c, name);
        av.setLayoutParams(new FrameLayout.LayoutParams(
                dp(c, 42), dp(c, 42), Gravity.TOP | Gravity.START));
        wrap.addView(av);
        View dot = new View(c);
        GradientDrawable dg = new GradientDrawable();
        dg.setShape(GradientDrawable.OVAL);
        dg.setColor(statusColor);
        dg.setStroke(Math.max(1, dp(c, 2)), colors(c).bgBottom);
        dot.setBackground(dg);
        int dotSize = dp(c, 13);
        dot.setLayoutParams(new FrameLayout.LayoutParams(
                dotSize, dotSize, Gravity.BOTTOM | Gravity.END));
        wrap.addView(dot);
        return wrap;
    }

    private static String initialOf(String s) {
        if (s == null) return "J";
        String t = s.trim();
        if (t.isEmpty()) return "J";
        for (int i = 0; i < t.length(); i++) {
            char ch = t.charAt(i);
            if (Character.isLetterOrDigit(ch)) {
                return String.valueOf(Character.toUpperCase(ch));
            }
        }
        return "J";
    }

    /**
     * Primary button: pill (999 radius), flat orange #FF5A1F,
     * white label, normal size (50dp tall, 15sp medium).
     */
    public static Button button(Context c, String label, View.OnClickListener onClick) {
        Colors col = colors(c);
        Button b = baseButton(c, label);
        Drawable normal = gradientShape(c,
                new int[]{col.accentTop, col.accent, col.accentBottom}, 999,
                blend(col.accent, Color.WHITE, 0.18f));
        Drawable pressedFill = gradientShape(c,
                new int[]{blend(col.accentTop, Color.BLACK, 0.14f),
                        blend(col.accent, Color.BLACK, 0.14f),
                        blend(col.accentBottom, Color.BLACK, 0.14f)}, 999,
                blend(col.accent, Color.BLACK, 0.10f));
        b.setBackground(pressed(normal, pressedFill));
        b.setTextColor(col.primaryText);
        b.setElevation(dp(c, 4));
        b.setOnClickListener(onClick);
        return b;
    }

    /** Ghost button: pill, flat neutral fill, neutral outline, neutral label. */
    public static Button ghostButton(Context c, String label, View.OnClickListener onClick) {
        Colors col = colors(c);
        Button b = baseButton(c, label);
        int outlineColor = col.stroke;
        Drawable normal = new GlossyDrawable(c, col.surfaceTop,
                col.surfaceBottom, outlineColor, col.highlight, 999);
        Drawable pressedFill = new GlossyDrawable(c, col.accentSoft,
                col.surfaceBottom, outlineColor, col.highlight, 999);
        b.setBackground(pressed(normal, pressedFill));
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
        b.setMinHeight(dp(c, 50));
        b.setSingleLine(true);
        b.setEllipsize(android.text.TextUtils.TruncateAt.END);
        b.setGravity(Gravity.CENTER);
        b.setPadding(dp(c, 20), dp(c, 10), dp(c, 20), dp(c, 10));
        b.setElevation(0);
        b.setStateListAnimator(null);
        LinearLayout.LayoutParams lp = matchWrap();
        lp.setMargins(0, dp(c, 5), 0, dp(c, 5));
        b.setLayoutParams(lp);
        pressScale(b);
        return b;
    }

    /** Normal + pressed fills, same shape and stroke. */
    private static StateListDrawable pressed(Context c, int fill, int pressedFill,
                                             int radiusDp, int strokeColor) {
        return pressed(shape(c, fill, radiusDp, strokeColor),
                shape(c, pressedFill, radiusDp, strokeColor));
    }

    /** Normal + pressed drawables. */
    private static StateListDrawable pressed(Drawable normal, Drawable pressedFill) {
        StateListDrawable s = new StateListDrawable();
        s.addState(new int[]{android.R.attr.state_pressed}, pressedFill);
        s.addState(new int[]{}, normal);
        return s;
    }

    /** List/menu row background: clear at rest, neutral tint while pressed. */
    public static Drawable pressedRow(Context c) {
        return pressed(shape(c, Color.TRANSPARENT, 20, 0),
                shape(c, colors(c).accentSoft, 20, 0));
    }

    private static int blend(int from, int to, float f) {
        int r = Math.round(Color.red(from) + (Color.red(to) - Color.red(from)) * f);
        int g = Math.round(Color.green(from) + (Color.green(to) - Color.green(from)) * f);
        int b = Math.round(Color.blue(from) + (Color.blue(to) - Color.blue(from)) * f);
        return Color.rgb(r, g, b);
    }

    /** Flat text field; accent stroke only while focused. */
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
                new GlossyDrawable(c, col.surfaceBottom, col.inputFill,
                        col.accent, col.highlight, 24));
        bg.addState(new int[]{},
                new GlossyDrawable(c, col.surfaceBottom, col.inputFill,
                        col.stroke, col.highlight, 24));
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
        t.setBackground(on ? accentPill(c)
                           : new GlossyDrawable(c, col.surfaceTop,
                                   col.surfaceBottom,
                                   col.stroke,
                                   col.highlight, 999));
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
     * Tappable menu row: real vector icon in a quiet neutral tile + title +
     * subtitle + chevron icon. The legacy glyph argument is ignored as a
     * glyph; if it names a known icon type it selects that icon, otherwise
     * the icon is inferred from the title. No card-in-card outline - rows
     * sit cleanly inside a card and only tint while pressed.
     */
    public static LinearLayout menuRow(Context c, String glyph, String title,
                                       String subtitle, View.OnClickListener onClick) {
        Colors col = colors(c);
        LinearLayout r = row(c);
        r.setBackground(pressedRow(c));
        LinearLayout.LayoutParams rlp = matchWrap();
        rlp.setMargins(0, dp(c, 2), 0, dp(c, 2));
        r.setLayoutParams(rlp);
        r.setPadding(dp(c, 8), dp(c, 12), dp(c, 8), dp(c, 12));
        r.setMinimumHeight(dp(c, 66));
        r.setClickable(true);
        r.setFocusable(true);
        r.setOnClickListener(onClick);
        pressScale(r);

        r.addView(iconTile(c, iconTypeFor(glyph, title)));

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

        IconView chev = icon(c, IconView.CHEVRON, 18, col.faint);
        LinearLayout.LayoutParams clp = wrapWrap();
        clp.setMargins(dp(c, 8), 0, 0, 0);
        chev.setLayoutParams(clp);
        r.addView(chev);
        return r;
    }

    /** 44dp flat neutral circle holding a centred 22dp icon. */
    public static FrameLayout iconTile(Context c, String type) {
        FrameLayout tile = new FrameLayout(c);
        tile.setBackground(circleGloss(c));
        int size = dp(c, 44);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(size, size);
        lp.setMargins(0, 0, dp(c, 14), 0);
        tile.setLayoutParams(lp);
        IconView iv = icon(c, type, 22, colors(c).text);
        FrameLayout.LayoutParams ilp = new FrameLayout.LayoutParams(
                dp(c, 22), dp(c, 22), Gravity.CENTER);
        iv.setLayoutParams(ilp);
        tile.addView(iv);
        return tile;
    }

    /** Picks an icon type from an explicit name, else from the row title. */
    private static String iconTypeFor(String glyph, String title) {
        if (IconView.isKnownType(glyph)) return glyph;
        String t = title == null ? "" : title.toLowerCase(Locale.ROOT);
        if (t.contains("contact")) return IconView.CONTACTS;
        if (t.contains("organizer") || t.contains("storage") || t.contains("file")) {
            return IconView.ORGANIZER;
        }
        if (t.contains("permission") || t.contains("pairing") || t.contains("security")) {
            return IconView.SHIELD;
        }
        if (t.contains("notification")) return IconView.BELL;
        if (t.contains("model") || t.contains("download")) return IconView.MODEL;
        if (t.contains("schedule") || t.contains("reminder") || t.contains("calendar")) {
            return IconView.CALENDAR;
        }
        if (t.contains("history")) return IconView.HISTORY;
        if (t.contains("azan") || t.contains("sound") || t.contains("ringtone")) {
            return IconView.AZAN;
        }
        if (t.contains("prayer")) return IconView.PRAYER;
        if (t.contains("focus")) return IconView.FOCUS;
        if (t.contains("phone") || t.contains("app")) return IconView.PHONE;
        if (t.contains("home")) return IconView.HOME;
        if (t.contains("setting") || t.contains("battery") || t.contains("theme")
                || t.contains("voice") || t.contains("wake")) {
            return IconView.SETTINGS;
        }
        return IconView.MORE;
    }

    /** Applies the flat surface look to any view (nav bar, header). */
    public static void glassify(Context c, View v, int radiusDp) {
        v.setBackground(glass(c, radiusDp));
        v.setElevation(dp(c, 8));
    }

    // ---- Bottom navigation ---------------------------------------------------
    /**
     * Floating pill nav bar: flat neutral fill, hairline stroke, fully
     * rounded ends, lifted on a soft shadow. Callers add
     * tab items and a centre spacer; the raised mic button overlays the
     * spacer (see {@link #centerMicButton}).
     */
    public static LinearLayout navBar(Context c) {
        LinearLayout nav = row(c);
        nav.setBackground(glass(c, 999));
        nav.setElevation(dp(c, 10));
        nav.setPadding(dp(c, 8), dp(c, 6), dp(c, 8), dp(c, 6));
        nav.setMinimumHeight(dp(c, 64));
        return nav;
    }

    /**
     * Raised centre mic/orb button for the nav pill: circular flat orange,
     * white mic icon, ringed in the background colour so it
     * reads as cut into the bar. Tap = voice command (caller's listener).
     */
    public static FrameLayout centerMicButton(Context c,
                                              View.OnClickListener onClick) {
        Colors col = colors(c);
        FrameLayout btn = new FrameLayout(c);
        GradientDrawable bg = new GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{col.accentTop, col.accent, col.accentBottom});
        bg.setShape(GradientDrawable.OVAL);
        bg.setStroke(Math.max(1, dp(c, 3)), col.bgBottom);
        btn.setBackground(bg);
        btn.setElevation(dp(c, 10));
        btn.setClickable(true);
        btn.setFocusable(true);
        btn.setContentDescription("Voice command");
        int size = dp(c, 62);
        btn.setLayoutParams(new FrameLayout.LayoutParams(size, size));
        IconView mic = icon(c, IconView.MIC, 28, Color.WHITE);
        mic.setLayoutParams(new FrameLayout.LayoutParams(
                dp(c, 28), dp(c, 28), Gravity.CENTER));
        btn.addView(mic);
        btn.setOnClickListener(onClick);
        pressScale(btn);
        return btn;
    }

    public static int withAlpha(int color, int alpha) {
        return Color.argb(alpha, Color.red(color), Color.green(color), Color.blue(color));
    }

    /** Small real button for list-row actions like Call/Delete. */
    public static Button smallButton(Context c, String label, boolean primary,
                                     View.OnClickListener onClick) {
        Button b = primary ? button(c, label, onClick) : ghostButton(c, label, onClick);
        b.setMinHeight(dp(c, 42));
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f);
        b.setPadding(dp(c, 16), dp(c, 6), dp(c, 16), dp(c, 6));
        LinearLayout.LayoutParams lp = wrapWrap();
        lp.setMargins(dp(c, 8), dp(c, 4), 0, dp(c, 4));
        b.setLayoutParams(lp);
        return b;
    }

    /** Stat card: accent dot + uppercase label, clear value, muted detail. */
    public static LinearLayout statCard(Context c, String label, String value, String detail) {
        LinearLayout card = card(c);
        LinearLayout head = row(c);
        View dot = new View(c);
        GradientDrawable dg = new GradientDrawable();
        dg.setShape(GradientDrawable.OVAL);
        dg.setColor(colors(c).accent);
        dot.setBackground(dg);
        LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(
                dp(c, 8), dp(c, 8));
        dlp.setMargins(0, 0, dp(c, 8), 0);
        dot.setLayoutParams(dlp);
        head.addView(dot);
        TextView l = text(c, label == null ? "" : label.toUpperCase(Locale.ROOT), 11.5f, true);
        l.setTextColor(colors(c).muted);
        l.setLetterSpacing(0.08f);
        l.setLayoutParams(wrapWrap());
        head.addView(l);
        card.addView(head);
        TextView v = text(c, value == null ? "-" : value, 22f, true);
        LinearLayout.LayoutParams vlp = matchWrap();
        vlp.setMargins(0, dp(c, 6), 0, 0);
        v.setLayoutParams(vlp);
        card.addView(v);
        if (detail != null && !detail.isEmpty()) {
            TextView d = mutedText(c, detail, 13.5f);
            LinearLayout.LayoutParams dlp2 = matchWrap();
            dlp2.setMargins(0, dp(c, 4), 0, 0);
            d.setLayoutParams(dlp2);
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
        TextView v = text(c, value == null ? "-" : value, 14.5f, true);
        v.setGravity(Gravity.END);
        v.setLayoutParams(wrapWrap());
        r.addView(v);
        return r;
    }

    /**
     * List row card: avatar circle with status dot + title + subtitle.
     * Callers append their action buttons below, inside the same card.
     */
    public static LinearLayout listCard(Context c, String title, String subtitle) {
        return listCard(c, title, subtitle, null, true);
    }

    /**
     * List row card with an explicit status: dot colour (online = success
     * green, otherwise muted) plus an optional status chip at the end.
     */
    public static LinearLayout listCard(Context c, String title, String subtitle,
                                        String status, boolean online) {
        LinearLayout card = card(c);
        LinearLayout head = row(c);
        head.addView(avatarWithStatus(c, title,
                status == null ? colors(c).accent
                        : online ? SUCCESS : colors(c).faint));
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
        if (status != null && !status.isEmpty()) {
            head.addView(chip(c, status, online));
        }
        card.addView(head);
        return card;
    }

    /** Horizontal progress bar, 0..100, accent on a neutral track. */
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

    // ---- Icons -------------------------------------------------------------
    /** Accent icon of the given dp size, ready to add to a layout. */
    public static IconView icon(Context c, String type, int sizeDp) {
        return icon(c, type, sizeDp, colors(c).accent);
    }

    /** Icon of the given dp size and colour, ready to add to a layout. */
    public static IconView icon(Context c, String type, int sizeDp, int color) {
        IconView iv = new IconView(c, type);
        iv.setColor(color);
        int size = dp(c, Math.max(1, sizeDp));
        iv.setLayoutParams(new LinearLayout.LayoutParams(size, size));
        return iv;
    }

    /** Orb of the given dp size, ready to add to a layout. */
    public static OrbView orb(Context c, int sizeDp) {
        OrbView o = new OrbView(c);
        int size = dp(c, Math.max(1, sizeDp));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(size, size);
        lp.gravity = Gravity.CENTER_HORIZONTAL;
        o.setLayoutParams(lp);
        return o;
    }

    /**
     * Real vector icon drawn with Canvas/Path on a 24-unit grid, round caps
     * and joins, 1.8-unit stroke. No emoji, no glyphs, no bitmaps.
     *
     * Types: home, prayer (clock), focus (target), phone (grid), more
     * (menu), mic, send, calendar, bell, settings, shield, model (cpu),
     * contacts, organizer (folder), history, azan (volume), check, x,
     * chevron. The parenthesised words work as aliases. Unknown types fall
     * back to "more" instead of crashing.
     */
    public static final class IconView extends View {
        public static final String HOME = "home";
        public static final String PRAYER = "prayer";
        public static final String FOCUS = "focus";
        public static final String PHONE = "phone";
        public static final String MORE = "more";
        public static final String MIC = "mic";
        public static final String SEND = "send";
        public static final String CALENDAR = "calendar";
        public static final String BELL = "bell";
        public static final String SETTINGS = "settings";
        public static final String SHIELD = "shield";
        public static final String MODEL = "model";
        public static final String CONTACTS = "contacts";
        public static final String ORGANIZER = "organizer";
        public static final String HISTORY = "history";
        public static final String AZAN = "azan";
        public static final String CHECK = "check";
        public static final String X = "x";
        public static final String CHEVRON = "chevron";

        private String type;
        private int color = ACCENT;
        private final Paint stroke = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path path = new Path();
        private final RectF rect = new RectF();

        public IconView(Context c) {
            this(c, MORE);
        }

        public IconView(Context c, String type) {
            super(c);
            setType(type);
            initPaints();
        }

        public IconView(Context c, AttributeSet attrs) {
            super(c, attrs);
            this.type = MORE;
            initPaints();
        }

        private void initPaints() {
            stroke.setStyle(Paint.Style.STROKE);
            stroke.setStrokeCap(Paint.Cap.ROUND);
            stroke.setStrokeJoin(Paint.Join.ROUND);
            fill.setStyle(Paint.Style.FILL);
            setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        }

        /** True if the name (or an alias) is a drawable icon type. */
        public static boolean isKnownType(String name) {
            return canonical(name) != null;
        }

        /** Canonical type name for a name/alias, or null if unknown. */
        public static String canonical(String name) {
            if (name == null) return null;
            String n = name.trim().toLowerCase(Locale.ROOT);
            switch (n) {
                case HOME: case PRAYER: case FOCUS: case PHONE: case MORE:
                case MIC: case SEND: case CALENDAR: case BELL: case SETTINGS:
                case SHIELD: case MODEL: case CONTACTS: case ORGANIZER:
                case HISTORY: case AZAN: case CHECK: case X: case CHEVRON:
                    return n;
                case "clock": return PRAYER;
                case "target": return FOCUS;
                case "grid": case "apps": return PHONE;
                case "menu": return MORE;
                case "cpu": case "chip": return MODEL;
                case "folder": case "files": return ORGANIZER;
                case "volume": case "speaker": case "sound": return AZAN;
                case "close": return X;
                case "done": return CHECK;
                case "person": case "contact": return CONTACTS;
                case "reminder": case "schedule": return CALENDAR;
                case "notification": case "notifications": return BELL;
                case "permission": case "permissions": case "security": return SHIELD;
                default: return null;
            }
        }

        public void setType(String type) {
            String canon = canonical(type);
            this.type = canon == null ? MORE : canon;
            invalidate();
        }

        public String getType() { return type; }

        public void setColor(int color) {
            this.color = color;
            invalidate();
        }

        public int getColor() { return color; }

        @Override
        protected void onMeasure(int widthSpec, int heightSpec) {
            int def = dp(getContext(), 24);
            setMeasuredDimension(
                    resolveSize(def, widthSpec),
                    resolveSize(def, heightSpec));
        }

        @Override
        protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            int w = getWidth() - getPaddingLeft() - getPaddingRight();
            int h = getHeight() - getPaddingTop() - getPaddingBottom();
            if (w <= 0 || h <= 0) return;
            float size = Math.min(w, h);
            if (size <= 0f) return;
            float scale = size / 24f;
            if (scale <= 0f) return;

            canvas.save();
            canvas.translate(getPaddingLeft() + (w - size) / 2f,
                    getPaddingTop() + (h - size) / 2f);
            canvas.scale(scale, scale);

            stroke.setColor(color);
            stroke.setStrokeWidth(1.8f);
            fill.setColor(color);
            path.reset();

            switch (type) {
                case HOME:
                    line(canvas, 4f, 11f, 12f, 4f);
                    line(canvas, 12f, 4f, 20f, 11f);
                    path.moveTo(6.5f, 9.5f);
                    path.lineTo(6.5f, 20f);
                    path.lineTo(17.5f, 20f);
                    path.lineTo(17.5f, 9.5f);
                    canvas.drawPath(path, stroke);
                    path.reset();
                    path.moveTo(10f, 20f);
                    path.lineTo(10f, 14.5f);
                    path.lineTo(14f, 14.5f);
                    path.lineTo(14f, 20f);
                    canvas.drawPath(path, stroke);
                    break;
                case PRAYER:
                    canvas.drawCircle(12f, 12f, 8.5f, stroke);
                    line(canvas, 12f, 7.5f, 12f, 12f);
                    line(canvas, 12f, 12f, 15.5f, 14f);
                    canvas.drawCircle(12f, 12f, 1.1f, fill);
                    break;
                case FOCUS:
                    canvas.drawCircle(12f, 12f, 8.5f, stroke);
                    canvas.drawCircle(12f, 12f, 4.8f, stroke);
                    canvas.drawCircle(12f, 12f, 1.7f, fill);
                    break;
                case PHONE:
                    roundedRect(canvas, 4.5f, 4.5f, 10.5f, 10.5f, 2f);
                    roundedRect(canvas, 13.5f, 4.5f, 19.5f, 10.5f, 2f);
                    roundedRect(canvas, 4.5f, 13.5f, 10.5f, 19.5f, 2f);
                    roundedRect(canvas, 13.5f, 13.5f, 19.5f, 19.5f, 2f);
                    break;
                case MORE:
                    line(canvas, 5f, 7f, 19f, 7f);
                    line(canvas, 5f, 12f, 19f, 12f);
                    line(canvas, 5f, 17f, 19f, 17f);
                    break;
                case MIC:
                    roundedRect(canvas, 9.5f, 3.5f, 14.5f, 14f, 2.5f);
                    rect.set(6f, 6f, 18f, 18f);
                    path.reset();
                    path.arcTo(rect, 0f, 180f, false);
                    canvas.drawPath(path, stroke);
                    line(canvas, 12f, 18f, 12f, 20.5f);
                    line(canvas, 9f, 20.5f, 15f, 20.5f);
                    break;
                case SEND:
                    path.moveTo(20.5f, 3.5f);
                    path.lineTo(10f, 14f);
                    path.lineTo(3.5f, 10f);
                    path.close();
                    canvas.drawPath(path, stroke);
                    path.reset();
                    path.moveTo(20.5f, 3.5f);
                    path.lineTo(14f, 20.5f);
                    path.lineTo(10f, 14f);
                    canvas.drawPath(path, stroke);
                    break;
                case CALENDAR:
                    roundedRect(canvas, 4.5f, 6f, 19.5f, 20f, 2.5f);
                    line(canvas, 4.5f, 10.5f, 19.5f, 10.5f);
                    line(canvas, 8.5f, 4f, 8.5f, 7.5f);
                    line(canvas, 15.5f, 4f, 15.5f, 7.5f);
                    canvas.drawCircle(8.5f, 14.5f, 1.1f, fill);
                    canvas.drawCircle(12f, 14.5f, 1.1f, fill);
                    canvas.drawCircle(15.5f, 14.5f, 1.1f, fill);
                    break;
                case BELL:
                    path.moveTo(6f, 17f);
                    path.lineTo(6f, 11f);
                    path.cubicTo(6f, 7.5f, 8.5f, 5f, 12f, 5f);
                    path.cubicTo(15.5f, 5f, 18f, 7.5f, 18f, 11f);
                    path.lineTo(18f, 17f);
                    path.lineTo(4.5f, 17f);
                    path.lineTo(19.5f, 17f);
                    canvas.drawPath(path, stroke);
                    path.reset();
                    rect.set(9.5f, 17f, 14.5f, 22f);
                    path.arcTo(rect, 0f, 180f, false);
                    canvas.drawPath(path, stroke);
                    break;
                case SETTINGS:
                    // Sliders: three tracks, one knob each.
                    line(canvas, 4.5f, 7f, 19.5f, 7f);
                    line(canvas, 4.5f, 12f, 19.5f, 12f);
                    line(canvas, 4.5f, 17f, 19.5f, 17f);
                    knob(canvas, 15f, 7f);
                    knob(canvas, 9f, 12f);
                    knob(canvas, 16f, 17f);
                    break;
                case SHIELD:
                    path.moveTo(12f, 3.5f);
                    path.lineTo(19f, 6f);
                    path.lineTo(19f, 12f);
                    path.cubicTo(19f, 16.5f, 16f, 19.5f, 12f, 20.8f);
                    path.cubicTo(8f, 19.5f, 5f, 16.5f, 5f, 12f);
                    path.lineTo(5f, 6f);
                    path.close();
                    canvas.drawPath(path, stroke);
                    path.reset();
                    path.moveTo(9f, 12f);
                    path.lineTo(11.2f, 14.2f);
                    path.lineTo(15.2f, 9.8f);
                    canvas.drawPath(path, stroke);
                    break;
                case MODEL:
                    roundedRect(canvas, 7f, 7f, 17f, 17f, 2f);
                    roundedRect(canvas, 10.2f, 10.2f, 13.8f, 13.8f, 1f);
                    line(canvas, 9.5f, 4f, 9.5f, 7f);
                    line(canvas, 12f, 4f, 12f, 7f);
                    line(canvas, 14.5f, 4f, 14.5f, 7f);
                    line(canvas, 9.5f, 17f, 9.5f, 20f);
                    line(canvas, 12f, 17f, 12f, 20f);
                    line(canvas, 14.5f, 17f, 14.5f, 20f);
                    line(canvas, 4f, 9.5f, 7f, 9.5f);
                    line(canvas, 4f, 12f, 7f, 12f);
                    line(canvas, 4f, 14.5f, 7f, 14.5f);
                    line(canvas, 17f, 9.5f, 20f, 9.5f);
                    line(canvas, 17f, 12f, 20f, 12f);
                    line(canvas, 17f, 14.5f, 20f, 14.5f);
                    break;
                case CONTACTS:
                    canvas.drawCircle(12f, 8.5f, 3.6f, stroke);
                    path.moveTo(5f, 20.5f);
                    path.cubicTo(5f, 16.5f, 8f, 14.8f, 12f, 14.8f);
                    path.cubicTo(16f, 14.8f, 19f, 16.5f, 19f, 20.5f);
                    canvas.drawPath(path, stroke);
                    break;
                case ORGANIZER:
                    path.moveTo(4f, 19f);
                    path.lineTo(4f, 7f);
                    path.lineTo(9.5f, 7f);
                    path.lineTo(11.5f, 9.5f);
                    path.lineTo(20f, 9.5f);
                    path.lineTo(20f, 19f);
                    path.close();
                    canvas.drawPath(path, stroke);
                    break;
                case HISTORY:
                    // Counter-clockwise arc, open at the upper left where the
                    // arrow head sits, clock hands inside.
                    rect.set(5f, 5f, 20f, 20f);
                    path.arcTo(rect, 200f, 300f, false);
                    canvas.drawPath(path, stroke);
                    path.reset();
                    path.moveTo(5f, 4.5f);
                    path.lineTo(5f, 9.5f);
                    path.lineTo(10f, 9.5f);
                    canvas.drawPath(path, stroke);
                    path.reset();
                    path.moveTo(12f, 8.5f);
                    path.lineTo(12f, 12f);
                    path.lineTo(15f, 13.8f);
                    canvas.drawPath(path, stroke);
                    break;
                case AZAN:
                    path.moveTo(4.5f, 10f);
                    path.lineTo(8.5f, 10f);
                    path.lineTo(14f, 5.5f);
                    path.lineTo(14f, 18.5f);
                    path.lineTo(8.5f, 14f);
                    path.lineTo(4.5f, 14f);
                    path.close();
                    canvas.drawPath(path, stroke);
                    rect.set(14f, 9f, 20f, 15f);
                    path.reset();
                    path.arcTo(rect, -55f, 110f, false);
                    canvas.drawPath(path, stroke);
                    rect.set(12f, 6.5f, 23f, 17.5f);
                    path.reset();
                    path.arcTo(rect, -50f, 100f, false);
                    canvas.drawPath(path, stroke);
                    break;
                case CHECK:
                    path.moveTo(5f, 12.8f);
                    path.lineTo(10f, 17.8f);
                    path.lineTo(19f, 6.5f);
                    canvas.drawPath(path, stroke);
                    break;
                case X:
                    line(canvas, 6f, 6f, 18f, 18f);
                    line(canvas, 18f, 6f, 6f, 18f);
                    break;
                case CHEVRON:
                    path.moveTo(9f, 5f);
                    path.lineTo(16f, 12f);
                    path.lineTo(9f, 19f);
                    canvas.drawPath(path, stroke);
                    break;
                default:
                    line(canvas, 5f, 7f, 19f, 7f);
                    line(canvas, 5f, 12f, 19f, 12f);
                    line(canvas, 5f, 17f, 19f, 17f);
                    break;
            }
            canvas.restore();
        }

        /** Straight stroked segment on the 24-unit grid. */
        private void line(Canvas canvas, float x1, float y1, float x2, float y2) {
            // Fresh path each time so separate segments never join up.
            Path p = new Path();
            p.moveTo(x1, y1);
            p.lineTo(x2, y2);
            canvas.drawPath(p, stroke);
        }

        private void roundedRect(Canvas canvas, float l, float t, float r, float b,
                                 float radius) {
            rect.set(l, t, r, b);
            canvas.drawRoundRect(rect, radius, radius, stroke);
        }

        private void knob(Canvas canvas, float cx, float cy) {
            // Filled centre with a stroked ring reads as a slider knob and
            // punches visually through the track line behind it.
            Paint bg = new Paint(Paint.ANTI_ALIAS_FLAG);
            bg.setStyle(Paint.Style.FILL);
            bg.setColor(colors(getContext()).surface);
            canvas.drawCircle(cx, cy, 2.6f, bg);
            canvas.drawCircle(cx, cy, 2.4f, stroke);
            canvas.drawCircle(cx, cy, 0.9f, fill);
        }
    }

    // ---- Approved shader-style orb ----------------------------------------
    // Outer pale pink-white morphing shell ring + inner golden flame ring
    // with a dark centre, dense uncountable dust and layered glow, on a
    // fully transparent background. No solid ball, no glass sphere.
    // Shared by the home OrbView and the transparent overlay service.
    private static final Paint ORB_PAINT = new Paint(Paint.ANTI_ALIAS_FLAG);
    private static final Path ORB_PATH = new Path();
    private static final int ORB_DUST = 650;
    private static final float[] DUST_ANGLE = new float[ORB_DUST];
    private static final float[] DUST_RADIUS = new float[ORB_DUST];
    private static final float[] DUST_SIZE = new float[ORB_DUST];
    private static final float[] DUST_SPEED = new float[ORB_DUST];
    private static final float[] DUST_SEED = new float[ORB_DUST];
    static {
        long seed = 0x2545F4914F6CDD1DL;
        for (int i = 0; i < ORB_DUST; i++) {
            seed = seed * 6364136223846793005L + 1442695040888963407L;
            float a = ((seed >>> 33) & 0xFFFF) / 65535f;
            seed = seed * 6364136223846793005L + 1442695040888963407L;
            float b = ((seed >>> 33) & 0xFFFF) / 65535f;
            seed = seed * 6364136223846793005L + 1442695040888963407L;
            float c = ((seed >>> 33) & 0xFFFF) / 65535f;
            DUST_ANGLE[i] = a * 6.2831855f;
            // Bias dust into the annulus between the two rings, with a
            // scattered halo outside the shell and a little inside.
            DUST_RADIUS[i] = b < 0.62f ? 0.52f + 0.46f * c
                    : (b < 0.85f ? 0.98f + 0.10f * c : 0.18f + 0.34f * c);
            DUST_SIZE[i] = 0.5f + 1.1f * c * c;
            DUST_SPEED[i] = (0.02f + 0.05f * a) * (i % 3 == 0 ? -1f : 1f);
            DUST_SEED[i] = c * 6.2831855f;
        }
    }

    private static float orbNoise(double a, double t, double s1, double s2) {
        return (float) (0.55 * Math.sin(3 * a + t * s1)
                + 0.30 * Math.sin(7 * a - t * s2)
                + 0.15 * Math.sin(13 * a + t * (s1 + s2)));
    }

    /**
     * Draws the orb centred at (cx, cy) inside maxR. {@code timeSec} is a
     * continuously increasing clock; {@code level} 0..1 is the voice level
     * the orb beats with. Background is left untouched (transparent).
     */
    public static void drawOrb(Canvas canvas, float cx, float cy,
                               float maxR, float timeSec, float level) {
        if (canvas == null || maxR <= 2f) return;
        float lvl = Math.max(0f, Math.min(1f, level));
        double t = timeSec;
        // Heartbeat: lub-dub, roughly every 1.15s.
        double beatPhase = (t % 1.15) / 1.15;
        float beat = (float) (Math.exp(-Math.pow((beatPhase - 0.08) * 9, 2))
                + 0.55 * Math.exp(-Math.pow((beatPhase - 0.24) * 11, 2)));
        float scale = 1f + 0.018f * beat + 0.085f * lvl;
        float R = Math.min(maxR * 0.97f, maxR * 0.86f * scale);
        Paint p = ORB_PAINT;
        p.setShader(null);

        // Wide soft glow (faint; the rings carry the brightness).
        float glowR = Math.max(1f, R * 1.18f);
        p.setStyle(Paint.Style.FILL);
        p.setShader(new RadialGradient(cx, cy, glowR,
                new int[]{withAlpha(0xFFFF8A3D, 30 + Math.round(46f * lvl)),
                        withAlpha(0xFFFF5A1F, 12), withAlpha(0xFFFF5A1F, 0)},
                new float[]{0f, 0.62f, 1f}, Shader.TileMode.CLAMP));
        canvas.drawCircle(cx, cy, glowR, p);
        p.setShader(null);

        // Dark centre disc, fading out before the golden ring.
        float darkR = Math.max(1f, R * 0.56f);
        p.setShader(new RadialGradient(cx, cy, darkR,
                new int[]{Color.argb(215, 4, 4, 6),
                        Color.argb(170, 6, 5, 8), Color.argb(0, 6, 5, 8)},
                new float[]{0f, 0.72f, 1f}, Shader.TileMode.CLAMP));
        canvas.drawCircle(cx, cy, darkR, p);
        p.setShader(null);

        // Dense dust: sand-like, scattered, slowly flowing, twinkling.
        for (int i = 0; i < ORB_DUST; i++) {
            float ang = DUST_ANGLE[i] + (float) t * DUST_SPEED[i]
                    * (1f + 2.2f * lvl);
            float rad = R * DUST_RADIUS[i]
                    * (1f + 0.03f * (float) Math.sin(t * 1.3 + DUST_SEED[i])
                    + 0.05f * lvl);
            float px = cx + (float) Math.cos(ang) * rad;
            float py = cy + (float) Math.sin(ang) * rad;
            float tw = 0.35f + 0.65f * (float) Math.abs(
                    Math.sin(t * 1.7 + DUST_SEED[i] * 3.1f));
            int col = DUST_RADIUS[i] < 0.72f ? 0xFFFFC21F
                    : (DUST_RADIUS[i] < 0.98f ? 0xFFFF9A66 : 0xFFFFE3D3);
            p.setColor(withAlpha(col,
                    Math.round((26f + 95f * tw) * (0.75f + 0.45f * lvl))));
            canvas.drawCircle(px, py,
                    Math.max(0.4f, DUST_SIZE[i] * (0.8f + 0.5f * lvl)), p);
        }

        // Filament wisps curling inside the shell, counter-flowing.
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeCap(Paint.Cap.ROUND);
        for (int i = 0; i < 46; i++) {
            double a0 = i * 2.399963 + t * 0.11;
            float rr = R * (0.60f + 0.34f * ((i * 37 % 100) / 100f));
            float sweep = 0.45f + 0.8f * ((i * 53 % 100) / 100f);
            float wob = 1f + 0.035f * orbNoise(a0, t, 0.9, 1.4);
            p.setStrokeWidth(Math.max(0.7f, R * 0.006f));
            p.setColor(withAlpha(i % 3 == 0 ? 0xFFFFC21F : 0xFFFFD9C4,
                    20 + (i * 29 % 46)));
            RectF arc = new RectF(cx - rr * wob, cy - rr * wob,
                    cx + rr * wob, cy + rr * wob);
            canvas.drawArc(arc, (float) Math.toDegrees(a0),
                    (float) Math.toDegrees(sweep), false, p);
        }

        // Inner golden flame ring: morphing radius with flame peaks.
        float innerR = R * 0.54f * (1f + 0.05f * lvl + 0.012f * beat);
        drawMorphRing(canvas, cx, cy, innerR, t, true, lvl);
        // Outer pale shell ring.
        drawMorphRing(canvas, cx, cy, R, t, false, lvl);
        p.setStrokeCap(Paint.Cap.BUTT);
        p.setStyle(Paint.Style.FILL);
    }

    /** One morphing ring, drawn in layered glow passes. */
    private static void drawMorphRing(Canvas canvas, float cx, float cy,
                                      float baseR, double t,
                                      boolean golden, float lvl) {
        int seg = 160;
        Path path = ORB_PATH;
        path.reset();
        for (int i = 0; i <= seg; i++) {
            double a = Math.PI * 2d * i / seg;
            float m;
            if (golden) {
                double flame = Math.pow(Math.max(0d,
                        Math.sin(5 * a - t * 2.1
                                + 1.3 * Math.sin(3 * a + t * 0.8))), 3d);
                double flame2 = Math.pow(Math.max(0d,
                        Math.sin(9 * a + t * 3.0)), 4d);
                m = 1f + 0.045f * orbNoise(a, t, 1.6, 2.3)
                        + (0.13f + 0.10f * lvl) * (float) flame
                        + 0.06f * (float) flame2;
            } else {
                m = 1f + 0.038f * orbNoise(a, t, 0.7, 1.15)
                        + 0.012f * (float) Math.sin(21 * a - t * 2.6);
            }
            float r = baseR * m;
            float x = cx + (float) Math.cos(a) * r;
            float y = cy + (float) Math.sin(a) * r;
            if (i == 0) path.moveTo(x, y); else path.lineTo(x, y);
        }
        path.close();
        Paint p = ORB_PAINT;
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeJoin(Paint.Join.ROUND);
        if (golden) {
            // Wide halo, body, bright core.
            p.setStrokeWidth(Math.max(2f, baseR * 0.11f));
            p.setColor(withAlpha(0xFFFF7A00, 34 + Math.round(30f * lvl)));
            canvas.drawPath(path, p);
            p.setStrokeWidth(Math.max(1.4f, baseR * 0.045f));
            p.setColor(withAlpha(0xFFFFA51F, 105));
            canvas.drawPath(path, p);
            p.setStrokeWidth(Math.max(1f, baseR * 0.016f));
            p.setColor(withAlpha(0xFFFFD21F, 225));
            canvas.drawPath(path, p);
        } else {
            p.setStrokeWidth(Math.max(2f, baseR * 0.055f));
            p.setColor(withAlpha(0xFFFFB59A, 30 + Math.round(24f * lvl)));
            canvas.drawPath(path, p);
            p.setStrokeWidth(Math.max(1.3f, baseR * 0.022f));
            p.setColor(withAlpha(0xFFFFD9C4, 92));
            canvas.drawPath(path, p);
            p.setStrokeWidth(Math.max(0.9f, baseR * 0.008f));
            p.setColor(withAlpha(0xFFFFF3EA, 215));
            canvas.drawPath(path, p);
        }
    }

    /**
     * The approved orb on a transparent background (see {@link #drawOrb}).
     * Beats on its own heartbeat; {@link #setLevel(float)} makes it beat
     * with the voice. Animator runs only while attached.
     */
    public static final class OrbView extends View {
        private ValueAnimator ticker;
        private boolean pulsing = true;
        private int orbColor = ACCENT;
        private float level = 0f;
        private float targetLevel = 0f;

        public OrbView(Context c) {
            super(c);
            init();
        }

        public OrbView(Context c, AttributeSet attrs) {
            super(c, attrs);
            init();
        }

        private void init() {
            setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        }

        /** Kept for API compatibility; the orb has its own palette. */
        public void setColor(int color) { this.orbColor = color; }

        public int getColor() { return orbColor; }

        /** Voice level 0..1 the orb beats with. */
        public void setLevel(float l) {
            targetLevel = Math.max(0f, Math.min(1f, l));
        }

        /** Turns the animation on or off (on by default). */
        public void setPulsing(boolean pulsing) {
            this.pulsing = pulsing;
            if (pulsing) {
                if (isAttachedToWindow()) startTicker();
            } else {
                stopTicker();
                invalidate();
            }
        }

        public boolean isPulsing() { return pulsing; }

        @Override
        protected void onMeasure(int widthSpec, int heightSpec) {
            int def = dp(getContext(), 160);
            setMeasuredDimension(
                    resolveSize(def, widthSpec),
                    resolveSize(def, heightSpec));
        }

        @Override
        protected void onAttachedToWindow() {
            super.onAttachedToWindow();
            if (pulsing) startTicker();
        }

        @Override
        protected void onDetachedFromWindow() {
            stopTicker();
            super.onDetachedFromWindow();
        }

        private void startTicker() {
            if (ticker != null && ticker.isRunning()) return;
            ticker = ValueAnimator.ofFloat(0f, 1f);
            ticker.setDuration(1000L);
            ticker.setRepeatCount(ValueAnimator.INFINITE);
            ticker.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
                @Override
                public void onAnimationUpdate(ValueAnimator animation) {
                    float k = targetLevel > level ? 0.45f : 0.16f;
                    level += (targetLevel - level) * k;
                    targetLevel *= 0.92f;
                    invalidate();
                }
            });
            ticker.start();
        }

        private void stopTicker() {
            if (ticker != null) {
                ticker.cancel();
                ticker = null;
            }
        }

        @Override
        protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            int w = getWidth() - getPaddingLeft() - getPaddingRight();
            int h = getHeight() - getPaddingTop() - getPaddingBottom();
            if (w <= 0 || h <= 0) return;
            float cx = getPaddingLeft() + w / 2f;
            float cy = getPaddingTop() + h / 2f;
            drawOrb(canvas, cx, cy, Math.min(w, h) / 2f,
                    System.currentTimeMillis() / 1000f, level);
        }
    }

}
