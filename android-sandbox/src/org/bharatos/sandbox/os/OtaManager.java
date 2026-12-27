package org.bharatos.sandbox.os;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

import javax.net.ssl.HttpsURLConnection;

/**
 * Real GitHub HTTPS OTA System for Bharat-OS.
 * - Checks ota/channel-stable.json directly from GitHub Raw over strict TLS (HTTPS-only).
 * - Verifies exact SHA-256 & byte length before applying OS image or APK updates.
 * - Enforces monotonic version_code anti-rollback checks.
 * - Supports custom owner/repo/branch for forked distributions.
 */
public final class OtaManager {
    public static final String DEFAULT_REPO = "khush-SecondTheCoddee/bharat-os";
    public static final String DEFAULT_BRANCH = "main";
    public static final int CURRENT_EMULATOR_CODE = 7;
    public static final String CURRENT_EMULATOR_VERSION = "6.0.0";

    public static final class ChannelInfo {
        public final String channel;
        public final String updatedUtc;
        public final String osVersionName;
        public final long osVersionCode;
        public final String osUrl;
        public final long osBytes;
        public final String osSha256;
        public final String osNotes;
        public final String apkVersionName;
        public final long apkVersionCode;
        public final String apkUrl;
        public final long apkBytes;
        public final String apkSha256;
        public final String apkNotes;

        public ChannelInfo(String channel, String updatedUtc,
                           String osVersionName, long osVersionCode, String osUrl, long osBytes,
                           String osSha256, String osNotes,
                           String apkVersionName, long apkVersionCode, String apkUrl, long apkBytes,
                           String apkSha256, String apkNotes) {
            this.channel = channel;
            this.updatedUtc = updatedUtc;
            this.osVersionName = osVersionName;
            this.osVersionCode = osVersionCode;
            this.osUrl = osUrl;
            this.osBytes = osBytes;
            this.osSha256 = osSha256;
            this.osNotes = osNotes;
            this.apkVersionName = apkVersionName;
            this.apkVersionCode = apkVersionCode;
            this.apkUrl = apkUrl;
            this.apkBytes = apkBytes;
            this.apkSha256 = apkSha256;
            this.apkNotes = apkNotes;
        }
    }

    public interface ProgressListener {
        void onProgress(long downloaded, long total);
    }

    private static final String PREFS = "bharatos_ota";
    private final Context ctx;
    private final SharedPreferences prefs;

