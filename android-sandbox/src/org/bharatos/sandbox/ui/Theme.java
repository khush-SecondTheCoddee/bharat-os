package org.bharatos.sandbox.ui;

import android.content.Context;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.animation.DecelerateInterpolator;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * Bharat-OS v4.0 Visual Design System
 * Modern layered glass-obsidian aesthetic tuned for Samsung Galaxy A53 5G (120Hz Super AMOLED).
 */
public final class Theme {
    public static int BG = 0xFF04060A;
    public static int SURFACE = 0xFF0C1119;
    public static int CARD = 0xFF131B27;
    public static int CARD_ELEVATED = 0xFF1A2434;
    public static int BORDER = 0xFF233044;
    public static int TEXT = 0xFFF4F7FB;
    public static int MUTED = 0xFF8FA1B8;

    public static final int SAFFRON = 0xFFFF9933;
    public static final int WHITE_ACCENT = 0xFFF4F7FB;
    public static final int GREEN_INDIA = 0xFF138808;
    public static final int EMERALD = 0xFF18D189;
    public static final int INDIGO = 0xFF5683FF;
    public static final int CYAN = 0xFF22D3EE;
    public static final int VIOLET = 0xFFA78BFA;
    public static final int DANGER = 0xFFFF4D64;
    public static final int WARNING = 0xFFF59E0B;

    private static boolean slateMode = false;

    private Theme() {}

    public static boolean isSlateMode() { return slateMode; }

    public static void setSlateMode(boolean slate) {
        slateMode = slate;
        if (slate) {
            BG = 0xFF0B1220;
            SURFACE = 0xFF111A2C;
            CARD = 0xFF172238;
            CARD_ELEVATED = 0xFF1F2D49;
            BORDER = 0xFF2D3F61;
        } else {
            BG = 0xFF04060A;
            SURFACE = 0xFF0C1119;
            CARD = 0xFF131B27;
            CARD_ELEVATED = 0xFF1A2434;
            BORDER = 0xFF233044;
        }
    }

    public static int dp(Context ctx, float dp) {
        return Math.round(TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_DIP, dp, ctx.getResources().getDisplayMetrics()));
    }

    public static GradientDrawable roundBg(int fillColor, int borderColor, float radiusDp, Context ctx) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(fillColor);
        d.setCornerRadius(dp(ctx, radiusDp));
        if (borderColor != 0) {
            d.setStroke(dp(ctx, 1), borderColor);
        }
        return d;
    }

    public static GradientDrawable gradientCard(int topColor, int bottomColor, int borderColor, float radiusDp, Context ctx) {
        GradientDrawable d = new GradientDrawable(
                GradientDrawable.Orientation.TL_BR, new int[]{topColor, bottomColor});
        d.setCornerRadius(dp(ctx, radiusDp));
        if (borderColor != 0) {
            d.setStroke(dp(ctx, 1), borderColor);
        }
        return d;
    }

    public static GradientDrawable squircleIcon(int accentColor, Context ctx, float radiusDp) {
        int darker = Color.rgb(
                Math.max(0, Math.round(Color.red(accentColor) * 0.72f)),
                Math.max(0, Math.round(Color.green(accentColor) * 0.72f)),
                Math.max(0, Math.round(Color.blue(accentColor) * 0.72f)));
        GradientDrawable d = new GradientDrawable(
                GradientDrawable.Orientation.TL_BR, new int[]{accentColor, darker});
        d.setCornerRadius(dp(ctx, radiusDp));
        d.setStroke(dp(ctx, 1), withAlpha(0xFFFFFFFF, 45));
        return d;
    }

    public static void animateIn(View v) {
        v.setAlpha(0f);
        v.setTranslationY(dp(v.getContext(), 12));
        v.animate()
                .alpha(1f)
                .translationY(0f)
                .setDuration(210L)
                .setInterpolator(new DecelerateInterpolator())
                .start();
    }

    public static TextView label(Context ctx, String text, float sp, int color, boolean bold) {
        TextView tv = new TextView(ctx);
        tv.setText(text);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        tv.setTextColor(color);
        if (bold) tv.setTypeface(Typeface.DEFAULT_BOLD);
        return tv;
    }

    public static TextView mono(Context ctx, String text, float sp, int color) {
        TextView tv = new TextView(ctx);
        tv.setText(text);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        tv.setTextColor(color);
        tv.setTypeface(Typeface.MONOSPACE);
        return tv;
    }

    public static TextView pill(Context ctx, String text, int bgColor, int fgColor) {
        TextView tv = label(ctx, text, 10.5f, fgColor, true);
        tv.setBackground(roundBg(bgColor, withAlpha(fgColor, 70), 99, ctx));
        tv.setPadding(dp(ctx, 9), dp(ctx, 3.5f), dp(ctx, 9), dp(ctx, 3.5f));
        return tv;
    }

    public static TextView button(Context ctx, String text, int bgColor, int fgColor, View.OnClickListener listener) {
        TextView tv = label(ctx, text, 13.5f, fgColor, true);
        tv.setGravity(Gravity.CENTER);
        tv.setBackground(roundBg(bgColor, 0, 14, ctx));
        tv.setPadding(dp(ctx, 14), dp(ctx, 12), dp(ctx, 14), dp(ctx, 12));
        tv.setOnClickListener(listener);
        return tv;
    }

    public static LinearLayout card(Context ctx) {
        LinearLayout ll = new LinearLayout(ctx);
        ll.setOrientation(LinearLayout.VERTICAL);
        ll.setBackground(roundBg(CARD, BORDER, 18, ctx));
        int p = dp(ctx, 14);
        ll.setPadding(p, p, p, p);
        return ll;
    }

    public static View tricolorBar(Context ctx, int heightDp) {
        LinearLayout bar = new LinearLayout(ctx);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setLayoutParams(new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(ctx, heightDp)));
        int[] cols = {SAFFRON, WHITE_ACCENT, GREEN_INDIA};
        for (int c : cols) {
            View seg = new View(ctx);
            seg.setBackgroundColor(c);
            bar.addView(seg, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f));
        }
        return bar;
    }

    public static int withAlpha(int color, int alpha) {
        return Color.argb(alpha, Color.red(color), Color.green(color), Color.blue(color));
    }

    public static LinearLayout appHeader(Context ctx, String title, String subtitle, Runnable onBack) {
        LinearLayout bar = new LinearLayout(ctx);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setBackgroundColor(SURFACE);
        bar.setPadding(dp(ctx, 12), dp(ctx, 10), dp(ctx, 14), dp(ctx, 10));

        TextView back = label(ctx, "‹", 24, SAFFRON, true);
        back.setGravity(Gravity.CENTER);
        back.setBackground(roundBg(CARD_ELEVATED, BORDER, 12, ctx));
        LinearLayout.LayoutParams backLp = new LinearLayout.LayoutParams(dp(ctx, 38), dp(ctx, 38));
        backLp.rightMargin = dp(ctx, 12);
        back.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) { onBack.run(); }
        });
        bar.addView(back, backLp);

        LinearLayout titles = new LinearLayout(ctx);
        titles.setOrientation(LinearLayout.VERTICAL);
        titles.addView(label(ctx, title, 16, TEXT, true));
        if (subtitle != null && !subtitle.isEmpty()) {
            titles.addView(label(ctx, subtitle, 11, MUTED, false));
        }
        bar.addView(titles, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        return bar;
    }
}
