package org.bharatos.sandbox.ui.apps;

import android.content.Context;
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
import org.bharatos.sandbox.os.FirewallEngine;
import org.bharatos.sandbox.ui.Theme;

import java.util.List;

/**
 * Bharat-OS Zero-Telemetry Firewall & Policy Controller.
 */
public final class FirewallView extends LinearLayout {
    private final Context ctx;
    private final BharatKernel kernel;
    private final LinearLayout body;

    public FirewallView(Context ctx, BharatKernel kernel, Runnable onBack) {
        super(ctx);
        this.ctx = ctx;
        this.kernel = kernel;
        setOrientation(VERTICAL);
        setBackgroundColor(Theme.BG);

        addView(Theme.appHeader(ctx, "Bharat Firewall",
                "Default-Deny  •  " + kernel.firewall.getTotalRuleCount() + " Rules", onBack));

        ScrollView scroll = new ScrollView(ctx);
        body = new LinearLayout(ctx);
        body.setOrientation(VERTICAL);
        body.setPadding(Theme.dp(ctx, 14), Theme.dp(ctx, 12), Theme.dp(ctx, 14), Theme.dp(ctx, 24));
        scroll.addView(body);
        addView(scroll, new LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f));

        render();
    }

    private void render() {
        body.removeAllViews();

        // Metrics card
        LinearLayout metrics = Theme.card(ctx);
        LinearLayout row = new LinearLayout(ctx);
        row.setOrientation(HORIZONTAL);
        row.addView(statBox("BLOCKED", String.valueOf(kernel.firewall.getBlockedCount()), Theme.DANGER),
                new LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f));
        row.addView(statBox("ALLOWED", String.valueOf(kernel.firewall.getAllowedCount()), Theme.EMERALD),
                new LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f));
        row.addView(statBox("RULES", String.valueOf(kernel.firewall.getTotalRuleCount()), Theme.SAFFRON),
                new LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f));
        metrics.addView(row);
        addSpaced(metrics, 12);

        // Toggle switches
        LinearLayout toggles = Theme.card(ctx);
        toggles.addView(Theme.label(ctx, "Network Controls", 14, Theme.TEXT, true));
        toggles.addView(makeSwitch("Browser Network Access",
                "OFF by default (air-gapped sandbox)",
                kernel.firewall.isNetworkEnabled(),
                new CompoundButton.OnCheckedChangeListener() {
                    @Override
                    public void onCheckedChanged(CompoundButton b, boolean checked) {
                        kernel.firewall.setNetworkEnabled(checked);
                        kernel.log("FW", "Browser network = " + checked);
                        render();
                    }
                }));
        toggles.addView(makeSwitch("Block Telemetry & Trackers",
                "Blocks analytics, ad networks, crash reporters",
                kernel.firewall.isBlockTrackers(),
                new CompoundButton.OnCheckedChangeListener() {
                    @Override
                    public void onCheckedChanged(CompoundButton b, boolean checked) {
                        kernel.firewall.setBlockTrackers(checked);
                        render();
                    }
                }));
        toggles.addView(makeSwitch("Enforce HTTPS Only",
                "Drops all cleartext HTTP traffic",
                kernel.firewall.isEnforceHttps(),
                new CompoundButton.OnCheckedChangeListener() {
                    @Override
                    public void onCheckedChanged(CompoundButton b, boolean checked) {
                        kernel.firewall.setEnforceHttps(checked);
                        render();
                    }
                }));
        toggles.addView(makeSwitch("Allow JavaScript in Browser",
                "Keep OFF for maximum exploit reduction",
                kernel.firewall.isJavascriptEnabled(),
                new CompoundButton.OnCheckedChangeListener() {
                    @Override
                    public void onCheckedChanged(CompoundButton b, boolean checked) {
                        kernel.firewall.setJavascriptEnabled(checked);
                        render();
                    }
                }));
        addSpaced(toggles, 12);

        // Test rule button
        LinearLayout testCard = Theme.card(ctx);
        testCard.addView(Theme.label(ctx, "Custom Domain Blocklist", 14, Theme.TEXT, true));
        LinearLayout addRow = new LinearLayout(ctx);
        addRow.setOrientation(HORIZONTAL);
        LayoutParams arLp = new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
        arLp.topMargin = Theme.dp(ctx, 8);
        final EditText domainIn = new EditText(ctx);
        domainIn.setHint("tracker.example.com");
        domainIn.setTextColor(Theme.TEXT);
        domainIn.setHintTextColor(Theme.MUTED);
        domainIn.setSingleLine(true);
        domainIn.setBackground(Theme.roundBg(Theme.SURFACE, Theme.BORDER, 10, ctx));
        domainIn.setPadding(Theme.dp(ctx, 10), Theme.dp(ctx, 8), Theme.dp(ctx, 10), Theme.dp(ctx, 8));
        addRow.addView(domainIn, new LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f));
        TextView addBtn = Theme.button(ctx, "Block", Theme.DANGER, Theme.TEXT, new OnClickListener() {
            @Override
            public void onClick(View v) {
                String d = domainIn.getText().toString().trim();
                if (!d.isEmpty()) {
                    kernel.firewall.addCustomBlock(d);
                    Toast.makeText(ctx, "Blocked " + d, Toast.LENGTH_SHORT).show();
                    render();
                }
            }
        });
        LayoutParams abLp = new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
        abLp.leftMargin = Theme.dp(ctx, 8);
        addRow.addView(addBtn, abLp);
        testCard.addView(addRow, arLp);

        List<String> custom = kernel.firewall.getCustomBlocklist();
        for (final String dom : custom) {
            LinearLayout item = new LinearLayout(ctx);
            item.setOrientation(HORIZONTAL);
            item.setGravity(Gravity.CENTER_VERTICAL);
            item.setPadding(0, Theme.dp(ctx, 8), 0, 0);
            item.addView(Theme.mono(ctx, dom, 12, Theme.TEXT),
                    new LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f));
            TextView rm = Theme.label(ctx, "Remove", 11, Theme.SAFFRON, true);
            rm.setOnClickListener(new OnClickListener() {
                @Override
                public void onClick(View v) {
                    kernel.firewall.removeCustomBlock(dom);
                    render();
                }
            });
            item.addView(rm);
            testCard.addView(item);
        }

        TextView simBtn = Theme.button(ctx, "Run Self-Test Against Trackers", Theme.CARD_ELEVATED, Theme.SAFFRON, new OnClickListener() {
            @Override
            public void onClick(View v) {
                kernel.firewall.evaluateUrl("http://insecure.example.com/login");
                kernel.firewall.evaluateUrl("https://www.google-analytics.com/collect");
                kernel.firewall.evaluateUrl("https://doubleclick.net/pixel");
                render();
            }
        });
        LayoutParams sbLp = new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
        sbLp.topMargin = Theme.dp(ctx, 12);
        testCard.addView(simBtn, sbLp);
        addSpaced(testCard, 12);

        // Live event log
        LinearLayout logCard = Theme.card(ctx);
        logCard.addView(Theme.label(ctx, "Recent Packet Decisions", 14, Theme.TEXT, true));
        List<FirewallEngine.FirewallEvent> events = kernel.firewall.getEvents();
        if (events.isEmpty()) {
            TextView empty = Theme.label(ctx, "No browser traffic inspected yet.", 12, Theme.MUTED, false);
            LayoutParams eLp = new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
            eLp.topMargin = Theme.dp(ctx, 6);
            logCard.addView(empty, eLp);
        } else {
            int max = Math.min(15, events.size());
            for (int i = 0; i < max; i++) {
                FirewallEngine.FirewallEvent ev = events.get(i);
                TextView line = Theme.mono(ctx,
                        ev.timestamp + " " + (ev.blocked ? "[DROP] " : "[PASS] ") + ev.host + " (" + ev.reason + ")",
                        10.5f, ev.blocked ? Theme.DANGER : Theme.EMERALD);
                LayoutParams lLp = new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
                lLp.topMargin = Theme.dp(ctx, 5);
                logCard.addView(line, lLp);
            }
        }
        addSpaced(logCard, 8);
    }

    private LinearLayout statBox(String label, String val, int color) {
        LinearLayout ll = new LinearLayout(ctx);
        ll.setOrientation(VERTICAL);
        ll.setGravity(Gravity.CENTER);
        ll.addView(Theme.label(ctx, val, 22, color, true));
        ll.addView(Theme.label(ctx, label, 10, Theme.MUTED, true));
        return ll;
    }

    private LinearLayout makeSwitch(String title, String sub, boolean checked,
                                    CompoundButton.OnCheckedChangeListener listener) {
        LinearLayout row = new LinearLayout(ctx);
        row.setOrientation(HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, Theme.dp(ctx, 10), 0, Theme.dp(ctx, 2));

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

    private void addSpaced(View v, int bottomDp) {
        LayoutParams lp = new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = Theme.dp(ctx, bottomDp);
        body.addView(v, lp);
    }
}
