package org.bharatos.sandbox.ui;

import android.app.Activity;
import android.content.Context;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.Window;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.view.WindowManager;
import android.view.animation.DecelerateInterpolator;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * Bharat-OS v6.0 Realistic Mobile OS Design System.
 * - True edge-to-edge immersive fullscreen (hides Android top status bar & lower nav buttons).
 * - Switchable live wallpaper presets: Aurora, Obsidian, Slate, Dusk.
 * - Frosted glass cards, borderless squircle icons, smooth 120Hz animations.
 */
public final class Theme {
    public static int BG = 0xFF05080F;
    public static int SURFACE = 0xFF0D1420;
    public static int CARD = 0xFF141E2E;
    public static int CARD_ELEVATED = 0xFF1D293E;
    public static int BORDER = 0xFF283852;
    public static int TEXT = 0xFFF5F8FC;
    public static int MUTED = 0xFF94A7C2;

    public static final int SAFFRON = 0xFFFF9933;
    public static final int WHITE_ACCENT = 0xFFF4F7FB;
    public static final int GREEN_INDIA = 0xFF138808;
    public static final int EMERALD = 0xFF1ED68E;
    public static final int INDIGO = 0xFF5D8BFF;
    public static final int CYAN = 0xFF22D3EE;
    public static final int VIOLET = 0xFFA78BFA;
    public static final int ROSE = 0xFFFB7185;
    public static final int DANGER = 0xFFFF4D67;
    public static final int WARNING = 0xFFFBBF24;

    // Wallpaper presets: 0=Aurora, 1=Obsidian, 2=Dusk, 3=Slate
    private static int wallpaperIndex = 0;

    private Theme() {}

    public static int getWallpaperIndex() { return wallpaperIndex; }

    public static String getWallpaperName() {
        switch (wallpaperIndex) {
            case 1: return "OBSIDIAN";
            case 2: return "DUSK";
            case 3: return "SLATE";
            default: return "AURORA";
        }
    }

    public static void setWallpaperIndex(int idx) {
        wallpaperIndex = ((idx % 4) + 4) % 4;
        switch (wallpaperIndex) {
            case 1: // Pure AMOLED Obsidian
                BG = 0xFF020306; SURFACE = 0xFF0A0D13; CARD = 0xFF111621; CARD_ELEVATED = 0xFF182030; BORDER = 0xFF222D40;
                break;
            case 2: // Warm Saffron-Indigo Dusk
                BG = 0xFF0E0914; SURFACE = 0xFF181124; CARD = 0xFF221833; CARD_ELEVATED = 0xFF2D2042; BORDER = 0xFF402F5C;
                break;
            case 3: // Deep Ocean Slate
                BG = 0xFF0A1422; SURFACE = 0xFF101E33; CARD = 0xFF162842; CARD_ELEVATED = 0xFF1E3557; BORDER = 0xFF2B4973;
                break;
            default: // Midnight Aurora
                BG = 0xFF050A14; SURFACE = 0xFF0B1424; CARD = 0xFF121F35; CARD_ELEVATED = 0xFF1A2C4A; BORDER = 0xFF263F66;
                break;
        }
    }

    public static void cycleWallpaper() {
        setWallpaperIndex(wallpaperIndex + 1);
    }

