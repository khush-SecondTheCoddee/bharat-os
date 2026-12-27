package org.bharatos.sandbox.os;

import android.content.Context;
import android.content.SharedPreferences;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Date;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * In-process Bharat-OS Micro-Kernel Broker.
 * Manages sandboxed app processes, capability enforcement, audit log ring buffer,
 * authentication (PBKDF2 PIN + Duress PIN + brute-force backoff), and global security flags.
 */
public final class BharatKernel {
    public static final String OS_NAME = "Bharat-OS";
    public static final String OS_VERSION = "6.0.0";
    public static final String OS_CODENAME = "Indra-Immersive";
    public static final String PREFS_NAME = "bharatos_kernel_prefs";

    public static final String CAP_FS_READ = "CAP_FS_READ";
    public static final String CAP_FS_WRITE = "CAP_FS_WRITE";
    public static final String CAP_NET_BROWSER = "CAP_NET_BROWSER";
    public static final String CAP_CRYPTO_SIGN = "CAP_CRYPTO_SIGN";
    public static final String CAP_AUDIT_READ = "CAP_AUDIT_READ";
    public static final String CAP_SYSTEM_ADMIN = "CAP_SYSTEM_ADMIN";

    public static final class SandboxApp {
        public final String id;
        public final String name;
        public final String badge;
        public final String description;
        public final int accentColor;
        public final int pid;
        public boolean running;
        public final Set<String> capabilities;

        public SandboxApp(String id, String name, String badge, String description,
                          int accentColor, int pid, boolean running, String... caps) {
            this.id = id;
            this.name = name;
            this.badge = badge;
            this.description = description;
            this.accentColor = accentColor;
            this.pid = pid;
            this.running = running;
            this.capabilities = new HashSet<>(Arrays.asList(caps));
        }
    }

    public static final class AuditEntry {
        public final String time;
        public final String tag;
        public final String message;
        public AuditEntry(String time, String tag, String message) {
            this.time = time;
            this.tag = tag;
            this.message = message;
        }
    }

    private static BharatKernel instance;

    public static synchronized BharatKernel get(Context context) {
        if (instance == null) {
            instance = new BharatKernel(context.getApplicationContext());
        }
        return instance;
    }

    private SharedPreferences prefs;
    public CryptoVault vault;
    public VirtualFS vfs;
    public FirewallEngine firewall;
    public DeviceProfiler profiler;
    public ImageManager images;
    public ApkManager apks;
    public OtaManager ota;

    private final List<SandboxApp> apps = new ArrayList<>();
    private final Map<String, Boolean> revokedCaps = new HashMap<>();
    private final LinkedList<AuditEntry> auditLog = new LinkedList<>();
    private final SimpleDateFormat fmt = new SimpleDateFormat("HH:mm:ss", Locale.US);
    private final long bootTimestampMs;
    private boolean unlocked = false;

    private BharatKernel(Context context) {
        this.bootTimestampMs = System.currentTimeMillis();
        initSubsystems(context);
        initApps();
        log("KERNEL", "Bharat-OS " + OS_VERSION + " (" + OS_CODENAME + ") booted on " + profiler.model);
        log("CRYPTO", "Keystore backend: " + vault.getBackingLabel());
    }

    private void initSubsystems(Context context) {
        this.prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        this.vault = new CryptoVault(context);
        this.vfs = new VirtualFS(context, vault);
        this.firewall = new FirewallEngine(prefs);
        this.profiler = new DeviceProfiler(context);
        this.images = new ImageManager(context);
        this.apks = new ApkManager(context);
        this.ota = new OtaManager(context);
        // Load persisted revoked capabilities
        Set<String> revoked = prefs.getStringSet("revoked_caps", null);
        revokedCaps.clear();
        if (revoked != null) {
            for (String k : revoked) revokedCaps.put(k, true);
        }
    }

    void reinitializeAfterWipe(Context context) {
        initSubsystems(context);
        this.unlocked = false;
        auditLog.clear();
        log("PANIC", "Cryptographic shred completed. New Keystore key generated.");
    }

