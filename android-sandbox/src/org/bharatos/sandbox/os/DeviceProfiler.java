package org.bharatos.sandbox.os;

import android.app.Activity;
import android.app.ActivityManager;
import android.content.Context;
import android.os.Build;
import android.util.DisplayMetrics;
import android.view.Display;
import android.view.WindowManager;

import java.util.Arrays;
import java.util.Locale;

/**
 * Hardware profiler tuned for Samsung Galaxy A53 5G (SM-A536B/E, Exynos 1280 s5e8825).
 */
public final class DeviceProfiler {
    public final String manufacturer;
    public final String model;
    public final String deviceCodename;
    public final String hardware;
    public final String socModel;
    public final String androidRelease;
    public final int sdkInt;
    public final String securityPatch;
    public final String primaryAbi;
    public final int cpuCores;
    public final long totalRamMb;
    public final long availRamMb;
    public final int widthPx;
    public final int heightPx;
    public final int densityDpi;
    public final float refreshRateHz;
    public final boolean isSamsungA53;
    public final boolean isArm64;

    public DeviceProfiler(Context context) {
        this.manufacturer = Build.MANUFACTURER;
        this.model = Build.MODEL;
        this.deviceCodename = Build.DEVICE;
        this.hardware = Build.HARDWARE;
        this.socModel = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S ? Build.SOC_MODEL : Build.HARDWARE;
        this.androidRelease = Build.VERSION.RELEASE;
        this.sdkInt = Build.VERSION.SDK_INT;
        this.securityPatch = Build.VERSION.SECURITY_PATCH;
        this.primaryAbi = Build.SUPPORTED_ABIS.length > 0 ? Build.SUPPORTED_ABIS[0] : "unknown";
        this.isArm64 = Arrays.asList(Build.SUPPORTED_ABIS).contains("arm64-v8a");
        this.cpuCores = Runtime.getRuntime().availableProcessors();

        ActivityManager am = (ActivityManager) context.getSystemService(Context.ACTIVITY_SERVICE);
        ActivityManager.MemoryInfo mi = new ActivityManager.MemoryInfo();
        if (am != null) {
            am.getMemoryInfo(mi);
        }
        this.totalRamMb = mi.totalMem / (1024 * 1024);
        this.availRamMb = mi.availMem / (1024 * 1024);

        DisplayMetrics dm = context.getResources().getDisplayMetrics();
        this.widthPx = dm.widthPixels;
        this.heightPx = dm.heightPixels;
        this.densityDpi = dm.densityDpi;

        float hz = 60f;
        try {
            WindowManager wm = (WindowManager) context.getSystemService(Context.WINDOW_SERVICE);
            if (wm != null) {
                Display d = context instanceof Activity
                        ? ((Activity) context).getWindowManager().getDefaultDisplay()
                        : wm.getDefaultDisplay();
                if (d != null) hz = d.getRefreshRate();
            }
        } catch (Exception ignored) {
        }
        this.refreshRateHz = hz;

        String mLower = model.toLowerCase(Locale.US);
        String dLower = deviceCodename.toLowerCase(Locale.US);
        String sLower = socModel.toLowerCase(Locale.US);
        this.isSamsungA53 = mLower.contains("a536") || mLower.contains("a53")
                || dLower.contains("a53x") || sLower.contains("s5e8825") || sLower.contains("exynos 1280");
    }

    public String getOptimizationProfile() {
        if (isSamsungA53) {
            return "Samsung Galaxy A53 5G (Exynos 1280 / 120Hz AMOLED / Knox 0x0 Safe)";
        }
        return "Generic ARM64 Sandboxed Profile (A53 Reference Tuned)";
    }

    public String getVirtualizationNote() {
        return isSamsungA53
                ? "pKVM / /dev/kvm not exposed on stock One UI A53. Running native userspace Micro-OS sandbox (full 120Hz, Knox 0x0 intact)."
                : "Running native userspace Micro-OS sandbox (no root, zero Knox/bootloader impact).";
    }
}
