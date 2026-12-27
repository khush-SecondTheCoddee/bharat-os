package org.bharatos.sandbox.ui.apps;

import android.app.AlertDialog;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import org.bharatos.sandbox.os.ApkManager;
import org.bharatos.sandbox.os.BharatKernel;
import org.bharatos.sandbox.ui.Theme;

import java.util.List;

/**
 * Bharat-OS APK Manager & Security Auditor.
 * - Analyzes any .apk (manifest, permissions, ARM64 ABI, signature, SHA-256).
 * - Hands off cleanly to Android's native Package Installer via ApkFileProvider.
 * - Launches installed apps directly from inside Bharat-OS.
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

        addView(Theme.appHeader(ctx, "APK Manager",
                "Security Audit  •  Install  •  Launch", onBack));

        LinearLayout hero = Theme.card(ctx);
        hero.setBackground(Theme.gradientCard(0xFF142136, 0xFF0E1522, Theme.BORDER, 18, ctx));
        LayoutParams hLp = new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
        int m = Theme.dp(ctx, 14);
        hLp.setMargins(m, m, m, Theme.dp(ctx, 8));

        hero.addView(Theme.label(ctx, "Android APK Support (Knox 0x0 Safe)", 14, Theme.TEXT, true));
        TextView note = Theme.label(ctx,
                "Upload any .apk to scan permissions, ARM64 compatibility, and SHA-256 before handing it to One UI's Package Installer.",
                11.5f, Theme.MUTED, false);
        LayoutParams nLp = new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
        nLp.topMargin = Theme.dp(ctx, 4);
        nLp.bottomMargin = Theme.dp(ctx, 10);
        hero.addView(note, nLp);

        hero.addView(Theme.button(ctx, "+ IMPORT & AUDIT APK", Theme.SAFFRON, 0xFF0A0E14,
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
        summaryTv.setText(records.size() + " audited APK(s) in Bharat-OS library");

        if (records.isEmpty()) {
            LinearLayout empty = Theme.card(ctx);
            empty.setGravity(Gravity.CENTER);
            empty.addView(Theme.label(ctx, "No APKs imported yet", 14, Theme.TEXT, true));
            TextView es = Theme.label(ctx,
                    "Tap '+ IMPORT & AUDIT APK' above to scan and install Android apps (F-Droid, NewPipe, Signal, your own APKs).",
                    11.5f, Theme.MUTED, false);
            es.setGravity(Gravity.CENTER);
            LayoutParams eLp = new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
            eLp.topMargin = Theme.dp(ctx, 6);
            empty.addView(es, eLp);
            listContainer.addView(empty);
            return;
        }

        for (final ApkManager.ApkRecord rec : records) {
            final boolean installed = kernel.apks.isInstalledOnHost(rec.packageName);
            int riskColor = "CRITICAL".equals(rec.riskLevel) ? Theme.DANGER
                    : "HIGH".equals(rec.riskLevel) ? Theme.WARNING
                    : "MEDIUM".equals(rec.riskLevel) ? Theme.SAFFRON : Theme.EMERALD;

            LinearLayout card = Theme.card(ctx);
            LayoutParams cLp = new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
            cLp.bottomMargin = Theme.dp(ctx, 10);

            LinearLayout top = new LinearLayout(ctx);
            top.setOrientation(HORIZONTAL);
            top.setGravity(Gravity.CENTER_VERTICAL);

            TextView badge = Theme.label(ctx, rec.label.isEmpty() ? "AK" : rec.label.substring(0, Math.min(2, rec.label.length())).toUpperCase(),
                    13, 0xFF070A0F, true);
            badge.setGravity(Gravity.CENTER);
            badge.setBackground(Theme.squircleIcon(installed ? Theme.EMERALD : Theme.INDIGO, ctx, 13));
            LayoutParams bLp = new LayoutParams(Theme.dp(ctx, 42), Theme.dp(ctx, 42));
            bLp.rightMargin = Theme.dp(ctx, 10);
            top.addView(badge, bLp);

            LinearLayout meta = new LinearLayout(ctx);
            meta.setOrientation(VERTICAL);
            meta.addView(Theme.label(ctx, rec.label + "  v" + rec.versionName, 14, Theme.TEXT, true));
            meta.addView(Theme.mono(ctx, rec.packageName, 10.5f, Theme.MUTED));
            top.addView(meta, new LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f));

            top.addView(Theme.pill(ctx, "RISK " + rec.riskLevel, Theme.withAlpha(riskColor, 36), riskColor));
            card.addView(top);

            String shortSha = rec.sha256.length() > 14 ? rec.sha256.substring(0, 14) + "…" : rec.sha256;
            TextView detail = Theme.mono(ctx,
                    (rec.arm64Ready ? "ARM64 OK" : "NO ARM64")
                            + " • " + (rec.signedMetaInf ? "SIGNED" : "CHECK SIG")
                            + " • " + rec.permissions.size() + " perms (" + rec.highRiskPermissions.size() + " sensitive)"
                            + " • " + shortSha,
                    10f, Theme.MUTED);
            LayoutParams dLp = new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
            dLp.topMargin = Theme.dp(ctx, 8);
            card.addView(detail, dLp);

            LinearLayout actions = new LinearLayout(ctx);
            actions.setOrientation(HORIZONTAL);
            LayoutParams aLp = new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
            aLp.topMargin = Theme.dp(ctx, 10);

            if (installed) {
                actions.addView(smallBtn("Open App", Theme.EMERALD, 0xFF06150E, new OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        Intent li = kernel.apks.buildLaunchIntent(rec.packageName);
                        if (li != null) ctx.startActivity(li);
                        else Toast.makeText(ctx, "App is not launchable", Toast.LENGTH_SHORT).show();
                    }
                }), btnLp(6));
            } else {
                actions.addView(smallBtn("Install APK", Theme.INDIGO, Theme.TEXT, new OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        try {
                            ctx.startActivity(kernel.apks.buildInstallIntent(rec));
                        } catch (Exception e) {
                            Toast.makeText(ctx, "Enable 'Install unknown apps' for Bharat-OS Emulator: " + e.getMessage(),
                                    Toast.LENGTH_LONG).show();
                        }
                    }
                }), btnLp(6));
            }

            actions.addView(smallBtn("Audit", Theme.CARD_ELEVATED, Theme.SAFFRON, new OnClickListener() {
                @Override
                public void onClick(View v) { showAuditDialog(rec); }
            }), btnLp(6));

            actions.addView(smallBtn("Remove", Theme.CARD_ELEVATED, Theme.DANGER, new OnClickListener() {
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

    private void showAuditDialog(ApkManager.ApkRecord r) {
        StringBuilder sb = new StringBuilder();
        sb.append("Package: ").append(r.packageName).append('\n');
        sb.append("Version: ").append(r.versionName).append(" (code ").append(r.versionCode).append(")\n");
        sb.append("SDK: min ").append(r.minSdk).append(" / target ").append(r.targetSdk).append('\n');
        sb.append("Size: ").append(r.sizeBytes).append(" bytes\n");
        sb.append("ARM64 Compatible: ").append(r.arm64Ready).append('\n');
        sb.append("DEX Present: ").append(r.hasDex).append('\n');
        sb.append("META-INF Signature: ").append(r.signedMetaInf).append('\n');
        sb.append("Risk Score: ").append(r.riskScore).append("/100 (").append(r.riskLevel).append(")\n");
        sb.append("SHA-256: ").append(r.sha256).append("\n\n");
        sb.append("Sensitive Permissions (").append(r.highRiskPermissions.size()).append("):\n");
        if (r.highRiskPermissions.isEmpty()) {
            sb.append("  None detected!\n");
        } else {
            for (String p : r.highRiskPermissions) sb.append("  ⚠ ").append(p).append('\n');
        }
        sb.append("\nAll Requested Permissions (").append(r.permissions.size()).append("):\n");
        for (String p : r.permissions) sb.append("  • ").append(p).append('\n');

        new AlertDialog.Builder(ctx)
                .setTitle(r.label + " — Security Audit")
                .setMessage(sb.toString())
                .setPositiveButton("Close", null)
                .setNegativeButton("Install", new DialogInterface.OnClickListener() {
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
