package org.bharatos.sandbox.ui.apps;

import android.content.Context;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import org.bharatos.sandbox.os.BharatKernel;
import org.bharatos.sandbox.ui.Theme;
import org.json.JSONObject;

/**
 * Live Bharat-OS ARM64 Image Runner & ext4 Superblock Inspector.
 * - Imports external .img / .zip via Storage Access Framework (zero storage permissions).
 * - Boots real compiled ARM64 static ELF binaries packaged in nativeLibraryDir.
 */
public final class ImageRunnerView extends LinearLayout {
    private final Context ctx;
    private final BharatKernel kernel;
    private final Runnable onPickImage;
    private final TextView metaTv;
    private final TextView consoleTv;
    private final ScrollView consoleScroll;
    private final EditText cmdIn;
    private final StringBuilder logBuf = new StringBuilder();

    public ImageRunnerView(Context ctx, BharatKernel kernel, Runnable onBack, Runnable onPickImage) {
        super(ctx);
        this.ctx = ctx;
        this.kernel = kernel;
        this.onPickImage = onPickImage;
        setOrientation(VERTICAL);
        setBackgroundColor(Theme.BG);

        addView(Theme.appHeader(ctx, "ARM64 Image Runner",
                "Real ext4 .img/.zip + Static ARM64 ELF Runtime", onBack));

        LinearLayout topCard = Theme.card(ctx);
        LayoutParams tcLp = new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
        int m = Theme.dp(ctx, 12);
        tcLp.setMargins(m, m, m, Theme.dp(ctx, 8));

        LinearLayout badgeRow = new LinearLayout(ctx);
        badgeRow.setOrientation(HORIZONTAL);
        badgeRow.setGravity(Gravity.CENTER_VERTICAL);
        badgeRow.addView(Theme.label(ctx, "Mounted OS Image", 13.5f, Theme.TEXT, true),
                new LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f));
        badgeRow.addView(Theme.pill(ctx,
                kernel.images.isMounted() ? "ROOTFS READY" : "NOT MOUNTED",
                Theme.withAlpha(kernel.images.isMounted() ? Theme.EMERALD : Theme.WARNING, 38),
                kernel.images.isMounted() ? Theme.EMERALD : Theme.WARNING));
        topCard.addView(badgeRow);

        metaTv = Theme.mono(ctx, "", 10.5f, Theme.MUTED);
        LayoutParams mtLp = new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
        mtLp.topMargin = Theme.dp(ctx, 6);
        topCard.addView(metaTv, mtLp);
        refreshMeta();

        // Action row 1
        LinearLayout r1 = new LinearLayout(ctx);
        r1.setOrientation(HORIZONTAL);
        LayoutParams r1Lp = new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
        r1Lp.topMargin = Theme.dp(ctx, 10);
        r1.addView(actionBtn("Boot Init", Theme.EMERALD, 0xFF06150E, new OnClickListener() {
            @Override
            public void onClick(View v) { runNative("libbharatos_init.so"); }
        }), btnLp(6));
        r1.addView(actionBtn("Audit ELF", Theme.CYAN, 0xFF061414, new OnClickListener() {
            @Override
            public void onClick(View v) { runNative("libbharat_audit.so"); }
        }), btnLp(6));
        r1.addView(actionBtn("Crypto Test", Theme.SAFFRON, 0xFF0A0E14, new OnClickListener() {
            @Override
            public void onClick(View v) { runNative("libbharat_crypto.so", "encrypt-test"); }
        }), btnLp(0));
        topCard.addView(r1, r1Lp);

        // Action row 2: import .img / .zip via SAF
        TextView importBtn = Theme.button(ctx, "Import Custom .img / .zip Bundle (Zero Storage Perm)",
                Theme.CARD_ELEVATED, Theme.INDIGO, new OnClickListener() {
                    @Override
                    public void onClick(View v) { onPickImage.run(); }
                });
        LayoutParams ibLp = new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
        ibLp.topMargin = Theme.dp(ctx, 8);
        topCard.addView(importBtn, ibLp);

        addView(topCard, tcLp);

