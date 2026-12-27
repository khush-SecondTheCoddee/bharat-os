package org.bharatos.sandbox.ui;

import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.BatteryManager;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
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
 * Bharat-OS v4.0 Mobile Shell Launcher
 * - Live status bar (clock, real battery %, network shield, Quick Settings trigger)
 * - Slide-down Quick Settings Control Center & Activity/Security Feed
 * - Gradient hero card, squircle app icons, glass dock
 * - Bottom navigation bar (Back / Home / Recents App Switcher)
 */
public final class HomeShellView extends FrameLayout {
    public interface LauncherListener {
        void onOpenApp(String appId);
        void onLock();
        void onUnmountImage();
        void onThemeOrSecurityChanged();
    }

    private final Context ctx;
    private final BharatKernel kernel;
    private final LauncherListener listener;
    private final TextView clockView;
    private final TextView miniClockView;
    private final TextView batteryView;
    private final TextView dateView;
    private final LinearLayout shadeOverlay;
    private final LinearLayout recentsOverlay;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable clockTick;

    public HomeShellView(Context ctx, BharatKernel kernel, LauncherListener listener) {
        super(ctx);
        this.ctx = ctx;
        this.kernel = kernel;
        this.listener = listener;
        setBackgroundColor(Theme.BG);

        LinearLayout mainCol = new LinearLayout(ctx);
        mainCol.setOrientation(LinearLayout.VERTICAL);

        mainCol.addView(Theme.tricolorBar(ctx, 2));

        // Top OS Status Bar (tap to open Control Center / Quick Settings)
        LinearLayout statusBar = new LinearLayout(ctx);
        statusBar.setOrientation(LinearLayout.HORIZONTAL);
        statusBar.setGravity(Gravity.CENTER_VERTICAL);
        statusBar.setPadding(Theme.dp(ctx, 16), Theme.dp(ctx, 9), Theme.dp(ctx, 16), Theme.dp(ctx, 6));

        miniClockView = Theme.label(ctx, "00:00", 12, Theme.TEXT, true);
        statusBar.addView(miniClockView);

        TextView brand = Theme.label(ctx, "  •  BHARAT-OS", 11, Theme.SAFFRON, true);
        statusBar.addView(brand);

        View sp = new View(ctx);
        statusBar.addView(sp, new LinearLayout.LayoutParams(0, 1, 1f));

        String netBadge = kernel.firewall.isNetworkEnabled() ? "TLS" : "AIRGAP";
        statusBar.addView(Theme.pill(ctx, netBadge,
                Theme.withAlpha(kernel.firewall.isNetworkEnabled() ? Theme.INDIGO : Theme.EMERALD, 36),
                kernel.firewall.isNetworkEnabled() ? Theme.INDIGO : Theme.EMERALD));

        batteryView = Theme.label(ctx, "  --%", 11.5f, Theme.TEXT, true);
        statusBar.addView(batteryView);

        TextView shadeHint = Theme.label(ctx, "  ▾", 14, Theme.MUTED, true);
        statusBar.addView(shadeHint);
        statusBar.setOnClickListener(new OnClickListener() {
            @Override
            public void onClick(View v) { toggleShade(); }
        });
        mainCol.addView(statusBar);

        // Scrollable Launcher Body
        ScrollView scroll = new ScrollView(ctx);
        LinearLayout content = new LinearLayout(ctx);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(Theme.dp(ctx, 16), Theme.dp(ctx, 10), Theme.dp(ctx, 16), Theme.dp(ctx, 10));

        // Hero Card (Clock + OS Image + Security Score)
        LinearLayout hero = new LinearLayout(ctx);
        hero.setOrientation(LinearLayout.VERTICAL);
        hero.setBackground(Theme.gradientCard(
                Theme.isSlateMode() ? 0xFF1A2A46 : 0xFF141D2E,
                Theme.isSlateMode() ? 0xFF10192A : 0xFF0A0F18,
                Theme.BORDER, 22, ctx));
        int hp = Theme.dp(ctx, 18);
        hero.setPadding(hp, hp, hp, hp);

        LinearLayout heroTop = new LinearLayout(ctx);
        heroTop.setOrientation(LinearLayout.HORIZONTAL);
        heroTop.setGravity(Gravity.CENTER_VERTICAL);

        LinearLayout clockCol = new LinearLayout(ctx);
        clockCol.setOrientation(LinearLayout.VERTICAL);
        clockView = Theme.label(ctx, "", 44, Theme.TEXT, true);
        clockCol.addView(clockView);
        dateView = Theme.label(ctx, "", 12, Theme.MUTED, false);
        clockCol.addView(dateView);
        heroTop.addView(clockCol, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        SecurityAuditor.Report audit = SecurityAuditor.runAudit(ctx, kernel);
        int sCol = audit.score >= 85 ? Theme.EMERALD : Theme.WARNING;
        LinearLayout scoreBadge = new LinearLayout(ctx);
        scoreBadge.setOrientation(LinearLayout.VERTICAL);
        scoreBadge.setGravity(Gravity.CENTER);
        scoreBadge.setBackground(Theme.roundBg(Theme.withAlpha(sCol, 28), Theme.withAlpha(sCol, 100), 16, ctx));
        scoreBadge.setPadding(Theme.dp(ctx, 12), Theme.dp(ctx, 9), Theme.dp(ctx, 12), Theme.dp(ctx, 9));
        scoreBadge.addView(Theme.label(ctx, String.valueOf(audit.score), 22, sCol, true));
        scoreBadge.addView(Theme.label(ctx, "GRADE " + audit.grade, 9.5f, sCol, true));
        scoreBadge.setOnClickListener(new OnClickListener() {
            @Override
            public void onClick(View v) { listener.onOpenApp("security"); }
        });
        heroTop.addView(scoreBadge);
        hero.addView(heroTop);

        TextView osLine = Theme.mono(ctx,
                "LINUX ROOTFS: " + kernel.images.getLoadedFileName()
                        + "  •  " + kernel.apks.listRecords().size() + " APKs  •  "
                        + kernel.firewall.getBlockedCount() + " dropped",
                10, Theme.CYAN);
        LinearLayout.LayoutParams olLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        olLp.topMargin = Theme.dp(ctx, 12);
        hero.addView(osLine, olLp);

        LinearLayout.LayoutParams hLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        hLp.bottomMargin = Theme.dp(ctx, 14);
        content.addView(hero, hLp);

        // Quick Action Strip
        LinearLayout quickRow = new LinearLayout(ctx);
        quickRow.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams qLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        qLp.bottomMargin = Theme.dp(ctx, 14);
        quickRow.addView(quickChip("Control Center", Theme.CYAN, new OnClickListener() {
            @Override
            public void onClick(View v) { toggleShade(); }
        }), chipLp(8));
        quickRow.addView(quickChip("APK Manager", Theme.SAFFRON, new OnClickListener() {
            @Override
            public void onClick(View v) { listener.onOpenApp("apks"); }
        }), chipLp(8));
        quickRow.addView(quickChip("GitHub OTA", Theme.EMERALD, new OnClickListener() {
            @Override
            public void onClick(View v) { listener.onOpenApp("ota"); }
        }), chipLp(0));
        content.addView(quickRow, qLp);

        // App Grid (3 columns, squircle gradient icons)
        List<BharatKernel.SandboxApp> apps = kernel.getApps();
        for (int i = 0; i < apps.size(); i += 3) {
            LinearLayout row = new LinearLayout(ctx);
            row.setOrientation(LinearLayout.HORIZONTAL);
            LinearLayout.LayoutParams rLp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            rLp.bottomMargin = Theme.dp(ctx, 11);
            for (int j = 0; j < 3; j++) {
                int idx = i + j;
                if (idx < apps.size()) {
                    final BharatKernel.SandboxApp app = apps.get(idx);
                    row.addView(appTile(app, new OnClickListener() {
                        @Override
                        public void onClick(View v) { listener.onOpenApp(app.id); }
                    }), tileLp(j < 2 ? 10 : 0));
                } else {
                    row.addView(new View(ctx), tileLp(0));
                }
            }
            content.addView(row, rLp);
        }

        // Installed APKs inside Bharat-OS /data/app/
        List<org.bharatos.sandbox.os.ApkManager.ApkRecord> installedApks = kernel.apks.listRecords();
        if (!installedApks.isEmpty()) {
            TextView apkHdr = Theme.label(ctx, "Installed OS Apps (/data/app/)", 12, Theme.SAFFRON, true);
            LinearLayout.LayoutParams ahLp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            ahLp.topMargin = Theme.dp(ctx, 6);
            ahLp.bottomMargin = Theme.dp(ctx, 8);
            content.addView(apkHdr, ahLp);

            for (int i = 0; i < installedApks.size(); i += 3) {
                LinearLayout row = new LinearLayout(ctx);
                row.setOrientation(LinearLayout.HORIZONTAL);
                LinearLayout.LayoutParams rLp = new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
                rLp.bottomMargin = Theme.dp(ctx, 11);
                for (int j = 0; j < 3; j++) {
                    int idx = i + j;
                    if (idx < installedApks.size()) {
                        final org.bharatos.sandbox.os.ApkManager.ApkRecord rec = installedApks.get(idx);
                        boolean hostLive = kernel.apks.isInstalledOnHost(rec.packageName);
                        String code = rec.label.isEmpty() ? "AK" : rec.label.substring(0, Math.min(2, rec.label.length())).toUpperCase(Locale.US);
                        BharatKernel.SandboxApp pseudo = new BharatKernel.SandboxApp(
                                "apk:" + rec.packageName, rec.label, code, rec.packageName,
                                hostLive ? Theme.EMERALD : Theme.CYAN, 200 + idx, hostLive);
                        row.addView(appTile(pseudo, new OnClickListener() {
                            @Override
                            public void onClick(View v) {
                                Intent li = kernel.apks.buildLaunchIntent(rec.packageName);
                                if (li != null) {
                                    ctx.startActivity(li);
                                } else {
                                    listener.onOpenApp("apks");
                                }
                            }
                        }), tileLp(j < 2 ? 10 : 0));
                    } else {
                        row.addView(new View(ctx), tileLp(0));
                    }
                }
                content.addView(row, rLp);
            }
        }

        scroll.addView(content);
        mainCol.addView(scroll, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));

        // Glass Bottom Dock
        LinearLayout dock = new LinearLayout(ctx);
        dock.setOrientation(LinearLayout.HORIZONTAL);
        dock.setGravity(Gravity.CENTER);
        dock.setBackground(Theme.roundBg(Theme.SURFACE, Theme.BORDER, 22, ctx));
        int dp = Theme.dp(ctx, 9);
        dock.setPadding(dp, dp, dp, dp);
        LinearLayout.LayoutParams dockLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        dockLp.setMargins(Theme.dp(ctx, 16), Theme.dp(ctx, 4), Theme.dp(ctx, 16), Theme.dp(ctx, 4));

        String[] dockIds = {"apks", "image", "vault", "security"};
        for (final String id : dockIds) {
            BharatKernel.SandboxApp app = kernel.getApp(id);
            if (app == null) continue;
            TextView icon = Theme.label(ctx, app.badge, 13.5f, 0xFF070A0F, true);
            icon.setGravity(Gravity.CENTER);
            icon.setBackground(Theme.squircleIcon(app.accentColor, ctx, 15));
            LinearLayout.LayoutParams iLp = new LinearLayout.LayoutParams(0, Theme.dp(ctx, 46), 1f);
            iLp.leftMargin = Theme.dp(ctx, 5);
            iLp.rightMargin = Theme.dp(ctx, 5);
            icon.setOnClickListener(new OnClickListener() {
                @Override
                public void onClick(View v) { listener.onOpenApp(id); }
            });
            dock.addView(icon, iLp);
        }
        mainCol.addView(dock, dockLp);

        // System Navigation Bar (Back • Home • Recents)
        LinearLayout navBar = new LinearLayout(ctx);
        navBar.setOrientation(LinearLayout.HORIZONTAL);
        navBar.setGravity(Gravity.CENTER);
        navBar.setPadding(Theme.dp(ctx, 32), Theme.dp(ctx, 6), Theme.dp(ctx, 32), Theme.dp(ctx, 8));
        navBar.addView(navBtn("◁", new OnClickListener() {
            @Override
            public void onClick(View v) { closeOverlays(); }
        }), new LinearLayout.LayoutParams(0, Theme.dp(ctx, 32), 1f));
        navBar.addView(navBtn("○", new OnClickListener() {
            @Override
            public void onClick(View v) { closeOverlays(); }
        }), new LinearLayout.LayoutParams(0, Theme.dp(ctx, 32), 1f));
        navBar.addView(navBtn("▢", new OnClickListener() {
            @Override
            public void onClick(View v) { toggleRecents(); }
        }), new LinearLayout.LayoutParams(0, Theme.dp(ctx, 32), 1f));
        mainCol.addView(navBar);

        addView(mainCol, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));

