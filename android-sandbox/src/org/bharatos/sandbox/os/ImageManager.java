package org.bharatos.sandbox.os;

import android.content.Context;
import android.net.Uri;

import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Locale;
import java.util.concurrent.TimeUnit;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/**
 * Manages Bharat-OS ARM64 rootfs images (.img / .zip) and executes the real compiled
 * ARM64 static ELF binaries packaged in nativeLibraryDir (Android 10-15 W^X compliant).
 */
public final class ImageManager {
    private final Context ctx;
    private final File rootfsDir;
    private final File imageStoreDir;
    private final File nativeLibDir;

    private String lastImportedInfo = "";
    private String lastImportedSha = "";
    private boolean mounted = false;

    public ImageManager(Context context) {
        this.ctx = context.getApplicationContext();
        this.rootfsDir = new File(ctx.getNoBackupFilesDir(), "bharatos_rootfs");
        this.imageStoreDir = new File(ctx.getNoBackupFilesDir(), "bharatos_images");
        this.nativeLibDir = new File(ctx.getApplicationInfo().nativeLibraryDir);
        if (!rootfsDir.exists()) rootfsDir.mkdirs();
        if (!imageStoreDir.exists()) imageStoreDir.mkdirs();
        ensureBundledRootfsMounted();
    }

    public File getRootfsDir() { return rootfsDir; }
    public boolean isMounted() { return mounted; }
    public String getLastImportedInfo() { return lastImportedInfo; }
    public String getLastImportedSha() { return lastImportedSha; }

    public synchronized String ensureBundledRootfsMounted() {
        File marker = new File(rootfsDir, "etc/bharat-os/os-release");
        if (marker.exists()) {
            mounted = true;
            return "RootFS already mounted at " + rootfsDir.getAbsolutePath();
        }
        try (InputStream in = ctx.getAssets().open("rootfs.tar")) {
            int count = extractTarSafely(in, rootfsDir);
            mounted = marker.exists();
            return "Mounted bundled rootfs.tar (" + count + " entries).";
        } catch (Exception e) {
            return "RootFS mount error: " + e.getMessage();
        }
    }

    public JSONObject getBundledMeta() {
        try (InputStream in = ctx.getAssets().open("bundled-image-meta.json")) {
            return new JSONObject(readAllText(in));
        } catch (Exception e) {
            return new JSONObject();
        }
    }

    public JSONObject getBundledManifest() {
        try (InputStream in = ctx.getAssets().open("manifest.json")) {
            return new JSONObject(readAllText(in));
        } catch (Exception e) {
            return new JSONObject();
        }
    }

    public boolean hasNativeBinary(String libName) {
        File f = new File(nativeLibDir, libName);
        return f.exists() && f.canExecute();
    }

    /**
     * Imports a user-selected .img or .zip via Storage Access Framework (zero storage permissions).
     */
    public synchronized String importImageUri(Uri uri, String displayName) {
        String name = (displayName == null || displayName.isEmpty()) ? "imported.img" : displayName;
        String lower = name.toLowerCase(Locale.US);
        try {
            if (lower.endsWith(".zip")) {
                return importZipBundle(uri, name);
            }
            File dst = new File(imageStoreDir, "custom.img");
            String sha = copyAndHash(uri, dst);
            Ext4Inspector.SuperblockInfo sb = Ext4Inspector.inspectFile(dst);
            lastImportedSha = sha;
            lastImportedInfo = name + " (" + dst.length() + " B) • " + sb.summary;
            return "Imported IMG: " + lastImportedInfo + "\nSHA-256: " + sha;
        } catch (Exception e) {
            return "Import failed: " + e.getMessage();
        }
    }

    private String importZipBundle(Uri uri, String displayName) throws Exception {
        int extractedFiles = 0;
        boolean foundImg = false;
        boolean foundRootfs = false;
        String imgSummary = "";
        String imgSha = "";
        try (InputStream raw = ctx.getContentResolver().openInputStream(uri);
             ZipInputStream zis = new ZipInputStream(raw)) {
            ZipEntry entry;
            while ((entry = zis.getNextEntry()) != null) {
                String entryName = new File(entry.getName()).getName();
                if (entry.isDirectory()) continue;
                if (entryName.endsWith(".img")) {
                    File dst = new File(imageStoreDir, "custom.img");
                    imgSha = copyStreamAndHash(zis, dst);
                    Ext4Inspector.SuperblockInfo sb = Ext4Inspector.inspectFile(dst);
                    imgSummary = entryName + " -> " + sb.summary;
                    foundImg = true;
                    extractedFiles++;
                } else if ("rootfs.tar".equals(entryName)) {
                    int n = extractTarSafely(zis, rootfsDir);
                    extractedFiles += n;
                    foundRootfs = true;
                    mounted = new File(rootfsDir, "etc/bharat-os/os-release").exists();
                } else if ("manifest.json".equals(entryName)) {
                    File mf = new File(imageStoreDir, "manifest.json");
                    copyStreamAndHash(zis, mf);
                    extractedFiles++;
                }
                zis.closeEntry();
            }
        }
        lastImportedSha = imgSha;
        lastImportedInfo = displayName + " • img=" + foundImg + " rootfs=" + foundRootfs
                + (imgSummary.isEmpty() ? "" : "\n" + imgSummary);
        return "Imported ZIP bundle (" + extractedFiles + " items)\n" + lastImportedInfo
                + (imgSha.isEmpty() ? "" : "\nIMG SHA-256: " + imgSha);
    }