    private void initApps() {
        apps.clear();
        apps.add(new SandboxApp("apks", "Packages", "PK", "Install APKs inside /data/app/ & audit",
                0xFFFF9933, 100, true, CAP_AUDIT_READ));
        apps.add(new SandboxApp("ota", "Updates", "OT", "Update OS & APK from GitHub HTTPS",
                0xFF1ED68E, 111, true, CAP_AUDIT_READ, CAP_SYSTEM_ADMIN));
        apps.add(new SandboxApp("image", "Linux OS", "LX", "Inspect & run uploaded .img / .zip OS",
                0xFF22D3EE, 110, true, CAP_FS_READ, CAP_FS_WRITE, CAP_AUDIT_READ));
        apps.add(new SandboxApp("monitor", "Monitor", "MN", "Live RAM, storage, battery & thermal stats",
                0xFFFB7185, 112, true, CAP_AUDIT_READ));
        apps.add(new SandboxApp("vault", "Vault", "VF", "AES-256-GCM encrypted file manager",
                0xFF10B981, 101, true, CAP_FS_READ, CAP_FS_WRITE, CAP_CRYPTO_SIGN));
        apps.add(new SandboxApp("notes", "Notes", "SN", "Private encrypted notebook",
                0xFFFBBF24, 102, false, CAP_FS_READ, CAP_FS_WRITE));
        apps.add(new SandboxApp("browser", "Browser", "PB", "Isolated HTTPS WebView with tracker blocker",
                0xFF5D8BFF, 103, false, CAP_NET_BROWSER));
        apps.add(new SandboxApp("firewall", "Firewall", "FW", "Zero-telemetry filter & kill-switch",
                0xFFFF4D67, 104, true, CAP_AUDIT_READ, CAP_SYSTEM_ADMIN));
        apps.add(new SandboxApp("security", "Security", "SC", "Live A53 auditor & panic wipe",
                0xFF13C2C2, 105, true, CAP_AUDIT_READ, CAP_CRYPTO_SIGN, CAP_SYSTEM_ADMIN));
        apps.add(new SandboxApp("terminal", "Shell", "SH", "Bharat-OS interactive micro-shell",
                0xFFA78BFA, 106, false, CAP_FS_READ, CAP_FS_WRITE, CAP_AUDIT_READ, CAP_CRYPTO_SIGN));
        apps.add(new SandboxApp("sandbox", "Sandbox", "SM", "Process & capability isolation broker",
                0xFFEAB308, 107, false, CAP_AUDIT_READ, CAP_SYSTEM_ADMIN));
        apps.add(new SandboxApp("settings", "Settings", "ST", "PIN, duress, FLAG_SECURE, theme",
                0xFF38BDF8, 109, false, CAP_SYSTEM_ADMIN, CAP_AUDIT_READ));
    }

    public List<SandboxApp> getApps() {
        return Collections.unmodifiableList(apps);
    }

    public SandboxApp getApp(String id) {
        for (SandboxApp a : apps) {
            if (a.id.equals(id)) return a;
        }
        return null;
    }

    public boolean hasCapability(String appId, String cap) {
        SandboxApp app = getApp(appId);
        if (app == null || !app.capabilities.contains(cap)) return false;
        return !Boolean.TRUE.equals(revokedCaps.get(appId + ":" + cap));
    }

    public void setCapabilityEnabled(String appId, String cap, boolean enabled) {
        String key = appId + ":" + cap;
        if (enabled) {
            revokedCaps.remove(key);
        } else {
            revokedCaps.put(key, true);
        }
        prefs.edit().putStringSet("revoked_caps", new HashSet<>(revokedCaps.keySet())).apply();
        log("CAP", appId + " -> " + cap + " = " + (enabled ? "GRANTED" : "REVOKED"));
    }

    public void markRunning(String appId, boolean running) {
        SandboxApp app = getApp(appId);
        if (app != null) {
            app.running = running;
            log("PROC", "pid=" + app.pid + " (" + app.id + ") " + (running ? "STARTED" : "STOPPED"));
        }
    }

    public synchronized void log(String tag, String message) {
        auditLog.addFirst(new AuditEntry(fmt.format(new Date()), tag, message));
        while (auditLog.size() > 80) auditLog.removeLast();
    }

