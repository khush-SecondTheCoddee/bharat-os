package org.bharatos.sandbox.ui.apps;

import android.app.AlertDialog;
import android.content.Context;
import android.content.DialogInterface;
import android.view.Gravity;
import android.view.View;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import org.bharatos.sandbox.os.BharatKernel;
import org.bharatos.sandbox.os.ImageManager;
import org.bharatos.sandbox.os.OtaManager;
import org.bharatos.sandbox.ui.Theme;

import java.util.Locale;

/**
 * Real GitHub HTTPS OTA Updater for Bharat-OS Image Bundles and Emulator APK.
 */
public final class OtaUpdaterView extends LinearLayout {
    private final Context ctx;
    private final BharatKernel kernel;
    private final Runnable onOsUpdated;
    private final TextView sourceTv;
    private final TextView statusTv;
    private final ProgressBar progressBar;
    private final LinearLayout resultContainer;
    private OtaManager.ChannelInfo latest;

    public OtaUpdaterView(Context ctx, BharatKernel kernel, Runnable onBack, Runnable onOsUpdated) {
        super(ctx);
        this.ctx = ctx;
        this.kernel = kernel;
        this.onOsUpdated = onOsUpdated;
        setOrientation(VERTICAL);
        setBackgroundColor(Theme.BG);

        addView(Theme.appHeader(ctx, "GitHub OTA Updates",
                "HTTPS-Only  •  SHA-256 Verified  •  Anti-Rollback", onBack));

        ScrollView scroll = new ScrollView(ctx);
        LinearLayout body = new LinearLayout(ctx);
        body.setOrientation(VERTICAL);
        int m = Theme.dp(ctx, 14);
        body.setPadding(m, m, m, Theme.dp(ctx, 24));

        // Source card
        LinearLayout srcCard = Theme.card(ctx);
        srcCard.setBackground(Theme.gradientCard(0xFF132238, 0xFF0E1522, Theme.BORDER, 18, ctx));
        LinearLayout sTop = new LinearLayout(ctx);
        sTop.setOrientation(HORIZONTAL);
        sTop.setGravity(Gravity.CENTER_VERTICAL);
        sTop.addView(Theme.label(ctx, "OTA Source (GitHub)", 14, Theme.TEXT, true),
                new LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f));
        TextView editBtn = Theme.label(ctx, "Edit Repo", 12, Theme.SAFFRON, true);
        editBtn.setOnClickListener(new OnClickListener() {
            @Override
            public void onClick(View v) { showRepoDialog(); }
        });
        sTop.addView(editBtn);
        srcCard.addView(sTop);

        sourceTv = Theme.mono(ctx, "", 10.5f, Theme.CYAN);
        LayoutParams stLp = new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
        stLp.topMargin = Theme.dp(ctx, 6);
        stLp.bottomMargin = Theme.dp(ctx, 10);
        srcCard.addView(sourceTv, stLp);
        refreshSourceText();

        srcCard.addView(Theme.button(ctx, "CHECK GITHUB FOR UPDATES", Theme.SAFFRON, 0xFF0A0E14,
                new OnClickListener() {
                    @Override
                    public void onClick(View v) { checkUpdates(); }
                }));

        progressBar = new ProgressBar(ctx, null, android.R.attr.progressBarStyleHorizontal);
        progressBar.setMax(100);
        progressBar.setProgress(0);
        progressBar.setVisibility(GONE);
        LayoutParams pbLp = new LayoutParams(LayoutParams.MATCH_PARENT, Theme.dp(ctx, 8));
        pbLp.topMargin = Theme.dp(ctx, 10);
        srcCard.addView(progressBar, pbLp);

        statusTv = Theme.mono(ctx, "Idle — tap Check GitHub (zero background polling).", 10.5f, Theme.MUTED);
        LayoutParams msgLp = new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
        msgLp.topMargin = Theme.dp(ctx, 8);
        srcCard.addView(statusTv, msgLp);

        LayoutParams cLp = new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
        cLp.bottomMargin = Theme.dp(ctx, 12);
        body.addView(srcCard, cLp);

        resultContainer = new LinearLayout(ctx);
        resultContainer.setOrientation(VERTICAL);
        body.addView(resultContainer);

