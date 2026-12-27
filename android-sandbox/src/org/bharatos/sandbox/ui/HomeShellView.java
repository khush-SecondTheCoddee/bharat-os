package org.bharatos.sandbox.ui;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import org.bharatos.sandbox.os.BharatKernel;
import org.bharatos.sandbox.os.SecurityAuditor;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * Bharat-OS Mobile Launcher Shell tuned for 1080x2400 (20:9) Super AMOLED 120Hz displays.
 */
public final class HomeShellView extends LinearLayout {
    public interface LauncherListener {
        void onOpenApp(String appId);
        void onLock();
    }

    private final TextView clockView;
    private final TextView dateView;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable clockTick;

    public HomeShellView(Context ctx, final BharatKernel kernel, final LauncherListener listener) {
        super(ctx);
        setOrientation(VERTICAL);
        setBackgroundColor(Theme.BG);

        addView(Theme.tricolorBar(ctx, 2));

        // Top OS status bar
        LinearLayout statusBar = new LinearLayout(ctx);
        statusBar.setOrientation(HORIZONTAL);
        statusBar.setGravity(Gravity.CENTER_VERTICAL);
        statusBar.setPadding(Theme.dp(ctx, 18), Theme.dp(ctx, 10), Theme.dp(ctx, 18), Theme.dp(ctx, 6));

        statusBar.addView(Theme.label(ctx, "BHARAT-OS", 11.5f, Theme.SAFFRON, true));
        View sp = new View(ctx);
        statusBar.addView(sp, new LayoutParams(0, 1, 1f));
        String netLabel = kernel.firewall.isNetworkEnabled() ? "HTTPS FILTER" : "AIR-GAPPED";
        statusBar.addView(Theme.pill(ctx, netLabel,
                Theme.withAlpha(kernel.firewall.isNetworkEnabled() ? Theme.INDIGO : Theme.EMERALD, 38),
                kernel.firewall.isNetworkEnabled() ? Theme.INDIGO : Theme.EMERALD));
        addView(statusBar);

        ScrollView scroll = new ScrollView(ctx);
        LinearLayout content = new LinearLayout(ctx);
        content.setOrientation(VERTICAL);
        content.setPadding(Theme.dp(ctx, 18), Theme.dp(ctx, 14), Theme.dp(ctx, 18), Theme.dp(ctx, 16));

        // Hero clock + security posture
        clockView = Theme.label(ctx, "", 48, Theme.TEXT, true);
        content.addView(clockView);
        dateView = Theme.label(ctx, "", 13, Theme.MUTED, false);
        content.addView(dateView);

        // Live Security Shield Card
        SecurityAuditor.Report audit = SecurityAuditor.runAudit(ctx, kernel);
        int scoreColor = audit.score >= 85 ? Theme.EMERALD : Theme.WARNING;
        LinearLayout shield = Theme.card(ctx);
        LayoutParams shLp = new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
        shLp.topMargin = Theme.dp(ctx, 18);
        shLp.bottomMargin = Theme.dp(ctx, 18);

        LinearLayout shRow = new LinearLayout(ctx);
        shRow.setOrientation(HORIZONTAL);
        shRow.setGravity(Gravity.CENTER_VERTICAL);

        LinearLayout shText = new LinearLayout(ctx);
        shText.setOrientation(VERTICAL);
        shText.addView(Theme.label(ctx, "Security Posture: " + audit.score + "/100 (" + audit.grade + ")",
                14.5f, scoreColor, true));
        shText.addView(Theme.label(ctx,
                kernel.vault.getBackingLabel() + "  •  " + kernel.vfs.getFileCount() + " vault objs  •  "
                        + kernel.firewall.getBlockedCount() + " blocked",
                11, Theme.MUTED, false));
        shRow.addView(shText, new LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f));

        shRow.addView(Theme.pill(ctx, kernel.profiler.isSamsungA53 ? "A53 5G" : "ARM64",
                Theme.withAlpha(Theme.SAFFRON, 40), Theme.SAFFRON));
        shield.addView(shRow);
        shield.setOnClickListener(new OnClickListener() {
            @Override
            public void onClick(View v) { listener.onOpenApp("security"); }
        });
        content.addView(shield, shLp);

        // Quick action pills
        LinearLayout quickRow = new LinearLayout(ctx);
        quickRow.setOrientation(HORIZONTAL);
        LayoutParams qLp = new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
        qLp.bottomMargin = Theme.dp(ctx, 18);
        quickRow.addView(quickChip(ctx, "Lock OS", Theme.SAFFRON, new OnClickListener() {
            @Override
            public void onClick(View v) { listener.onLock(); }
        }), chipLp(ctx, 8));
        quickRow.addView(quickChip(ctx, "Firewall", Theme.DANGER, new OnClickListener() {
            @Override
            public void onClick(View v) { listener.onOpenApp("firewall"); }
        }), chipLp(ctx, 8));
        quickRow.addView(quickChip(ctx, "Shell", Theme.INDIGO, new OnClickListener() {
            @Override
            public void onClick(View v) { listener.onOpenApp("terminal"); }
        }), chipLp(ctx, 0));
        content.addView(quickRow, qLp);