    public static GradientDrawable wallpaperDrawable() {
        int[] colors;
        switch (wallpaperIndex) {
            case 1: // Obsidian
                colors = new int[]{0xFF0B101A, 0xFF020306, 0xFF04060A};
                break;
            case 2: // Dusk (subtle saffron-plum-midnight glow)
                colors = new int[]{0xFF311B2E, 0xFF160E21, 0xFF0A0712};
                break;
            case 3: // Ocean Slate
                colors = new int[]{0xFF103152, 0xFF0B1C31, 0xFF07111F};
                break;
            default: // Midnight Aurora (deep emerald-teal-indigo)
                colors = new int[]{0xFF0C2A3B, 0xFF0A172C, 0xFF04070E};
                break;
        }
        GradientDrawable d = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, colors);
        d.setGradientType(GradientDrawable.LINEAR_GRADIENT);
        return d;
    }

    /**
     * Hides BOTH the Android top status bar and lower navigation buttons permanently
     * (reappearing only transiently if the user drags from the extreme edge).
     */
    @SuppressWarnings("deprecation")
    public static void applyImmersiveFullscreen(Activity activity) {
        Window window = activity.getWindow();
        if (window == null) return;
        window.addFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN);
        window.addFlags(WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            WindowManager.LayoutParams lp = window.getAttributes();
            lp.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
            window.setAttributes(lp);
        }
        View decor = window.getDecorView();
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            window.setDecorFitsSystemWindows(false);
            WindowInsetsController ctrl = decor.getWindowInsetsController();
            if (ctrl != null) {
                ctrl.hide(WindowInsets.Type.statusBars() | WindowInsets.Type.navigationBars());
                ctrl.setSystemBarsBehavior(WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
            }
        } else {
            decor.setSystemUiVisibility(
                    View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                            | View.SYSTEM_UI_FLAG_FULLSCREEN
                            | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                            | View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                            | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                            | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
            );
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

    public static GradientDrawable glassPanel(Context ctx, float radiusDp) {
        return roundBg(withAlpha(SURFACE, 195), withAlpha(0xFFFFFFFF, 30), radiusDp, ctx);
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
        int brighter = Color.rgb(
                Math.min(255, Math.round(Color.red(accentColor) * 1.12f)),
                Math.min(255, Math.round(Color.green(accentColor) * 1.12f)),
                Math.min(255, Math.round(Color.blue(accentColor) * 1.12f)));
        int darker = Color.rgb(
                Math.max(0, Math.round(Color.red(accentColor) * 0.65f)),
                Math.max(0, Math.round(Color.green(accentColor) * 0.65f)),
                Math.max(0, Math.round(Color.blue(accentColor) * 0.65f)));
        GradientDrawable d = new GradientDrawable(
                GradientDrawable.Orientation.TL_BR, new int[]{brighter, accentColor, darker});
        d.setCornerRadius(dp(ctx, radiusDp));
        d.setStroke(dp(ctx, 1), withAlpha(0xFFFFFFFF, 60));
        return d;
    }

    public static void animateIn(View v) {
        v.setAlpha(0f);
        v.setScaleX(0.985f);
        v.setScaleY(0.985f);
        v.animate()
                .alpha(1f)
                .scaleX(1f)
                .scaleY(1f)
                .setDuration(190L)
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
        tv.setBackground(roundBg(bgColor, withAlpha(fgColor, 68), 99, ctx));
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
        ll.setBackground(roundBg(withAlpha(CARD, 225), withAlpha(0xFFFFFFFF, 24), 20, ctx));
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
        bar.setBackgroundColor(withAlpha(SURFACE, 235));
        bar.setPadding(dp(ctx, 14), dp(ctx, 28), dp(ctx, 14), dp(ctx, 12));

        TextView back = label(ctx, "‹", 24, SAFFRON, true);
        back.setGravity(Gravity.CENTER);
        back.setBackground(roundBg(withAlpha(0xFFFFFFFF, 18), withAlpha(0xFFFFFFFF, 30), 99, ctx));
        LinearLayout.LayoutParams backLp = new LinearLayout.LayoutParams(dp(ctx, 38), dp(ctx, 38));
        backLp.rightMargin = dp(ctx, 12);
        back.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) { onBack.run(); }
        });
        bar.addView(back, backLp);

        LinearLayout titles = new LinearLayout(ctx);
        titles.setOrientation(LinearLayout.VERTICAL);
        titles.addView(label(ctx, title, 16.5f, TEXT, true));
        if (subtitle != null && !subtitle.isEmpty()) {
            titles.addView(label(ctx, subtitle, 11, MUTED, false));
        }
        bar.addView(titles, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        return bar;
    }
}
