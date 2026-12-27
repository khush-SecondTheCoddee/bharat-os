package org.bharatos.sandbox.ui.apps;

import android.app.AlertDialog;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.view.Gravity;
import android.view.View;
import android.webkit.WebView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import org.bharatos.sandbox.os.ApkManager;
import org.bharatos.sandbox.os.BharatKernel;
import org.bharatos.sandbox.ui.Theme;

import java.io.File;
import java.util.List;

/**
 * In-OS APK Manager:
 * - Installs APKs into Bharat-OS rootfs at /data/app/<package>/ and registers in /etc/bharat-os/packages.json
 * - Audits manifest permissions, ARM64 ABI, signature presence, and SHA-256
 * - Launches HTML5 hybrid APK assets inside sandbox WebView, or activates native DEX via Android ART
 */
public final class ApkStoreView extends LinearLayout {
    private final Context ctx;
    private final BharatKernel kernel;
    private final Runnable onPickApk;
    private final LinearLayout listContainer;
    private final TextView summaryTv;

    public ApkStoreView(Context ctx, BharatKernel kernel, Runnable onBack, Runnable onPickApk) {
        super(ctx);
        this.ctx = ctx;
        this.kernel = kernel;
        this.onPickApk = onPickApk;
        setOrientation(VERTICAL);
        setBackgroundColor(Theme.BG);

        addView(Theme.appHeader(ctx, "OS Package Manager",
                "/data/app/  •  Audit  •  Launch", onBack));

        LinearLayout hero = Theme.card(ctx);
        hero.setBackground(Theme.gradientCard(0xFF142136, 0xFF0E1522, Theme.BORDER, 18, ctx));
        LayoutParams hLp = new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
        int m = Theme.dp(ctx, 14);
        hLp.setMargins(m, m, m, Theme.dp(ctx, 8));

        hero.addView(Theme.label(ctx, "Install APK Inside Bharat-OS", 14, Theme.TEXT, true));
        TextView note = Theme.label(ctx,
                "APKs are installed under /data/app/<pkg>/ and appear on the Bharat-OS Home Screen. Native DEX execution hands off to One UI ART (Knox 0x0 safe).",
                11, Theme.MUTED, false);
        LayoutParams nLp = new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
        nLp.topMargin = Theme.dp(ctx, 4);
        nLp.bottomMargin = Theme.dp(ctx, 10);
        hero.addView(note, nLp);

        hero.addView(Theme.button(ctx, "+ INSTALL APK INTO OS", Theme.SAFFRON, 0xFF0A0E14,
                new OnClickListener() {
                    @Override
                    public void onClick(View v) { onPickApk.run(); }
                }));

        summaryTv = Theme.mono(ctx, "", 10.5f, Theme.CYAN);
        LayoutParams sLp = new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
        sLp.topMargin = Theme.dp(ctx, 8);
        hero.addView(summaryTv, sLp);
        addView(hero, hLp);

        ScrollView scroll = new ScrollView(ctx);
        listContainer = new LinearLayout(ctx);
        listContainer.setOrientation(VERTICAL);
        listContainer.setPadding(m, Theme.dp(ctx, 4), m, Theme.dp(ctx, 20));
        scroll.addView(listContainer);
        addView(scroll, new LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f));

