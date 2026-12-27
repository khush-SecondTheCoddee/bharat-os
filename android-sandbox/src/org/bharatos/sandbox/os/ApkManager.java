package org.bharatos.sandbox.os;

import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/**
 * Bharat-OS In-OS APK Manager & Security Auditor.
 * - Installs imported APKs directly into Bharat-OS rootfs at /data/app/<package>/
 *   (base.apk, package.json, plus optional extracted assets/ for HTML5 hybrid APKs).
 * - Syncs package registry into /etc/bharat-os/packages.json inside the mounted OS image.
 * - Audits manifest permissions, ARM64 ABI compatibility, signing presence, and SHA-256.
 * - Note: Native Dalvik/DEX execution on stock One UI (Knox 0x0) hands off to Android ART
 *   via ApkFileProvider -> One UI Package Installer.
 */
public final class ApkManager {
    public static final class ApkRecord {
        public final String id;
        public final String stagedFileName;
        public final String osInstallPath;
        public final String packageName;
        public final String label;
        public final String versionName;
        public final long versionCode;
        public final int minSdk;
        public final int targetSdk;
        public final long sizeBytes;
        public final String sha256;
        public final boolean arm64Ready;
        public final boolean hasDex;
        public final boolean hasWebEntry;
        public final boolean signedMetaInf;
        public final int riskScore;
        public final String riskLevel;
        public final List<String> permissions;
        public final List<String> highRiskPermissions;
        public final long importedAt;

        public ApkRecord(String id, String stagedFileName, String osInstallPath, String packageName,
                         String label, String versionName, long versionCode, int minSdk, int targetSdk,
                         long sizeBytes, String sha256, boolean arm64Ready, boolean hasDex,
                         boolean hasWebEntry, boolean signedMetaInf, int riskScore, String riskLevel,
                         List<String> permissions, List<String> highRiskPermissions, long importedAt) {
            this.id = id;
            this.stagedFileName = stagedFileName;
            this.osInstallPath = osInstallPath;
            this.packageName = packageName;
            this.label = label;
            this.versionName = versionName;
            this.versionCode = versionCode;
            this.minSdk = minSdk;
            this.targetSdk = targetSdk;
            this.sizeBytes = sizeBytes;
            this.sha256 = sha256;
            this.arm64Ready = arm64Ready;
            this.hasDex = hasDex;
            this.hasWebEntry = hasWebEntry;
            this.signedMetaInf = signedMetaInf;
            this.riskScore = riskScore;
            this.riskLevel = riskLevel;
            this.permissions = permissions;
            this.highRiskPermissions = highRiskPermissions;
            this.importedAt = importedAt;
        }
    }

    private static final String PREFS = "bharatos_apk_store";
    private static final Set<String> DANGEROUS_PERMS = new HashSet<>(Arrays.asList(
            "android.permission.READ_SMS",
            "android.permission.RECEIVE_SMS",
            "android.permission.SEND_SMS",
            "android.permission.READ_CONTACTS",
            "android.permission.WRITE_CONTACTS",
            "android.permission.READ_CALL_LOG",
            "android.permission.CALL_PHONE",
            "android.permission.RECORD_AUDIO",
            "android.permission.CAMERA",
            "android.permission.ACCESS_FINE_LOCATION",
            "android.permission.ACCESS_BACKGROUND_LOCATION",
            "android.permission.READ_EXTERNAL_STORAGE",
            "android.permission.WRITE_EXTERNAL_STORAGE",
            "android.permission.MANAGE_EXTERNAL_STORAGE",
            "android.permission.QUERY_ALL_PACKAGES",
            "android.permission.BIND_ACCESSIBILITY_SERVICE",
            "android.permission.SYSTEM_ALERT_WINDOW",
            "android.permission.REQUEST_INSTALL_PACKAGES"
    ));

    private final Context ctx;
    private final SharedPreferences prefs;
    private final File apkDir;
    private final File rootfsDir;

    public ApkManager(Context context) {
        this.ctx = context.getApplicationContext();
        this.prefs = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        this.apkDir = new File(ctx.getNoBackupFilesDir(), "bharatos_apks");
        this.rootfsDir = new File(ctx.getNoBackupFilesDir(), "bharatos_rootfs");
        if (!apkDir.exists()) apkDir.mkdirs();
    }

