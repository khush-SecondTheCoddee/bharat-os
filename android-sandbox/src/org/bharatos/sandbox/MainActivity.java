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

import org.bharatos.sandbox.os.ApkManager;
import org.bharatos.sandbox.os.BharatKernel;
import org.bharatos.sandbox.os.ImageManager;
import org.bharatos.sandbox.os.OtaManager;
import org.bharatos.sandbox.ui.BharatWebViewActivity;
import org.bharatos.sandbox.ui.BootView;
import org.bharatos.sandbox.ui.HomeShellView;
import org.bharatos.sandbox.ui.ImageUploadGateView;
import org.bharatos.sandbox.ui.LockScreenView;
import org.bharatos.sandbox.ui.Theme;
import org.bharatos.sandbox.ui.apps.ApkStoreView;
import org.bharatos.sandbox.ui.apps.AppSandboxView;
import org.bharatos.sandbox.ui.apps.CalculatorView;
import org.bharatos.sandbox.ui.apps.FirewallView;
import org.bharatos.sandbox.ui.apps.ImageRunnerView;
import org.bharatos.sandbox.ui.apps.MonitorView;
import org.bharatos.sandbox.ui.apps.OtaUpdaterView;
import org.bharatos.sandbox.ui.apps.SecureNotesView;
import org.bharatos.sandbox.ui.apps.SecurityCenterView;
import org.bharatos.sandbox.ui.apps.SettingsView;
import org.bharatos.sandbox.ui.apps.TerminalView;
import org.bharatos.sandbox.ui.apps.VaultFilesView;

/**
 * Bharat-OS v6.0 Full-Screen Immersive Emulator Activity.
 * - Hides Android top status bar and bottom navigation buttons permanently.
 * - Pure upload-first OS loader + one-tap GitHub HTTPS OTA + In-OS /data/app/ APK support.
 */
public final class MainActivity extends Activity {
    private static final int REQ_PICK_IMAGE = 4001;
    private static final int REQ_PICK_APK = 4002;

    private BharatKernel kernel;
    private FrameLayout root;
    private ImageUploadGateView activeGateView;
    private ImageRunnerView activeImageView;
    private ApkStoreView activeApkView;
    private boolean inSubApp = false;
    private boolean launchingExternal = false;
    private boolean booted = false;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        kernel = BharatKernel.get(this);
        applyFlagSecure();

        root = new FrameLayout(this);
        root.setBackground(Theme.wallpaperDrawable());
        setContentView(root);
        Theme.applyImmersiveFullscreen(this);

