package org.bharatos.sandbox.ui.apps;

import android.content.Context;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.bharatos.sandbox.ui.Theme;

import java.text.DecimalFormat;

/**
 * Offline zero-permission utility calculator inside Bharat-OS.
 */
public final class CalculatorView extends LinearLayout {
    private final TextView display;
    private double acc = 0;
    private String op = "";
    private boolean resetNext = true;
    private final DecimalFormat fmt = new DecimalFormat("0.########");

    public CalculatorView(Context ctx, Runnable onBack) {
        super(ctx);
        setOrientation(VERTICAL);
        setBackgroundColor(Theme.BG);

        addView(Theme.appHeader(ctx, "Calculator", "Zero-Permission Offline Utility", onBack));

        display = Theme.mono(ctx, "0", 38, Theme.TEXT);
        display.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
        display.setBackground(Theme.roundBg(Theme.SURFACE, Theme.BORDER, 18, ctx));
        display.setPadding(Theme.dp(ctx, 18), Theme.dp(ctx, 26), Theme.dp(ctx, 18), Theme.dp(ctx, 26));
        LayoutParams dLp = new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
        int m = Theme.dp(ctx, 16);
        dLp.setMargins(m, m, m, m);
        addView(display, dLp);

        String[][] rows = {
                {"C", "⌫", "%", "÷"},
                {"7", "8", "9", "×"},
                {"4", "5", "6", "-"},
                {"1", "2", "3", "+"},
                {"0", ".", "=", ""}
        };
        LinearLayout grid = new LinearLayout(ctx);
        grid.setOrientation(VERTICAL);
        grid.setPadding(m, 0, m, m);
        for (String[] row : rows) {
            LinearLayout r = new LinearLayout(ctx);
            r.setOrientation(HORIZONTAL);
            LayoutParams rLp = new LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f);
            rLp.bottomMargin = Theme.dp(ctx, 10);
            for (final String key : row) {
                if (key.isEmpty()) continue;
                boolean isOp = key.equals("÷") || key.equals("×") || key.equals("-") || key.equals("+") || key.equals("=");
                int bg = key.equals("=") ? Theme.SAFFRON : isOp ? Theme.CARD_ELEVATED : Theme.CARD;
                int fg = key.equals("=") ? 0xFF0A0E14 : key.equals("C") ? Theme.DANGER : Theme.TEXT;
                TextView btn = Theme.label(ctx, key, 22, fg, true);
                btn.setGravity(Gravity.CENTER);
                btn.setBackground(Theme.roundBg(bg, Theme.BORDER, 18, ctx));
                LayoutParams bLp = new LayoutParams(0, LayoutParams.MATCH_PARENT, key.equals("0") ? 2f : 1f);
                bLp.leftMargin = Theme.dp(ctx, 4);
                bLp.rightMargin = Theme.dp(ctx, 4);
                btn.setOnClickListener(new OnClickListener() {
                    @Override
                    public void onClick(View v) { onPress(key); }
                });
                r.addView(btn, bLp);
            }
            grid.addView(r, rLp);
        }
        addView(grid, new LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f));
    }

    private void onPress(String k) {
        String cur = display.getText().toString();
        if (k.equals("C")) {
            acc = 0; op = ""; resetNext = true; display.setText("0");
        } else if (k.equals("⌫")) {
            display.setText(cur.length() > 1 ? cur.substring(0, cur.length() - 1) : "0");
        } else if (k.equals("%")) {
            display.setText(fmt.format(parse(cur) / 100.0));
        } else if (k.equals("÷") || k.equals("×") || k.equals("-") || k.equals("+")) {
            acc = parse(cur); op = k; resetNext = true;
        } else if (k.equals("=")) {
            if (!op.isEmpty()) {
                double b = parse(cur);
                double res = op.equals("+") ? acc + b : op.equals("-") ? acc - b
                        : op.equals("×") ? acc * b : (b == 0 ? 0 : acc / b);
                display.setText(fmt.format(res));
                op = ""; resetNext = true;
            }
        } else if (k.equals(".")) {
            if (resetNext) { display.setText("0."); resetNext = false; }
            else if (!cur.contains(".")) display.setText(cur + ".");
        } else {
            if (resetNext || cur.equals("0")) { display.setText(k); resetNext = false; }
            else display.setText(cur + k);
        }
    }

    private double parse(String s) {
        try { return Double.parseDouble(s); } catch (Exception e) { return 0; }
    }
}