    public synchronized List<AuditEntry> getAuditLog() {
        return new ArrayList<>(auditLog);
    }

    public long getUptimeSeconds() {
        return Math.max(0, (System.currentTimeMillis() - bootTimestampMs) / 1000L);
    }

    // --- Authentication ---
    public boolean hasPinConfigured() {
        return prefs.contains("os_pin_record");
    }

    public void setPin(String pin) {
        String record = vault.derivePinRecord(pin);
        prefs.edit()
                .putString("os_pin_record", record)
                .putInt("pin_failed_attempts", 0)
                .putLong("pin_lockout_until", 0L)
                .apply();
        vfs.seedDefaultsIfEmpty();
        log("AUTH", "OS PIN configured with PBKDF2-HMAC-SHA256 (120k iters)");
    }

    public boolean hasDuressPin() {
        return prefs.contains("duress_pin_record");
    }

    public void setDuressPin(String pin) {
        if (pin == null || pin.isEmpty()) {
            prefs.edit().remove("duress_pin_record").apply();
            log("AUTH", "Duress PIN cleared");
            return;
        }
        prefs.edit().putString("duress_pin_record", vault.derivePinRecord(pin)).apply();
        log("AUTH", "Duress panic-wipe PIN armed");
    }

    public long getLockoutRemainingSeconds() {
        long until = prefs.getLong("pin_lockout_until", 0L);
        long rem = until - System.currentTimeMillis();
        return rem > 0 ? (rem + 999) / 1000 : 0;
    }

    public int getFailedAttempts() {
        return prefs.getInt("pin_failed_attempts", 0);
    }

    public int getAutoWipeThreshold() {
        return prefs.getInt("auto_wipe_threshold", 10);
    }

    public void setAutoWipeThreshold(int threshold) {
        prefs.edit().putInt("auto_wipe_threshold", Math.max(0, threshold)).apply();
    }

    /**
     * @return "OK", "DURESS", "LOCKED", "WIPE", or "FAIL"
     */
    public String verifyPin(Context context, String candidate) {
        if (getLockoutRemainingSeconds() > 0) return "LOCKED";
        if (hasDuressPin() && vault.verifyPinRecord(candidate, prefs.getString("duress_pin_record", null))) {
            log("PANIC", "Duress PIN triggered — shredding vault!");
            PanicWipeManager.executeCryptographicShred(context, this);
            return "DURESS";
        }
        String record = prefs.getString("os_pin_record", null);
        if (vault.verifyPinRecord(candidate, record)) {
            prefs.edit().putInt("pin_failed_attempts", 0).putLong("pin_lockout_until", 0L).apply();
            unlocked = true;
            log("AUTH", "Session unlocked");
            return "OK";
        }
        int fails = getFailedAttempts() + 1;
        prefs.edit().putInt("pin_failed_attempts", fails).apply();
        log("AUTH", "Failed unlock attempt #" + fails);

        int max = getAutoWipeThreshold();
        if (max > 0 && fails >= max) {
            PanicWipeManager.executeCryptographicShred(context, this);
            return "WIPE";
        }
        if (fails >= 3) {
            long delayMs = Math.min(300_000L, (long) Math.pow(2, fails - 3) * 15_000L);
            prefs.edit().putLong("pin_lockout_until", System.currentTimeMillis() + delayMs).apply();
        }
        return "FAIL";
    }

    public boolean isUnlocked() { return unlocked; }
    public void lock() {
        unlocked = false;
        log("AUTH", "Session locked");
    }

    public boolean isFlagSecureEnabled() {
        return prefs.getBoolean("flag_secure_enabled", true);
    }

    public void setFlagSecureEnabled(boolean enabled) {
        prefs.edit().putBoolean("flag_secure_enabled", enabled).apply();
        log("SEC", "FLAG_SECURE set to " + enabled);
    }

    public boolean isAutoLockOnPause() {
        return prefs.getBoolean("auto_lock_on_pause", true);
    }

    public void setAutoLockOnPause(boolean enabled) {
        prefs.edit().putBoolean("auto_lock_on_pause", enabled).apply();
    }
}