        if (!kernel.images.hasLoadedImage()) {
            showUploadGate();
        } else {
            showBoot();
        }
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus) {
            Theme.applyImmersiveFullscreen(this);
        }
    }

    private void applyFlagSecure() {
        if (kernel.isFlagSecureEnabled()) {
            getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        } else {
            getWindow().clearFlags(WindowManager.LayoutParams.FLAG_SECURE);
        }
        if (root != null) root.setBackground(Theme.wallpaperDrawable());
        Theme.applyImmersiveFullscreen(this);
    }

    private void setScreen(View view) {
        if (!(view instanceof ImageUploadGateView)) activeGateView = null;
        if (!(view instanceof ImageRunnerView)) activeImageView = null;
        if (!(view instanceof ApkStoreView)) activeApkView = null;
        root.removeAllViews();
        root.addView(view, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
        Theme.animateIn(view);
    }

    private void showUploadGate() {
        inSubApp = false;
        booted = false;
        kernel.lock();
        activeGateView = new ImageUploadGateView(this,
                new Runnable() {
                    @Override
                    public void run() { openPicker(REQ_PICK_IMAGE); }
                },
                new Runnable() {
                    @Override
                    public void run() { startGateOtaDownload(); }
                });
        setScreen(activeGateView);
    }

    private void startGateOtaDownload() {
        final ImageUploadGateView gate = activeGateView;
        if (gate == null) return;
        gate.setBusy(true);
        gate.setProgress(0);
        gate.setStatus("Connecting to GitHub OTA channel…", false);
        new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    final OtaManager.ChannelInfo info = kernel.ota.fetchChannel();
                    runOnUiThread(new Runnable() {
                        @Override
                        public void run() {
                            if (activeGateView != null) {
                                activeGateView.setStatus("Downloading Bharat-OS v" + info.osVersionName + "…", false);
                            }
                        }
                    });
                    final ImageManager.ImportResult res = kernel.ota.downloadAndInstallOsImage(
                            info, kernel.images, 0, true, new OtaManager.ProgressListener() {
                                @Override
                                public void onProgress(final long done, final long total) {
                                    final int pct = total > 0 ? (int) ((done * 100L) / total) : 0;
                                    runOnUiThread(new Runnable() {
                                        @Override
                                        public void run() {
                                            if (activeGateView != null) {
                                                activeGateView.setProgress(pct);
                                                activeGateView.setStatus("Downloading OS… " + pct + "%", false);
                                            }
                                        }
                                    });
                                }
                            });
                    runOnUiThread(new Runnable() {
                        @Override
                        public void run() {
                            if (activeGateView != null) {
                                activeGateView.setBusy(false);
                                activeGateView.setProgress(-1);
                                if (res.success) {
                                    kernel.apks.syncOsPackageRegistry();
                                    kernel.log("OTA", "Bootstrapped OS v" + info.osVersionName + " via GitHub OTA");
                                    activeGateView.setStatus(res.message, false);
                                    showBoot();
                                } else {
                                    activeGateView.setStatus(res.message, true);
                                }
                            }
                        }
                    });
                } catch (final Exception e) {
                    runOnUiThread(new Runnable() {
                        @Override
                        public void run() {
                            if (activeGateView != null) {
                                activeGateView.setBusy(false);
                                activeGateView.setProgress(-1);
                                activeGateView.setStatus("GitHub OTA failed: " + e.getMessage(), true);
                            }
                        }
                    });
                }
            }
        }).start();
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
        if (!kernel.images.hasLoadedImage()) {
            showUploadGate();
            return;
        }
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
            public void onOpenApp(String appId) { openApp(appId); }

            @Override
            public void onLock() {
                kernel.lock();
                showLock();
            }

            @Override
            public void onUnmountImage() {
                Toast.makeText(MainActivity.this, "OS image unmounted", Toast.LENGTH_SHORT).show();
                showUploadGate();
            }

            @Override
            public void onThemeOrSecurityChanged() {
                applyFlagSecure();
                showHome();
            }
        }));
    }

    private void openPicker(int requestCode) {
        launchingExternal = true;
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("*/*");
        try {
            startActivityForResult(intent, requestCode);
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
        if (resultCode != RESULT_OK || data == null || data.getData() == null) return;

        final Uri uri = data.getData();
        final String name = queryDisplayName(uri);

        if (requestCode == REQ_PICK_IMAGE) {
            final boolean wasOnGate = (activeGateView != null);
            if (activeGateView != null) {
                activeGateView.setBusy(true);
                activeGateView.setStatus("Inspecting & verifying " + name + "…", false);
            }
            new Thread(new Runnable() {
                @Override
                public void run() {
                    final ImageManager.ImportResult res = kernel.images.importImageUri(uri, name);
                    runOnUiThread(new Runnable() {
                        @Override
                        public void run() {
                            if (wasOnGate && activeGateView != null) {
                                activeGateView.setBusy(false);
                                if (res.success) {
                                    kernel.apks.syncOsPackageRegistry();
                                    kernel.log("IMG", "Loaded " + name);
                                    activeGateView.setStatus(res.message, false);
                                    Toast.makeText(MainActivity.this, "OS Image Loaded — Booting…", Toast.LENGTH_SHORT).show();
                                    showBoot();
                                } else {
                                    activeGateView.setStatus(res.message, true);
                                }
                            } else if (activeImageView != null) {
                                activeImageView.appendExternalResult(res.message, res.success);
                            }
                        }
                    });
                }
            }).start();
        } else if (requestCode == REQ_PICK_APK) {
            new Thread(new Runnable() {
                @Override
                public void run() {
                    try {
                        final ApkManager.ApkRecord rec = kernel.apks.importAndAuditApk(uri, name);
                        kernel.log("APK", "Installed " + rec.packageName + " -> " + rec.osInstallPath);
                        runOnUiThread(new Runnable() {
                            @Override
                            public void run() {
                                Toast.makeText(MainActivity.this,
                                        "Installed " + rec.label + " into " + rec.osInstallPath, Toast.LENGTH_SHORT).show();
                                if (activeApkView != null) activeApkView.refresh();
                            }
                        });
                    } catch (final Exception e) {
                        runOnUiThread(new Runnable() {
                            @Override
                            public void run() {
                                Toast.makeText(MainActivity.this, "APK Error: " + e.getMessage(), Toast.LENGTH_LONG).show();
                            }
                        });
                    }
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
            case "monitor":
                setScreen(new MonitorView(this, kernel, back));
                break;
            case "ota":
                setScreen(new OtaUpdaterView(this, kernel, back, new Runnable() {
                    @Override
                    public void run() { showBoot(); }
                }));
                break;
            case "apks":
                activeApkView = new ApkStoreView(this, kernel, back, new Runnable() {
                    @Override
                    public void run() { openPicker(REQ_PICK_APK); }
                });
                setScreen(activeApkView);
                break;
            case "image":
                activeImageView = new ImageRunnerView(this, kernel, back,
                        new Runnable() {
                            @Override
                            public void run() { openPicker(REQ_PICK_IMAGE); }
                        },
                        new Runnable() {
                            @Override
                            public void run() {
                                Toast.makeText(MainActivity.this, "OS image unmounted", Toast.LENGTH_SHORT).show();
                                showUploadGate();
                            }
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
                        kernel.images.unloadImage();
                        Toast.makeText(MainActivity.this, "Vault & OS image wiped", Toast.LENGTH_LONG).show();
                        showUploadGate();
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
        Theme.applyImmersiveFullscreen(this);
        launchingExternal = false;
        if (!kernel.images.hasLoadedImage()) {
            if (activeGateView == null) showUploadGate();
            return;
        }
        if (booted && !kernel.isUnlocked()) {
            showLock();
        } else if (activeApkView != null) {
            activeApkView.refresh();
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