    /**
     * Runs one of the compiled ARM64 static ELF binaries inside nativeLibraryDir.
     */
    public String execNative(String libName, String... args) {
        ensureBundledRootfsMounted();
        File bin = new File(nativeLibDir, libName);
        if (!bin.exists()) {
            return "[HOST INFO] Native binary not found for current ABI: " + libName
                    + "\nInstalled libs dir: " + nativeLibDir.getAbsolutePath()
                    + "\n(Compiled ARM64 binaries run natively on Samsung Galaxy A53 5G arm64-v8a.)";
        }
        try {
            String[] cmd = new String[1 + args.length];
            cmd[0] = bin.getAbsolutePath();
            System.arraycopy(args, 0, cmd, 1, args.length);

            ProcessBuilder pb = new ProcessBuilder(cmd);
            pb.redirectErrorStream(true);
            pb.environment().put("BHARAT_ROOTFS", rootfsDir.getAbsolutePath());
            pb.environment().put("HOME", new File(rootfsDir, "home/bharat").getAbsolutePath());
            pb.directory(rootfsDir);

            Process proc = pb.start();
            StringBuilder out = new StringBuilder();
            BufferedReader br = new BufferedReader(new InputStreamReader(proc.getInputStream(), StandardCharsets.UTF_8));
            String line;
            while ((line = br.readLine()) != null) {
                if (out.length() > 0) out.append('\n');
                out.append(line);
                if (out.length() > 16000) break;
            }
            boolean finished = proc.waitFor(8, TimeUnit.SECONDS);
            if (!finished) {
                proc.destroyForcibly();
                out.append("\n[TIMEOUT] Process stopped after 8s");
            }
            return out.toString();
        } catch (Exception e) {
            return "[EXEC ERROR] " + e.getMessage();
        }
    }

    /**
     * Minimal safe POSIX ustar tar extractor with strict Zip-Slip traversal protection.
     */
    private int extractTarSafely(InputStream in, File destDir) throws Exception {
        byte[] header = new byte[512];
        byte[] buf = new byte[8192];
        String canonicalBase = destDir.getCanonicalPath() + File.separator;
        int count = 0;

        while (true) {
            int n = readFully(in, header);
            if (n < 512) break;
            boolean allZero = true;
            for (byte b : header) {
                if (b != 0) { allZero = false; break; }
            }
            if (allZero) break;

            String name = readTarString(header, 0, 100);
            String prefix = readTarString(header, 345, 155);
            if (!prefix.isEmpty()) name = prefix + "/" + name;
            long size = parseOctal(header, 124, 12);
            byte typeFlag = header[156];

            // Strict path traversal protection
            File target = new File(destDir, name);
            String canonicalTarget = target.getCanonicalPath();
            if (!canonicalTarget.equals(destDir.getCanonicalPath()) && !canonicalTarget.startsWith(canonicalBase)) {
                skipFully(in, ((size + 511) / 512) * 512);
                continue;
            }

            if (typeFlag == '5') {
                target.mkdirs();
            } else if (typeFlag == '0' || typeFlag == 0) {
                File parent = target.getParentFile();
                if (parent != null) parent.mkdirs();
                try (FileOutputStream fos = new FileOutputStream(target)) {
                    long rem = size;
                    while (rem > 0) {
                        int r = in.read(buf, 0, (int) Math.min(buf.length, rem));
                        if (r <= 0) break;
                        fos.write(buf, 0, r);
                        rem -= r;
                    }
                }
                count++;
            } else {
                skipFully(in, size);
            }
            long pad = (512 - (size % 512)) % 512;
            if (pad > 0) skipFully(in, pad);
        }
        return count;
    }

    private static int readFully(InputStream in, byte[] dst) throws Exception {
        int off = 0;
        while (off < dst.length) {
            int r = in.read(dst, off, dst.length - off);
            if (r <= 0) break;
            off += r;
        }
        return off;
    }

    private static void skipFully(InputStream in, long bytes) throws Exception {
        long rem = bytes;
        while (rem > 0) {
            long s = in.skip(rem);
            if (s <= 0) {
                if (in.read() < 0) break;
                rem--;
            } else {
                rem -= s;
            }
        }
    }

    private static String readTarString(byte[] h, int off, int len) {
        int end = off;
        while (end < off + len && h[end] != 0) end++;
        return new String(h, off, end - off, StandardCharsets.UTF_8).trim();
    }

    private static long parseOctal(byte[] h, int off, int len) {
        String s = readTarString(h, off, len).trim();
        if (s.isEmpty()) return 0;
        try { return Long.parseLong(s, 8); } catch (Exception e) { return 0; }
    }

    private String copyAndHash(Uri uri, File dst) throws Exception {
        try (InputStream in = ctx.getContentResolver().openInputStream(uri)) {
            return copyStreamAndHash(in, dst);
        }
    }

    private String copyStreamAndHash(InputStream in, File dst) throws Exception {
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

    private String readAllText(InputStream in) throws Exception {
        StringBuilder sb = new StringBuilder();
        byte[] buf = new byte[4096];
        int r;
        while ((r = in.read(buf)) > 0) sb.append(new String(buf, 0, r, StandardCharsets.UTF_8));
        return sb.toString();
    }
}
