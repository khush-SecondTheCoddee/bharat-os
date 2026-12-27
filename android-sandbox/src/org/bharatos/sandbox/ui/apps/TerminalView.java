package org.bharatos.sandbox.ui.apps;

import android.content.Context;
import android.view.KeyEvent;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import org.bharatos.sandbox.os.BharatKernel;
import org.bharatos.sandbox.os.CryptoVault;
import org.bharatos.sandbox.os.SecurityAuditor;
import org.bharatos.sandbox.os.VirtualFS;
import org.bharatos.sandbox.ui.Theme;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * Interactive Bharat-OS micro-shell inside the sandbox.
 */
public final class TerminalView extends LinearLayout {
    private final Context ctx;
    private final BharatKernel kernel;
    private final Runnable onLock;
    private final TextView output;
    private final ScrollView scroll;
    private final EditText input;
    private final StringBuilder buf = new StringBuilder();

    public TerminalView(Context ctx, BharatKernel kernel, Runnable onBack, Runnable onLock) {
        super(ctx);
        this.ctx = ctx;
        this.kernel = kernel;
        this.onLock = onLock;
        setOrientation(VERTICAL);
        setBackgroundColor(Theme.BG);

        addView(Theme.appHeader(ctx, "Bharat Shell", "bharatos-sh  •  Sandboxed Rootless CLI", onBack));

        scroll = new ScrollView(ctx);
        scroll.setBackgroundColor(0xFF04060A);
        output = Theme.mono(ctx, "", 11.5f, Theme.EMERALD);
        int p = Theme.dp(ctx, 12);
        output.setPadding(p, p, p, p);
        scroll.addView(output);
        addView(scroll, new LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f));

        LinearLayout cmdBar = new LinearLayout(ctx);
        cmdBar.setOrientation(HORIZONTAL);
        cmdBar.setBackgroundColor(Theme.SURFACE);
        cmdBar.setPadding(Theme.dp(ctx, 10), Theme.dp(ctx, 8), Theme.dp(ctx, 10), Theme.dp(ctx, 10));

        TextView prompt = Theme.mono(ctx, "bharat$ ", 13, Theme.SAFFRON);
        cmdBar.addView(prompt);

