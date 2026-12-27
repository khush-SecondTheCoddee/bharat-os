package org.bharatos.sandbox.os;

import android.content.Context;
import android.content.SharedPreferences;
import android.net.Uri;

import org.json.JSONObject;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.text.SimpleDateFormat;
import java.util.Arrays;
import java.util.Date;
import java.util.Locale;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/**
 * Pure OS Emulator / Image Loader.
 * - Contains NO bundled OS image, rootfs, or ELF binaries.
 * - Requires user to upload a valid Bharat-OS .img (ext4) or .zip bundle via SAF.
 * - Verifies ext4 superblock (magic 0xEF53), manifest SHA-256, and safely extracts rootfs.tar.
 */
public final class ImageManager {
    public static final class ImportResult {
        public final boolean success;
        public final String message;
        public ImportResult(boolean success, String message) {
            this.success = success;
            this.message = message;
        }
    }

    private static final String PREFS = "bharatos_image_loader";

    private final Context ctx;
    private final SharedPreferences prefs;
    private final File rootfsDir;
    private final File imageStoreDir;

    public ImageManager(Context context) {
        this.ctx = context.getApplicationContext();
        this.prefs = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        this.rootfsDir = new File(ctx.getNoBackupFilesDir(), "bharatos_rootfs");
        this.imageStoreDir = new File(ctx.getNoBackupFilesDir(), "bharatos_images");
        if (!rootfsDir.exists()) rootfsDir.mkdirs();
        if (!imageStoreDir.exists()) imageStoreDir.mkdirs();
    }

    public boolean hasLoadedImage() {
        return prefs.getBoolean("img_loaded", false)
                && (new File(imageStoreDir, "loaded.img").exists()
                || new File(rootfsDir, "etc/bharat-os/os-release").exists());
    }

    public boolean hasRootfsExtracted() {
        return new File(rootfsDir, "etc/bharat-os/os-release").exists();
    }

    public String getLoadedFileName() { return prefs.getString("img_name", "<none>"); }
    public String getLoadedSourceType() { return prefs.getString("img_type", "none"); }
    public String getLoadedSha256() { return prefs.getString("img_sha256", ""); }
    public String getLoadedLabel() { return prefs.getString("img_label", ""); }
    public String getLoadedMagic() { return prefs.getString("img_magic", ""); }
    public String getLoadedOsPrettyName() { return prefs.getString("img_os_pretty", "Bharat-OS (Imported Image)"); }
    public int getLoadedBlockSize() { return prefs.getInt("img_block_size", 0); }
    public long getLoadedBlocks() { return prefs.getLong("img_blocks", 0); }
    public long getLoadedInodes() { return prefs.getLong("img_inodes", 0); }
    public long getLoadedSizeBytes() { return prefs.getLong("img_size", 0); }
    public long getLoadedVersionCode() { return prefs.getLong("img_version_code", 0); }
    public String getLoadedVerifyStatus() { return prefs.getString("img_verify", "Unverified"); }
    public File getRootfsDir() { return rootfsDir; }

    public synchronized void unloadImage() {
        deleteRecursive(rootfsDir);
        deleteRecursive(imageStoreDir);
        rootfsDir.mkdirs();
        imageStoreDir.mkdirs();
        prefs.edit().clear().apply();
    }

    public synchronized ImportResult importLocalFile(File localFile, String displayName, long fallbackVersionCode) {
        String name = (displayName == null || displayName.trim().isEmpty()) ? localFile.getName() : displayName.trim();
        File baseDir = ctx.getNoBackupFilesDir();
        File stagingDir = new File(baseDir, "bharatos_staging");
        File tempImg = new File(stagingDir, "pending.img");
        File tempRootfs = new File(stagingDir, "rootfs_tmp");
        try {
            ensureDir(imageStoreDir);
            ensureDir(rootfsDir);
            deleteRecursive(stagingDir);
            ensureDir(stagingDir);
            ensureDir(tempRootfs);
            try (InputStream raw = new FileInputStream(localFile)) {
                return importZipStream(raw, name, tempImg, tempRootfs, stagingDir, fallbackVersionCode);
            }
        } catch (Exception e) {
            deleteRecursive(stagingDir);
            return new ImportResult(false, "OTA import error: " + e.getMessage());
        }
    }

