package org.bharatos.sandbox.ui.apps;

import android.app.AlertDialog;
import android.content.Context;
import android.content.DialogInterface;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.widget.CompoundButton;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import org.bharatos.sandbox.os.BharatKernel;
import org.bharatos.sandbox.ui.Theme;

/**
 * Bharat-OS System Settings: FLAG_SECURE, auto-lock, duress PIN, and Samsung A53 hardware info.
 */
public final class SettingsView extends LinearLayout {
    public SettingsView(final Context ctx, final BharatKernel kernel,
                        Runnable onBack, final Runnable onFlagSecureChanged, final Runnable onLockNow) {
        super(ctx);
        setOrientation(VERTICAL);
        setBackgroundColor(Theme.BG);

        addView(Theme.appHeader(ctx, "OS Settings",
                "Hardening  •  Samsung A53 Profile", onBack));

        ScrollView scroll = new ScrollView(ctx);
        LinearLayout body = new LinearLayout(ctx);
        body.setOrientation(VERTICAL);
        body.setPadding(Theme.dp(ctx, 14), Theme.dp(ctx, 12), Theme.dp(ctx, 14), Theme.dp(ctx, 24));

        // Security switches
        LinearLayout sec = Theme.card(ctx);
        sec.addView(Theme.label(ctx, "Display & Session Hardening", 14, Theme.TEXT, true));
        sec.addView(makeSwitch(ctx, "Block Screenshots (FLAG_SECURE)",
                "Prevents screen recording & recents leaks",
                kernel.isFlagSecureEnabled(), new CompoundButton.OnCheckedChangeListener() {
                    @Override
                    public void onCheckedChanged(CompoundButton b, boolean checked) {
                        kernel.setFlagSecureEnabled(checked);
                        onFlagSecureChanged.run();
                    }
                }));
        sec.addView(makeSwitch(ctx, "Auto-Lock on Background",
                "Require PIN whenever leaving Bharat-OS",
                kernel.isAutoLockOnPause(), new CompoundButton.OnCheckedChangeListener() {
                    @Override
                    public void onCheckedChanged(CompoundButton b, boolean checked) {
                        kernel.setAutoLockOnPause(checked);
                    }
                }));
        addSpaced(body, sec, 12);

        // Duress PIN
        LinearLayout duress = Theme.card(ctx);
        duress.addView(Theme.label(ctx, "Duress Panic PIN", 14, Theme.TEXT, true));
        TextView dSub = Theme.label(ctx,
                kernel.hasDuressPin()
                        ? "ARMED — entering the duress PIN shreds VirtualFS & Keystore key instantly."
                        : "Not configured. Set a secondary PIN that triggers instant cryptographic wipe.",
                11.5f, kernel.hasDuressPin() ? Theme.EMERALD : Theme.MUTED, false);
        LayoutParams dsLp = new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
        dsLp.topMargin = Theme.dp(ctx, 4);
        dsLp.bottomMargin = Theme.dp(ctx, 10);
        duress.addView(dSub, dsLp);

        duress.addView(Theme.button(ctx, kernel.hasDuressPin() ? "Change / Clear Duress PIN" : "Configure Duress PIN",
                Theme.CARD_ELEVATED, Theme.SAFFRON, new OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        final EditText in = new EditText(ctx);
                        in.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_VARIATION_PASSWORD);
                        in.setHint("6+ digit duress PIN (leave empty to clear)");
                        new AlertDialog.Builder(ctx)
                                .setTitle("Duress Panic PIN")
                                .setView(in)
                                .setPositiveButton("Save", new DialogInterface.OnClickListener() {
                                    @Override
                                    public void onClick(DialogInterface dialog, int which) {
                                        String p = in.getText().toString().trim();
                                        if (!p.isEmpty() && p.length() < 6) {
                                            Toast.makeText(ctx, "Use at least 6 digits", Toast.LENGTH_SHORT).show();
                                            return;
                                        }
                                        kernel.setDuressPin(p);
                                        Toast.makeText(ctx, p.isEmpty() ? "Duress PIN cleared" : "Duress PIN armed", Toast.LENGTH_SHORT).show();
                                    }
                                })
                                .setNegativeButton("Cancel", null)
                                .show();
                    }
                }));
        addSpaced(body, duress, 12);

        // Hardware Info
        LinearLayout hw = Theme.card(ctx);
        hw.addView(Theme.label(ctx, "Device & Runtime Info", 14, Theme.TEXT, true));
        String info = "OS: " + BharatKernel.OS_NAME + " v" + BharatKernel.OS_VERSION + " (" + BharatKernel.OS_CODENAME + ")\n"
                + "Device: " + kernel.profiler.manufacturer + " " + kernel.profiler.model + "\n"
                + "Codename: " + kernel.profiler.deviceCodename + " | SoC: " + kernel.profiler.socModel + "\n"
                + "ABI: " + kernel.profiler.primaryAbi + " | Cores: " + kernel.profiler.cpuCores + "\n"
                + "Display: " + kernel.profiler.widthPx + "×" + kernel.profiler.heightPx
                + " @ " + Math.round(kernel.profiler.refreshRateHz) + " Hz\n"
                + "RAM: " + kernel.profiler.availRamMb + " / " + kernel.profiler.totalRamMb + " MB\n"
                + "Host Android: " + kernel.profiler.androidRelease + " (Patch " + kernel.profiler.securityPatch + ")\n"
                + "Vault Keystore: " + kernel.vault.getBackingLabel() + "\n"
                + "Auto-Wipe Limit: " + kernel.getAutoWipeThreshold() + " failed PIN attempts\n"
                + "Uptime: " + kernel.getUptimeSeconds() + " s";
        TextView infoTv = Theme.mono(ctx, info, 11, Theme.MUTED);
        LayoutParams iLp = new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
        iLp.topMargin = Theme.dp(ctx, 8);
        hw.addView(infoTv, iLp);
        addSpaced(body, hw, 12);

        body.addView(Theme.button(ctx, "Lock Bharat-OS Now", Theme.SAFFRON, 0xFF0A0E14, new OnClickListener() {
            @Override
            public void onClick(View v) { onLockNow.run(); }
        }));

        scroll.addView(body);
        addView(scroll, new LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f));
    }

    private LinearLayout makeSwitch(Context ctx, String title, String sub, boolean checked,
                                    CompoundButton.OnCheckedChangeListener listener) {
        LinearLayout row = new LinearLayout(ctx);
        row.setOrientation(HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, Theme.dp(ctx, 10), 0, 2);
        LinearLayout texts = new LinearLayout(ctx);
        texts.setOrientation(VERTICAL);
        texts.addView(Theme.label(ctx, title, 13.5f, Theme.TEXT, true));
        texts.addView(Theme.label(ctx, sub, 11, Theme.MUTED, false));
        row.addView(texts, new LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f));
        Switch sw = new Switch(ctx);
        sw.setChecked(checked);
        sw.setOnCheckedChangeListener(listener);
        row.addView(sw);
        return row;
    }

    private void addSpaced(LinearLayout parent, View child, int bottomDp) {
        LayoutParams lp = new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = Theme.dp(parent.getContext(), bottomDp);
        parent.addView(child, lp);
    }
}
