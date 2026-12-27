package org.bharatos.sandbox.ui;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.bharatos.sandbox.os.BharatKernel;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/**
 * Realistic full-screen smartphone lock screen (One UI 7 / Pixel inspired).
 * Circular frosted-glass PIN keys, huge clock, PBKDF2-120k, progressive lockout, duress wipe.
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
        setBackground(Theme.wallpaperDrawable());
        setPadding(Theme.dp(ctx, 28), Theme.dp(ctx, 54), Theme.dp(ctx, 28), Theme.dp(ctx, 28));

        Date now = new Date();
        TextView bigClock = Theme.label(ctx, new SimpleDateFormat("HH:mm", Locale.US).format(now), 64, Theme.TEXT, false);
        bigClock.setGravity(Gravity.CENTER);
        bigClock.setLetterSpacing(-0.02f);
        addView(bigClock);

        TextView dateTv = Theme.label(ctx, new SimpleDateFormat("EEEE, d MMMM", Locale.US).format(now), 14, Theme.MUTED, false);
        dateTv.setGravity(Gravity.CENTER);
        addView(dateTv);

        titleView = Theme.label(ctx,
                setupMode ? "Create OS Passcode" : "Unlock Bharat-OS",
                16, Theme.TEXT, true);
        LayoutParams tLp = new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
        tLp.topMargin = Theme.dp(ctx, 22);
        addView(titleView, tLp);

        statusView = Theme.label(ctx,
                setupMode ? "Set 6+ digits (PBKDF2-120k + CSPRNG salt)"
                        : kernel.vault.getBackingLabel() + "  •  AES-256-GCM",
                11.5f, Theme.MUTED, false);
        statusView.setGravity(Gravity.CENTER);
        LayoutParams sLp = new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
        sLp.topMargin = Theme.dp(ctx, 4);
        addView(statusView, sLp);

        dotsView = Theme.mono(ctx, "○ ○ ○ ○ ○ ○", 22, Theme.TEXT);
        dotsView.setGravity(Gravity.CENTER);
        LayoutParams dLp = new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
        dLp.topMargin = Theme.dp(ctx, 18);
        dLp.bottomMargin = Theme.dp(ctx, 20);
        addView(dotsView, dLp);

        String[][] rows = {
                {"1", "2", "3"},
                {"4", "5", "6"},
                {"7", "8", "9"},
                {"C", "0", "⌫"}
        };
        for (String[] row : rows) {
            LinearLayout r = new LinearLayout(ctx);
            r.setOrientation(HORIZONTAL);
            r.setGravity(Gravity.CENTER);
            LayoutParams rLp = new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
            rLp.bottomMargin = Theme.dp(ctx, 14);
            for (final String key : row) {
                LinearLayout wrap = new LinearLayout(ctx);
                wrap.setGravity(Gravity.CENTER);
                TextView btn = Theme.label(ctx, key, key.equals("C") || key.equals("⌫") ? 18 : 26,
                        key.equals("C") ? Theme.DANGER : Theme.TEXT, false);
                btn.setGravity(Gravity.CENTER);
                btn.setBackground(Theme.roundBg(
                        Theme.withAlpha(0xFFFFFFFF, 20),
                        Theme.withAlpha(0xFFFFFFFF, 38), 99, ctx));
                int sz = Theme.dp(ctx, 70);
                btn.setOnClickListener(new OnClickListener() {
                    @Override
                    public void onClick(View v) { onKey(key); }
                });
                wrap.addView(btn, new LayoutParams(sz, sz));
                r.addView(wrap, new LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f));
            }
            addView(r, rLp);
        }

        addView(new View(ctx), new LayoutParams(1, 0, 1f));

        submitBtn = Theme.button(ctx, setupMode ? "Continue" : "Unlock",
                Theme.withAlpha(Theme.SAFFRON, 235), 0xFF0A0E14, new OnClickListener() {
                    @Override
                    public void onClick(View v) { onSubmit(); }
                });
        submitBtn.setBackground(Theme.roundBg(Theme.SAFFRON, 0, 99, ctx));
        addView(submitBtn, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));

        updateDots();
        startLockoutMonitorIfNeeded();
    }

    private void onKey(String key) {
        if (key.equals("C")) {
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
                titleView.setText("Confirm Passcode");
                statusView.setText("Re-enter the same PIN to seal the Vault");
                statusView.setTextColor(Theme.EMERALD);
                submitBtn.setText("Seal & Enter Bharat-OS");
            } else {
                if (!firstPin.equals(pin)) {
                    firstPin = null;
                    entered.setLength(0);
                    updateDots();
                    titleView.setText("Create OS Passcode");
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
            statusView.setText("Incorrect PIN (" + fails + (max > 0 ? "/" + max : "") + ")");
            statusView.setTextColor(Theme.DANGER);
            if (kernel.getLockoutRemainingSeconds() > 0) startLockoutMonitorIfNeeded();
        }
    }

    private void startLockoutMonitorIfNeeded() {
        long rem = kernel.getLockoutRemainingSeconds();
        if (rem <= 0) return;
        statusView.setText("Locked out — retry in " + rem + "s");
        statusView.setTextColor(Theme.DANGER);
        submitBtn.setEnabled(false);
        if (lockoutTick != null) handler.removeCallbacks(lockoutTick);
        lockoutTick = new Runnable() {
            @Override
            public void run() {
                long r = kernel.getLockoutRemainingSeconds();
                if (r > 0) {
                    statusView.setText("Locked out — retry in " + r + "s");
                    handler.postDelayed(this, 1000L);
                } else {
                    statusView.setText("Unlock Bharat-OS");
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