    public synchronized ImportResult importImageUri(Uri uri, String displayName) {
        String name = (displayName == null || displayName.trim().isEmpty()) ? "image.img" : displayName.trim();
        String lower = name.toLowerCase(Locale.US);

        File baseDir = ctx.getNoBackupFilesDir();
        File stagingDir = new File(baseDir, "bharatos_staging");
        File tempImg = new File(stagingDir, "pending.img");
        File tempRootfs = new File(stagingDir, "rootfs_tmp");

        try {
            ensureDir(imageStoreDir);
            ensureDir(rootfsDir);
            deleteRecursive(stagingDir);
            ensureDir(stagingDir);
            ensureDir(tempRootfs);

            boolean looksLikeZip = lower.endsWith(".zip") || isZipUri(uri);
            if (looksLikeZip) {
                try (InputStream raw = ctx.getContentResolver().openInputStream(uri)) {
                    if (raw == null) return new ImportResult(false, "Could not open selected ZIP file.");
                    return importZipStream(raw, name, tempImg, tempRootfs, stagingDir, 0);
                }
            } else {
                return importRawImg(uri, name, tempImg, stagingDir);
            }
        } catch (Exception e) {
            deleteRecursive(stagingDir);
            return new ImportResult(false, "Import error: " + e.getMessage());
        }
    }

    private boolean isZipUri(Uri uri) {
        try {
            String mime = ctx.getContentResolver().getType(uri);
            if (mime != null && mime.toLowerCase(Locale.US).contains("zip")) {
                return true;
            }
        } catch (Exception ignored) {
        }
        try (InputStream in = ctx.getContentResolver().openInputStream(uri)) {
            if (in == null) return false;
            byte[] magic = new byte[4];
            int n = readFully(in, magic);
            return n == 4 && magic[0] == 0x50 && magic[1] == 0x4B
                    && (magic[2] == 0x03 || magic[2] == 0x05 || magic[2] == 0x07)
                    && (magic[3] == 0x04 || magic[3] == 0x06 || magic[3] == 0x08);
        } catch (Exception ignored) {
            return false;
        }
    }

    private ImportResult importRawImg(Uri uri, String name, File tempImg, File stagingDir) throws Exception {
        String sha;
        try (InputStream in = ctx.getContentResolver().openInputStream(uri)) {
            if (in == null) return new ImportResult(false, "Could not open selected file.");
            sha = copyStreamAndHash(in, tempImg);
        }
        Ext4Inspector.SuperblockInfo sb = Ext4Inspector.inspectFile(tempImg);
        if (!sb.validExt4) {
            deleteRecursive(stagingDir);
            return new ImportResult(false,
                    "Rejected: '" + name + "' is NOT a valid ext4 .img (magic=" + sb.magicHex
                            + ").\nUpload bharat-os-arm64.img or bharat-os-arm64-v1.0.0.zip.");
        }
        // Promote safely: tempImg is in bharatos_staging/, NOT inside imageStoreDir!
        deleteRecursive(rootfsDir);
        ensureDir(rootfsDir);
        deleteRecursive(imageStoreDir);
        ensureDir(imageStoreDir);
        File finalImg = new File(imageStoreDir, "loaded.img");
        moveFileSafely(tempImg, finalImg);
        deleteRecursive(stagingDir);

        String pretty = "Bharat-OS (" + (sb.label.isEmpty() ? "ext4 image" : sb.label) + ")";
        prefs.edit()
                .putBoolean("img_loaded", true)
                .putString("img_name", name)
                .putString("img_type", "ext4-img")
                .putString("img_sha256", sha)
                .putString("img_label", sb.label)
                .putString("img_magic", sb.magicHex)
                .putString("img_os_pretty", pretty)
                .putInt("img_block_size", sb.blockSizeBytes)
                .putLong("img_blocks", sb.blockCount)
                .putLong("img_inodes", sb.inodeCount)
                .putLong("img_size", finalImg.length())
                .putString("img_verify", "ext4 superblock valid (standalone .img, no manifest.json)")
                .apply();
        return new ImportResult(true, "Loaded valid ext4 image: " + name + "\n" + sb.summary);
    }

