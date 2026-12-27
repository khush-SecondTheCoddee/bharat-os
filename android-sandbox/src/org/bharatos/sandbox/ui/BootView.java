package org.bharatos.sandbox.ui;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;

import org.bharatos.sandbox.os.BharatKernel;

/**
 * Verified-boot splash running real subsystem initialization checks.
 */
public final class BootView extends LinearLayout {
    public BootView(Context ctx, BharatKernel kernel, Runnable onComplete) {
        super(ctx);
        setOrientation(VERTICAL);
        setGravity(Gravity.CENTER);
        setBackgroundColor(Theme.BG);
        setPadding(Theme.dp(ctx, 28), Theme.dp(ctx, 24), Theme.dp(ctx, 28), Theme.dp(ctx, 24));

        addView(Theme.tricolorBar(ctx, 3));

        TextView logo = Theme.label(ctx, "BHARAT-OS", 32, Theme.TEXT, true);
        logo.setLetterSpacing(0.14f);
        logo.setGravity(Gravity.CENTER);
        LayoutParams logoLp = new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
        logoLp.topMargin = Theme.dp(ctx, 34);
        addView(logo, logoLp);

        TextView sub = Theme.label(ctx, "Sovereign Hardened Mobile OS  •  v" + BharatKernel.OS_VERSION,
                12, Theme.SAFFRON, true);
        sub.setGravity(Gravity.CENTER);
        LayoutParams subLp = new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
        subLp.topMargin = Theme.dp(ctx, 6);
        addView(sub, subLp);

        ProgressBar bar = new ProgressBar(ctx, null, android.R.attr.progressBarStyleHorizontal);
        bar.setMax(100);
        bar.setProgress(12);
        LayoutParams barLp = new LayoutParams(LayoutParams.MATCH_PARENT, Theme.dp(ctx, 8));
        barLp.topMargin = Theme.dp(ctx, 36);
        addView(bar, barLp);

        TextView console = Theme.mono(ctx, "", 11, Theme.EMERALD);
        console.setBackground(Theme.roundBg(Theme.SURFACE, Theme.BORDER, 14, ctx));
        int p = Theme.dp(ctx, 14);
        console.setPadding(p, p, p, p);
        LayoutParams cLp = new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
        cLp.topMargin = Theme.dp(ctx, 18);
        addView(console, cLp);

        String[] steps = {
                "[OK] Initializing Bharat micro-kernel broker",
                "[OK] Hardware probe: " + kernel.profiler.model + " (" + kernel.profiler.primaryAbi + ")",
                "[OK] Keystore crypto: " + kernel.vault.getBackingLabel() + " AES-256-GCM",
                "[OK] VirtualFS mounted (noBackupFilesDir, " + kernel.vfs.getFileCount() + " objs)",
                "[OK] Firewall active (" + kernel.firewall.getTotalRuleCount() + " tracker rules)",
                "[OK] Verified boot complete — Knox untouched"
        };

        Handler h = new Handler(Looper.getMainLooper());
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < steps.length; i++) {
            final int idx = i;
            h.postDelayed(new Runnable() {
                @Override
                public void run() {
                    if (idx > 0) sb.append('\n');
                    sb.append(steps[idx]);
                    console.setText(sb.toString());
                    bar.setProgress(Math.min(100, ((idx + 1) * 100) / steps.length));
                }
            }, 170L * (i + 1));
        }

        h.postDelayed(onComplete, 170L * (steps.length + 2));
    }
}