    public synchronized ApkRecord importAndAuditApk(Uri uri, String displayName) throws Exception {
        if (!apkDir.exists() && !apkDir.mkdirs()) {
            throw new IllegalStateException("Cannot create APK staging dir");
        }
        String safeBase = (displayName == null ? "app.apk" : new File(displayName).getName())
                .replaceAll("[^a-zA-Z0-9._-]", "_");
        if (!safeBase.toLowerCase(Locale.US).endsWith(".apk")) safeBase += ".apk";
        String id = "apk_" + System.currentTimeMillis();
        String stagedName = id + "_" + safeBase;
        File dst = new File(apkDir, stagedName);

        String sha;
        try (InputStream in = ctx.getContentResolver().openInputStream(uri)) {
            if (in == null) throw new IllegalArgumentException("Could not open selected APK URI");
            sha = copyAndHash(in, dst);
        }
        return installStagedApkIntoOs(id, stagedName, safeBase, dst, sha);
    }

    public synchronized ApkRecord installStagedApkIntoOs(String id, String stagedName,
                                                         String safeBase, File dst, String sha) throws Exception {
        boolean hasDex = false;
        boolean hasAnyNativeLib = false;
        boolean hasArm64 = false;
        boolean hasManifest = false;
        boolean hasMetaSig = false;
        boolean hasWebEntry = false;

        try (ZipInputStream zis = new ZipInputStream(new FileInputStream(dst))) {
            ZipEntry e;
            while ((e = zis.getNextEntry()) != null) {
                String n = e.getName();
                if ("AndroidManifest.xml".equals(n)) hasManifest = true;
                if (n.endsWith(".dex")) hasDex = true;
                if ("assets/index.html".equals(n) || "assets/www/index.html".equals(n)) hasWebEntry = true;
                if (n.startsWith("lib/") && n.endsWith(".so")) {
                    hasAnyNativeLib = true;
                    if (n.startsWith("lib/arm64-v8a/")) hasArm64 = true;
                }
                if (n.startsWith("META-INF/") && (n.endsWith(".RSA") || n.endsWith(".DSA") || n.endsWith(".EC"))) {
                    hasMetaSig = true;
                }
                zis.closeEntry();
            }
        }
        if (!hasManifest) {
            dst.delete();
            throw new IllegalArgumentException("Not a valid Android APK (missing AndroidManifest.xml)");
        }

        boolean arm64Ready = !hasAnyNativeLib || hasArm64;

        PackageManager pm = ctx.getPackageManager();
        PackageInfo pi = pm.getPackageArchiveInfo(dst.getAbsolutePath(), PackageManager.GET_PERMISSIONS);

        String pkg = safeBase.replace(".apk", "").toLowerCase(Locale.US);
        if (!pkg.contains(".")) pkg = "local.bharat." + pkg.replaceAll("[^a-z0-9_]", "_");
        String label = safeBase.replace(".apk", "");
        String verName = "?";
        long verCode = 0;
        int minSdk = 0;
        int targetSdk = 0;
        List<String> perms = new ArrayList<>();
        List<String> highRisk = new ArrayList<>();

        if (pi != null) {
            pkg = pi.packageName != null ? pi.packageName : pkg;
            verName = pi.versionName != null ? pi.versionName : "?";
            verCode = Build.VERSION.SDK_INT >= Build.VERSION_CODES.P
                    ? pi.getLongVersionCode() : pi.versionCode;
            if (pi.applicationInfo != null) {
                pi.applicationInfo.sourceDir = dst.getAbsolutePath();
                pi.applicationInfo.publicSourceDir = dst.getAbsolutePath();
                CharSequence lbl = pm.getApplicationLabel(pi.applicationInfo);
                if (lbl != null && lbl.length() > 0) label = lbl.toString();
                targetSdk = pi.applicationInfo.targetSdkVersion;
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                    minSdk = pi.applicationInfo.minSdkVersion;
                }
            }
            if (pi.requestedPermissions != null) {
                for (String p : pi.requestedPermissions) {
                    perms.add(p);
                    if (DANGEROUS_PERMS.contains(p)) highRisk.add(p);
                }
            }
        }

        int risk = Math.min(100, highRisk.size() * 14);
        if (!hasMetaSig) risk = Math.min(100, risk + 15);
        if (targetSdk > 0 && targetSdk < 29) risk = Math.min(100, risk + 18);
        if (!arm64Ready) risk = Math.min(100, risk + 10);
        String riskLevel = risk >= 65 ? "CRITICAL" : risk >= 40 ? "HIGH" : risk >= 18 ? "MEDIUM" : "LOW";

        // ACTUALLY install inside Bharat-OS rootfs under /data/app/<pkg>/
        String safePkgDirName = pkg.replaceAll("[^a-zA-Z0-9._-]", "_");
        String osInstallPath = "/data/app/" + safePkgDirName;
        File pkgDir = new File(rootfsDir, "data/app/" + safePkgDirName);
        if (!pkgDir.exists()) pkgDir.mkdirs();