    private ImportResult importZipStream(InputStream raw, String name, File tempImg, File tempRootfs,
                                         File stagingDir, long fallbackVersionCode) throws Exception {
        boolean foundImg = false;
        boolean foundRootfs = false;
        int rootfsCount = 0;
        String imgSha = "";
        long imgSize = 0;
        long versionCode = fallbackVersionCode;
        Ext4Inspector.SuperblockInfo sb = null;
        String manifestJson = null;

        try (ZipInputStream zis = new ZipInputStream(raw)) {
            ZipEntry entry;
            while ((entry = zis.getNextEntry()) != null) {
                String entryName = new File(entry.getName()).getName();
                String entryLower = entryName.toLowerCase(Locale.US);
                if (!entry.isDirectory()) {
                    if (entryLower.endsWith(".img")) {
                        imgSha = copyStreamAndHash(zis, tempImg);
                        imgSize = tempImg.length();
                        sb = Ext4Inspector.inspectFile(tempImg);
                        foundImg = true;
                    } else if ("rootfs.tar".equals(entryLower)) {
                        rootfsCount = extractTarSafely(zis, tempRootfs);
                        foundRootfs = rootfsCount > 0;
                    } else if ("manifest.json".equals(entryLower)) {
                        manifestJson = readStreamLimited(zis, 64 * 1024);
                    }
                }
                zis.closeEntry();
            }
        }

        if (!foundImg && !foundRootfs) {
            deleteRecursive(stagingDir);
            return new ImportResult(false,
                    "Rejected: '" + name + "' contains neither an ext4 .img nor rootfs.tar.");
        }
        if (foundImg && sb != null && !sb.validExt4) {
            deleteRecursive(stagingDir);
            return new ImportResult(false,
                    "Rejected: embedded .img is not a valid ext4 filesystem (magic=" + sb.magicHex + ").");
        }

        String verifyStatus = "Unverified (no manifest.json)";
        if (manifestJson != null && foundImg) {
            JSONObject mo = new JSONObject(manifestJson);
            String expectedSha = mo.optString("payload_sha256", "");
            long expectedBytes = mo.optLong("payload_bytes", -1);
            if (mo.optLong("version_code", 0) > 0) {
                versionCode = mo.optLong("version_code", fallbackVersionCode);
            }
            if (!expectedSha.isEmpty()) {
                if (!expectedSha.equalsIgnoreCase(imgSha) || (expectedBytes > 0 && expectedBytes != imgSize)) {
                    deleteRecursive(stagingDir);
                    return new ImportResult(false,
                            "Integrity FAILED: .img SHA-256/size does not match manifest.json!");
                }
                verifyStatus = "Manifest SHA-256 MATCH (" + mo.optString("version_name", "?") + ")";
            }
        }

        // Preserve any user-installed APKs under /data/app/ across OS image updates!
        File savedDataApp = new File(stagingDir, "saved_data_app");
        File oldDataApp = new File(rootfsDir, "data/app");
        File savedPkgsJson = new File(stagingDir, "saved_packages.json");
        File oldPkgsJson = new File(rootfsDir, "etc/bharat-os/packages.json");
        boolean hasSavedApps = false;
        if (oldDataApp.exists() && oldDataApp.isDirectory()) {
            copyDirRecursive(oldDataApp, savedDataApp);
            hasSavedApps = true;
        }
        if (oldPkgsJson.exists()) {
            try (FileInputStream fis = new FileInputStream(oldPkgsJson)) {
                copyStreamAndHash(fis, savedPkgsJson);
            }
        }

        // Promote validated image & rootfs safely from bharatos_staging/
        deleteRecursive(rootfsDir);
        if (foundRootfs) {
            if (!tempRootfs.renameTo(rootfsDir)) {
                ensureDir(rootfsDir);
                copyDirRecursive(tempRootfs, rootfsDir);
            }
        } else {
            ensureDir(rootfsDir);
        }

        // Restore preserved /data/app/ and packages.json
        if (hasSavedApps) {
            copyDirRecursive(savedDataApp, new File(rootfsDir, "data/app"));
        }
        if (savedPkgsJson.exists()) {
            ensureDir(new File(rootfsDir, "etc/bharat-os"));
            try (FileInputStream fis = new FileInputStream(savedPkgsJson)) {
                copyStreamAndHash(fis, new File(rootfsDir, "etc/bharat-os/packages.json"));
            }
        }

        deleteRecursive(imageStoreDir);
        ensureDir(imageStoreDir);
        if (foundImg) {
            File finalImg = new File(imageStoreDir, "loaded.img");
            moveFileSafely(tempImg, finalImg);
        }
        deleteRecursive(stagingDir);

        String pretty = "Bharat-OS (" + name + ")";
        File osRel = new File(rootfsDir, "etc/bharat-os/os-release");
        if (osRel.exists()) {
            String txt = readFileText(osRel);
            for (String line : txt.split("\n")) {
                if (line.startsWith("PRETTY_NAME=")) {
                    pretty = line.substring("PRETTY_NAME=".length()).replace("\"", "").trim();
                    break;
                }
            }
        }

        prefs.edit()
                .putBoolean("img_loaded", true)
                .putString("img_name", name)
                .putString("img_type", foundRootfs ? "zip-bundle" : "zip-img")
                .putString("img_sha256", imgSha)
                .putString("img_label", sb != null ? sb.label : "")
                .putString("img_magic", sb != null ? sb.magicHex : "")
                .putString("img_os_pretty", pretty)
                .putInt("img_block_size", sb != null ? sb.blockSizeBytes : 0)
                .putLong("img_blocks", sb != null ? sb.blockCount : 0)
                .putLong("img_inodes", sb != null ? sb.inodeCount : 0)
                .putLong("img_size", imgSize)
                .putLong("img_version_code", versionCode)
                .putString("img_verify", verifyStatus)
                .apply();

        return new ImportResult(true,
                "Loaded " + name + " (" + rootfsCount + " rootfs files)\n" + verifyStatus);
    }

