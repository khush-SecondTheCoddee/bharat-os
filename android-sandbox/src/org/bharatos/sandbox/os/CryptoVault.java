package org.bharatos.sandbox.os;

import android.content.Context;
import android.content.pm.PackageManager;
import android.os.Build;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyInfo;
import android.security.keystore.KeyProperties;
import android.util.Base64;

import java.nio.charset.StandardCharsets;
import java.security.KeyStore;
import java.security.MessageDigest;
import java.security.SecureRandom;

import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.PBEKeySpec;

/**
 * Hardware-backed cryptographic vault for Bharat-OS.
 * - Uses AES-256-GCM with fresh 12-byte IVs and 128-bit auth tags.
 * - Attempts StrongBox backing first, falling back cleanly to ARM TrustZone TEE on Samsung A53.
 * - Uses PBKDF2WithHmacSHA256 (120,000 iterations) + constant-time comparison for OS PINs.
 */
public final class CryptoVault {
    public static final String KEY_ALIAS = "bharatos_master_aes256_v1";
    private static final String ANDROID_KEYSTORE = "AndroidKeyStore";
    private static final String CIPHER_ALGO = "AES/GCM/NoPadding";
    private static final byte FORMAT_VERSION = 0x01;
    private static final int GCM_IV_LEN = 12;
    private static final int GCM_TAG_BITS = 128;
    private static final int PBKDF2_ITERATIONS = 120_000;
    private static final int PBKDF2_KEY_BITS = 256;

    private final SecureRandom rng = new SecureRandom();
    private final boolean strongBoxAvailable;
    private String backingLabel = "Software";

    public CryptoVault(Context context) {
        this.strongBoxAvailable = Build.VERSION.SDK_INT >= Build.VERSION_CODES.P
                && context.getPackageManager().hasSystemFeature(PackageManager.FEATURE_STRONGBOX_KEYSTORE);
        ensureKey();
    }

    public synchronized SecretKey ensureKey() {
        try {
            KeyStore ks = KeyStore.getInstance(ANDROID_KEYSTORE);
            ks.load(null);
            if (ks.containsAlias(KEY_ALIAS)) {
                SecretKey key = (SecretKey) ks.getKey(KEY_ALIAS, null);
                inspectBacking(key);
                return key;
            }
            if (strongBoxAvailable && Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                try {
                    SecretKey sbKey = generateKey(true);
                    inspectBacking(sbKey);
                    return sbKey;
                } catch (Exception ignored) {
                    // Fall back to TEE when StrongBox key generation is unavailable on device firmware
                }
            }
            SecretKey teeKey = generateKey(false);
            inspectBacking(teeKey);
            return teeKey;
        } catch (Exception e) {
            throw new IllegalStateException("Bharat-OS CryptoVault initialization failed", e);
        }
    }

    private SecretKey generateKey(boolean useStrongBox) throws Exception {
        KeyGenerator kg = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE);
        KeyGenParameterSpec.Builder builder = new KeyGenParameterSpec.Builder(
                KEY_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .setRandomizedEncryptionRequired(true);
        if (useStrongBox && Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            builder.setIsStrongBoxBacked(true);
        }
        kg.init(builder.build());
        return kg.generateKey();
    }

