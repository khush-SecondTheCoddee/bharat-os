package org.bharatos.sandbox.ui.apps;

import android.content.Context;
import android.view.Gravity;
import android.view.View;
import android.widget.CompoundButton;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;

import org.bharatos.sandbox.os.BharatKernel;
import org.bharatos.sandbox.ui.Theme;

/**
 * Capability & process isolation manager for Bharat-OS mini-apps.
 */
public final class AppSandboxView extends LinearLayout {
    public AppSandboxView(Context ctx, final BharatKernel kernel, Runnable onBack) {
        super(ctx);
        setOrientation(VERTICAL);
        setBackgroundColor(Theme.BG);

        addView(Theme.appHeader(ctx, "Sandbox Manager",
                "Zero-Trust Capability Broker  •  " + kernel.getApps().size() + " Containers", onBack));

        ScrollView scroll = new ScrollView(ctx);
        LinearLayout body = new LinearLayout(ctx);
        body.setOrientation(VERTICAL);
        body.setPadding(Theme.dp(ctx, 14), Theme.dp(ctx, 12), Theme.dp(ctx, 14), Theme.dp(ctx, 24));

        for (final BharatKernel.SandboxApp app : kernel.getApps()) {
            LinearLayout card = Theme.card(ctx);
            LinearLayout top = new LinearLayout(ctx);
            top.setOrientation(HORIZONTAL);
            top.setGravity(Gravity.CENTER_VERTICAL);

            TextView badge = Theme.label(ctx, app.badge, 12, 0xFF070A0F, true);
            badge.setGravity(Gravity.CENTER);
            badge.setBackground(Theme.roundBg(app.accentColor, 0, 10, ctx));
            LayoutParams bLp = new LayoutParams(Theme.dp(ctx, 36), Theme.dp(ctx, 36));
            bLp.rightMargin = Theme.dp(ctx, 10);
            top.addView(badge, bLp);

            LinearLayout info = new LinearLayout(ctx);
            info.setOrientation(VERTICAL);
            info.addView(Theme.label(ctx, app.name + "  (pid " + app.pid + ")", 14, Theme.TEXT, true));
            info.addView(Theme.label(ctx, app.description, 11, Theme.MUTED, false));
            top.addView(info, new LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f));

            top.addView(Theme.pill(ctx, app.running ? "RUN" : "IDLE",
                    Theme.withAlpha(app.running ? Theme.EMERALD : Theme.MUTED, 35),
                    app.running ? Theme.EMERALD : Theme.MUTED));
            card.addView(top);

            if (app.capabilities.isEmpty()) {
                TextView zero = Theme.label(ctx, "Zero capabilities — completely isolated.", 11, Theme.EMERALD, false);
                LayoutParams zLp = new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
                zLp.topMargin = Theme.dp(ctx, 8);
                card.addView(zero, zLp);
            } else {
                for (final String cap : app.capabilities) {
                    LinearLayout row = new LinearLayout(ctx);
                    row.setOrientation(HORIZONTAL);
                    row.setGravity(Gravity.CENTER_VERTICAL);
                    row.setPadding(0, Theme.dp(ctx, 6), 0, 0);
                    row.addView(Theme.mono(ctx, cap, 11.5f, Theme.TEXT),
                            new LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f));
                    Switch sw = new Switch(ctx);
                    sw.setChecked(kernel.hasCapability(app.id, cap));
                    sw.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
                        @Override
                        public void onCheckedChanged(CompoundButton buttonView, boolean isChecked) {
                            kernel.setCapabilityEnabled(app.id, cap, isChecked);
                        }
                    });
                    row.addView(sw);
                    card.addView(row);
                }
            }

            LayoutParams cLp = new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
            cLp.bottomMargin = Theme.dp(ctx, 10);
            body.addView(card, cLp);
        }

        scroll.addView(body);
        addView(scroll, new LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f));
    }
}
