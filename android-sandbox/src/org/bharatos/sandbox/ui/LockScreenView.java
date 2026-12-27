package org.bharatos.sandbox.ui;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.bharatos.sandbox.os.BharatKernel;

/**
 * Real PBKDF2-HMAC-SHA256 Lock Screen & First-Boot PIN Setup.
 * Includes progressive lockout, duress panic wipe, and clean 120Hz keypad.
 */
public final class LockScreenView extends LinearLayout {
    public interface Listener {
        void onUnlocked(boolean duressReset);
    }

    private final Context ctx;
    private final BharatKernel kernel;
    private final Listener listener;
    private final StringBuilder entered = new StringBuilder();
    private final boolean setupMode;
    private String firstPin = null;

    private TextView titleView;
    private TextView statusView;
    private TextView dotsView;
    private TextView submitBtn;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private Runnable lockoutTick;

    public LockScreenView(Context ctx, BharatKernel kernel, Listener listener) {
        super(ctx);
        this.ctx = ctx;
        this.kernel = kernel;
        this.listener = listener;
        this.setupMode = !kernel.hasPinConfigured();

        setOrientation(VERTICAL);
        setGravity(Gravity.CENTER_HORIZONTAL);
        setBackgroundColor(Theme.BG);
        setPadding(Theme.dp(ctx, 24), Theme.dp(ctx, 36), Theme.dp(ctx, 24), Theme.dp(ctx, 24));

        addView(Theme.pill(ctx,
                setupMode ? "FIRST-BOOT PROVISIONING" : "LOCKED  •  AES-256-GCM",
                Theme.withAlpha(Theme.SAFFRON, 40), Theme.SAFFRON));

        titleView = Theme.label(ctx,
                setupMode ? "Create Bharat-OS PIN" : "Enter OS Passcode",
                24, Theme.TEXT, true);
        titleView.setGravity(Gravity.CENTER);
        LayoutParams tLp = new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
        tLp.topMargin = Theme.dp(ctx, 20);
        addView(titleView, tLp);

        statusView = Theme.label(ctx,
                setupMode ? "Set a 6+ digit PIN (PBKDF2 120k + CSPRNG salt)"
                        : "Key backend: " + kernel.vault.getBackingLabel(),
                12, Theme.MUTED, false);
        statusView.setGravity(Gravity.CENTER);
        LayoutParams sLp = new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
        sLp.topMargin = Theme.dp(ctx, 6);
        addView(statusView, sLp);

        dotsView = Theme.mono(ctx, "○ ○ ○ ○ ○ ○", 22, Theme.TEXT);
        dotsView.setGravity(Gravity.CENTER);
        dotsView.setBackground(Theme.roundBg(Theme.SURFACE, Theme.BORDER, 16, ctx));
        dotsView.setPadding(Theme.dp(ctx, 20), Theme.dp(ctx, 16), Theme.dp(ctx, 20), Theme.dp(ctx, 16));
        LayoutParams dLp = new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
        dLp.topMargin = Theme.dp(ctx, 24);
        dLp.bottomMargin = Theme.dp(ctx, 20);
        addView(dotsView, dLp);

        String[][] rows = {
                {"1", "2", "3"},
                {"4", "5", "6"},
                {"7", "8", "9"},
                {"CLR", "0", "⌫"}
        };
        for (String[] row : rows) {
            LinearLayout r = new LinearLayout(ctx);
            r.setOrientation(HORIZONTAL);
            r.setGravity(Gravity.CENTER);
            LayoutParams rLp = new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
            rLp.bottomMargin = Theme.dp(ctx, 12);
            for (final String key : row) {
                TextView btn = Theme.label(ctx, key, key.length() > 1 ? 14 : 22,
                        key.equals("CLR") ? Theme.DANGER : Theme.TEXT, true);
                btn.setGravity(Gravity.CENTER);
                btn.setBackground(Theme.roundBg(Theme.CARD, Theme.BORDER, 20, ctx));
                LayoutParams bLp = new LayoutParams(0, Theme.dp(ctx, 62), 1f);
                bLp.leftMargin = Theme.dp(ctx, 6);
                bLp.rightMargin = Theme.dp(ctx, 6);
                btn.setOnClickListener(new OnClickListener() {
                    @Override
                    public void onClick(View v) { onKey(key); }
                });
                r.addView(btn, bLp);
            }
            addView(r, rLp);
        }

        submitBtn = Theme.button(ctx, setupMode ? "Continue" : "Unlock Bharat-OS",
                Theme.SAFFRON, 0xFF0A0E14, new OnClickListener() {
                    @Override
                    public void onClick(View v) { onSubmit(); }
                });
        LayoutParams subLp = new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
        subLp.topMargin = Theme.dp(ctx, 8);
        addView(submitBtn, subLp);

        TextView note = Theme.label(ctx,
                "No backdoor PIN exists. Forgetting your PIN prevents decrypting VirtualFS.",
                11, Theme.MUTED, false);
        note.setGravity(Gravity.CENTER);
        LayoutParams nLp = new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
        nLp.topMargin = Theme.dp(ctx, 16);
        addView(note, nLp);

        updateDots();
        startLockoutMonitorIfNeeded();
    }