        refresh();
    }

    public void refresh() {
        listContainer.removeAllViews();
        List<ApkManager.ApkRecord> records = kernel.apks.listRecords();
        summaryTv.setText(records.size() + " package(s) in /etc/bharat-os/packages.json");

        if (records.isEmpty()) {
            LinearLayout empty = Theme.card(ctx);
            empty.setGravity(Gravity.CENTER);
            empty.addView(Theme.label(ctx, "No APKs installed in /data/app/ yet", 14, Theme.TEXT, true));
            TextView es = Theme.label(ctx,
                    "Tap '+ INSTALL APK INTO OS' to install any APK into Bharat-OS. It will also show up in the shell under 'pm list' and on your Home Screen.",
                    11.5f, Theme.MUTED, false);
            es.setGravity(Gravity.CENTER);
            LayoutParams eLp = new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
            eLp.topMargin = Theme.dp(ctx, 6);
            empty.addView(es, eLp);
            listContainer.addView(empty);
            return;
        }

        for (final ApkManager.ApkRecord rec : records) {
            final boolean onHost = kernel.apks.isInstalledOnHost(rec.packageName);
            int riskColor = "CRITICAL".equals(rec.riskLevel) ? Theme.DANGER
                    : "HIGH".equals(rec.riskLevel) ? Theme.WARNING
                    : "MEDIUM".equals(rec.riskLevel) ? Theme.SAFFRON : Theme.EMERALD;

            LinearLayout card = Theme.card(ctx);
            LayoutParams cLp = new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
            cLp.bottomMargin = Theme.dp(ctx, 10);

            LinearLayout top = new LinearLayout(ctx);
            top.setOrientation(HORIZONTAL);
            top.setGravity(Gravity.CENTER_VERTICAL);

            TextView badge = Theme.label(ctx,
                    rec.label.isEmpty() ? "AK" : rec.label.substring(0, Math.min(2, rec.label.length())).toUpperCase(),
                    13, 0xFF070A0F, true);
            badge.setGravity(Gravity.CENTER);
            badge.setBackground(Theme.squircleIcon(onHost ? Theme.EMERALD : Theme.CYAN, ctx, 13));
            LayoutParams bLp = new LayoutParams(Theme.dp(ctx, 42), Theme.dp(ctx, 42));
            bLp.rightMargin = Theme.dp(ctx, 10);
            top.addView(badge, bLp);

            LinearLayout meta = new LinearLayout(ctx);
            meta.setOrientation(VERTICAL);
            meta.addView(Theme.label(ctx, rec.label + "  v" + rec.versionName, 14, Theme.TEXT, true));
            meta.addView(Theme.mono(ctx, rec.osInstallPath, 10f, Theme.CYAN));
            top.addView(meta, new LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f));

            top.addView(Theme.pill(ctx, onHost ? "ART LIVE" : "OS PKG",
                    Theme.withAlpha(onHost ? Theme.EMERALD : riskColor, 36),
                    onHost ? Theme.EMERALD : riskColor));
            card.addView(top);

            TextView detail = Theme.mono(ctx,
                    rec.packageName + " • Risk: " + rec.riskLevel
                            + (rec.hasWebEntry ? " • HTML5" : "")
                            + (rec.arm64Ready ? " • ARM64" : " • NO-ARM64"),
                    10f, Theme.MUTED);
            LayoutParams dLp = new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
            dLp.topMargin = Theme.dp(ctx, 7);
            card.addView(detail, dLp);

            LinearLayout actions = new LinearLayout(ctx);
            actions.setOrientation(HORIZONTAL);
            LayoutParams aLp = new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
            aLp.topMargin = Theme.dp(ctx, 10);

            if (onHost) {
                actions.addView(smallBtn("Launch", Theme.EMERALD, 0xFF06150E, new OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        Intent li = kernel.apks.buildLaunchIntent(rec.packageName);
                        if (li != null) ctx.startActivity(li);
                    }
                }), btnLp(6));
            } else if (rec.hasWebEntry) {
                actions.addView(smallBtn("Run HTML5", Theme.CYAN, 0xFF061515, new OnClickListener() {
                    @Override
                    public void onClick(View v) { launchWebEntry(rec); }
                }), btnLp(6));
            } else {
                actions.addView(smallBtn("Run (ART)", Theme.INDIGO, Theme.TEXT, new OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        try {
                            ctx.startActivity(kernel.apks.buildInstallIntent(rec));
                        } catch (Exception e) {
                            Toast.makeText(ctx, "Allow 'Install unknown apps' first: " + e.getMessage(),
                                    Toast.LENGTH_LONG).show();
                        }
                    }
                }), btnLp(6));
            }

            actions.addView(smallBtn("Audit", Theme.CARD_ELEVATED, Theme.SAFFRON, new OnClickListener() {
                @Override
                public void onClick(View v) { showAuditDialog(rec); }
            }), btnLp(6));

            actions.addView(smallBtn("Uninstall", Theme.CARD_ELEVATED, Theme.DANGER, new OnClickListener() {
                @Override
                public void onClick(View v) {
                    kernel.apks.removeRecord(rec.id);
                    refresh();
                }
            }), btnLp(0));

            card.addView(actions, aLp);
            listContainer.addView(card, cLp);
        }
    }

    private void launchWebEntry(ApkManager.ApkRecord rec) {
        File entry = kernel.apks.getWebEntryFile(rec);
        if (entry == null) {
            Toast.makeText(ctx, "Web entry missing inside /data/app/", Toast.LENGTH_SHORT).show();
            return;
        }
        WebView wv = new WebView(ctx);
        wv.getSettings().setJavaScriptEnabled(true);
        wv.getSettings().setAllowFileAccess(true);
        wv.loadUrl("file://" + entry.getAbsolutePath());
        new AlertDialog.Builder(ctx)
                .setTitle(rec.label + " (OS Sandbox WebView)")
                .setView(wv)
                .setPositiveButton("Close", null)
                .show();
    }

    private void showAuditDialog(final ApkManager.ApkRecord r) {
        StringBuilder sb = new StringBuilder();
        sb.append("OS Path: ").append(r.osInstallPath).append("/base.apk\n");
        sb.append("Package: ").append(r.packageName).append('\n');
        sb.append("Version: ").append(r.versionName).append(" (code ").append(r.versionCode).append(")\n");
        sb.append("SDK: min ").append(r.minSdk).append(" / target ").append(r.targetSdk).append('\n');
        sb.append("Size: ").append(r.sizeBytes).append(" bytes\n");
        sb.append("ARM64: ").append(r.arm64Ready).append(" | DEX: ").append(r.hasDex)
                .append(" | HTML5: ").append(r.hasWebEntry).append('\n');
        sb.append("Risk: ").append(r.riskScore).append("/100 (").append(r.riskLevel).append(")\n");
        sb.append("SHA-256: ").append(r.sha256).append("\n\n");
        sb.append("Sensitive Permissions (").append(r.highRiskPermissions.size()).append("):\n");
        for (String p : r.highRiskPermissions) sb.append("  ⚠ ").append(p).append('\n');
        if (r.highRiskPermissions.isEmpty()) sb.append("  None!\n");
        sb.append("\nAll Permissions (").append(r.permissions.size()).append("):\n");
        for (String p : r.permissions) sb.append("  • ").append(p).append('\n');

        new AlertDialog.Builder(ctx)
                .setTitle(r.label + " — In-OS Package Audit")
                .setMessage(sb.toString())
                .setPositiveButton("Close", null)
                .setNegativeButton("Activate in ART", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface d, int w) {
                        try {
                            ctx.startActivity(kernel.apks.buildInstallIntent(r));
                        } catch (Exception e) {
                            Toast.makeText(ctx, e.getMessage(), Toast.LENGTH_LONG).show();
                        }
                    }
                })
                .show();
    }

    private TextView smallBtn(String text, int bg, int fg, OnClickListener listener) {
        TextView tv = Theme.label(ctx, text, 11.5f, fg, true);
        tv.setGravity(Gravity.CENTER);
        tv.setBackground(Theme.roundBg(bg, Theme.BORDER, 10, ctx));
        tv.setPadding(Theme.dp(ctx, 8), Theme.dp(ctx, 8), Theme.dp(ctx, 8), Theme.dp(ctx, 8));
        tv.setOnClickListener(listener);
        return tv;
    }

    private LayoutParams btnLp(int rightDp) {
        LayoutParams lp = new LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f);
        lp.rightMargin = Theme.dp(ctx, rightDp);
        return lp;
    }
}
