package org.bharatos.sandbox.ui.apps;

import android.app.AlertDialog;
import android.content.Context;
import android.content.DialogInterface;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import org.bharatos.sandbox.os.BharatKernel;
import org.bharatos.sandbox.os.PanicWipeManager;
import org.bharatos.sandbox.os.SecurityAuditor;
import org.bharatos.sandbox.ui.Theme;

/**
 * Live device/sandbox Security Center & Cryptographic Panic Wipe.
 */
public final class SecurityCenterView extends LinearLayout {
    public SecurityCenterView(final Context ctx, final BharatKernel kernel,
                              Runnable onBack, final Runnable onWiped) {
        super(ctx);
        setOrientation(VERTICAL);
        setBackgroundColor(Theme.BG);

        addView(Theme.appHeader(ctx, "Security Center",
                "Live Audit  •  Samsung A53 Posture", onBack));

        ScrollView scroll = new ScrollView(ctx);
        LinearLayout body = new LinearLayout(ctx);
        body.setOrientation(VERTICAL);
        body.setPadding(Theme.dp(ctx, 14), Theme.dp(ctx, 12), Theme.dp(ctx, 14), Theme.dp(ctx, 24));

        SecurityAuditor.Report report = SecurityAuditor.runAudit(ctx, kernel);
        int scoreColor = report.score >= 85 ? Theme.EMERALD : report.score >= 65 ? Theme.WARNING : Theme.DANGER;

        LinearLayout hero = Theme.card(ctx);
        hero.setGravity(Gravity.CENTER_HORIZONTAL);
        TextView big = Theme.label(ctx, report.score + " / 100", 36, scoreColor, true);
        hero.addView(big);
        hero.addView(Theme.pill(ctx, "SECURITY GRADE " + report.grade,
                Theme.withAlpha(scoreColor, 40), scoreColor));
        TextView sub = Theme.label(ctx, kernel.profiler.getOptimizationProfile(), 11.5f, Theme.MUTED, false);
        sub.setGravity(Gravity.CENTER);
        LayoutParams sLp = new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
        sLp.topMargin = Theme.dp(ctx, 8);
        hero.addView(sub, sLp);
        LayoutParams hLp = new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
        hLp.bottomMargin = Theme.dp(ctx, 12);
        body.addView(hero, hLp);

        // Checks
        for (SecurityAuditor.CheckItem c : report.checks) {
            LinearLayout card = Theme.card(ctx);
            LinearLayout row = new LinearLayout(ctx);
            row.setOrientation(HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.addView(Theme.label(ctx, c.title, 13.5f, Theme.TEXT, true),
                    new LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f));
            row.addView(Theme.pill(ctx, c.passed ? "PASS" : "WARN",
                    Theme.withAlpha(c.passed ? Theme.EMERALD : Theme.WARNING, 38),
                    c.passed ? Theme.EMERALD : Theme.WARNING));
            card.addView(row);
            TextView det = Theme.label(ctx, c.detail, 11.5f, Theme.MUTED, false);
            LayoutParams dLp = new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
            dLp.topMargin = Theme.dp(ctx, 4);
            card.addView(det, dLp);
            LayoutParams cLp = new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
            cLp.bottomMargin = Theme.dp(ctx, 8);
            body.addView(card, cLp);
        }

        // Virtualization reality card
        LinearLayout virt = Theme.card(ctx);
        virt.addView(Theme.label(ctx, "A53 Hardware Virtualization Note", 13.5f, Theme.SAFFRON, true));
        TextView vNote = Theme.label(ctx, kernel.profiler.getVirtualizationNote(), 12, Theme.MUTED, false);
        LayoutParams vnLp = new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
        vnLp.topMargin = Theme.dp(ctx, 5);
        virt.addView(vNote, vnLp);
        LayoutParams vtLp = new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
        vtLp.bottomMargin = Theme.dp(ctx, 14);
        body.addView(virt, vtLp);

        // Panic wipe
        LinearLayout danger = Theme.card(ctx);
        danger.setBackground(Theme.roundBg(0xFF1F0E12, Theme.DANGER, 16, ctx));
        danger.addView(Theme.label(ctx, "Emergency Cryptographic Panic Wipe", 14, Theme.DANGER, true));
        TextView dDesc = Theme.label(ctx,
                "Overwrites VirtualFS blocks, deletes the AndroidKeyStore AES-256-GCM master key, and resets Bharat-OS.",
                11.5f, Theme.MUTED, false);
        LayoutParams ddLp = new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
        ddLp.topMargin = Theme.dp(ctx, 4);
        ddLp.bottomMargin = Theme.dp(ctx, 10);
        danger.addView(dDesc, ddLp);

        danger.addView(Theme.button(ctx, "SHRED & RESET BHARAT-OS", Theme.DANGER, Theme.TEXT,
                new OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        new AlertDialog.Builder(ctx)
                                .setTitle("Confirm Cryptographic Shred")
                                .setMessage("All encrypted files, notes, PIN, and master Keystore key will be permanently destroyed.")
                                .setPositiveButton("SHRED NOW", new DialogInterface.OnClickListener() {
                                    @Override
                                    public void onClick(DialogInterface dialog, int which) {
                                        PanicWipeManager.executeCryptographicShred(ctx, kernel);
                                        onWiped.run();
                                    }
                                })
                                .setNegativeButton("Cancel", null)
                                .show();
                    }
                }));
        body.addView(danger);

        scroll.addView(body);
        addView(scroll, new LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f));
    }
}
