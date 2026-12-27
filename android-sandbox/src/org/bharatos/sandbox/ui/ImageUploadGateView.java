package org.bharatos.sandbox.ui;

import android.content.Context;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;

/**
 * First-launch gate shown whenever no OS image (.img / .zip) is loaded.
 * Supports EITHER uploading a local .img/.zip OR one-tap downloading the signed OS via GitHub OTA.
 */
public final class ImageUploadGateView extends LinearLayout {
    private final TextView statusTv;
    private final TextView uploadBtn;
    private final TextView otaBtn;
    private final ProgressBar progressBar;

    public ImageUploadGateView(Context ctx, final Runnable onPickImage, final Runnable onDownloadOta) {
        super(ctx);
        setOrientation(VERTICAL);
        setGravity(Gravity.CENTER_HORIZONTAL);
        setBackgroundColor(Theme.BG);
        setPadding(Theme.dp(ctx, 24), Theme.dp(ctx, 36), Theme.dp(ctx, 24), Theme.dp(ctx, 24));

        addView(Theme.tricolorBar(ctx, 3));
        addView(new View(ctx), new LayoutParams(1, Theme.dp(ctx, 22)));

        addView(Theme.pill(ctx, "NO OS INSTALLED  •  EMULATOR v5.0",
                Theme.withAlpha(Theme.WARNING, 36), Theme.WARNING));

        TextView title = Theme.label(ctx, "Bharat-OS Emulator", 28, Theme.TEXT, true);
        title.setGravity(Gravity.CENTER);
        LayoutParams tLp = new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
        tLp.topMargin = Theme.dp(ctx, 16);
        addView(title, tLp);

        TextView sub = Theme.label(ctx,
                "Pure Linux-based OS emulator — zero OS bundled.\nUpload a local .img/.zip OR pull directly via GitHub OTA.",
                13, Theme.MUTED, false);
        sub.setGravity(Gravity.CENTER);
        LayoutParams sLp = new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
        sLp.topMargin = Theme.dp(ctx, 8);
        addView(sub, sLp);

        LinearLayout infoCard = Theme.card(ctx);
        infoCard.setBackground(Theme.gradientCard(0xFF141E30, 0xFF0E1420, Theme.BORDER, 18, ctx));
        LayoutParams icLp = new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
        icLp.topMargin = Theme.dp(ctx, 20);
        icLp.bottomMargin = Theme.dp(ctx, 18);
        infoCard.addView(Theme.label(ctx, "Options to Boot Bharat-OS", 13.5f, Theme.SAFFRON, true));
        TextView lines = Theme.mono(ctx,
                "1. GitHub OTA (Fastest)\n"
                        + "   Pulls bharat-os-arm64-v2.0.0.zip (2.7 MB)\n"
                        + "   HTTPS-only + SHA-256 verified automatically\n\n"
                        + "2. Local Upload (.img / .zip)\n"
                        + "   Select file from phone (zero storage perm)",
                10.5f, Theme.MUTED);
        LayoutParams lLp = new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
        lLp.topMargin = Theme.dp(ctx, 8);
        infoCard.addView(lines, lLp);
        addView(infoCard, icLp);

        otaBtn = Theme.button(ctx, "DOWNLOAD OS VIA GITHUB OTA (2.7 MB)", Theme.EMERALD, 0xFF06150E,
                new OnClickListener() {
                    @Override
                    public void onClick(View v) { onDownloadOta.run(); }
                });
        LayoutParams oLp = new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
        oLp.bottomMargin = Theme.dp(ctx, 10);
        addView(otaBtn, oLp);

        uploadBtn = Theme.button(ctx, "UPLOAD LOCAL .img / .zip", Theme.SAFFRON, 0xFF0A0E14,
                new OnClickListener() {
                    @Override
                    public void onClick(View v) { onPickImage.run(); }
                });
        addView(uploadBtn, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));

        progressBar = new ProgressBar(ctx, null, android.R.attr.progressBarStyleHorizontal);
        progressBar.setMax(100);
        progressBar.setVisibility(GONE);
        LayoutParams pLp = new LayoutParams(LayoutParams.MATCH_PARENT, Theme.dp(ctx, 8));
        pLp.topMargin = Theme.dp(ctx, 14);
        addView(progressBar, pLp);

        statusTv = Theme.mono(ctx, "Waiting for OS image or GitHub OTA…", 11, Theme.EMERALD);
        statusTv.setGravity(Gravity.CENTER);
        statusTv.setBackground(Theme.roundBg(Theme.SURFACE, Theme.BORDER, 12, ctx));
        int p = Theme.dp(ctx, 12);
        statusTv.setPadding(p, p, p, p);
        LayoutParams stLp = new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
        stLp.topMargin = Theme.dp(ctx, 12);
        addView(statusTv, stLp);
    }

    public void setStatus(String text, boolean isError) {
        statusTv.setText(text);
        statusTv.setTextColor(isError ? Theme.DANGER : Theme.EMERALD);
    }

    public void setProgress(int pct) {
        progressBar.setVisibility(pct >= 0 ? VISIBLE : GONE);
        if (pct >= 0) progressBar.setProgress(Math.min(100, pct));
    }

    public void setBusy(boolean busy) {
        uploadBtn.setEnabled(!busy);
        otaBtn.setEnabled(!busy);
        otaBtn.setText(busy ? "DOWNLOADING & VERIFYING…" : "DOWNLOAD OS VIA GITHUB OTA (2.7 MB)");
    }
}