        // Live ARM64 Console
        consoleScroll = new ScrollView(ctx);
        consoleScroll.setBackgroundColor(0xFF04060A);
        consoleTv = Theme.mono(ctx, "", 11f, Theme.EMERALD);
        int p = Theme.dp(ctx, 12);
        consoleTv.setPadding(p, p, p, p);
        consoleScroll.addView(consoleTv);
        addView(consoleScroll, new LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f));

        // Command input bar (executes real libbharatsh.so -c "<cmd>")
        LinearLayout bar = new LinearLayout(ctx);
        bar.setOrientation(HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setBackgroundColor(Theme.SURFACE);
        bar.setPadding(Theme.dp(ctx, 10), Theme.dp(ctx, 8), Theme.dp(ctx, 10), Theme.dp(ctx, 10));
        bar.addView(Theme.mono(ctx, "arm64$ ", 12.5f, Theme.SAFFRON));

        cmdIn = new EditText(ctx);
        cmdIn.setHint("help | uname | os-release | ls /etc/bharat-os");
        cmdIn.setHintTextColor(Theme.MUTED);
        cmdIn.setTextColor(Theme.TEXT);
        cmdIn.setSingleLine(true);
        cmdIn.setTextSize(12.5f);
        cmdIn.setBackgroundColor(0x00000000);
        cmdIn.setImeOptions(EditorInfo.IME_ACTION_SEND);
        cmdIn.setOnEditorActionListener(new TextView.OnEditorActionListener() {
            @Override
            public boolean onEditorAction(TextView v, int actionId, KeyEvent event) {
                if (actionId == EditorInfo.IME_ACTION_SEND || actionId == EditorInfo.IME_ACTION_DONE) {
                    runShellInput();
                    return true;
                }
                return false;
            }
        });
        bar.addView(cmdIn, new LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f));
        bar.addView(Theme.button(ctx, "RUN", Theme.SAFFRON, 0xFF0A0E14, new OnClickListener() {
            @Override
            public void onClick(View v) { runShellInput(); }
        }));
        addView(bar);

        appendLog("Bharat-OS ARM64 Image Runner ready.");
        appendLog("Native ELF binaries present: init=" + kernel.images.hasNativeBinary("libbharatos_init.so")
                + " sh=" + kernel.images.hasNativeBinary("libbharatsh.so")
                + " audit=" + kernel.images.hasNativeBinary("libbharat_audit.so")
                + " crypto=" + kernel.images.hasNativeBinary("libbharat_crypto.so"));
        appendLog("Tap 'Boot Init' or run any bharatsh command below (e.g., 'os-release').");
    }

    public void appendExternalResult(String msg) {
        refreshMeta();
        appendLog("\n[IMPORT] " + msg);
    }

    private void refreshMeta() {
        JSONObject m = kernel.images.getBundledMeta();
        String sha = m.optString("sha256", "");
        String shortSha = sha.length() > 16 ? sha.substring(0, 16) + "…" : sha;
        String text = "Bundle : " + m.optString("bundleName", "bharat-os-arm64-v1.0.0.zip") + "\n"
                + "Image  : " + m.optString("imageName", "bharat-os-arm64.img")
                + " (" + m.optString("fsType", "ext4") + " " + m.optString("magicHex", "0xEF53")
                + ", label=" + m.optString("label", "BHARAT_OS") + ")\n"
                + "Layout : block=" + m.optInt("blockSize", 4096) + "B, blocks=" + m.optInt("blocks", 0)
                + ", inodes=" + m.optInt("inodes", 0) + "\n"
                + "SHA256 : " + shortSha + " (Ed25519 Signed)";
        if (!kernel.images.getLastImportedInfo().isEmpty()) {
            text += "\nCustom : " + kernel.images.getLastImportedInfo();
        }
        metaTv.setText(text);
    }

    private void runNative(final String lib, final String... args) {
        appendLog("\n$ " + lib + (args.length > 0 ? " " + args[0] : ""));
        new Thread(new Runnable() {
            @Override
            public void run() {
                final String out = kernel.images.execNative(lib, args);
                post(new Runnable() {
                    @Override
                    public void run() { appendLog(out); }
                });
            }
        }).start();
    }

    private void runShellInput() {
        final String line = cmdIn.getText().toString().trim();
        cmdIn.setText("");
        if (line.isEmpty()) return;
        if ("clear".equalsIgnoreCase(line)) {
            logBuf.setLength(0);
            consoleTv.setText("");
            return;
        }
        appendLog("\narm64$ " + line);
        new Thread(new Runnable() {
            @Override
            public void run() {
                final String out = kernel.images.execNative("libbharatsh.so", "-c", line);
                post(new Runnable() {
                    @Override
                    public void run() { appendLog(out); }
                });
            }
        }).start();
    }

    private void appendLog(String line) {
        if (logBuf.length() > 0) logBuf.append('\n');
        logBuf.append(line);
        consoleTv.setText(logBuf.toString());
        consoleScroll.post(new Runnable() {
            @Override
            public void run() { consoleScroll.fullScroll(View.FOCUS_DOWN); }
        });
    }

    private TextView actionBtn(String text, int bg, int fg, OnClickListener listener) {
        TextView tv = Theme.label(ctx, text, 12, fg, true);
        tv.setGravity(Gravity.CENTER);
        tv.setBackground(Theme.roundBg(bg, 0, 10, ctx));
        tv.setPadding(Theme.dp(ctx, 8), Theme.dp(ctx, 9), Theme.dp(ctx, 8), Theme.dp(ctx, 9));
        tv.setOnClickListener(listener);
        return tv;
    }

    private LayoutParams btnLp(int rightDp) {
        LayoutParams lp = new LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f);
        lp.rightMargin = Theme.dp(ctx, rightDp);
        return lp;
    }
}
