package org.bharatos.sandbox;

import android.app.Activity;
import android.content.Intent;
import android.database.Cursor;
import android.net.Uri;
import android.os.Bundle;
import android.provider.OpenableColumns;
import android.view.View;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.Toast;

import org.bharatos.sandbox.os.BharatKernel;
import org.bharatos.sandbox.ui.BharatWebViewActivity;
import org.bharatos.sandbox.ui.BootView;
import org.bharatos.sandbox.ui.HomeShellView;
import org.bharatos.sandbox.ui.LockScreenView;
import org.bharatos.sandbox.ui.Theme;
import org.bharatos.sandbox.ui.apps.AppSandboxView;
import org.bharatos.sandbox.ui.apps.CalculatorView;
import org.bharatos.sandbox.ui.apps.FirewallView;
import org.bharatos.sandbox.ui.apps.ImageRunnerView;
import org.bharatos.sandbox.ui.apps.SecureNotesView;
import org.bharatos.sandbox.ui.apps.SecurityCenterView;
import org.bharatos.sandbox.ui.apps.SettingsView;
import org.bharatos.sandbox.ui.apps.TerminalView;
import org.bharatos.sandbox.ui.apps.VaultFilesView;

/**
 * MainActivity hosting the sandboxed Bharat-OS runtime.
 * Enforces FLAG_SECURE, verified boot flow, PBKDF2 lock screen, and auto-lock on backgrounding.
 */
public final class MainActivity extends Activity {
    private static final int REQ_PICK_IMAGE = 4001;

    private BharatKernel kernel;
    private FrameLayout root;
    private ImageRunnerView activeImageView;
    private boolean inSubApp = false;
    private boolean launchingExternal = false;
    private boolean booted = false;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        kernel = BharatKernel.get(this);
        applyFlagSecure();

        root = new FrameLayout(this);
        root.setBackgroundColor(Theme.BG);
        setContentView(root);

        showBoot();
    }

    private void applyFlagSecure() {
        if (kernel.isFlagSecureEnabled()) {
            getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        } else {
            getWindow().clearFlags(WindowManager.LayoutParams.FLAG_SECURE);
        }
    }

    private void setScreen(View view) {
        if (!(view instanceof ImageRunnerView)) {
            activeImageView = null;
        }
        root.removeAllViews();
        root.addView(view, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
    }

    private void showBoot() {
        inSubApp = false;
        setScreen(new BootView(this, kernel, new Runnable() {
            @Override
            public void run() {
                booted = true;
                showLock();
            }
        }));
    }

    private void showLock() {
        inSubApp = false;
        setScreen(new LockScreenView(this, kernel, new LockScreenView.Listener() {
            @Override
            public void onUnlocked(boolean duressReset) {
                if (duressReset) {
                    Toast.makeText(MainActivity.this,
                            "Vault wiped. Initialize a fresh PIN.", Toast.LENGTH_LONG).show();
                    showLock();
                } else {
                    showHome();
                }
            }
        }));
    }

    private void showHome() {
        inSubApp = false;
        setScreen(new HomeShellView(this, kernel, new HomeShellView.LauncherListener() {
            @Override
            public void onOpenApp(String appId) {
                openApp(appId);
            }

            @Override
            public void onLock() {
                kernel.lock();
                showLock();
            }
        }));
    }

    private void openImagePicker() {
        launchingExternal = true;
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("*/*");
        try {
            startActivityForResult(intent, REQ_PICK_IMAGE);
        } catch (Exception e) {
            launchingExternal = false;
            Toast.makeText(this, "No document picker available", Toast.LENGTH_SHORT).show();
        }
    }

    private String queryDisplayName(Uri uri) {
        try (Cursor c = getContentResolver().query(uri, null, null, null, null)) {
            if (c != null && c.moveToFirst()) {
                int idx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME);
                if (idx >= 0) return c.getString(idx);
            }
        } catch (Exception ignored) {
        }
        return uri.getLastPathSegment();
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        launchingExternal = false;
        if (requestCode == REQ_PICK_IMAGE && resultCode == RESULT_OK && data != null && data.getData() != null) {
            final Uri uri = data.getData();
            final String name = queryDisplayName(uri);
            new Thread(new Runnable() {
                @Override
                public void run() {
                    final String res = kernel.images.importImageUri(uri, name);
                    runOnUiThread(new Runnable() {
                        @Override
                        public void run() {
                            if (activeImageView != null) {
                                activeImageView.appendExternalResult(res);
                            }
                        }
                    });
                }
            }).start();
        }
    }

    private void openApp(String id) {
        Runnable back = new Runnable() {
            @Override
            public void run() { showHome(); }
        };
        if ("browser".equals(id)) {
            launchingExternal = true;
            startActivity(new Intent(this, BharatWebViewActivity.class));
            return;
        }
        inSubApp = true;
        kernel.markRunning(id, true);
        switch (id) {
            case "image":
                activeImageView = new ImageRunnerView(this, kernel, back, new Runnable() {
                    @Override
                    public void run() { openImagePicker(); }
                });
                setScreen(activeImageView);
                break;
            case "vault":
                setScreen(new VaultFilesView(this, kernel, back));
                break;
            case "notes":
                setScreen(new SecureNotesView(this, kernel, back));
                break;
            case "firewall":
                setScreen(new FirewallView(this, kernel, back));
                break;
            case "security":
                setScreen(new SecurityCenterView(this, kernel, back, new Runnable() {
                    @Override
                    public void run() {
                        Toast.makeText(MainActivity.this, "Bharat-OS shredded & reset", Toast.LENGTH_LONG).show();
                        showLock();
                    }
                }));
                break;
            case "terminal":
                setScreen(new TerminalView(this, kernel, back, new Runnable() {
                    @Override
                    public void run() {
                        kernel.lock();
                        showLock();
                    }
                }));
                break;
            case "sandbox":
                setScreen(new AppSandboxView(this, kernel, back));
                break;
            case "calc":
                setScreen(new CalculatorView(this, back));
                break;
            case "settings":
                setScreen(new SettingsView(this, kernel, back, new Runnable() {
                    @Override
                    public void run() { applyFlagSecure(); }
                }, new Runnable() {
                    @Override
                    public void run() {
                        kernel.lock();
                        showLock();
                    }
                }));
                break;
            default:
                showHome();
        }
    }

    @Override
    protected void onPause() {
        super.onPause();
        if (booted && !launchingExternal && kernel.isUnlocked() && kernel.isAutoLockOnPause()) {
            kernel.lock();
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        launchingExternal = false;
        if (booted && !kernel.isUnlocked()) {
            showLock();
        }
    }

    @Override
    public void onBackPressed() {
        if (inSubApp) {
            showHome();
        } else {
            super.onBackPressed();
        }
    }
}
