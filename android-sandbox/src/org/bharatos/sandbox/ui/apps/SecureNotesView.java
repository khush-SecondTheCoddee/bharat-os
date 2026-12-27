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

/**
 * Private AES-256-GCM encrypted notes app backed by VirtualFS.
 */
public final class SecureNotesView extends LinearLayout {
    private final Context ctx;
    private final BharatKernel kernel;
    private final LinearLayout list;

    public SecureNotesView(Context ctx, BharatKernel kernel, Runnable onBack) {
        super(ctx);
        this.ctx = ctx;
        this.kernel = kernel;
        setOrientation(VERTICAL);
        setBackgroundColor(Theme.BG);

        addView(Theme.appHeader(ctx, "Secure Notes", "Encrypted At Rest  •  Zero Cloud Sync", onBack));

        LinearLayout bar = new LinearLayout(ctx);
        bar.setOrientation(HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPadding(Theme.dp(ctx, 14), Theme.dp(ctx, 12), Theme.dp(ctx, 14), Theme.dp(ctx, 8));
        bar.addView(Theme.label(ctx, "Private Vault Notebook", 13, Theme.MUTED, false),
                new LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f));
        bar.addView(Theme.button(ctx, "+ New Note", Theme.SAFFRON, 0xFF0A0E14, new OnClickListener() {
            @Override
            public void onClick(View v) { openEditor(null, ""); }
        }));
        addView(bar);

        ScrollView scroll = new ScrollView(ctx);
        list = new LinearLayout(ctx);
        list.setOrientation(VERTICAL);
        list.setPadding(Theme.dp(ctx, 14), Theme.dp(ctx, 4), Theme.dp(ctx, 14), Theme.dp(ctx, 20));
        scroll.addView(list);
        addView(scroll, new LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f));

        refresh();
    }

    private void refresh() {
        list.removeAllViews();
        if (!kernel.hasCapability("notes", BharatKernel.CAP_FS_READ)) {
            list.addView(Theme.label(ctx, "CAP_FS_READ revoked in Sandbox Manager.", 13, Theme.DANGER, true));
            return;
        }
        List<VirtualFS.Entry> notes = kernel.vfs.list("note");
        if (notes.isEmpty()) {
            list.addView(Theme.label(ctx, "No encrypted notes yet.", 13, Theme.MUTED, false));
            return;
        }
        for (final VirtualFS.Entry e : notes) {
            final String text = kernel.vfs.readText(e.path);
            final String title = e.path.replaceFirst("^/notes/", "");
            LinearLayout card = Theme.card(ctx);
            LayoutParams lp = new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
            lp.bottomMargin = Theme.dp(ctx, 10);
            card.addView(Theme.label(ctx, title, 15, Theme.TEXT, true));
            TextView preview = Theme.label(ctx,
                    text != null && text.length() > 140 ? text.substring(0, 140) + "…" : (text == null ? "" : text),
                    12.5f, Theme.MUTED, false);
            LayoutParams pLp = new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
            pLp.topMargin = Theme.dp(ctx, 5);
            card.addView(preview, pLp);
            card.setOnClickListener(new OnClickListener() {
                @Override
                public void onClick(View v) { openEditor(title, text == null ? "" : text); }
            });
            list.addView(card, lp);
        }
    }

    private void openEditor(final String existingTitle, String existingBody) {
        if (!kernel.hasCapability("notes", BharatKernel.CAP_FS_WRITE)) {
            Toast.makeText(ctx, "CAP_FS_WRITE revoked in Sandbox Manager", Toast.LENGTH_SHORT).show();
            return;
        }
        LinearLayout form = new LinearLayout(ctx);
        form.setOrientation(VERTICAL);
        form.setPadding(Theme.dp(ctx, 18), Theme.dp(ctx, 8), Theme.dp(ctx, 18), 0);

        final EditText titleIn = new EditText(ctx);
        titleIn.setHint("Note title");
        titleIn.setSingleLine(true);
        if (existingTitle != null) titleIn.setText(existingTitle);
        form.addView(titleIn);

        final EditText bodyIn = new EditText(ctx);
        bodyIn.setHint("Write encrypted note…");
        bodyIn.setMinLines(5);
        bodyIn.setText(existingBody);
        form.addView(bodyIn);

        AlertDialog.Builder b = new AlertDialog.Builder(ctx)
                .setTitle(existingTitle == null ? "New Encrypted Note" : "Edit Note")
                .setView(form)
                .setPositiveButton("Encrypt & Save", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        String t = titleIn.getText().toString().trim();
                        if (t.isEmpty()) t = "Note " + (System.currentTimeMillis() % 10000);
                        if (existingTitle != null && !existingTitle.equals(t)) {
                            kernel.vfs.delete("/notes/" + existingTitle);
                        }
                        kernel.vfs.writeText("/notes/" + t, bodyIn.getText().toString(), "note");
                        refresh();
                    }
                })
                .setNegativeButton("Cancel", null);

        if (existingTitle != null) {
            b.setNeutralButton("Delete", new DialogInterface.OnClickListener() {
                @Override
                public void onClick(DialogInterface dialog, int which) {
                    kernel.vfs.delete("/notes/" + existingTitle);
                    refresh();
                }
            });
        }
        b.show();
    }
}
