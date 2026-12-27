package org.bharatos.sandbox.os;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

/**
 * Sandboxed encrypted virtual filesystem stored exclusively inside noBackupFilesDir().
 * Every file blob and the directory index are encrypted via CryptoVault (AES-256-GCM).
 */
public final class VirtualFS {
    public static final class Entry {
        public final String id;
        public final String path;
        public final String category; // "file" or "note"
        public final long plainSize;
        public final long cipherSize;
        public final String sha256;
        public final long updatedAt;

        public Entry(String id, String path, String category, long plainSize,
                     long cipherSize, String sha256, long updatedAt) {
            this.id = id;
            this.path = path;
            this.category = category;
            this.plainSize = plainSize;
            this.cipherSize = cipherSize;
            this.sha256 = sha256;
            this.updatedAt = updatedAt;
        }
    }

    private final File rootDir;
    private final File indexFile;
    private final CryptoVault vault;
    private final List<Entry> entries = new ArrayList<>();
    private final SecureRandom rng = new SecureRandom();

    public VirtualFS(Context context, CryptoVault vault) {
        this.vault = vault;
        this.rootDir = new File(context.getNoBackupFilesDir(), "bharatos_vfs");
        if (!rootDir.exists()) {
            rootDir.mkdirs();
        }
        this.indexFile = new File(rootDir, "index.bos");
        loadIndex();
    }

