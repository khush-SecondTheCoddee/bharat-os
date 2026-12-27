package org.bharatos.sandbox.ui.apps;

import android.app.AlertDialog;
import android.content.Context;
import android.content.DialogInterface;
import android.view.Gravity;
import android.view.View;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import org.bharatos.sandbox.os.BharatKernel;
import org.bharatos.sandbox.os.VirtualFS;
import org.bharatos.sandbox.ui.Theme;

import java.util.List;
import java.util.Locale;

/**
 * AES-256-GCM encrypted file manager inside Bharat-OS VirtualFS.
 */
public final class VaultFilesView extends LinearLayout {
    private final Context ctx;
    private final BharatKernel kernel;
    private final LinearLayout listContainer;
    private final TextView statsLabel;

    public VaultFilesView(Context ctx, BharatKernel kernel, Runnable onBack) {
        super(ctx);
        this.ctx = ctx;
        this.kernel = kernel;
        setOrientation(VERTICAL);
        setBackgroundColor(Theme.BG);

        addView(Theme.appHeader(ctx, "Vault Files",
                "AES-256-GCM  •  " + kernel.vault.getBackingLabel(), onBack));

        LinearLayout topBar = new LinearLayout(ctx);
        topBar.setOrientation(HORIZONTAL);
        topBar.setGravity(Gravity.CENTER_VERTICAL);
        topBar.setPadding(Theme.dp(ctx, 14), Theme.dp(ctx, 12), Theme.dp(ctx, 14), Theme.dp(ctx, 8));

        statsLabel = Theme.label(ctx, "", 12, Theme.MUTED, false);
        topBar.addView(statsLabel, new LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f));

        TextView newBtn = Theme.button(ctx, "+ New File", Theme.EMERALD, 0xFF06150E, new OnClickListener() {
            @Override
            public void onClick(View v) { showCreateDialog(); }
        });
        topBar.addView(newBtn);
        addView(topBar);

        ScrollView scroll = new ScrollView(ctx);
        listContainer = new LinearLayout(ctx);
        listContainer.setOrientation(VERTICAL);
        listContainer.setPadding(Theme.dp(ctx, 14), Theme.dp(ctx, 4), Theme.dp(ctx, 14), Theme.dp(ctx, 20));
        scroll.addView(listContainer);
        addView(scroll, new LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f));

        refresh();
    }

    private void refresh() {
        listContainer.removeAllViews();
        List<VirtualFS.Entry> files = kernel.vfs.list(null);
        statsLabel.setText(files.size() + " encrypted objs  •  "
                + kernel.vfs.getTotalCipherBytes() + " B ciphertext");

        if (!kernel.hasCapability("vault", BharatKernel.CAP_FS_READ)) {
            listContainer.addView(Theme.label(ctx,
                    "CAP_FS_READ is revoked in Sandbox Manager.", 13, Theme.DANGER, true));
            return;
        }
        if (files.isEmpty()) {
            listContainer.addView(Theme.label(ctx, "Vault is empty.", 13, Theme.MUTED, false));
            return;
        }

        for (final VirtualFS.Entry e : files) {
            LinearLayout card = Theme.card(ctx);
            LayoutParams lp = new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
            lp.bottomMargin = Theme.dp(ctx, 10);

            LinearLayout row = new LinearLayout(ctx);
            row.setOrientation(HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.addView(Theme.label(ctx, e.path, 14, Theme.TEXT, true),
                    new LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f));
            row.addView(Theme.pill(ctx, e.category.toUpperCase(Locale.US),
                    Theme.withAlpha(e.category.equals("note") ? Theme.SAFFRON : Theme.EMERALD, 38),
                    e.category.equals("note") ? Theme.SAFFRON : Theme.EMERALD));
            card.addView(row);

            TextView meta = Theme.mono(ctx,
                    "plain=" + e.plainSize + "B  cipher=" + e.cipherSize + "B  sha256="
                            + (e.sha256.length() > 16 ? e.sha256.substring(0, 16) + "…" : e.sha256),
                    10.5f, Theme.MUTED);
            LayoutParams mLp = new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
            mLp.topMargin = Theme.dp(ctx, 6);
            card.addView(meta, mLp);

            card.setOnClickListener(new OnClickListener() {
                @Override
                public void onClick(View v) { showInspectDialog(e); }
            });
            listContainer.addView(card, lp);
        }
    }

    private void showCreateDialog() {
        if (!kernel.hasCapability("vault", BharatKernel.CAP_FS_WRITE)) {
            Toast.makeText(ctx, "CAP_FS_WRITE revoked in Sandbox Manager", Toast.LENGTH_SHORT).show();
            return;
        }
        LinearLayout form = new LinearLayout(ctx);
        form.setOrientation(VERTICAL);
        form.setPadding(Theme.dp(ctx, 18), Theme.dp(ctx, 8), Theme.dp(ctx, 18), 0);

        final EditText pathIn = new EditText(ctx);
        pathIn.setHint("/docs/secret.txt");
        pathIn.setSingleLine(true);
        form.addView(pathIn);

        final EditText bodyIn = new EditText(ctx);
        bodyIn.setHint("File contents (encrypted with AES-256-GCM)");
        bodyIn.setMinLines(4);
        form.addView(bodyIn);

        new AlertDialog.Builder(ctx)
                .setTitle("Create Encrypted File")
                .setView(form)
                .setPositiveButton("Encrypt & Save", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        String p = pathIn.getText().toString().trim();
                        if (p.isEmpty()) p = "/docs/file_" + System.currentTimeMillis() + ".txt";
                        kernel.vfs.writeText(p, bodyIn.getText().toString(), "file");
                        kernel.log("VFS", "Encrypted write: " + p);
                        refresh();
                    }
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void showInspectDialog(final VirtualFS.Entry e) {
        String content = kernel.vfs.readText(e.path);
        byte[] raw = kernel.vfs.readCipherBytes(e.path);
        StringBuilder hexPreview = new StringBuilder();
        if (raw != null) {
            int max = Math.min(20, raw.length);
            for (int i = 0; i < max; i++) {
                hexPreview.append(String.format(Locale.US, "%02x ", raw[i]));
            }
        }
        String msg = "SHA-256: " + e.sha256 + "\n"
                + "Envelope Hex (first 20B): " + hexPreview.toString().trim() + "\n"
                + "----------------------------------\n"
                + (content == null ? "<unreadable>" : content);

        new AlertDialog.Builder(ctx)
                .setTitle(e.path)
                .setMessage(msg)
                .setPositiveButton("Close", null)
                .setNegativeButton("Shred Delete", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        if (!kernel.hasCapability("vault", BharatKernel.CAP_FS_WRITE)) {
                            Toast.makeText(ctx, "CAP_FS_WRITE revoked", Toast.LENGTH_SHORT).show();
                            return;
                        }
                        kernel.vfs.delete(e.path);
                        kernel.log("VFS", "Shredded file: " + e.path);
                        refresh();
                    }
                })
                .show();
    }
}
