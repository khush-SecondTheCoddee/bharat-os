package org.bharatos.sandbox.os;

import android.content.Context;
import android.content.SharedPreferences;

/**
 * Cryptographic panic wipe: shreds all VirtualFS blobs, destroys the AndroidKeyStore
 * master AES-256-GCM key, and clears all sandbox preferences.
 */
public final class PanicWipeManager {
    private PanicWipeManager() {}

    public static void executeCryptographicShred(Context context, BharatKernel kernel) {
        try {
            kernel.vfs.shredAll();
        } catch (Exception ignored) {
        }
        try {
            kernel.vault.destroyMasterKey();
        } catch (Exception ignored) {
        }
        try {
            SharedPreferences prefs = context.getSharedPreferences(BharatKernel.PREFS_NAME, Context.MODE_PRIVATE);
            prefs.edit().clear().commit();
        } catch (Exception ignored) {
        }
        // Re-initialize a brand-new empty Keystore key and clean VFS state
        kernel.reinitializeAfterWipe(context);
    }
}