    private void inspectBacking(SecretKey key) {
        try {
            javax.crypto.SecretKeyFactory factory = javax.crypto.SecretKeyFactory.getInstance(
                    key.getAlgorithm(), ANDROID_KEYSTORE);
            KeyInfo info = (KeyInfo) factory.getKeySpec(key, KeyInfo.class);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                int level = info.getSecurityLevel();
                if (level == KeyProperties.SECURITY_LEVEL_STRONGBOX) {
                    backingLabel = "StrongBox HSM";
                } else if (level == KeyProperties.SECURITY_LEVEL_TRUSTED_ENVIRONMENT) {
                    backingLabel = "ARM TrustZone TEE";
                } else {
                    backingLabel = "Android Keystore";
                }
            } else {
                backingLabel = info.isInsideSecureHardware() ? "ARM TrustZone TEE" : "Android Keystore";
            }
        } catch (Exception ignored) {
            backingLabel = "Android Keystore";
        }
    }

    public String getBackingLabel() {
        return backingLabel;
    }

    public boolean isHardwareBacked() {
        return backingLabel.contains("TEE") || backingLabel.contains("StrongBox");
    }

    /**
     * Envelope: [version(1)][ivLen(1)][iv(12)][ciphertext+gcmTag]
     */
    public byte[] encrypt(byte[] plaintext) {
        try {
            SecretKey key = ensureKey();
            Cipher cipher = Cipher.getInstance(CIPHER_ALGO);
            cipher.init(Cipher.ENCRYPT_MODE, key);
            byte[] iv = cipher.getIV();
            byte[] ct = cipher.doFinal(plaintext);
            byte[] out = new byte[2 + iv.length + ct.length];
            out[0] = FORMAT_VERSION;
            out[1] = (byte) iv.length;
            System.arraycopy(iv, 0, out, 2, iv.length);
            System.arraycopy(ct, 0, out, 2 + iv.length, ct.length);
            return out;
        } catch (Exception e) {
            throw new IllegalStateException("Encryption failed", e);
        }
    }

    public byte[] decrypt(byte[] envelope) {
        try {
            if (envelope == null || envelope.length < 2 + GCM_IV_LEN + 16) {
                throw new IllegalArgumentException("Corrupt ciphertext envelope");
            }
            if (envelope[0] != FORMAT_VERSION) {
                throw new IllegalArgumentException("Unsupported envelope version: " + envelope[0]);
            }
            int ivLen = envelope[1] & 0xFF;
            if (ivLen != GCM_IV_LEN || 2 + ivLen >= envelope.length) {
                throw new IllegalArgumentException("Invalid IV length");
            }
            byte[] iv = new byte[ivLen];
            System.arraycopy(envelope, 2, iv, 0, ivLen);
            int ctLen = envelope.length - 2 - ivLen;
            byte[] ct = new byte[ctLen];
            System.arraycopy(envelope, 2 + ivLen, ct, 0, ctLen);

            SecretKey key = ensureKey();
            Cipher cipher = Cipher.getInstance(CIPHER_ALGO);
            cipher.init(Cipher.DECRYPT_MODE, key, new GCMParameterSpec(GCM_TAG_BITS, iv));
            return cipher.doFinal(ct);
        } catch (Exception e) {
            throw new IllegalStateException("Decryption/auth tag check failed", e);
        }
    }

    public synchronized void destroyMasterKey() {
        try {
            KeyStore ks = KeyStore.getInstance(ANDROID_KEYSTORE);
            ks.load(null);
            if (ks.containsAlias(KEY_ALIAS)) {
                ks.deleteEntry(KEY_ALIAS);
            }
        } catch (Exception ignored) {
        }
    }

    public byte[] randomBytes(int length) {
        byte[] b = new byte[length];
        rng.nextBytes(b);
        return b;
    }

    public String derivePinRecord(String pin) {
        byte[] salt = randomBytes(16);
        byte[] hash = pbkdf2(pin, salt, PBKDF2_ITERATIONS);
        return PBKDF2_ITERATIONS + ":"
                + Base64.encodeToString(salt, Base64.NO_WRAP) + ":"
                + Base64.encodeToString(hash, Base64.NO_WRAP);
    }

    public boolean verifyPinRecord(String pin, String record) {
        if (pin == null || record == null) return false;
        String[] parts = record.split(":");
        if (parts.length != 3) return false;
        try {
            int iters = Integer.parseInt(parts[0]);
            byte[] salt = Base64.decode(parts[1], Base64.NO_WRAP);
            byte[] expected = Base64.decode(parts[2], Base64.NO_WRAP);
            byte[] actual = pbkdf2(pin, salt, iters);
            return MessageDigest.isEqual(expected, actual);
        } catch (Exception e) {
            return false;
        }
    }

    private byte[] pbkdf2(String pin, byte[] salt, int iterations) {
        char[] chars = pin.toCharArray();
        try {
            PBEKeySpec spec = new PBEKeySpec(chars, salt, iterations, PBKDF2_KEY_BITS);
            SecretKeyFactory skf = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256");
            return skf.generateSecret(spec).getEncoded();
        } catch (Exception e) {
            throw new IllegalStateException("PBKDF2 failed", e);
        } finally {
            java.util.Arrays.fill(chars, '\0');
        }
    }

    public static String sha256Hex(byte[] data) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] digest = md.digest(data);
            StringBuilder sb = new StringBuilder(digest.length * 2);
            for (byte b : digest) {
                sb.append(String.format("%02x", b));
            }
            return sb.toString();
        } catch (Exception e) {
            return "error";
        }
    }

    public static String sha256Hex(String text) {
        return sha256Hex(text.getBytes(StandardCharsets.UTF_8));
    }
}
