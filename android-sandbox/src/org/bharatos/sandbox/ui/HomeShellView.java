package org.bharatos.sandbox.ui;

import android.app.Activity;
import android.app.ActivityManager;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.BatteryManager;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextView;

import org.bharatos.sandbox.os.ApkManager;
import org.bharatos.sandbox.os.BharatKernel;
import org.bharatos.sandbox.os.SecurityAuditor;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * Bharat-OS v6.0 Realistic Full-Screen Smartphone Home Shell.
 * - True edge-to-edge wallpaper (no Android top bar, no bulky 3-button bottom bar).
 * - At-a-Glance widget, live search pill, borderless squircle icons directly on wallpaper.
 * - Floating frosted glass dock + single minimal home gesture pill (long-press = Recents).
 * - Control Center with REAL screen brightness slider, wallpaper cycler, security toggles, feed.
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
    private final TextView greetingView;
    private final TextView clockView;
    private final TextView statsView;
    private final TextView miniClock;
    private final TextView miniBattery;
    private final LinearLayout gridContainer;
    private final LinearLayout shadeOverlay;
    private final LinearLayout recentsOverlay;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable clockTick;
    private String searchQuery = "";

    public HomeShellView(Context ctx, BharatKernel kernel, LauncherListener listener) {
        super(ctx);
        this.ctx = ctx;
        this.kernel = kernel;
        this.listener = listener;
        setBackground(Theme.wallpaperDrawable());

        LinearLayout mainCol = new LinearLayout(ctx);
        mainCol.setOrientation(LinearLayout.VERTICAL);

        // Minimal floating edge-safe top row (respects Galaxy A53 center punch-hole)
        LinearLayout topFloat = new LinearLayout(ctx);
        topFloat.setOrientation(LinearLayout.HORIZONTAL);
        topFloat.setGravity(Gravity.CENTER_VERTICAL);
        topFloat.setPadding(Theme.dp(ctx, 20), Theme.dp(ctx, 18), Theme.dp(ctx, 20), Theme.dp(ctx, 4));
        miniClock = Theme.label(ctx, "00:00", 12, Theme.TEXT, true);
        topFloat.addView(miniClock);
        topFloat.addView(new View(ctx), new LinearLayout.LayoutParams(0, 1, 1f));
        miniBattery = Theme.label(ctx, "--%", 11.5f, Theme.TEXT, true);
        topFloat.addView(miniBattery);
        TextView ctrlBtn = Theme.label(ctx, "  ⋯", 18, Theme.SAFFRON, true);
        topFloat.addView(ctrlBtn);
        topFloat.setOnClickListener(new OnClickListener() {
            @Override
            public void onClick(View v) { toggleShade(); }
        });
        mainCol.addView(topFloat);

        ScrollView scroll = new ScrollView(ctx);
        scroll.setVerticalScrollBarEnabled(false);
        LinearLayout content = new LinearLayout(ctx);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(Theme.dp(ctx, 18), Theme.dp(ctx, 8), Theme.dp(ctx, 18), Theme.dp(ctx, 8));

        // Realistic At-a-Glance Widget (clean directly on wallpaper)
        LinearLayout glance = new LinearLayout(ctx);
        glance.setOrientation(LinearLayout.VERTICAL);
        glance.setPadding(Theme.dp(ctx, 4), Theme.dp(ctx, 10), Theme.dp(ctx, 4), Theme.dp(ctx, 14));

        greetingView = Theme.label(ctx, "", 13, Theme.SAFFRON, true);
        glance.addView(greetingView);

        clockView = Theme.label(ctx, "", 54, Theme.TEXT, false);
        clockView.setLetterSpacing(-0.03f);
        glance.addView(clockView);

        statsView = Theme.label(ctx, "", 12, Theme.MUTED, false);
        glance.addView(statsView);

        glance.setOnClickListener(new OnClickListener() {
            @Override
            public void onClick(View v) { listener.onOpenApp("monitor"); }
        });
        content.addView(glance);

        // Floating Frosted Search Pill (live filters apps, APKs, vault)
        LinearLayout searchWrap = new LinearLayout(ctx);
        searchWrap.setOrientation(LinearLayout.HORIZONTAL);
        searchWrap.setGravity(Gravity.CENTER_VERTICAL);
        searchWrap.setBackground(Theme.roundBg(
                Theme.withAlpha(0xFFFFFFFF, 18), Theme.withAlpha(0xFFFFFFFF, 32), 99, ctx));
        searchWrap.setPadding(Theme.dp(ctx, 16), Theme.dp(ctx, 2), Theme.dp(ctx, 14), Theme.dp(ctx, 2));

        searchWrap.addView(Theme.label(ctx, "⌕  ", 16, Theme.MUTED, true));
        final EditText searchIn = new EditText(ctx);
        searchIn.setHint("Search apps, APKs, settings…");
        searchIn.setHintTextColor(Theme.withAlpha(Theme.MUTED, 190));
        searchIn.setTextColor(Theme.TEXT);
        searchIn.setSingleLine(true);
        searchIn.setTextSize(13.5f);
        searchIn.setBackgroundColor(0x00000000);
        searchIn.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {
                searchQuery = s == null ? "" : s.toString().trim().toLowerCase(Locale.US);
                renderAppGrid();
            }
            @Override public void afterTextChanged(Editable s) {}
        });
        searchWrap.addView(searchIn, new LinearLayout.LayoutParams(0, Theme.dp(ctx, 40), 1f));

        TextView qsIcon = Theme.pill(ctx, "CC", Theme.withAlpha(Theme.SAFFRON, 40), Theme.SAFFRON);
        qsIcon.setOnClickListener(new OnClickListener() {
            @Override
            public void onClick(View v) { toggleShade(); }
        });
        searchWrap.addView(qsIcon);

        LinearLayout.LayoutParams swLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        swLp.bottomMargin = Theme.dp(ctx, 18);
        content.addView(searchWrap, swLp);

        // Borderless App Icon Grid directly on wallpaper
        gridContainer = new LinearLayout(ctx);
        gridContainer.setOrientation(LinearLayout.VERTICAL);
        content.addView(gridContainer);
        renderAppGrid();

        scroll.addView(content);
        mainCol.addView(scroll, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));

        // Floating Frosted Glass Dock (no lower 3-button Android bar!)
        LinearLayout dock = new LinearLayout(ctx);
        dock.setOrientation(LinearLayout.HORIZONTAL);
        dock.setGravity(Gravity.CENTER);
        dock.setBackground(Theme.roundBg(
                Theme.withAlpha(0xFFFFFFFF, 22), Theme.withAlpha(0xFFFFFFFF, 38), 28, ctx));
        int dp = Theme.dp(ctx, 10);
        dock.setPadding(dp, dp, dp, dp);
        LinearLayout.LayoutParams dockLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        dockLp.setMargins(Theme.dp(ctx, 20), Theme.dp(ctx, 6), Theme.dp(ctx, 20), Theme.dp(ctx, 10));

        String[] dockIds = {"apks", "ota", "browser", "settings"};
        for (final String id : dockIds) {
            BharatKernel.SandboxApp app = kernel.getApp(id);
            if (app == null) continue;
            FrameLayout cell = new FrameLayout(ctx);
            TextView icon = Theme.label(ctx, app.badge, 14, 0xFF070A0F, true);
            icon.setGravity(Gravity.CENTER);
            icon.setBackground(Theme.squircleIcon(app.accentColor, ctx, 18));
            int sz = Theme.dp(ctx, 50);
            FrameLayout.LayoutParams icLp = new FrameLayout.LayoutParams(sz, sz, Gravity.CENTER);
            cell.addView(icon, icLp);
            cell.setOnClickListener(new OnClickListener() {
                @Override
                public void onClick(View v) { listener.onOpenApp(id); }
            });
            dock.addView(cell, new LinearLayout.LayoutParams(0, sz, 1f));
        }
        mainCol.addView(dock, dockLp);

        // Single ultra-minimal translucent gesture pill (tap = close overlay, long-press = Recents)
        LinearLayout pillArea = new LinearLayout(ctx);
        pillArea.setGravity(Gravity.CENTER);
        pillArea.setPadding(0, Theme.dp(ctx, 2), 0, Theme.dp(ctx, 10));
        View gesturePill = new View(ctx);
        gesturePill.setBackground(Theme.roundBg(Theme.withAlpha(0xFFFFFFFF, 105), 0, 99, ctx));
        pillArea.addView(gesturePill, new LinearLayout.LayoutParams(Theme.dp(ctx, 118), Theme.dp(ctx, 4)));
        pillArea.setOnClickListener(new OnClickListener() {
            @Override
            public void onClick(View v) { closeOverlays(); }
        });
        pillArea.setOnLongClickListener(new OnLongClickListener() {
            @Override
            public boolean onLongClick(View v) {
                toggleRecents();
                return true;
            }
        });
        mainCol.addView(pillArea);

        addView(mainCol, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));

        // Control Center Overlay
        shadeOverlay = new LinearLayout(ctx);
        shadeOverlay.setOrientation(LinearLayout.VERTICAL);
        shadeOverlay.setBackgroundColor(Theme.withAlpha(0xFF04070D, 240));
        shadeOverlay.setVisibility(GONE);
        addView(shadeOverlay, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));

        // Recents Switcher Overlay
        recentsOverlay = new LinearLayout(ctx);
        recentsOverlay.setOrientation(LinearLayout.VERTICAL);
        recentsOverlay.setBackgroundColor(Theme.withAlpha(0xFF04070D, 240));
        recentsOverlay.setVisibility(GONE);
        addView(recentsOverlay, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));

        clockTick = new Runnable() {
            @Override
            public void run() {
                Date now = new Date();
                String hm = new SimpleDateFormat("HH:mm", Locale.US).format(now);
                int hour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY);
                String greet = hour < 12 ? "Good morning" : hour < 17 ? "Good afternoon" : "Good evening";
                greetingView.setText(greet + "  •  " + new SimpleDateFormat("EEE, d MMM", Locale.US).format(now));
                clockView.setText(hm);
                miniClock.setText(hm);
                int bat = readBatteryPct();
                miniBattery.setText(bat + "%");

                SecurityAuditor.Report audit = SecurityAuditor.runAudit(ctx, kernel);
                statsView.setText("Shield " + audit.score + "/100 (" + audit.grade + ")  •  "
                        + readUsedRamPct() + "% RAM  •  "
                        + kernel.images.getLoadedLabel() + "  •  "
                        + kernel.apks.listRecords().size() + " APKs");
                handler.postDelayed(this, 15_000L);
            }
        };
        clockTick.run();
    }

    private void renderAppGrid() {
        gridContainer.removeAllViews();
        List<BharatKernel.SandboxApp> matched = new ArrayList<>();
        for (BharatKernel.SandboxApp a : kernel.getApps()) {
            if (searchQuery.isEmpty() || a.name.toLowerCase(Locale.US).contains(searchQuery)
                    || a.id.toLowerCase(Locale.US).contains(searchQuery)) {
                matched.add(a);
            }
        }
        renderIconRows(matched, false);

        List<ApkManager.ApkRecord> apks = kernel.apks.listRecords();
        List<BharatKernel.SandboxApp> apkItems = new ArrayList<>();
        for (int i = 0; i < apks.size(); i++) {
            ApkManager.ApkRecord rec = apks.get(i);
            if (searchQuery.isEmpty() || rec.label.toLowerCase(Locale.US).contains(searchQuery)
                    || rec.packageName.toLowerCase(Locale.US).contains(searchQuery)) {
                boolean live = kernel.apks.isInstalledOnHost(rec.packageName);
                String badge = rec.label.isEmpty() ? "AK" : rec.label.substring(0, Math.min(2, rec.label.length())).toUpperCase(Locale.US);
                apkItems.add(new BharatKernel.SandboxApp("apk:" + rec.packageName, rec.label, badge,
                        rec.packageName, live ? Theme.EMERALD : Theme.CYAN, 200 + i, live));
            }
        }
        if (!apkItems.isEmpty()) {
            TextView hdr = Theme.label(ctx, "Installed OS Apps (/data/app/)", 12, Theme.SAFFRON, true);
            LinearLayout.LayoutParams hLp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            hLp.topMargin = Theme.dp(ctx, 10);
            hLp.bottomMargin = Theme.dp(ctx, 10);
            gridContainer.addView(hdr, hLp);
            renderIconRows(apkItems, true);
        }
    }

    private void renderIconRows(List<BharatKernel.SandboxApp> list, final boolean isApkRow) {
        int cols = 4;
        for (int i = 0; i < list.size(); i += cols) {
            LinearLayout row = new LinearLayout(ctx);
            row.setOrientation(LinearLayout.HORIZONTAL);
            LinearLayout.LayoutParams rLp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            rLp.bottomMargin = Theme.dp(ctx, 16);
            for (int j = 0; j < cols; j++) {
                int idx = i + j;
                if (idx < list.size()) {
                    final BharatKernel.SandboxApp app = list.get(idx);
                    row.addView(borderlessIcon(app, new OnClickListener() {
                        @Override
                        public void onClick(View v) {
                            if (isApkRow) {
                                String pkg = app.id.substring(4);
                                Intent li = kernel.apks.buildLaunchIntent(pkg);
                                if (li != null) ctx.startActivity(li);
                                else listener.onOpenApp("apks");
                            } else {
                                listener.onOpenApp(app.id);
                            }
                        }
                    }), new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
                } else {
                    row.addView(new View(ctx), new LinearLayout.LayoutParams(0, 1, 1f));
                }
            }
            gridContainer.addView(row, rLp);
        }
    }

    private LinearLayout borderlessIcon(BharatKernel.SandboxApp app, OnClickListener onClick) {
        LinearLayout cell = new LinearLayout(ctx);
        cell.setOrientation(LinearLayout.VERTICAL);
        cell.setGravity(Gravity.CENTER_HORIZONTAL);
        cell.setPadding(Theme.dp(ctx, 2), Theme.dp(ctx, 2), Theme.dp(ctx, 2), Theme.dp(ctx, 2));

        TextView icon = Theme.label(ctx, app.badge, 15.5f, 0xFF06090F, true);
        icon.setGravity(Gravity.CENTER);
        icon.setBackground(Theme.squircleIcon(app.accentColor, ctx, 18));
        cell.addView(icon, new LinearLayout.LayoutParams(Theme.dp(ctx, 56), Theme.dp(ctx, 56)));

        TextView name = Theme.label(ctx, app.name, 11, Theme.TEXT, false);
        name.setGravity(Gravity.CENTER);
        name.setMaxLines(1);
        LinearLayout.LayoutParams nLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        nLp.topMargin = Theme.dp(ctx, 6);
        cell.addView(name, nLp);

        cell.setOnClickListener(onClick);
        return cell;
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
        shadeOverlay.setPadding(Theme.dp(ctx, 18), Theme.dp(ctx, 32), Theme.dp(ctx, 18), Theme.dp(ctx, 24));

        LinearLayout hdr = new LinearLayout(ctx);
        hdr.setOrientation(LinearLayout.HORIZONTAL);
        hdr.setGravity(Gravity.CENTER_VERTICAL);
        hdr.addView(Theme.label(ctx, "Control Center", 22, Theme.TEXT, true),
                new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        hdr.addView(Theme.button(ctx, "Recent Tasks", Theme.CARD_ELEVATED, Theme.CYAN, new OnClickListener() {
            @Override
            public void onClick(View v) { toggleRecents(); }
        }));
        TextView close = Theme.label(ctx, "  ✕", 20, Theme.MUTED, true);
        close.setOnClickListener(new OnClickListener() {
            @Override
            public void onClick(View v) { shadeOverlay.setVisibility(GONE); }
        });
        hdr.addView(close);
        shadeOverlay.addView(hdr);

        // REAL Screen Brightness Slider
        LinearLayout brightCard = Theme.card(ctx);
        LinearLayout.LayoutParams bcLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        bcLp.topMargin = Theme.dp(ctx, 16);
        brightCard.addView(Theme.label(ctx, "Display Brightness (Live AMOLED)", 12, Theme.MUTED, true));
        SeekBar sb = new SeekBar(ctx);
        sb.setMax(100);
        int cur = 75;
        if (ctx instanceof Activity) {
            float b = ((Activity) ctx).getWindow().getAttributes().screenBrightness;
            if (b >= 0f) cur = Math.round(b * 100f);
        }
        sb.setProgress(cur);
        sb.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                if (fromUser && ctx instanceof Activity) {
                    WindowManager.LayoutParams lp = ((Activity) ctx).getWindow().getAttributes();
                    lp.screenBrightness = Math.max(0.05f, progress / 100f);
                    ((Activity) ctx).getWindow().setAttributes(lp);
                }
            }
            @Override public void onStartTrackingTouch(SeekBar seekBar) {}
            @Override public void onStopTrackingTouch(SeekBar seekBar) {}
        });
        brightCard.addView(sb);
        shadeOverlay.addView(brightCard, bcLp);

        shadeOverlay.addView(qsRow(
                qsTile("Network", kernel.firewall.isNetworkEnabled() ? "HTTPS ON" : "AIR-GAPPED",
                        kernel.firewall.isNetworkEnabled() ? Theme.INDIGO : Theme.EMERALD, new OnClickListener() {
                            @Override
                            public void onClick(View v) {
                                kernel.firewall.setNetworkEnabled(!kernel.firewall.isNetworkEnabled());
                                rebuildShade();
                            }
                        }),
                qsTile("Trackers", kernel.firewall.isBlockTrackers() ? "BLOCKING" : "PAUSED",
                        kernel.firewall.isBlockTrackers() ? Theme.EMERALD : Theme.WARNING, new OnClickListener() {
                            @Override
                            public void onClick(View v) {
                                kernel.firewall.setBlockTrackers(!kernel.firewall.isBlockTrackers());
                                rebuildShade();
                            }
                        })));

        shadeOverlay.addView(qsRow(
                qsTile("Wallpaper", Theme.getWallpaperName(), Theme.VIOLET, new OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        Theme.cycleWallpaper();
                        listener.onThemeOrSecurityChanged();
                    }
                }),
                qsTile("FLAG_SECURE", kernel.isFlagSecureEnabled() ? "SHIELD ON" : "OPEN",
                        kernel.isFlagSecureEnabled() ? Theme.CYAN : Theme.DANGER, new OnClickListener() {
                            @Override
                            public void onClick(View v) {
                                kernel.setFlagSecureEnabled(!kernel.isFlagSecureEnabled());
                                listener.onThemeOrSecurityChanged();
                                rebuildShade();
                            }
                        })));

        shadeOverlay.addView(qsRow(
                qsTile("Lock OS", "PBKDF2 PIN", Theme.SAFFRON, new OnClickListener() {
                    @Override
                    public void onClick(View v) { listener.onLock(); }
                }),
                qsTile("Unmount OS", "SWITCH .IMG", Theme.DANGER, new OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        kernel.images.unloadImage();
                        listener.onUnmountImage();
                    }
                })));

        TextView feedHdr = Theme.label(ctx, "Activity & Security Feed", 13.5f, Theme.TEXT, true);
        LinearLayout.LayoutParams fLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        fLp.topMargin = Theme.dp(ctx, 18);
        fLp.bottomMargin = Theme.dp(ctx, 8);
        shadeOverlay.addView(feedHdr, fLp);

        ScrollView fs = new ScrollView(ctx);
        LinearLayout feed = new LinearLayout(ctx);
        feed.setOrientation(LinearLayout.VERTICAL);
        List<BharatKernel.AuditEntry> entries = kernel.getAuditLog();
        for (int i = 0; i < Math.min(12, entries.size()); i++) {
            BharatKernel.AuditEntry e = entries.get(i);
            LinearLayout item = Theme.card(ctx);
            item.addView(Theme.mono(ctx, e.time + "  [" + e.tag + "]", 10.5f, Theme.SAFFRON));
            item.addView(Theme.label(ctx, e.message, 12, Theme.TEXT, false));
            LinearLayout.LayoutParams iLp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            iLp.bottomMargin = Theme.dp(ctx, 8);
            feed.addView(item, iLp);
        }
        fs.addView(feed);
        shadeOverlay.addView(fs, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));
    }

    private LinearLayout qsRow(View left, View right) {
        LinearLayout row = new LinearLayout(ctx);
        row.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams rLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        rLp.topMargin = Theme.dp(ctx, 10);
        row.setLayoutParams(rLp);
        row.addView(left, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        row.addView(new View(ctx), new LinearLayout.LayoutParams(Theme.dp(ctx, 10), 1));
        row.addView(right, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        return row;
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
        recentsOverlay.setPadding(Theme.dp(ctx, 18), Theme.dp(ctx, 32), Theme.dp(ctx, 18), Theme.dp(ctx, 24));
        LinearLayout hdr = new LinearLayout(ctx);
        hdr.setOrientation(LinearLayout.HORIZONTAL);
        hdr.setGravity(Gravity.CENTER_VERTICAL);
        hdr.addView(Theme.label(ctx, "Recent Tasks", 22, Theme.TEXT, true),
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
            badge.setBackground(Theme.squircleIcon(a.accentColor, ctx, 14));
            LinearLayout.LayoutParams bLp = new LinearLayout.LayoutParams(Theme.dp(ctx, 42), Theme.dp(ctx, 42));
            bLp.rightMargin = Theme.dp(ctx, 12);
            row.addView(badge, bLp);
            LinearLayout t = new LinearLayout(ctx);
            t.setOrientation(LinearLayout.VERTICAL);
            t.addView(Theme.label(ctx, a.name, 14.5f, Theme.TEXT, true));
            t.addView(Theme.mono(ctx, "PID " + a.pid + "  •  ACTIVE", 10.5f, Theme.EMERALD));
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
            list.addView(Theme.label(ctx, "No active background tasks.", 13, Theme.MUTED, false));
        }
        scroll.addView(list);
        recentsOverlay.addView(scroll, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));
    }

    private LinearLayout qsTile(String title, String state, int color, OnClickListener listener) {
        LinearLayout ll = new LinearLayout(ctx);
        ll.setOrientation(LinearLayout.VERTICAL);
        ll.setBackground(Theme.roundBg(Theme.withAlpha(color, 36), Theme.withAlpha(color, 115), 18, ctx));
        ll.setPadding(Theme.dp(ctx, 14), Theme.dp(ctx, 14), Theme.dp(ctx, 14), Theme.dp(ctx, 14));
        ll.addView(Theme.label(ctx, title, 13.5f, Theme.TEXT, true));
        ll.addView(Theme.mono(ctx, state, 10.5f, color));
        ll.setOnClickListener(listener);
        return ll;
    }

    private int readBatteryPct() {
        try {
            Intent bat = ctx.registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
            if (bat != null) {
                int l = bat.getIntExtra(BatteryManager.EXTRA_LEVEL, -1);
                int s = bat.getIntExtra(BatteryManager.EXTRA_SCALE, -1);
                if (l >= 0 && s > 0) return Math.round((l * 100f) / s);
            }
        } catch (Exception ignored) {}
        return 100;
    }

    private int readUsedRamPct() {
        try {
            ActivityManager am = (ActivityManager) ctx.getSystemService(Context.ACTIVITY_SERVICE);
            ActivityManager.MemoryInfo mi = new ActivityManager.MemoryInfo();
            if (am != null) {
                am.getMemoryInfo(mi);
                if (mi.totalMem > 0) {
                    return (int) Math.min(100, ((mi.totalMem - mi.availMem) * 100L) / mi.totalMem);
                }
            }
        } catch (Exception ignored) {}
        return 0;
    }

    @Override
    protected void onDetachedFromWindow() {
        super.onDetachedFromWindow();
        handler.removeCallbacks(clockTick);
    }
}