    public OtaManager(Context context) {
        this.ctx = context.getApplicationContext();
        this.prefs = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    public String getRepo() { return prefs.getString("repo", DEFAULT_REPO); }
    public String getBranch() { return prefs.getString("branch", DEFAULT_BRANCH); }
    public String getLastCheckText() { return prefs.getString("last_check", "Never checked"); }

    public void setSource(String repo, String branch) {
        String r = (repo == null || repo.trim().isEmpty()) ? DEFAULT_REPO : repo.trim();
        String b = (branch == null || branch.trim().isEmpty()) ? DEFAULT_BRANCH : branch.trim();
        prefs.edit().putString("repo", r).putString("branch", b).apply();
    }

    public String getChannelUrl() {
        return "https://raw.githubusercontent.com/" + getRepo() + "/" + getBranch() + "/ota/channel-stable.json";
    }

    public ChannelInfo fetchChannel() throws Exception {
        String url = getChannelUrl();
        String json = fetchHttpsText(url, 64 * 1024);
        JSONObject root = new JSONObject(json);
        JSONObject os = root.getJSONObject("os_image");
        JSONObject apk = root.getJSONObject("emulator_apk");

        String osUrl = requireHttps(os.getString("url"));
        String apkUrl = requireHttps(apk.getString("url"));

        String now = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss 'UTC'", Locale.US).format(new Date());
        prefs.edit().putString("last_check", now).apply();

        return new ChannelInfo(
                root.optString("channel", "stable"),
                root.optString("updated_utc", ""),
                os.getString("version_name"),
                os.getLong("version_code"),
                osUrl,
                os.optLong("size_bytes", 0),
                os.getString("sha256"),
                os.optString("changelog", ""),
                apk.getString("version_name"),
                apk.getLong("version_code"),
                apkUrl,
                apk.optLong("size_bytes", 0),
                apk.getString("sha256"),
                apk.optString("changelog", "")
        );
    }

    public ImageManager.ImportResult downloadAndInstallOsImage(
            ChannelInfo info, ImageManager images, long currentOsCode,
            boolean allowSameVersion, ProgressListener progress) throws Exception {
        if (!allowSameVersion && info.osVersionCode < currentOsCode) {
            return new ImageManager.ImportResult(false,
                    "Anti-rollback rejected: remote code " + info.osVersionCode + " < installed " + currentOsCode);
        }
        File staging = new File(ctx.getNoBackupFilesDir(), "bharatos_ota_tmp");
        if (!staging.exists()) staging.mkdirs();
        File target = new File(staging, "bharat-os-arm64-v" + info.osVersionName + ".zip");
        if (target.exists()) target.delete();

        String gotSha = downloadHttpsVerified(info.osUrl, target, info.osBytes, info.osSha256, progress);
        ImageManager.ImportResult res = images.importLocalFile(target, target.getName(), info.osVersionCode);
        target.delete();
        if (res.success) {
            return new ImageManager.ImportResult(true,
                    "OTA Installed & SHA-256 Verified (" + gotSha.substring(0, 12) + "…)\n" + res.message);
        }
        return res;
    }

    public String downloadEmulatorApkUpdate(ChannelInfo info, ApkManager apks,
                                            ProgressListener progress) throws Exception {
        if (info.apkVersionCode <= CURRENT_EMULATOR_CODE) {
            throw new IllegalStateException("Already on latest emulator (" + CURRENT_EMULATOR_VERSION + ")");
        }
        String fileName = "ota_emulator_v" + info.apkVersionName + ".apk";
        File dst = new File(apks.getApkDir(), fileName);
        if (dst.exists()) dst.delete();
        downloadHttpsVerified(info.apkUrl, dst, info.apkBytes, info.apkSha256, progress);
        return fileName;
    }

    private String requireHttps(String url) {
        if (url == null || !url.startsWith("https://")) {
            throw new SecurityException("Blocked non-HTTPS OTA URL: " + url);
        }
        return url;
    }

    private String fetchHttpsText(String urlStr, int maxBytes) throws Exception {
        HttpsURLConnection conn = openStrictHttps(urlStr);
        try {
            int code = conn.getResponseCode();
            if (code != HttpURLConnection.HTTP_OK) {
                throw new IllegalStateException("GitHub returned HTTP " + code);
            }
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            byte[] buf = new byte[4096];
            int total = 0;
            try (InputStream in = conn.getInputStream()) {
                int r;
                while ((r = in.read(buf)) > 0) {
                    total += r;
                    if (total > maxBytes) throw new IllegalStateException("OTA manifest too large");
                    bos.write(buf, 0, r);
                }
            }
            return new String(bos.toByteArray(), StandardCharsets.UTF_8);
        } finally {
            conn.disconnect();
        }
    }

    private String downloadHttpsVerified(String urlStr, File dst, long expectedBytes,
                                         String expectedSha, ProgressListener progress) throws Exception {
        HttpsURLConnection conn = openStrictHttps(urlStr);
        try {
            int code = conn.getResponseCode();
            if (code != HttpURLConnection.HTTP_OK) {
                throw new IllegalStateException("Download failed: HTTP " + code);
            }
            long totalLen = conn.getContentLengthLong();
            if (totalLen <= 0) totalLen = expectedBytes;

            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] buf = new byte[16384];
            long done = 0;
            File p = dst.getParentFile();
            if (p != null && !p.exists()) p.mkdirs();

            try (InputStream in = conn.getInputStream();
                 FileOutputStream fos = new FileOutputStream(dst)) {
                int r;
                while ((r = in.read(buf)) > 0) {
                    md.update(buf, 0, r);
                    fos.write(buf, 0, r);
                    done += r;
                    if (progress != null) progress.onProgress(done, totalLen);
                }
            }
            byte[] dig = md.digest();
            StringBuilder sb = new StringBuilder(dig.length * 2);
            for (byte b : dig) sb.append(String.format(Locale.US, "%02x", b));
            String actualSha = sb.toString();

            if (expectedBytes > 0 && done != expectedBytes) {
                dst.delete();
                throw new SecurityException("Size mismatch: got " + done + " B, expected " + expectedBytes + " B");
            }
            if (expectedSha != null && !expectedSha.isEmpty() && !expectedSha.equalsIgnoreCase(actualSha)) {
                dst.delete();
                throw new SecurityException("SHA-256 mismatch! Download aborted for security.");
            }
            return actualSha;
        } finally {
            conn.disconnect();
        }
    }

    private HttpsURLConnection openStrictHttps(String urlStr) throws Exception {
        String current = requireHttps(urlStr);
        for (int hops = 0; hops < 5; hops++) {
            URL u = new URL(current);
            HttpsURLConnection c = (HttpsURLConnection) u.openConnection();
            c.setInstanceFollowRedirects(false);
            c.setConnectTimeout(15000);
            c.setReadTimeout(30000);
            c.setRequestProperty("User-Agent", "Bharat-OS-OTA/" + CURRENT_EMULATOR_VERSION);
            int code = c.getResponseCode();
            if (code == 301 || code == 302 || code == 303 || code == 307 || code == 308) {
                String loc = c.getHeaderField("Location");
                c.disconnect();
                current = requireHttps(loc);
                continue;
            }
            return c;
        }
        throw new IllegalStateException("Too many HTTPS redirects");
    }
}
