package org.bharatos.sandbox.ui;

import android.content.Context;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * Bharat-OS visual design system tuned for Samsung Galaxy A53 Super AMOLED (1080x2400, 120Hz).
 */
public final class Theme {
    public static final int BG = 0xFF05070B;
    public static final int SURFACE = 0xFF0E131B;
    public static final int CARD = 0xFF141B26;
    public static final int CARD_ELEVATED = 0xFF1B2432;
    public static final int BORDER = 0xFF243144;
    public static final int TEXT = 0xFFF3F6FA;
    public static final int MUTED = 0xFF93A2B8;
    public static final int SAFFRON = 0xFFFF9933;
    public static final int WHITE_ACCENT = 0xFFF4F7FB;
    public static final int GREEN_INDIA = 0xFF138808;
    public static final int EMERALD = 0xFF18C37E;
    public static final int INDIGO = 0xFF4F7DFF;
    public static final int CYAN = 0xFF13C2C2;
    public static final int DANGER = 0xFFFF4D5E;
    public static final int WARNING = 0xFFF59E0B;

    private Theme() {}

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
        TextView tv = label(ctx, text, 11, fgColor, true);
        tv.setBackground(roundBg(bgColor, 0, 12, ctx));
        tv.setPadding(dp(ctx, 9), dp(ctx, 3), dp(ctx, 9), dp(ctx, 3));
        return tv;
    }

    public static TextView button(Context ctx, String text, int bgColor, int fgColor, View.OnClickListener listener) {
        TextView tv = label(ctx, text, 14, fgColor, true);
        tv.setGravity(Gravity.CENTER);
        tv.setBackground(roundBg(bgColor, 0, 12, ctx));
        tv.setPadding(dp(ctx, 14), dp(ctx, 11), dp(ctx, 14), dp(ctx, 11));
        tv.setOnClickListener(listener);
        return tv;
    }

    public static LinearLayout card(Context ctx) {
        LinearLayout ll = new LinearLayout(ctx);
        ll.setOrientation(LinearLayout.VERTICAL);
        ll.setBackground(roundBg(CARD, BORDER, 16, ctx));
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

        TextView back = label(ctx, "←", 20, SAFFRON, true);
        back.setGravity(Gravity.CENTER);
        back.setBackground(roundBg(CARD_ELEVATED, BORDER, 12, ctx));
        LinearLayout.LayoutParams backLp = new LinearLayout.LayoutParams(dp(ctx, 40), dp(ctx, 40));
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
