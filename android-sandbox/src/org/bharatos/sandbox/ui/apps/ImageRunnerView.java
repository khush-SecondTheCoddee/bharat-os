package org.bharatos.sandbox.ui.apps;

import android.app.AlertDialog;
import android.content.Context;
import android.content.DialogInterface;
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

/**
 * Uploaded OS Image Inspector & RootFS Console (pure emulator — no bundled OS).
 */
public final class ImageRunnerView extends LinearLayout {
    private final Context ctx;
    private final BharatKernel kernel;
    private final TextView metaTv;
    private final TextView consoleTv;
    private final ScrollView consoleScroll;
    private final EditText cmdIn;
    private final StringBuilder logBuf = new StringBuilder();

    public ImageRunnerView(Context ctx, final BharatKernel kernel, Runnable onBack,
                           final Runnable onPickImage, final Runnable onUnmount) {
        super(ctx);
        this.ctx = ctx;
        this.kernel = kernel;
        setOrientation(VERTICAL);
        setBackgroundColor(Theme.BG);

        addView(Theme.appHeader(ctx, "Loaded OS Image",
                "Uploaded Image  •  Pure Emulator Mode", onBack));

        LinearLayout topCard = Theme.card(ctx);
        LayoutParams tcLp = new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
        int m = Theme.dp(ctx, 12);
        tcLp.setMargins(m, m, m, Theme.dp(ctx, 8));

        LinearLayout badgeRow = new LinearLayout(ctx);
        badgeRow.setOrientation(HORIZONTAL);
        badgeRow.setGravity(Gravity.CENTER_VERTICAL);
        badgeRow.addView(Theme.label(ctx, kernel.images.getLoadedFileName(), 13.5f, Theme.TEXT, true),
                new LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f));
        badgeRow.addView(Theme.pill(ctx,
                kernel.images.hasRootfsExtracted() ? "ROOTFS MOUNTED" : "EXT4 IMG ONLY",
                Theme.withAlpha(kernel.images.hasRootfsExtracted() ? Theme.EMERALD : Theme.CYAN, 38),
                kernel.images.hasRootfsExtracted() ? Theme.EMERALD : Theme.CYAN));
        topCard.addView(badgeRow);

        metaTv = Theme.mono(ctx, "", 10.5f, Theme.MUTED);
        LayoutParams mtLp = new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
        mtLp.topMargin = Theme.dp(ctx, 6);
        topCard.addView(metaTv, mtLp);
        refreshMeta();

        LinearLayout btnRow = new LinearLayout(ctx);
        btnRow.setOrientation(HORIZONTAL);
        LayoutParams brLp = new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
        brLp.topMargin = Theme.dp(ctx, 10);

        btnRow.addView(actionBtn("Switch Image", Theme.INDIGO, Theme.TEXT, new OnClickListener() {
            @Override
            public void onClick(View v) { onPickImage.run(); }
        }), btnLp(8));

        btnRow.addView(actionBtn("Unmount OS", Theme.DANGER, Theme.TEXT, new OnClickListener() {
            @Override
            public void onClick(View v) {
                new AlertDialog.Builder(ctx)
                        .setTitle("Unmount OS Image?")
                        .setMessage("Removes the loaded image from this emulator and returns to the Upload OS Image screen.")
                        .setPositiveButton("Unmount", new DialogInterface.OnClickListener() {
                            @Override
                            public void onClick(DialogInterface dialog, int which) {
                                kernel.images.unloadImage();
                                onUnmount.run();
                            }
                        })
                        .setNegativeButton("Cancel", null)
                        .show();
            }
        }), btnLp(0));
        topCard.addView(btnRow, brLp);
        addView(topCard, tcLp);

        consoleScroll = new ScrollView(ctx);
        consoleScroll.setBackgroundColor(0xFF04060A);
        consoleTv = Theme.mono(ctx, "", 11f, Theme.EMERALD);
        int p = Theme.dp(ctx, 12);
        consoleTv.setPadding(p, p, p, p);
        consoleScroll.addView(consoleTv);
        addView(consoleScroll, new LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f));

        LinearLayout bar = new LinearLayout(ctx);
        bar.setOrientation(HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setBackgroundColor(Theme.SURFACE);
        bar.setPadding(Theme.dp(ctx, 10), Theme.dp(ctx, 8), Theme.dp(ctx, 10), Theme.dp(ctx, 10));
        bar.addView(Theme.mono(ctx, "img$ ", 12.5f, Theme.SAFFRON));

        cmdIn = new EditText(ctx);
        cmdIn.setHint("help | img | os-release | ls /etc/bharat-os");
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
                    runInput();
                    return true;
                }
                return false;
            }
        });
        bar.addView(cmdIn, new LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f));
        bar.addView(Theme.button(ctx, "RUN", Theme.SAFFRON, 0xFF0A0E14, new OnClickListener() {
            @Override
            public void onClick(View v) { runInput(); }
        }));
        addView(bar);

        appendLog("Mounted user-uploaded image: " + kernel.images.getLoadedFileName());
        appendLog(kernel.images.runRootfsCommand("img"));
        appendLog("\nType 'help' or 'os-release' or 'ls /etc/bharat-os'.");
    }

    public void appendExternalResult(String msg, boolean ok) {
        refreshMeta();
        appendLog("\n[" + (ok ? "LOADED" : "ERROR") + "] " + msg);
    }

    private void refreshMeta() {
        String sha = kernel.images.getLoadedSha256();
        String shortSha = sha.length() > 16 ? sha.substring(0, 16) + "…" : (sha.isEmpty() ? "n/a" : sha);
        String text = "OS     : " + kernel.images.getLoadedOsPrettyName() + "\n"
                + "EXT4   : magic=" + kernel.images.getLoadedMagic()
                + "  label=" + kernel.images.getLoadedLabel()
                + "  block=" + kernel.images.getLoadedBlockSize() + "B\n"
                + "Size   : " + kernel.images.getLoadedSizeBytes() + " B  |  SHA-256: " + shortSha + "\n"
                + "Verify : " + kernel.images.getLoadedVerifyStatus();
        metaTv.setText(text);
    }

    private void runInput() {
        String line = cmdIn.getText().toString().trim();
        cmdIn.setText("");
        if (line.isEmpty()) return;
        if ("clear".equalsIgnoreCase(line)) {
            logBuf.setLength(0);
            consoleTv.setText("");
            return;
        }
        appendLog("\nimg$ " + line);
        appendLog(kernel.images.runRootfsCommand(line));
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
        tv.setPadding(Theme.dp(ctx, 10), Theme.dp(ctx, 9), Theme.dp(ctx, 10), Theme.dp(ctx, 9));
        tv.setOnClickListener(listener);
        return tv;
    }

    private LayoutParams btnLp(int rightDp) {
        LayoutParams lp = new LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f);
        lp.rightMargin = Theme.dp(ctx, rightDp);
        return lp;
    }
}
