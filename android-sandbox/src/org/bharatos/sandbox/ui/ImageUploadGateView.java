package org.bharatos.sandbox.ui;

import android.content.Context;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * First-launch gate shown whenever no OS image (.img / .zip) is loaded.
 * Pure upload-first emulator: zero OS image embedded inside this APK.
 */
public final class ImageUploadGateView extends LinearLayout {
    private final TextView statusTv;
    private final TextView uploadBtn;

    public ImageUploadGateView(Context ctx, final Runnable onPickImage) {
        super(ctx);
        setOrientation(VERTICAL);
        setGravity(Gravity.CENTER_HORIZONTAL);
        setBackgroundColor(Theme.BG);
        setPadding(Theme.dp(ctx, 24), Theme.dp(ctx, 40), Theme.dp(ctx, 24), Theme.dp(ctx, 28));

        addView(Theme.tricolorBar(ctx, 3));

        View topSpace = new View(ctx);
        addView(topSpace, new LayoutParams(1, Theme.dp(ctx, 28)));

        addView(Theme.pill(ctx, "NO OS INSTALLED  •  EMULATOR v4.0",
                Theme.withAlpha(Theme.WARNING, 36), Theme.WARNING));

        TextView title = Theme.label(ctx, "Bharat-OS Emulator", 28, Theme.TEXT, true);
        title.setGravity(Gravity.CENTER);
        LayoutParams tLp = new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
        tLp.topMargin = Theme.dp(ctx, 18);
        addView(title, tLp);

        TextView sub = Theme.label(ctx,
                "Pure Linux-based OS loader & Android APK workspace.\nUpload a Bharat-OS .img or .zip bundle to boot.",
                13, Theme.MUTED, false);
        sub.setGravity(Gravity.CENTER);
        LayoutParams sLp = new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
        sLp.topMargin = Theme.dp(ctx, 10);
        addView(sub, sLp);

        LinearLayout infoCard = Theme.card(ctx);
        infoCard.setBackground(Theme.gradientCard(0xFF141E30, 0xFF0E1420, Theme.BORDER, 18, ctx));
        LayoutParams icLp = new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
        icLp.topMargin = Theme.dp(ctx, 24);
        icLp.bottomMargin = Theme.dp(ctx, 20);
        infoCard.addView(Theme.label(ctx, "Supported Formats", 13.5f, Theme.SAFFRON, true));
        TextView lines = Theme.mono(ctx,
                "• bharat-os-arm64-v2.0.0.zip (Recommended)\n"
                        + "  Linux FHS rootfs.tar + ext4 .img + manifest\n\n"
                        + "• bharat-os-arm64-v1.0.0.zip / .img\n"
                        + "  Full ext4 superblock verify (magic 0xEF53)\n\n"
                        + "Includes after boot: Control Center, Recents,\n"
                        + "Linux Shell, APK Auditor & Installer, Vault.",
                11, Theme.MUTED);
        LayoutParams lLp = new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
        lLp.topMargin = Theme.dp(ctx, 8);
        infoCard.addView(lines, lLp);
        addView(infoCard, icLp);

        uploadBtn = Theme.button(ctx, "UPLOAD OS IMAGE (.img / .zip)", Theme.SAFFRON, 0xFF0A0E14,
                new OnClickListener() {
                    @Override
                    public void onClick(View v) { onPickImage.run(); }
                });
        addView(uploadBtn, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));

        statusTv = Theme.mono(ctx, "Waiting for OS image selection…", 11, Theme.EMERALD);
        statusTv.setGravity(Gravity.CENTER);
        statusTv.setBackground(Theme.roundBg(Theme.SURFACE, Theme.BORDER, 12, ctx));
        int p = Theme.dp(ctx, 12);
        statusTv.setPadding(p, p, p, p);
        LayoutParams stLp = new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
        stLp.topMargin = Theme.dp(ctx, 18);
        addView(statusTv, stLp);
    }

    public void setStatus(String text, boolean isError) {
        statusTv.setText(text);
        statusTv.setTextColor(isError ? Theme.DANGER : Theme.EMERALD);
    }

    public void setBusy(boolean busy) {
        uploadBtn.setEnabled(!busy);
        uploadBtn.setText(busy ? "VERIFYING & MOUNTING…" : "UPLOAD OS IMAGE (.img / .zip)");
    }
}