    private void onKey(String key) {
        if (key.equals("CLR")) {
            entered.setLength(0);
        } else if (key.equals("⌫")) {
            if (entered.length() > 0) entered.deleteCharAt(entered.length() - 1);
        } else if (entered.length() < 12) {
            entered.append(key);
        }
        updateDots();
    }

    private void updateDots() {
        StringBuilder sb = new StringBuilder();
        int total = Math.max(6, entered.length());
        for (int i = 0; i < total; i++) {
            if (i > 0) sb.append(' ');
            sb.append(i < entered.length() ? '●' : '○');
        }
        dotsView.setText(sb.toString());
    }

    private void onSubmit() {
        String pin = entered.toString();
        if (setupMode) {
            if (pin.length() < 6) {
                statusView.setText("PIN must be at least 6 digits.");
                statusView.setTextColor(Theme.WARNING);
                return;
            }
            if (firstPin == null) {
                firstPin = pin;
                entered.setLength(0);
                updateDots();
                titleView.setText("Confirm Your PIN");
                statusView.setText("Re-enter the same PIN to seal the encrypted Vault");
                statusView.setTextColor(Theme.EMERALD);
                submitBtn.setText("Seal & Boot Bharat-OS");
            } else {
                if (!firstPin.equals(pin)) {
                    firstPin = null;
                    entered.setLength(0);
                    updateDots();
                    titleView.setText("Create Bharat-OS PIN");
                    statusView.setText("PINs did not match — try again.");
                    statusView.setTextColor(Theme.DANGER);
                    submitBtn.setText("Continue");
                    return;
                }
                kernel.setPin(pin);
                kernel.verifyPin(ctx, pin);
                listener.onUnlocked(false);
            }
            return;
        }

        if (kernel.getLockoutRemainingSeconds() > 0) {
            startLockoutMonitorIfNeeded();
            return;
        }
        if (pin.length() < 4) {
            statusView.setText("Enter your OS PIN.");
            statusView.setTextColor(Theme.WARNING);
            return;
        }
        String res = kernel.verifyPin(ctx, pin);
        entered.setLength(0);
        updateDots();
        if ("OK".equals(res)) {
            listener.onUnlocked(false);
        } else if ("DURESS".equals(res) || "WIPE".equals(res)) {
            listener.onUnlocked(true);
        } else if ("LOCKED".equals(res)) {
            startLockoutMonitorIfNeeded();
        } else {
            int fails = kernel.getFailedAttempts();
            int max = kernel.getAutoWipeThreshold();
            statusView.setText("Incorrect PIN (" + fails + (max > 0 ? "/" + max : "") + " attempts)");
            statusView.setTextColor(Theme.DANGER);
            if (kernel.getLockoutRemainingSeconds() > 0) {
                startLockoutMonitorIfNeeded();
            }
        }
    }

    private void startLockoutMonitorIfNeeded() {
        long rem = kernel.getLockoutRemainingSeconds();
        if (rem <= 0) return;
        statusView.setText("Too many attempts — retry in " + rem + "s");
        statusView.setTextColor(Theme.DANGER);
        submitBtn.setEnabled(false);
        if (lockoutTick != null) handler.removeCallbacks(lockoutTick);
        lockoutTick = new Runnable() {
            @Override
            public void run() {
                long r = kernel.getLockoutRemainingSeconds();
                if (r > 0) {
                    statusView.setText("Too many attempts — retry in " + r + "s");
                    handler.postDelayed(this, 1000L);
                } else {
                    statusView.setText("Enter your OS PIN");
                    statusView.setTextColor(Theme.MUTED);
                    submitBtn.setEnabled(true);
                }
            }
        };
        handler.postDelayed(lockoutTick, 1000L);
    }

    @Override
    protected void onDetachedFromWindow() {
        super.onDetachedFromWindow();
        if (lockoutTick != null) handler.removeCallbacks(lockoutTick);
    }
}