        // Quick Settings Control Center Overlay
        shadeOverlay = new LinearLayout(ctx);
        shadeOverlay.setOrientation(LinearLayout.VERTICAL);
        shadeOverlay.setBackgroundColor(Theme.withAlpha(0xFF020408, 238));
        shadeOverlay.setVisibility(GONE);
        addView(shadeOverlay, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));

        // Recents / App Switcher Overlay
        recentsOverlay = new LinearLayout(ctx);
        recentsOverlay.setOrientation(LinearLayout.VERTICAL);
        recentsOverlay.setBackgroundColor(Theme.withAlpha(0xFF020408, 238));
        recentsOverlay.setVisibility(GONE);
        addView(recentsOverlay, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));

        clockTick = new Runnable() {
            @Override
            public void run() {
                Date now = new Date();
                String hm = new SimpleDateFormat("HH:mm", Locale.US).format(now);
                clockView.setText(hm);
                miniClockView.setText(hm);
                dateView.setText(new SimpleDateFormat("EEE, d MMM yyyy", Locale.US).format(now)
                        + "  •  " + (kernel.profiler.isSamsungA53 ? "A53 120Hz" : "ARM64"));
                batteryView.setText("  " + readBatteryPct() + "%");
                handler.postDelayed(this, 15_000L);
            }
        };
        clockTick.run();
    }

    private void closeOverlays() {
        shadeOverlay.setVisibility(GONE);
        recentsOverlay.setVisibility(GONE);
    }

    private void toggleShade() {
        recentsOverlay.setVisibility(GONE);
        if (shadeOverlay.getVisibility() == VISIBLE) {
            shadeOverlay.setVisibility(GONE);
            return;
        }
        rebuildShade();
        shadeOverlay.setVisibility(VISIBLE);
        Theme.animateIn(shadeOverlay);
    }

    private void rebuildShade() {
        shadeOverlay.removeAllViews();
        shadeOverlay.setPadding(Theme.dp(ctx, 18), Theme.dp(ctx, 26), Theme.dp(ctx, 18), Theme.dp(ctx, 22));

        LinearLayout hdr = new LinearLayout(ctx);
        hdr.setOrientation(LinearLayout.HORIZONTAL);
        hdr.setGravity(Gravity.CENTER_VERTICAL);
        hdr.addView(Theme.label(ctx, "Control Center", 20, Theme.TEXT, true),
                new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        hdr.addView(Theme.button(ctx, "Done", Theme.CARD_ELEVATED, Theme.SAFFRON, new OnClickListener() {
            @Override
            public void onClick(View v) { shadeOverlay.setVisibility(GONE); }
        }));
        shadeOverlay.addView(hdr);

        LinearLayout grid1 = new LinearLayout(ctx);
        grid1.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams g1Lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        g1Lp.topMargin = Theme.dp(ctx, 18);
        grid1.addView(qsTile("Network", kernel.firewall.isNetworkEnabled() ? "HTTPS ON" : "AIR-GAPPED",
                kernel.firewall.isNetworkEnabled() ? Theme.INDIGO : Theme.EMERALD, new OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        kernel.firewall.setNetworkEnabled(!kernel.firewall.isNetworkEnabled());
                        rebuildShade();
                    }
                }), chipLp(10));
        grid1.addView(qsTile("Trackers", kernel.firewall.isBlockTrackers() ? "BLOCKING" : "PAUSED",
                kernel.firewall.isBlockTrackers() ? Theme.EMERALD : Theme.WARNING, new OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        kernel.firewall.setBlockTrackers(!kernel.firewall.isBlockTrackers());
                        rebuildShade();
                    }
                }), chipLp(0));
        shadeOverlay.addView(grid1, g1Lp);

        LinearLayout grid2 = new LinearLayout(ctx);
        grid2.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams g2Lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        g2Lp.topMargin = Theme.dp(ctx, 10);
        grid2.addView(qsTile("Screen Shield", kernel.isFlagSecureEnabled() ? "FLAG_SECURE" : "OPEN",
                kernel.isFlagSecureEnabled() ? Theme.CYAN : Theme.DANGER, new OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        kernel.setFlagSecureEnabled(!kernel.isFlagSecureEnabled());
                        listener.onThemeOrSecurityChanged();
                        rebuildShade();
                    }
                }), chipLp(10));
        grid2.addView(qsTile("Display", Theme.isSlateMode() ? "DEEP SLATE" : "AMOLED BLK",
                Theme.VIOLET, new OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        Theme.setSlateMode(!Theme.isSlateMode());
                        listener.onThemeOrSecurityChanged();
                    }
                }), chipLp(0));
        shadeOverlay.addView(grid2, g2Lp);

        LinearLayout grid3 = new LinearLayout(ctx);
        grid3.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams g3Lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        g3Lp.topMargin = Theme.dp(ctx, 10);
        grid3.addView(qsTile("Lock OS", "PBKDF2 PIN", Theme.SAFFRON, new OnClickListener() {
            @Override
            public void onClick(View v) { listener.onLock(); }
        }), chipLp(10));
        grid3.addView(qsTile("Unmount OS", "SWITCH .IMG", Theme.DANGER, new OnClickListener() {
            @Override
            public void onClick(View v) {
                kernel.images.unloadImage();
                listener.onUnmountImage();
            }
        }), chipLp(0));
        shadeOverlay.addView(grid3, g3Lp);

        // Live Notification / Audit Feed
        TextView feedHdr = Theme.label(ctx, "Live Activity & Security Feed", 13.5f, Theme.TEXT, true);
        LinearLayout.LayoutParams fLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        fLp.topMargin = Theme.dp(ctx, 22);
        fLp.bottomMargin = Theme.dp(ctx, 8);
        shadeOverlay.addView(feedHdr, fLp);

        ScrollView feedScroll = new ScrollView(ctx);
        LinearLayout feed = new LinearLayout(ctx);
        feed.setOrientation(LinearLayout.VERTICAL);
        List<BharatKernel.AuditEntry> entries = kernel.getAuditLog();
        int max = Math.min(14, entries.size());
        for (int i = 0; i < max; i++) {
            BharatKernel.AuditEntry e = entries.get(i);
            LinearLayout item = Theme.card(ctx);
            item.addView(Theme.mono(ctx, e.time + "  [" + e.tag + "]", 10.5f, Theme.SAFFRON));
            item.addView(Theme.label(ctx, e.message, 12, Theme.TEXT, false));
            LinearLayout.LayoutParams iLp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            iLp.bottomMargin = Theme.dp(ctx, 8);
            feed.addView(item, iLp);
        }
        feedScroll.addView(feed);
        shadeOverlay.addView(feedScroll, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));
    }

    private void toggleRecents() {
        shadeOverlay.setVisibility(GONE);
        if (recentsOverlay.getVisibility() == VISIBLE) {
            recentsOverlay.setVisibility(GONE);
            return;
        }
        rebuildRecents();
        recentsOverlay.setVisibility(VISIBLE);
        Theme.animateIn(recentsOverlay);
    }

    private void rebuildRecents() {
        recentsOverlay.removeAllViews();
        recentsOverlay.setPadding(Theme.dp(ctx, 18), Theme.dp(ctx, 26), Theme.dp(ctx, 18), Theme.dp(ctx, 22));
        LinearLayout hdr = new LinearLayout(ctx);
        hdr.setOrientation(LinearLayout.HORIZONTAL);
        hdr.setGravity(Gravity.CENTER_VERTICAL);
        hdr.addView(Theme.label(ctx, "Recent Tasks", 20, Theme.TEXT, true),
                new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        hdr.addView(Theme.button(ctx, "Close", Theme.CARD_ELEVATED, Theme.SAFFRON, new OnClickListener() {
            @Override
            public void onClick(View v) { recentsOverlay.setVisibility(GONE); }
        }));
        recentsOverlay.addView(hdr);

        ScrollView scroll = new ScrollView(ctx);
        LinearLayout list = new LinearLayout(ctx);
        list.setOrientation(LinearLayout.VERTICAL);
        list.setPadding(0, Theme.dp(ctx, 16), 0, 0);

        int count = 0;
        for (final BharatKernel.SandboxApp a : kernel.getApps()) {
            if (!a.running) continue;
            count++;
            LinearLayout card = Theme.card(ctx);
            LinearLayout row = new LinearLayout(ctx);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);

            TextView badge = Theme.label(ctx, a.badge, 13, 0xFF070A0F, true);
            badge.setGravity(Gravity.CENTER);
            badge.setBackground(Theme.squircleIcon(a.accentColor, ctx, 12));
            LinearLayout.LayoutParams bLp = new LinearLayout.LayoutParams(Theme.dp(ctx, 40), Theme.dp(ctx, 40));
            bLp.rightMargin = Theme.dp(ctx, 12);
            row.addView(badge, bLp);

            LinearLayout t = new LinearLayout(ctx);
            t.setOrientation(LinearLayout.VERTICAL);
            t.addView(Theme.label(ctx, a.name, 14.5f, Theme.TEXT, true));
            t.addView(Theme.mono(ctx, "PID " + a.pid + "  •  RUNNING", 10.5f, Theme.EMERALD));
            row.addView(t, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

            TextView kill = Theme.label(ctx, "✕", 16, Theme.DANGER, true);
            kill.setPadding(Theme.dp(ctx, 10), Theme.dp(ctx, 6), Theme.dp(ctx, 10), Theme.dp(ctx, 6));
            kill.setOnClickListener(new OnClickListener() {
                @Override
                public void onClick(View v) {
                    kernel.markRunning(a.id, false);
                    rebuildRecents();
                }
            });
            row.addView(kill);
            card.addView(row);
            card.setOnClickListener(new OnClickListener() {
                @Override
                public void onClick(View v) {
                    recentsOverlay.setVisibility(GONE);
                    listener.onOpenApp(a.id);
                }
            });
            LinearLayout.LayoutParams cLp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            cLp.bottomMargin = Theme.dp(ctx, 10);
            list.addView(card, cLp);
        }
        if (count == 0) {
            list.addView(Theme.label(ctx, "No active background apps.", 13, Theme.MUTED, false));
        }
        scroll.addView(list);
        recentsOverlay.addView(scroll, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));
    }

    private LinearLayout qsTile(String title, String state, int color, OnClickListener listener) {
        LinearLayout ll = new LinearLayout(ctx);
        ll.setOrientation(LinearLayout.VERTICAL);
        ll.setBackground(Theme.roundBg(Theme.withAlpha(color, 34), Theme.withAlpha(color, 110), 16, ctx));
        ll.setPadding(Theme.dp(ctx, 14), Theme.dp(ctx, 14), Theme.dp(ctx, 14), Theme.dp(ctx, 14));
        ll.addView(Theme.label(ctx, title, 13.5f, Theme.TEXT, true));
        ll.addView(Theme.mono(ctx, state, 10.5f, color));
        ll.setOnClickListener(listener);
        return ll;
    }

    private int readBatteryPct() {
        try {
            IntentFilter ifilter = new IntentFilter(Intent.ACTION_BATTERY_CHANGED);
            Intent bat = ctx.registerReceiver(null, ifilter);
            if (bat != null) {
                int level = bat.getIntExtra(BatteryManager.EXTRA_LEVEL, -1);
                int scale = bat.getIntExtra(BatteryManager.EXTRA_SCALE, -1);
                if (level >= 0 && scale > 0) return Math.round((level * 100f) / scale);
            }
        } catch (Exception ignored) {
        }
        return 100;
    }

    private LinearLayout appTile(BharatKernel.SandboxApp app, OnClickListener listener) {
        LinearLayout tile = new LinearLayout(ctx);
        tile.setOrientation(LinearLayout.VERTICAL);
        tile.setGravity(Gravity.CENTER);
        tile.setBackground(Theme.roundBg(Theme.CARD, Theme.BORDER, 18, ctx));
        tile.setPadding(Theme.dp(ctx, 6), Theme.dp(ctx, 13), Theme.dp(ctx, 6), Theme.dp(ctx, 11));

        TextView icon = Theme.label(ctx, app.badge, 15.5f, 0xFF070A0F, true);
        icon.setGravity(Gravity.CENTER);
        icon.setBackground(Theme.squircleIcon(app.accentColor, ctx, 15));
        tile.addView(icon, new LinearLayout.LayoutParams(Theme.dp(ctx, 46), Theme.dp(ctx, 46)));

        TextView name = Theme.label(ctx, app.name, 11, Theme.TEXT, true);
        name.setGravity(Gravity.CENTER);
        name.setMaxLines(1);
        LinearLayout.LayoutParams nLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        nLp.topMargin = Theme.dp(ctx, 7);
        tile.addView(name, nLp);

        tile.setOnClickListener(listener);
        return tile;
    }

    private TextView quickChip(String text, int color, OnClickListener listener) {
        TextView tv = Theme.label(ctx, text, 11.5f, color, true);
        tv.setGravity(Gravity.CENTER);
        tv.setBackground(Theme.roundBg(Theme.withAlpha(color, 30), Theme.withAlpha(color, 95), 13, ctx));
        tv.setPadding(Theme.dp(ctx, 8), Theme.dp(ctx, 9), Theme.dp(ctx, 8), Theme.dp(ctx, 9));
        tv.setOnClickListener(listener);
        return tv;
    }

    private TextView navBtn(String glyph, OnClickListener listener) {
        TextView tv = Theme.label(ctx, glyph, 17, Theme.MUTED, true);
        tv.setGravity(Gravity.CENTER);
        tv.setOnClickListener(listener);
        return tv;
    }

    private LinearLayout.LayoutParams chipLp(int rightDp) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        lp.rightMargin = Theme.dp(ctx, rightDp);
        return lp;
    }

    private LinearLayout.LayoutParams tileLp(int rightDp) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        lp.rightMargin = Theme.dp(ctx, rightDp);
        return lp;
    }

    @Override
    protected void onDetachedFromWindow() {
        super.onDetachedFromWindow();
        handler.removeCallbacks(clockTick);
    }
}