        // App grid (3 columns)
        List<BharatKernel.SandboxApp> apps = kernel.getApps();
        for (int i = 0; i < apps.size(); i += 3) {
            LinearLayout row = new LinearLayout(ctx);
            row.setOrientation(HORIZONTAL);
            LayoutParams rLp = new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
            rLp.bottomMargin = Theme.dp(ctx, 12);
            for (int j = 0; j < 3; j++) {
                int idx = i + j;
                if (idx < apps.size()) {
                    final BharatKernel.SandboxApp app = apps.get(idx);
                    row.addView(appTile(ctx, app, new OnClickListener() {
                        @Override
                        public void onClick(View v) { listener.onOpenApp(app.id); }
                    }), tileLp(ctx, j < 2 ? 10 : 0));
                } else {
                    row.addView(new View(ctx), tileLp(ctx, 0));
                }
            }
            content.addView(row, rLp);
        }

        scroll.addView(content);
        addView(scroll, new LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f));

        // Bottom Dock
        LinearLayout dock = new LinearLayout(ctx);
        dock.setOrientation(HORIZONTAL);
        dock.setGravity(Gravity.CENTER);
        dock.setBackground(Theme.roundBg(Theme.SURFACE, Theme.BORDER, 22, ctx));
        int dp = Theme.dp(ctx, 10);
        dock.setPadding(dp, dp, dp, dp);
        LayoutParams dockLp = new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
        dockLp.setMargins(Theme.dp(ctx, 16), Theme.dp(ctx, 6), Theme.dp(ctx, 16), Theme.dp(ctx, 10));

        String[] dockIds = {"image", "vault", "notes", "security"};
        for (final String id : dockIds) {
            BharatKernel.SandboxApp app = kernel.getApp(id);
            if (app == null) continue;
            TextView icon = Theme.label(ctx, app.badge, 14, 0xFF070A0F, true);
            icon.setGravity(Gravity.CENTER);
            icon.setBackground(Theme.roundBg(app.accentColor, 0, 14, ctx));
            LayoutParams iLp = new LayoutParams(0, Theme.dp(ctx, 48), 1f);
            iLp.leftMargin = Theme.dp(ctx, 6);
            iLp.rightMargin = Theme.dp(ctx, 6);
            icon.setOnClickListener(new OnClickListener() {
                @Override
                public void onClick(View v) { listener.onOpenApp(id); }
            });
            dock.addView(icon, iLp);
        }
        addView(dock, dockLp);

        // Gesture home pill indicator
        View pill = new View(ctx);
        pill.setBackground(Theme.roundBg(Theme.withAlpha(Theme.TEXT, 90), 0, 4, ctx));
        LayoutParams pLp = new LayoutParams(Theme.dp(ctx, 120), Theme.dp(ctx, 4));
        pLp.gravity = Gravity.CENTER_HORIZONTAL;
        pLp.bottomMargin = Theme.dp(ctx, 8);
        addView(pill, pLp);

        clockTick = new Runnable() {
            @Override
            public void run() {
                Date now = new Date();
                clockView.setText(new SimpleDateFormat("HH:mm", Locale.US).format(now));
                dateView.setText(new SimpleDateFormat("EEEE, d MMM yyyy", Locale.US).format(now)
                        + "  •  Sandbox Ready");
                handler.postDelayed(this, 15_000L);
            }
        };
        clockTick.run();
    }

    private LinearLayout appTile(Context ctx, BharatKernel.SandboxApp app, OnClickListener listener) {
        LinearLayout tile = new LinearLayout(ctx);
        tile.setOrientation(VERTICAL);
        tile.setGravity(Gravity.CENTER);
        tile.setBackground(Theme.roundBg(Theme.CARD, Theme.BORDER, 16, ctx));
        tile.setPadding(Theme.dp(ctx, 8), Theme.dp(ctx, 14), Theme.dp(ctx, 8), Theme.dp(ctx, 12));

        TextView icon = Theme.label(ctx, app.badge, 16, 0xFF070A0F, true);
        icon.setGravity(Gravity.CENTER);
        icon.setBackground(Theme.roundBg(app.accentColor, 0, 14, ctx));
        tile.addView(icon, new LayoutParams(Theme.dp(ctx, 46), Theme.dp(ctx, 46)));

        TextView name = Theme.label(ctx, app.name, 11.5f, Theme.TEXT, true);
        name.setGravity(Gravity.CENTER);
        LayoutParams nLp = new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
        nLp.topMargin = Theme.dp(ctx, 8);
        tile.addView(name, nLp);

        tile.setOnClickListener(listener);
        return tile;
    }

    private TextView quickChip(Context ctx, String text, int color, OnClickListener listener) {
        TextView tv = Theme.label(ctx, text, 12, color, true);
        tv.setGravity(Gravity.CENTER);
        tv.setBackground(Theme.roundBg(Theme.withAlpha(color, 32), Theme.withAlpha(color, 90), 12, ctx));
        tv.setPadding(Theme.dp(ctx, 10), Theme.dp(ctx, 9), Theme.dp(ctx, 10), Theme.dp(ctx, 9));
        tv.setOnClickListener(listener);
        return tv;
    }

    private LayoutParams chipLp(Context ctx, int rightDp) {
        LayoutParams lp = new LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f);
        lp.rightMargin = Theme.dp(ctx, rightDp);
        return lp;
    }

    private LayoutParams tileLp(Context ctx, int rightDp) {
        LayoutParams lp = new LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f);
        lp.rightMargin = Theme.dp(ctx, rightDp);
        return lp;
    }

    @Override
    protected void onDetachedFromWindow() {
        super.onDetachedFromWindow();
        handler.removeCallbacks(clockTick);
    }
}