    public synchronized void loadIndex() {
        entries.clear();
        if (!indexFile.exists()) {
            return;
        }
        try {
            byte[] enc = readRaw(indexFile);
            byte[] dec = vault.decrypt(enc);
            JSONArray arr = new JSONArray(new String(dec, StandardCharsets.UTF_8));
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.getJSONObject(i);
                entries.add(new Entry(
                        o.getString("id"),
                        o.getString("path"),
                        o.optString("category", "file"),
                        o.optLong("plainSize", 0),
                        o.optLong("cipherSize", 0),
                        o.optString("sha256", ""),
                        o.optLong("updatedAt", 0)
                ));
            }
        } catch (Exception ignored) {
            // If master key changed or index corrupt, start fresh
            entries.clear();
        }
    }

    private void saveIndex() {
        try {
            JSONArray arr = new JSONArray();
            for (Entry e : entries) {
                JSONObject o = new JSONObject();
                o.put("id", e.id);
                o.put("path", e.path);
                o.put("category", e.category);
                o.put("plainSize", e.plainSize);
                o.put("cipherSize", e.cipherSize);
                o.put("sha256", e.sha256);
                o.put("updatedAt", e.updatedAt);
                arr.put(o);
            }
            byte[] enc = vault.encrypt(arr.toString().getBytes(StandardCharsets.UTF_8));
            writeRaw(indexFile, enc);
        } catch (Exception e) {
            throw new IllegalStateException("Failed saving encrypted VFS index", e);
        }
    }

    public synchronized Entry writeText(String path, String content, String category) {
        String normalized = normalizePath(path);
        byte[] plain = content.getBytes(StandardCharsets.UTF_8);
        byte[] cipher = vault.encrypt(plain);
        String sha = CryptoVault.sha256Hex(plain);
        long now = System.currentTimeMillis();

        Entry existing = findByPath(normalized);
        String id = existing != null ? existing.id : randomId();
        File blob = new File(rootDir, id + ".enc");
        writeRaw(blob, cipher);

        Entry updated = new Entry(id, normalized, category, plain.length, cipher.length, sha, now);
        if (existing != null) {
            entries.remove(existing);
        }
        entries.add(updated);
        saveIndex();
        return updated;
    }

    public synchronized String readText(String path) {
        Entry e = findByPath(normalizePath(path));
        if (e == null) return null;
        File blob = new File(rootDir, e.id + ".enc");
        if (!blob.exists()) return null;
        byte[] dec = vault.decrypt(readRaw(blob));
        return new String(dec, StandardCharsets.UTF_8);
    }

    public synchronized byte[] readCipherBytes(String path) {
        Entry e = findByPath(normalizePath(path));
        if (e == null) return null;
        File blob = new File(rootDir, e.id + ".enc");
        if (!blob.exists()) return null;
        return readRaw(blob);
    }

    public synchronized boolean delete(String path) {
        Entry e = findByPath(normalizePath(path));
        if (e == null) return false;
        File blob = new File(rootDir, e.id + ".enc");
        shredFile(blob);
        entries.remove(e);
        saveIndex();
        return true;
    }

    public synchronized List<Entry> list(String categoryFilter) {
        List<Entry> out = new ArrayList<>();
        for (Entry e : entries) {
            if (categoryFilter == null || categoryFilter.equals(e.category)) {
                out.add(e);
            }
        }
        Collections.sort(out, new Comparator<Entry>() {
            @Override
            public int compare(Entry a, Entry b) {
                return Long.compare(b.updatedAt, a.updatedAt);
            }
        });
        return out;
    }

    public synchronized Entry findByPath(String path) {
        String norm = normalizePath(path);
        for (Entry e : entries) {
            if (e.path.equals(norm)) return e;
        }
        return null;
    }

    public synchronized long getTotalPlainBytes() {
        long sum = 0;
        for (Entry e : entries) sum += e.plainSize;
        return sum;
    }

    public synchronized long getTotalCipherBytes() {
        long sum = 0;
        for (Entry e : entries) sum += e.cipherSize;
        return sum;
    }

    public synchronized int getFileCount() {
        return entries.size();
    }

    public synchronized void seedDefaultsIfEmpty() {
        if (!entries.isEmpty()) return;
        writeText("/system/README.txt",
                "Welcome to Bharat-OS v1.0.0 (Indra-Hardened)\n"
                        + "---------------------------------------------\n"
                        + "Target Device: Samsung Galaxy A53 5G (Exynos 1280)\n"
                        + "Encryption: AES-256-GCM (" + vault.getBackingLabel() + ")\n"
                        + "Storage: Sandboxed noBackupFilesDir (Knox 0x0 Intact)\n\n"
                        + "Every file and note stored here is encrypted with a fresh\n"
                        + "12-byte IV and authenticated with a 128-bit GCM tag.",
                "file");
        writeText("/system/policy.json",
                "{\n"
                        + "  \"cleartextHttp\": false,\n"
                        + "  \"trackerBlocking\": true,\n"
                        + "  \"cookiesAllowed\": false,\n"
                        + "  \"backupExtraction\": false,\n"
                        + "  \"flagSecure\": true,\n"
                        + "  \"defaultDenyPermissions\": true\n"
                        + "}",
                "file");
        writeText("/notes/Welcome Note",
                "Your private notes inside Bharat-OS are encrypted at rest with AES-256-GCM. "
                        + "No Android app, cloud backup, or Samsung Smart Switch transfer can read them.",
                "note");
    }

    public synchronized void shredAll() {
        File[] files = rootDir.listFiles();
        if (files != null) {
            for (File f : files) {
                shredFile(f);
            }
        }
        entries.clear();
    }

    private void shredFile(File file) {
        if (!file.exists()) return;
        try {
            long len = file.length();
            if (len > 0 && len < 16 * 1024 * 1024) {
                byte[] zeros = new byte[(int) Math.min(len, 4096)];
                FileOutputStream fos = new FileOutputStream(file);
                long remaining = len;
                while (remaining > 0) {
                    rng.nextBytes(zeros);
                    int n = (int) Math.min(remaining, zeros.length);
                    fos.write(zeros, 0, n);
                    remaining -= n;
                }
                fos.flush();
                fos.close();
            }
        } catch (Exception ignored) {
        }
        //noinspection ResultOfMethodCallIgnored
        file.delete();
    }

    public File getRootDir() {
        return rootDir;
    }

    private String normalizePath(String raw) {
        String p = raw == null ? "" : raw.trim().replace("\\", "/");
        if (p.isEmpty()) p = "/untitled.txt";
        if (!p.startsWith("/")) p = "/" + p;
        while (p.contains("//")) p = p.replace("//", "/");
        if (p.contains("..")) p = p.replace("..", "_");
        return p;
    }

    private String randomId() {
        byte[] b = new byte[8];
        rng.nextBytes(b);
        StringBuilder sb = new StringBuilder("obj_");
        for (byte x : b) sb.append(String.format(Locale.US, "%02x", x));
        return sb.toString();
    }

    private byte[] readRaw(File f) {
        try {
            FileInputStream fis = new FileInputStream(f);
            byte[] buf = new byte[(int) f.length()];
            int off = 0;
            while (off < buf.length) {
                int r = fis.read(buf, off, buf.length - off);
                if (r <= 0) break;
                off += r;
            }
            fis.close();
            return buf;
        } catch (Exception e) {
            throw new IllegalStateException("Read error: " + f.getName(), e);
        }
    }

    private void writeRaw(File f, byte[] data) {
        try {
            FileOutputStream fos = new FileOutputStream(f);
            fos.write(data);
            fos.flush();
            fos.close();
        } catch (Exception e) {
            throw new IllegalStateException("Write error: " + f.getName(), e);
        }
    }
}
