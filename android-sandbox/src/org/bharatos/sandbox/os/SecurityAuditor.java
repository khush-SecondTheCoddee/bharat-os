package org.bharatos.sandbox.os;

import android.app.KeyguardManager;
import android.content.Context;
import android.os.Build;
import android.os.Debug;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

/**
 * Live device and sandbox security posture auditor.
 */
public final class SecurityAuditor {
    public static final class CheckItem {
        public final String title;
        public final String detail;
        public final boolean passed;
        public final int weight;

        public CheckItem(String title, String detail, boolean passed, int weight) {
            this.title = title;
            this.detail = detail;
            this.passed = passed;
            this.weight = weight;
        }
    }

    public static final class Report {
        public final int score;
        public final String grade;
        public final List<CheckItem> checks;

        public Report(int score, String grade, List<CheckItem> checks) {
            this.score = score;
            this.grade = grade;
            this.checks = checks;
        }
    }

    public static Report runAudit(Context context, BharatKernel kernel) {
        List<CheckItem> checks = new ArrayList<>();

        boolean hwCrypto = kernel.vault.isHardwareBacked();
        checks.add(new CheckItem(
                "Hardware-Backed AES-256-GCM",
                "Vault key backend: " + kernel.vault.getBackingLabel(),
                hwCrypto,
                20
        ));

        boolean pinSet = kernel.hasPinConfigured();
        checks.add(new CheckItem(
                "OS PIN (PBKDF2-120k)",
                pinSet ? "6+ digit PIN hashed with 16-byte CSPRNG salt" : "No PIN configured yet",
                pinSet,
                15
        ));

        boolean flagSecure = kernel.isFlagSecureEnabled();
        checks.add(new CheckItem(
                "Screen-Capture Shield (FLAG_SECURE)",
                flagSecure ? "Screenshots & recents thumbnails blocked" : "Disabled — screen leakage possible",
                flagSecure,
                10
        ));

        boolean noRoot = !detectRootArtifacts();
        checks.add(new CheckItem(
                "Host Integrity (No Root Binaries)",
                noRoot ? "No su/Magisk artifacts detected" : "Potential root binaries found on host",
                noRoot,
                15
        ));

        boolean noDebugger = !Debug.isDebuggerConnected() && !Debug.waitingForDebugger();
        checks.add(new CheckItem(
                "Anti-Debugger Shield",
                noDebugger ? "No active debugger attached" : "Debugger detected!",
                noDebugger,
                10
        ));

        boolean releaseKeys = Build.TAGS == null || !Build.TAGS.contains("test-keys");
        checks.add(new CheckItem(
                "Verified Release Build Tags",
                releaseKeys ? "Build tags: " + Build.TAGS : "Host OS uses test-keys (custom/unlocked)",
                releaseKeys,
                5
        ));

        KeyguardManager km = (KeyguardManager) context.getSystemService(Context.KEYGUARD_SERVICE);
        boolean hostLock = km != null && km.isDeviceSecure();
        checks.add(new CheckItem(
                "Host Device Lock Screen",
                hostLock ? "Android lock screen/biometric active" : "Host device has no lock screen!",
                hostLock,
                10
        ));

        boolean fwStrict = kernel.firewall.isEnforceHttps() && kernel.firewall.isBlockTrackers();
        checks.add(new CheckItem(
                "Firewall & Tracker Blocker",
                fwStrict ? "HTTPS-only + " + kernel.firewall.getTotalRuleCount() + " tracker rules active" : "Strict filtering relaxed",
                fwStrict,
                10
        ));

        boolean netKill = !kernel.firewall.isNetworkEnabled();
        checks.add(new CheckItem(
                "Zero-Permission Offline Stance",
                netKill ? "Browser network kill-switch ON (air-gapped)" : "Browser HTTPS network allowed (filtered)",
                true,
                5
        ));

        int total = 0;
        int earned = 0;
        for (CheckItem c : checks) {
            total += c.weight;
            if (c.passed) earned += c.weight;
        }
        int score = total == 0 ? 0 : Math.round((earned * 100f) / total);
        String grade = score >= 95 ? "A+" : score >= 85 ? "A" : score >= 70 ? "B" : score >= 55 ? "C" : "D";
        return new Report(score, grade, checks);
    }

    private static boolean detectRootArtifacts() {
        String[] paths = {
                "/system/bin/su",
                "/system/xbin/su",
                "/sbin/su",
                "/system/app/Superuser.apk",
                "/data/local/su",
                "/data/local/bin/su",
                "/system/xbin/daemonsu"
        };
        for (String p : paths) {
            if (new File(p).exists()) return true;
        }
        return false;
    }
}