    private String cwd = "/";

    /**
     * Executes stateful sandboxed Linux FHS shell commands directly against the UPLOADED image's rootfs.
     */
    public String runRootfsCommand(String rawLine) {
        String line = rawLine == null ? "" : rawLine.trim();
        if (line.isEmpty()) return "";
        String[] parts = line.split("\\s+", 2);
        String cmd = parts[0].toLowerCase(Locale.US);
        String arg = parts.length > 1 ? parts[1].trim() : "";

        switch (cmd) {
            case "help":
                return "Bharat-OS Linux Shell (mounted uploaded image):\n"
                        + "  uname [-a]        OS & ARM64 host kernel info\n"
                        + "  whoami / id       Current sandbox user identity\n"
                        + "  pwd / cd <dir>    Navigate mounted Linux rootfs\n"
                        + "  ls [path]         List directory inside rootfs\n"
                        + "  cat <path>        Read file inside rootfs\n"
                        + "  head <path>       First 10 lines of a file\n"
                        + "  grep <pat> <file> Search text inside a rootfs file\n"
                        + "  mkdir <dir>       Create directory inside rootfs\n"
                        + "  touch <file>      Create empty file inside rootfs\n"
                        + "  write <f> <txt>   Write file to /home/bharat/<f>\n"
                        + "  rm <path>         Remove file inside rootfs\n"
                        + "  echo <text>       Print text\n"
                        + "  env / free / df   Environment, memory & image stats\n"
                        + "  img               Loaded .img/.zip ext4 metadata & SHA-256\n"
                        + "  os-release        /etc/bharat-os/os-release\n"
                        + "  policy / a53      Security policy & Galaxy A53 profile\n"
                        + "  sha256 <text>     Compute SHA-256 digest\n"
                        + "  date / clear      UTC time / clear console";
            case "uname":
                String rel = System.getProperty("os.version", "Linux");
                String arch = System.getProperty("os.arch", "aarch64");
                return "Linux bharat-os " + rel + " #1 SMP PREEMPT " + arch
                        + " Bharat-OS/" + BharatKernel.OS_VERSION;
            case "whoami":
                return "bharat";
            case "id":
                return "uid=1000(bharat) gid=1000(bharat) groups=1000(bharat),3003(inet) context=u:r:bharat_sandbox:s0";
            case "pwd":
                return cwd;
            case "cd":
                return changeDir(arg.isEmpty() ? "/home/bharat" : arg);
            case "ls":
                return listRootfsDir(resolveRel(arg.isEmpty() ? "." : arg));
            case "cat":
                if (arg.isEmpty()) return "usage: cat <path>";
                return readRootfsFile(resolveRel(arg));
            case "head": {
                if (arg.isEmpty()) return "usage: head <path>";
                String txt = readRootfsFile(resolveRel(arg));
                String[] lines = txt.split("\n");
                StringBuilder sb = new StringBuilder();
                for (int i = 0; i < Math.min(10, lines.length); i++) {
                    if (i > 0) sb.append('\n');
                    sb.append(lines[i]);
                }
                return sb.toString();
            }
            case "grep": {
                String[] gp = arg.split("\\s+", 2);
                if (gp.length < 2) return "usage: grep <pattern> <file>";
                String txt = readRootfsFile(resolveRel(gp[1]));
                String pat = gp[0].toLowerCase(Locale.US);
                StringBuilder sb = new StringBuilder();
                for (String l : txt.split("\n")) {
                    if (l.toLowerCase(Locale.US).contains(pat)) {
                        if (sb.length() > 0) sb.append('\n');
                        sb.append(l);
                    }
                }
                return sb.length() == 0 ? "(no matches)" : sb.toString();
            }
            case "mkdir":
                return makeDir(resolveRel(arg));
            case "touch":
                return touchFile(resolveRel(arg));
            case "rm":
                return removePath(resolveRel(arg));
            case "echo":
                return arg;
            case "env":
                return "USER=bharat\nHOME=/home/bharat\nPWD=" + cwd
                        + "\nSHELL=/bin/bharatsh\nOS=Bharat-OS\nDEVICE=Samsung-Galaxy-A53-5G\nLANG=en_IN.UTF-8";
            case "free": {
                Runtime rt = Runtime.getRuntime();
                long totalKb = rt.totalMemory() / 1024;
                long freeKb = rt.freeMemory() / 1024;
                return String.format(Locale.US, "              total    used    free\nJVM Heap:  %6dK %6dK %6dK",
                        totalKb, totalKb - freeKb, freeKb);
            }
            case "df":
                return String.format(Locale.US,
                        "Filesystem      Size    Label       Magic\n%-15s %4dMB  %-10s  %s",
                        getLoadedFileName(), getLoadedSizeBytes() / (1024 * 1024),
                        getLoadedLabel().isEmpty() ? "-" : getLoadedLabel(),
                        getLoadedMagic().isEmpty() ? "-" : getLoadedMagic());
            case "img":
                return "File   : " + getLoadedFileName() + " (" + getLoadedSourceType() + ")\n"
                        + "OS     : " + getLoadedOsPrettyName() + "\n"
                        + "EXT4   : magic=" + getLoadedMagic() + " label=" + getLoadedLabel()
                        + " block=" + getLoadedBlockSize() + "B blocks=" + getLoadedBlocks()
                        + " inodes=" + getLoadedInodes() + "\n"
                        + "Size   : " + getLoadedSizeBytes() + " bytes\n"
                        + "SHA256 : " + getLoadedSha256() + "\n"
                        + "Verify : " + getLoadedVerifyStatus() + "\n"
                        + "RootFS : " + (hasRootfsExtracted() ? "mounted" : "metadata-only (upload .zip for full rootfs)");
            case "os-release":
                return readRootfsFile("/etc/bharat-os/os-release");
            case "pm":
                if (arg.startsWith("list")) {
                    File pf = new File(rootfsDir, "etc/bharat-os/packages.json");
                    if (!pf.exists()) return "(no APKs installed in /data/app/)";
                    try {
                        org.json.JSONArray arr = new org.json.JSONArray(readFileText(pf));
                        if (arr.length() == 0) return "(no APKs installed in /data/app/)";
                        StringBuilder out = new StringBuilder();
                        for (int i = 0; i < arr.length(); i++) {
                            JSONObject o = arr.getJSONObject(i);
                            if (i > 0) out.append('\n');
                            out.append("package:").append(o.optString("package"))
                                    .append("  [").append(o.optString("path")).append("]  risk=")
                                    .append(o.optString("risk"));
                        }
                        return out.toString();
                    } catch (Exception e) {
                        return "pm error: " + e.getMessage();
                    }
                }
                return "usage: pm list";
            case "policy":
                return readRootfsFile("/etc/bharat-os/policy.json");
            case "a53":
                return readRootfsFile("/etc/bharat-os/a53x-profile.json");
            case "write":
                return writeHomeFile(arg);
            case "sha256":
                return arg.isEmpty() ? "usage: sha256 <text>" : CryptoVault.sha256Hex(arg);
            case "date":
                return new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US).format(new Date());
            default:
                return "bharatsh: command not found: " + cmd + " (try 'help')";
        }
    }

    private String resolveRel(String p) {
        if (p == null || p.isEmpty() || ".".equals(p)) return cwd;
        if (p.startsWith("/")) return p;
        return (cwd.equals("/") ? "" : cwd) + "/" + p;
    }

    private String changeDir(String targetPath) {
        if (!hasRootfsExtracted()) return "Upload .zip bundle to navigate rootfs directories.";
        try {
            File target = safeResolve(resolveRel(targetPath));
            if (!target.exists() || !target.isDirectory()) return "cd: not a directory: " + targetPath;
            File base = rootfsDir.getCanonicalFile();
            String rel = target.getPath().equals(base.getPath()) ? "/"
                    : target.getPath().substring(base.getPath().length());
            cwd = rel.isEmpty() ? "/" : rel;
            return cwd;
        } catch (Exception e) {
            return "cd: " + e.getMessage();
        }
    }

    private String makeDir(String vpath) {
        if (!hasRootfsExtracted()) return "Upload .zip bundle first.";
        if (vpath == null || vpath.isEmpty()) return "usage: mkdir <dir>";
        try {
            File d = safeResolve(vpath);
            ensureDir(d);
            return "created " + vpath;
        } catch (Exception e) {
            return "mkdir: " + e.getMessage();
        }
    }

    private String touchFile(String vpath) {
        if (!hasRootfsExtracted()) return "Upload .zip bundle first.";
        if (vpath == null || vpath.isEmpty()) return "usage: touch <file>";
        try {
            File f = safeResolve(vpath);
            ensureDir(f.getParentFile());
            if (!f.exists()) f.createNewFile();
            return "touched " + vpath;
        } catch (Exception e) {
            return "touch: " + e.getMessage();
        }
    }

    private String removePath(String vpath) {
        if (!hasRootfsExtracted()) return "Upload .zip bundle first.";
        if (vpath == null || vpath.equals("/") || vpath.isEmpty()) return "rm: refusing to remove root";
        try {
            File f = safeResolve(vpath);
            if (!f.exists()) return "rm: not found: " + vpath;
            deleteRecursive(f);
            return "removed " + vpath;
        } catch (Exception e) {
            return "rm: " + e.getMessage();
        }
    }

    private String readRootfsFile(String vpath) {
        if (!hasRootfsExtracted()) {
            return "No rootfs extracted (standalone .img mounted). Upload bharat-os-arm64-v1.0.0.zip to browse/read files.";
        }
        try {
            File target = safeResolve(vpath);
            if (!target.exists() || target.isDirectory()) return "not found: " + vpath;
            return readFileText(target);
        } catch (Exception e) {
            return "error: " + e.getMessage();
        }
    }

    private String listRootfsDir(String vpath) {
        if (!hasRootfsExtracted()) {
            return "No rootfs extracted. Upload bharat-os-arm64-v1.0.0.zip for full rootfs access.";
        }
        try {
            File dir = safeResolve(vpath);
            if (!dir.exists() || !dir.isDirectory()) return "not a directory: " + vpath;
            String[] names = dir.list();
            if (names == null || names.length == 0) return "(empty)";
            Arrays.sort(names);
            StringBuilder sb = new StringBuilder();
            for (String n : names) {
                File f = new File(dir, n);
                if (sb.length() > 0) sb.append('\n');
                sb.append(n).append(f.isDirectory() ? "/" : "");
            }
            return sb.toString();
        } catch (Exception e) {
            return "error: " + e.getMessage();
        }
    }

    private String writeHomeFile(String args) {
        if (!hasRootfsExtracted()) return "Upload bharat-os-arm64-v1.0.0.zip to write files into rootfs.";
        String[] p = args.split("\\s+", 2);
        if (p.length < 2) return "usage: write <filename> <text>";
        String fname = new File(p[0]).getName();
        File home = new File(rootfsDir, "home/bharat");
        home.mkdirs();
        File out = new File(home, fname);
        try (FileOutputStream fos = new FileOutputStream(out)) {
            fos.write((p[1] + "\n").getBytes(StandardCharsets.UTF_8));
            return "wrote /home/bharat/" + fname;
        } catch (Exception e) {
            return "write error: " + e.getMessage();
        }
    }

    private File safeResolve(String vpath) throws Exception {
        String rel = vpath.replace("\\", "/").replaceAll("^/+", "");
        File base = rootfsDir.getCanonicalFile();
        File target = new File(base, rel).getCanonicalFile();
        String basePath = base.getPath() + File.separator;
        if (!target.equals(base) && !target.getPath().startsWith(basePath)) {
            throw new SecurityException("sandbox violation: path escapes mounted rootfs");
        }
        return target;
    }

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

    private static void ensureDir(File d) throws java.io.IOException {
        if (d == null) return;
        if (d.exists() && !d.isDirectory()) {
            if (!d.delete()) {
                throw new java.io.IOException("Path exists as a file: " + d.getAbsolutePath());
            }
        }
        if (!d.exists() && !d.mkdirs()) {
            throw new java.io.IOException("Cannot create directory: " + d.getAbsolutePath());
        }
    }

    private static void moveFileSafely(File src, File dst) throws Exception {
        ensureDir(dst.getParentFile());
        if (dst.exists()) dst.delete();
        if (!src.renameTo(dst)) {
            try (FileInputStream fis = new FileInputStream(src)) {
                copyStreamAndHash(fis, dst);
            }
            src.delete();
        }
    }

    private static void copyDirRecursive(File src, File dst) throws Exception {
        ensureDir(dst);
        File[] items = src.listFiles();
        if (items == null) return;
        for (File item : items) {
            File target = new File(dst, item.getName());
            if (item.isDirectory()) {
                copyDirRecursive(item, target);
            } else {
                try (FileInputStream fis = new FileInputStream(item)) {
                    copyStreamAndHash(fis, target);
                }
            }
        }
    }

    private static String copyStreamAndHash(InputStream in, File dst) throws Exception {
        ensureDir(dst.getParentFile());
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

    private static String readStreamLimited(InputStream in, int maxBytes) throws Exception {
        StringBuilder sb = new StringBuilder();
        byte[] buf = new byte[4096];
        int total = 0;
        int r;
        while (total < maxBytes && (r = in.read(buf, 0, Math.min(buf.length, maxBytes - total))) > 0) {
            sb.append(new String(buf, 0, r, StandardCharsets.UTF_8));
            total += r;
        }
        return sb.toString();
    }

    private static String readFileText(File f) throws Exception {
        try (FileInputStream fis = new FileInputStream(f)) {
            return readStreamLimited(fis, 128 * 1024);
        }
    }

    private static void deleteRecursive(File f) {
        if (f == null || !f.exists()) return;
        File[] children = f.listFiles();
        if (children != null) {
            for (File c : children) deleteRecursive(c);
        }
        //noinspection ResultOfMethodCallIgnored
        f.delete();
    }
}
