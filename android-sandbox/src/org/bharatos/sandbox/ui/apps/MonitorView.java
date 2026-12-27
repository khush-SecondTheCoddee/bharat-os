package org.bharatos.sandbox.ui.apps;

import android.app.ActivityManager;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.BatteryManager;
import android.os.Environment;
import android.os.StatFs;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;

import org.bharatos.sandbox.os.BharatKernel;
import org.bharatos.sandbox.ui.Theme;

import java.util.Locale;

/**
 * Real hardware & OS telemetry monitor (RAM, UFS storage, battery temp/voltage, CPU, rootfs).
 */
public final class MonitorView extends LinearLayout {
    public MonitorView(Context ctx, BharatKernel kernel, Runnable onBack) {
        super(ctx);
        setOrientation(VERTICAL);
        setBackground(Theme.wallpaperDrawable());

        addView(Theme.appHeader(ctx, "System Monitor",
                kernel.profiler.model + "  •  Live Telemetry", onBack));

        ScrollView scroll = new ScrollView(ctx);
        LinearLayout body = new LinearLayout(ctx);
        body.setOrientation(VERTICAL);
        int m = Theme.dp(ctx, 14);
        body.setPadding(m, m, m, Theme.dp(ctx, 28));

        // RAM card
        ActivityManager am = (ActivityManager) ctx.getSystemService(Context.ACTIVITY_SERVICE);
        ActivityManager.MemoryInfo mi = new ActivityManager.MemoryInfo();
        if (am != null) am.getMemoryInfo(mi);
        long totalRamMb = Math.max(1, mi.totalMem / (1024 * 1024));
        long availRamMb = mi.availMem / (1024 * 1024);
        long usedRamMb = Math.max(0, totalRamMb - availRamMb);
        int ramPct = (int) Math.min(100, (usedRamMb * 100L) / totalRamMb);
        body.addView(meterCard(ctx, "Memory (LPDDR4X RAM)",
                usedRamMb + " / " + totalRamMb + " MB used (" + ramPct + "%)",
                availRamMb + " MB free  •  lowMemory=" + mi.lowMemory,
                ramPct, ramPct > 85 ? Theme.DANGER : Theme.CYAN), lp(ctx, 12));

        // Storage card
        StatFs sf = new StatFs(Environment.getDataDirectory().getPath());
        long totalGb = Math.max(1, sf.getTotalBytes() / (1024L * 1024L * 1024L));
        long availGb = sf.getAvailableBytes() / (1024L * 1024L * 1024L);
        long usedGb = Math.max(0, totalGb - availGb);
        int diskPct = (int) Math.min(100, (usedGb * 100L) / totalGb);
        body.addView(meterCard(ctx, "Internal Storage (UFS)",
                usedGb + " / " + totalGb + " GB used (" + diskPct + "%)",
                availGb + " GB available for OS images & APKs",
                diskPct, diskPct > 90 ? Theme.DANGER : Theme.EMERALD), lp(ctx, 12));

        // Battery card
        Intent bat = ctx.registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
        int pct = 100;
        float tempC = 0f;
        int voltMv = 0;
        String charging = "Discharging";
        if (bat != null) {
            int lvl = bat.getIntExtra(BatteryManager.EXTRA_LEVEL, -1);
            int scl = bat.getIntExtra(BatteryManager.EXTRA_SCALE, -1);
            if (lvl >= 0 && scl > 0) pct = Math.round((lvl * 100f) / scl);
            tempC = bat.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0) / 10f;
            voltMv = bat.getIntExtra(BatteryManager.EXTRA_VOLTAGE, 0);
            int st = bat.getIntExtra(BatteryManager.EXTRA_STATUS, -1);
            if (st == BatteryManager.BATTERY_STATUS_CHARGING) charging = "Charging";
            else if (st == BatteryManager.BATTERY_STATUS_FULL) charging = "Full";
        }
        body.addView(meterCard(ctx, "Battery & Thermals",
                pct + "%  •  " + charging,
                String.format(Locale.US, "Temp: %.1f°C   Voltage: %d mV", tempC, voltMv),
                pct, pct <= 20 ? Theme.DANGER : Theme.SAFFRON), lp(ctx, 12));

        // Hardware & Mounted OS summary
        LinearLayout hw = Theme.card(ctx);
        hw.addView(Theme.label(ctx, "Hardware & OS Image", 14, Theme.TEXT, true));
        String info = "SoC / ABI  : " + kernel.profiler.socModel + " (" + kernel.profiler.primaryAbi + ")\n"
                + "CPU Cores  : " + kernel.profiler.cpuCores + "\n"
                + "Display    : " + kernel.profiler.widthPx + "×" + kernel.profiler.heightPx
                + " @ " + Math.round(kernel.profiler.refreshRateHz) + " Hz\n"
                + "Keystore   : " + kernel.vault.getBackingLabel() + "\n"
                + "OS Image   : " + kernel.images.getLoadedOsPrettyName() + "\n"
                + "EXT4 Magic : " + kernel.images.getLoadedMagic() + " (" + kernel.images.getLoadedLabel() + ")\n"
                + "RootFS     : " + (kernel.images.hasRootfsExtracted() ? "mounted" : "metadata-only") + "\n"
                + "OS APKs    : " + kernel.apks.listRecords().size() + " in /data/app/\n"
                + "Uptime     : " + kernel.getUptimeSeconds() + " s";
        TextView tv = Theme.mono(ctx, info, 11, Theme.MUTED);
        LayoutParams tvLp = new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
        tvLp.topMargin = Theme.dp(ctx, 8);
        hw.addView(tv, tvLp);
        body.addView(hw, lp(ctx, 12));

        scroll.addView(body);
        addView(scroll, new LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f));
    }

    private LinearLayout meterCard(Context ctx, String title, String headline, String sub, int pct, int color) {
        LinearLayout c = Theme.card(ctx);
        c.addView(Theme.label(ctx, title, 12.5f, Theme.MUTED, true));
        TextView h = Theme.label(ctx, headline, 17, Theme.TEXT, true);
        LayoutParams hLp = new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
        hLp.topMargin = Theme.dp(ctx, 4);
        c.addView(h, hLp);
        ProgressBar pb = new ProgressBar(ctx, null, android.R.attr.progressBarStyleHorizontal);
        pb.setMax(100);
        pb.setProgress(pct);
        LayoutParams pLp = new LayoutParams(LayoutParams.MATCH_PARENT, Theme.dp(ctx, 8));
        pLp.topMargin = Theme.dp(ctx, 10);
        pLp.bottomMargin = Theme.dp(ctx, 6);
        c.addView(pb, pLp);
        c.addView(Theme.mono(ctx, sub, 10.5f, color));
        return c;
    }

    private LayoutParams lp(Context ctx, int bottomDp) {
        LayoutParams p = new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
        p.bottomMargin = Theme.dp(ctx, bottomDp);
        return p;
    }
}