        scroll.addView(body);
        addView(scroll, new LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f));
    }

    private void refreshSourceText() {
        sourceTv.setText("Repo   : " + kernel.ota.getRepo() + " (" + kernel.ota.getBranch() + ")\n"
                + "OS Img : " + kernel.images.getLoadedOsPrettyName() + " (code " + kernel.images.getLoadedVersionCode() + ")\n"
                + "App    : v" + OtaManager.CURRENT_EMULATOR_VERSION + " (code " + OtaManager.CURRENT_EMULATOR_CODE + ")\n"
                + "Last   : " + kernel.ota.getLastCheckText());
    }

    private void checkUpdates() {
        statusTv.setText("Connecting over TLS to GitHub…");
        statusTv.setTextColor(Theme.CYAN);
        resultContainer.removeAllViews();
        new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    final OtaManager.ChannelInfo info = kernel.ota.fetchChannel();
                    post(new Runnable() {
                        @Override
                        public void run() {
                            latest = info;
                            refreshSourceText();
                            statusTv.setText("Channel loaded (" + info.channel + ", updated " + info.updatedUtc + ")");
                            statusTv.setTextColor(Theme.EMERALD);
                            renderChannel(info);
                        }
                    });
                } catch (final Exception e) {
                    post(new Runnable() {
                        @Override
                        public void run() {
                            statusTv.setText("Check failed: " + e.getMessage());
                            statusTv.setTextColor(Theme.DANGER);
                        }
                    });
                }
            }
        }).start();
    }

    private void renderChannel(final OtaManager.ChannelInfo info) {
        resultContainer.removeAllViews();

        // OS Image OTA Card
        long localOsCode = kernel.images.getLoadedVersionCode();
        boolean osUpdateAvailable = info.osVersionCode > localOsCode;
        LinearLayout osCard = Theme.card(ctx);
        LinearLayout osTop = new LinearLayout(ctx);
        osTop.setOrientation(HORIZONTAL);
        osTop.setGravity(Gravity.CENTER_VERTICAL);
        osTop.addView(Theme.label(ctx, "OS Image: v" + info.osVersionName, 14.5f, Theme.TEXT, true),
                new LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f));
        osTop.addView(Theme.pill(ctx, osUpdateAvailable ? "UPDATE READY" : "UP TO DATE",
                Theme.withAlpha(osUpdateAvailable ? Theme.EMERALD : Theme.CYAN, 36),
                osUpdateAvailable ? Theme.EMERALD : Theme.CYAN));
        osCard.addView(osTop);
        TextView osMeta = Theme.mono(ctx,
                "code=" + info.osVersionCode + "  •  " + formatMb(info.osBytes)
                        + "  •  sha256=" + shortSha(info.osSha256) + "\n" + info.osNotes,
                10.5f, Theme.MUTED);
        LayoutParams omLp = new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
        omLp.topMargin = Theme.dp(ctx, 6);
        omLp.bottomMargin = Theme.dp(ctx, 10);
        osCard.addView(osMeta, omLp);
        osCard.addView(Theme.button(ctx, osUpdateAvailable ? "DOWNLOAD & INSTALL OS OTA" : "RE-DOWNLOAD & VERIFY OS IMAGE",
                osUpdateAvailable ? Theme.EMERALD : Theme.CARD_ELEVATED,
                osUpdateAvailable ? 0xFF06150E : Theme.TEXT,
                new OnClickListener() {
                    @Override
                    public void onClick(View v) { installOsOta(info); }
                }));
        LayoutParams oLp = new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
        oLp.bottomMargin = Theme.dp(ctx, 12);
        resultContainer.addView(osCard, oLp);

        // Emulator APK OTA Card
        boolean apkUpdateAvailable = info.apkVersionCode > OtaManager.CURRENT_EMULATOR_CODE;
        LinearLayout apkCard = Theme.card(ctx);
        LinearLayout apkTop = new LinearLayout(ctx);
        apkTop.setOrientation(HORIZONTAL);
        apkTop.setGravity(Gravity.CENTER_VERTICAL);
        apkTop.addView(Theme.label(ctx, "Emulator APK: v" + info.apkVersionName, 14.5f, Theme.TEXT, true),
                new LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f));
        apkTop.addView(Theme.pill(ctx, apkUpdateAvailable ? "NEW APK" : "LATEST",
                Theme.withAlpha(apkUpdateAvailable ? Theme.SAFFRON : Theme.EMERALD, 36),
                apkUpdateAvailable ? Theme.SAFFRON : Theme.EMERALD));
        apkCard.addView(apkTop);
        TextView apkMeta = Theme.mono(ctx,
                "code=" + info.apkVersionCode + "  •  " + formatKb(info.apkBytes)
                        + "  •  sha256=" + shortSha(info.apkSha256) + "\n" + info.apkNotes,
                10.5f, Theme.MUTED);
        LayoutParams amLp = new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
        amLp.topMargin = Theme.dp(ctx, 6);
        amLp.bottomMargin = Theme.dp(ctx, 10);
        apkCard.addView(apkMeta, amLp);
        if (apkUpdateAvailable) {
            apkCard.addView(Theme.button(ctx, "DOWNLOAD & UPDATE EMULATOR APK",
                    Theme.INDIGO, Theme.TEXT, new OnClickListener() {
                        @Override
                        public void onClick(View v) { installApkOta(info); }
                    }));
        }
        resultContainer.addView(apkCard);
    }

    private void installOsOta(final OtaManager.ChannelInfo info) {
        progressBar.setVisibility(VISIBLE);
        progressBar.setProgress(0);
        statusTv.setText("Downloading OS image from GitHub…");
        statusTv.setTextColor(Theme.CYAN);

        new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    final ImageManager.ImportResult res = kernel.ota.downloadAndInstallOsImage(
                            info, kernel.images, kernel.images.getLoadedVersionCode(), true,
                            new OtaManager.ProgressListener() {
                                @Override
                                public void onProgress(final long done, final long total) {
                                    final int pct = total > 0 ? (int) ((done * 100L) / total) : 0;
                                    post(new Runnable() {
                                        @Override
                                        public void run() {
                                            progressBar.setProgress(Math.min(100, pct));
                                            statusTv.setText("Downloading OS… " + pct + "% (" + formatMb(done) + ")");
                                        }
                                    });
                                }
                            });
                    post(new Runnable() {
                        @Override
                        public void run() {
                            progressBar.setVisibility(GONE);
                            if (res.success) {
                                kernel.apks.syncOsPackageRegistry();
                                kernel.log("OTA", "Installed OS v" + info.osVersionName + " from GitHub");
                                statusTv.setText(res.message);
                                statusTv.setTextColor(Theme.EMERALD);
                                Toast.makeText(ctx, "OS updated from GitHub — rebooting!", Toast.LENGTH_LONG).show();
                                onOsUpdated.run();
                            } else {
                                statusTv.setText(res.message);
                                statusTv.setTextColor(Theme.DANGER);
                            }
                        }
                    });
                } catch (final Exception e) {
                    post(new Runnable() {
                        @Override
                        public void run() {
                            progressBar.setVisibility(GONE);
                            statusTv.setText("OTA failed: " + e.getMessage());
                            statusTv.setTextColor(Theme.DANGER);
                        }
                    });
                }
            }
        }).start();
    }

    private void installApkOta(final OtaManager.ChannelInfo info) {
        progressBar.setVisibility(VISIBLE);
        progressBar.setProgress(0);
        statusTv.setText("Downloading APK update from GitHub…");
        new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    final String fileName = kernel.ota.downloadEmulatorApkUpdate(info, kernel.apks,
                            new OtaManager.ProgressListener() {
                                @Override
                                public void onProgress(final long done, final long total) {
                                    final int pct = total > 0 ? (int) ((done * 100L) / total) : 0;
                                    post(new Runnable() {
                                        @Override
                                        public void run() { progressBar.setProgress(Math.min(100, pct)); }
                                    });
                                }
                            });
                    post(new Runnable() {
                        @Override
                        public void run() {
                            progressBar.setVisibility(GONE);
                            statusTv.setText("APK verified — launching Package Installer…");
                            statusTv.setTextColor(Theme.EMERALD);
                            ctx.startActivity(kernel.apks.buildInstallIntentForFileName(fileName));
                        }
                    });
                } catch (final Exception e) {
                    post(new Runnable() {
                        @Override
                        public void run() {
                            progressBar.setVisibility(GONE);
                            statusTv.setText("APK update failed: " + e.getMessage());
                            statusTv.setTextColor(Theme.DANGER);
                        }
                    });
                }
            }
        }).start();
    }

    private void showRepoDialog() {
        LinearLayout form = new LinearLayout(ctx);
        form.setOrientation(VERTICAL);
        form.setPadding(Theme.dp(ctx, 18), Theme.dp(ctx, 8), Theme.dp(ctx, 18), 0);
        final EditText repoIn = new EditText(ctx);
        repoIn.setHint("owner/repo");
        repoIn.setText(kernel.ota.getRepo());
        form.addView(repoIn);
        final EditText brIn = new EditText(ctx);
        brIn.setHint("branch (main)");
        brIn.setText(kernel.ota.getBranch());
        form.addView(brIn);
        new AlertDialog.Builder(ctx)
                .setTitle("GitHub OTA Source")
                .setView(form)
                .setPositiveButton("Save", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        kernel.ota.setSource(repoIn.getText().toString(), brIn.getText().toString());
                        refreshSourceText();
                    }
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private static String shortSha(String s) {
        return (s != null && s.length() > 12) ? s.substring(0, 12) + "…" : (s == null ? "" : s);
    }

    private static String formatMb(long bytes) {
        return String.format(Locale.US, "%.2f MB", bytes / (1024.0 * 1024.0));
    }

    private static String formatKb(long bytes) {
        return String.format(Locale.US, "%d KB", Math.max(1, bytes / 1024));
    }
}