        input = new EditText(ctx);
        input.setHint("help");
        input.setHintTextColor(Theme.MUTED);
        input.setTextColor(Theme.TEXT);
        input.setTextSize(13);
        input.setSingleLine(true);
        input.setBackgroundColor(0x00000000);
        input.setImeOptions(EditorInfo.IME_ACTION_SEND);
        input.setOnEditorActionListener(new TextView.OnEditorActionListener() {
            @Override
            public boolean onEditorAction(TextView v, int actionId, KeyEvent event) {
                if (actionId == EditorInfo.IME_ACTION_SEND || actionId == EditorInfo.IME_ACTION_DONE) {
                    runInput();
                    return true;
                }
                return false;
            }
        });
        cmdBar.addView(input, new LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f));

        TextView run = Theme.button(ctx, "RUN", Theme.SAFFRON, 0xFF0A0E14, new OnClickListener() {
            @Override
            public void onClick(View v) { runInput(); }
        });
        cmdBar.addView(run);
        addView(cmdBar);

        println("Bharat-OS v" + BharatKernel.OS_VERSION + " (" + BharatKernel.OS_CODENAME + ")");
        println("Type 'help' for available sandbox commands.");
    }

    private void runInput() {
        String raw = input.getText().toString().trim();
        input.setText("");
        if (raw.isEmpty()) return;
        println("\nbharat$ " + raw);
        exec(raw);
        scroll.post(new Runnable() {
            @Override
            public void run() { scroll.fullScroll(View.FOCUS_DOWN); }
        });
    }

    private void exec(String line) {
        String[] parts = line.split("\\s+", 2);
        String cmd = parts[0].toLowerCase(Locale.US);
        String arg = parts.length > 1 ? parts[1] : "";

        switch (cmd) {
            case "help":
                println("Commands: help, uname, a53, audit, ps, ls, cat <path>,");
                println("          sha256 <text>, fw, net, free, date, log, lock, clear");
                break;
            case "uname":
                println("Bharat-OS " + BharatKernel.OS_VERSION + " " + BharatKernel.OS_CODENAME
                        + " " + kernel.profiler.primaryAbi + " (Android " + kernel.profiler.androidRelease + " Host)");
                break;
            case "a53":
                println("Device: " + kernel.profiler.manufacturer + " " + kernel.profiler.model);
                println("Codename: " + kernel.profiler.deviceCodename + " | SoC: " + kernel.profiler.socModel);
                println("CPU: " + kernel.profiler.cpuCores + " cores | ABI: " + kernel.profiler.primaryAbi);
                println("Display: " + kernel.profiler.widthPx + "x" + kernel.profiler.heightPx
                        + " @ " + Math.round(kernel.profiler.refreshRateHz) + "Hz");
                println("Keystore: " + kernel.vault.getBackingLabel());
                println("Samsung A53 match: " + kernel.profiler.isSamsungA53);
                break;
            case "audit":
                SecurityAuditor.Report r = SecurityAuditor.runAudit(ctx, kernel);
                println("Security Score: " + r.score + "/100 (Grade " + r.grade + ")");
                for (SecurityAuditor.CheckItem c : r.checks) {
                    println("  [" + (c.passed ? "PASS" : "WARN") + "] " + c.title);
                }
                break;
            case "ps":
                println("PID  STATE    ID        CAPABILITIES");
                for (BharatKernel.SandboxApp a : kernel.getApps()) {
                    println(String.format(Locale.US, "%-4d %-8s %-9s %d caps",
                            a.pid, a.running ? "RUN" : "SLEEP", a.id, a.capabilities.size()));
                }
                break;
            case "ls":
                List<VirtualFS.Entry> list = kernel.vfs.list(null);
                if (list.isEmpty()) println("(empty vault)");
                for (VirtualFS.Entry e : list) {
                    println(String.format(Locale.US, "%-6s %6dB  %s", e.category, e.cipherSize, e.path));
                }
                break;
            case "cat":
                if (arg.isEmpty()) { println("Usage: cat <path>"); break; }
                if (!kernel.hasCapability("terminal", BharatKernel.CAP_FS_READ)) {
                    println("Permission denied: CAP_FS_READ revoked");
                    break;
                }
                String txt = kernel.vfs.readText(arg);
                println(txt != null ? txt : "cat: not found: " + arg);
                break;
            case "sha256":
                if (arg.isEmpty()) { println("Usage: sha256 <text>"); break; }
                println(CryptoVault.sha256Hex(arg));
                break;
            case "fw":
                println("Network Kill-Switch: " + (!kernel.firewall.isNetworkEnabled() ? "ON (AIR-GAPPED)" : "OFF (FILTERED)"));
                println("Tracker Blocker: " + kernel.firewall.isBlockTrackers());
                println("HTTPS-Only: " + kernel.firewall.isEnforceHttps());
                println("Blocked: " + kernel.firewall.getBlockedCount() + " | Allowed: " + kernel.firewall.getAllowedCount());
                break;
            case "net":
                println(kernel.firewall.isNetworkEnabled()
                        ? "Filtered HTTPS enabled (" + kernel.firewall.getTotalRuleCount() + " block rules)."
                        : "Air-gapped: zero outbound network allowed.");
                break;
            case "free":
                println("RAM total=" + kernel.profiler.totalRamMb + "MB  avail=" + kernel.profiler.availRamMb + "MB");
                println("Vault plain=" + kernel.vfs.getTotalPlainBytes() + "B  cipher=" + kernel.vfs.getTotalCipherBytes() + "B");
                break;
            case "date":
                println(new SimpleDateFormat("EEE yyyy-MM-dd HH:mm:ss z", Locale.US).format(new Date()));
                break;
            case "log":
                List<BharatKernel.AuditEntry> entries = kernel.getAuditLog();
                for (int i = 0; i < Math.min(12, entries.size()); i++) {
                    BharatKernel.AuditEntry e = entries.get(i);
                    println(e.time + " [" + e.tag + "] " + e.message);
                }
                break;
            case "lock":
                onLock.run();
                break;
            case "clear":
                buf.setLength(0);
                output.setText("");
                break;
            default:
                println("bharatos-sh: unknown command '" + cmd + "'. Try 'help'.");
        }
    }

    private void println(String s) {
        if (buf.length() > 0) buf.append('\n');
        buf.append(s);
        output.setText(buf.toString());
    }
}