        // Copy base.apk into /data/app/<pkg>/base.apk
        File baseApk = new File(pkgDir, "base.apk");
        try (FileInputStream fis = new FileInputStream(dst)) {
            copyAndHash(fis, baseApk);
        }

        // If hybrid HTML5 assets exist, safely extract assets/ into /data/app/<pkg>/web_assets/
        if (hasWebEntry) {
            extractWebAssetsSafely(dst, new File(pkgDir, "web_assets"));
        }

        ApkRecord rec = new ApkRecord(id, stagedName, osInstallPath, pkg, label, verName, verCode,
                minSdk, targetSdk, dst.length(), sha, arm64Ready, hasDex, hasWebEntry, hasMetaSig,
                risk, riskLevel, perms, highRisk, System.currentTimeMillis());

        // Write /data/app/<pkg>/package.json
        writeText(new File(pkgDir, "package.json"), toJson(rec).toString(2) + "\n");
        saveRecord(rec);
        syncOsPackageRegistry();
        return rec;
    }

    public File getWebEntryFile(ApkRecord rec) {
        if (rec == null || !rec.hasWebEntry) return null;
        File dir = new File(rootfsDir, rec.osInstallPath.replaceFirst("^/+", "") + "/web_assets");
        File a = new File(dir, "index.html");
        if (a.exists()) return a;
        File b = new File(dir, "www/index.html");
        return b.exists() ? b : null;
    }

    public File getApkDir() { return apkDir; }

    public boolean isInstalledOnHost(String packageName) {
        if (packageName == null || packageName.isEmpty() || packageName.startsWith("local.bharat.")) {
            return false;
        }
        return ctx.getPackageManager().getLaunchIntentForPackage(packageName) != null;
    }

    public Intent buildInstallIntent(ApkRecord rec) {
        return buildInstallIntentForFileName(rec.stagedFileName);
    }

    public Intent buildInstallIntentForFileName(String fileName) {
        Uri contentUri = ApkFileProvider.uriForFileName(fileName);
        Intent intent = new Intent(Intent.ACTION_VIEW);
        intent.setDataAndType(contentUri, "application/vnd.android.package-archive");
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_ACTIVITY_NEW_TASK);
        return intent;
    }

    public Intent buildLaunchIntent(String packageName) {
        Intent i = ctx.getPackageManager().getLaunchIntentForPackage(packageName);
        if (i != null) i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        return i;
    }

    public synchronized List<ApkRecord> listRecords() {
        List<ApkRecord> out = new ArrayList<>();
        try {
            JSONArray arr = new JSONArray(prefs.getString("records", "[]"));
            for (int i = 0; i < arr.length(); i++) {
                out.add(fromJson(arr.getJSONObject(i)));
            }
        } catch (Exception ignored) {
        }
        return out;
    }

    public synchronized void removeRecord(String id) {
        List<ApkRecord> list = listRecords();
        JSONArray out = new JSONArray();
        for (ApkRecord r : list) {
            if (r.id.equals(id)) {
                File f = new File(apkDir, r.stagedFileName);
                if (f.exists()) f.delete();
                if (r.osInstallPath != null && r.osInstallPath.startsWith("/data/app/")) {
                    deleteRecursive(new File(rootfsDir, r.osInstallPath.substring(1)));
                }
            } else {
                out.put(toJson(r));
            }
        }
        prefs.edit().putString("records", out.toString()).apply();
        syncOsPackageRegistry();
    }

    public synchronized void syncOsPackageRegistry() {
        try {
            File etcDir = new File(rootfsDir, "etc/bharat-os");
            if (!etcDir.exists()) etcDir.mkdirs();
            JSONArray arr = new JSONArray();
            for (ApkRecord r : listRecords()) {
                JSONObject o = new JSONObject();
                o.put("package", r.packageName);
                o.put("label", r.label);
                o.put("version", r.versionName);
                o.put("path", r.osInstallPath);
                o.put("risk", r.riskLevel);
                o.put("sha256", r.sha256);
                o.put("host_installed", isInstalledOnHost(r.packageName));
                arr.put(o);
            }
            writeText(new File(etcDir, "packages.json"), arr.toString(2) + "\n");
        } catch (Exception ignored) {
        }
    }

    private void saveRecord(ApkRecord rec) {
        List<ApkRecord> list = listRecords();
        JSONArray out = new JSONArray();
        out.put(toJson(rec));
        for (ApkRecord r : list) {
            if (!r.packageName.equals(rec.packageName)) out.put(toJson(r));
        }
        prefs.edit().putString("records", out.toString()).apply();
    }

    private JSONObject toJson(ApkRecord r) {
        JSONObject o = new JSONObject();
        try {
            o.put("id", r.id);
            o.put("staged", r.stagedFileName);
            o.put("osPath", r.osInstallPath);
            o.put("pkg", r.packageName);
            o.put("label", r.label);
            o.put("verName", r.versionName);
            o.put("verCode", r.versionCode);
            o.put("minSdk", r.minSdk);
            o.put("targetSdk", r.targetSdk);
            o.put("size", r.sizeBytes);
            o.put("sha", r.sha256);
            o.put("arm64", r.arm64Ready);
            o.put("dex", r.hasDex);
            o.put("web", r.hasWebEntry);
            o.put("sig", r.signedMetaInf);
            o.put("risk", r.riskScore);
            o.put("riskLvl", r.riskLevel);
            o.put("at", r.importedAt);
            o.put("perms", new JSONArray(r.permissions));
            o.put("highRisk", new JSONArray(r.highRiskPermissions));
        } catch (Exception ignored) {
        }
        return o;
    }

    private ApkRecord fromJson(JSONObject o) throws Exception {
        List<String> perms = new ArrayList<>();
        JSONArray pa = o.optJSONArray("perms");
        if (pa != null) for (int i = 0; i < pa.length(); i++) perms.add(pa.getString(i));
        List<String> hr = new ArrayList<>();
        JSONArray ha = o.optJSONArray("highRisk");
        if (ha != null) for (int i = 0; i < ha.length(); i++) hr.add(ha.getString(i));
        String pkg = o.getString("pkg");
        return new ApkRecord(
                o.getString("id"), o.getString("staged"),
                o.optString("osPath", "/data/app/" + pkg),
                pkg, o.getString("label"),
                o.optString("verName", "?"), o.optLong("verCode", 0), o.optInt("minSdk", 0),
                o.optInt("targetSdk", 0), o.optLong("size", 0), o.optString("sha", ""),
                o.optBoolean("arm64", true), o.optBoolean("dex", true), o.optBoolean("web", false),
                o.optBoolean("sig", false), o.optInt("risk", 0), o.optString("riskLvl", "LOW"),
                perms, hr, o.optLong("at", 0)
        );
    }

    private static void extractWebAssetsSafely(File apkFile, File dstDir) {
        try {
            if (!dstDir.exists()) dstDir.mkdirs();
            String base = dstDir.getCanonicalPath() + File.separator;
            try (ZipInputStream zis = new ZipInputStream(new FileInputStream(apkFile))) {
                ZipEntry e;
                byte[] buf = new byte[8192];
                while ((e = zis.getNextEntry()) != null) {
                    String n = e.getName();
                    if (!e.isDirectory() && n.startsWith("assets/")) {
                        String rel = n.substring("assets/".length());
                        File out = new File(dstDir, rel);
                        if (out.getCanonicalPath().startsWith(base)) {
                            File p = out.getParentFile();
                            if (p != null) p.mkdirs();
                            try (FileOutputStream fos = new FileOutputStream(out)) {
                                int r;
                                while ((r = zis.read(buf)) > 0) fos.write(buf, 0, r);
                            }
                        }
                    }
                    zis.closeEntry();
                }
            }
        } catch (Exception ignored) {
        }
    }

    private static void writeText(File f, String content) {
        try {
            File p = f.getParentFile();
            if (p != null && !p.exists()) p.mkdirs();
            try (FileOutputStream fos = new FileOutputStream(f)) {
                fos.write(content.getBytes(StandardCharsets.UTF_8));
            }
        } catch (Exception ignored) {
        }
    }

    private static void deleteRecursive(File f) {
        if (f == null || !f.exists()) return;
        File[] items = f.listFiles();
        if (items != null) for (File c : items) deleteRecursive(c);
        //noinspection ResultOfMethodCallIgnored
        f.delete();
    }

    private static String copyAndHash(InputStream in, File dst) throws Exception {
        File p = dst.getParentFile();
        if (p != null && !p.exists()) p.mkdirs();
        MessageDigest md = MessageDigest.getInstance("SHA-256");
        byte[] buf = new byte[16384];
        try (FileOutputStream fos = new FileOutputStream(dst)) {
            int r;
            while ((r = in.read(buf)) > 0) {
                md.update(buf, 0, r);
                fos.write(buf, 0, r);
            }
        }
        byte[] d = md.digest();
        StringBuilder sb = new StringBuilder(d.length * 2);
        for (byte b : d) sb.append(String.format(Locale.US, "%02x", b));
        return sb.toString();
    }
}
