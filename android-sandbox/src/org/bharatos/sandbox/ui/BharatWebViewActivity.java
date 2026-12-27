package org.bharatos.sandbox.ui;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.os.Bundle;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.WindowManager;
import android.view.inputmethod.EditorInfo;
import android.webkit.CookieManager;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import org.bharatos.sandbox.os.BharatKernel;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;

/**
 * Isolated HTTPS-only Bharat Private Browser:
 * - Zero cookies, zero persistent storage, zero geolocation, zero file access
 * - Active tracker & telemetry blocking via FirewallEngine.evaluateUrl()
 * - Default-deny network gate respected from OS Firewall + Sandbox Manager
 */
public final class BharatWebViewActivity extends Activity {
    private BharatKernel kernel;
    private WebView webView;
    private EditText urlInput;
    private TextView shieldPill;

    @SuppressLint("SetJavaScriptEnabled")
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        kernel = BharatKernel.get(this);
        if (kernel.isFlagSecureEnabled()) {
            getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        }
        Theme.applyImmersiveFullscreen(this);
        kernel.markRunning("browser", true);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Theme.BG);

        root.addView(Theme.appHeader(this, "Bharat Private Browser",
                "HTTPS-Only  •  Zero Cookies  •  No History", new Runnable() {
                    @Override
                    public void run() { finish(); }
                }));

        // Address bar
        LinearLayout addrBar = new LinearLayout(this);
        addrBar.setOrientation(LinearLayout.HORIZONTAL);
        addrBar.setGravity(Gravity.CENTER_VERTICAL);
        addrBar.setBackgroundColor(Theme.SURFACE);
        addrBar.setPadding(Theme.dp(this, 10), Theme.dp(this, 6), Theme.dp(this, 10), Theme.dp(this, 8));

        urlInput = new EditText(this);
        urlInput.setHint("https://example.org");
        urlInput.setHintTextColor(Theme.MUTED);
        urlInput.setTextColor(Theme.TEXT);
        urlInput.setSingleLine(true);
        urlInput.setTextSize(13);
        urlInput.setBackground(Theme.roundBg(Theme.CARD, Theme.BORDER, 10, this));
        urlInput.setPadding(Theme.dp(this, 10), Theme.dp(this, 8), Theme.dp(this, 10), Theme.dp(this, 8));
        urlInput.setImeOptions(EditorInfo.IME_ACTION_GO);
        urlInput.setOnEditorActionListener(new TextView.OnEditorActionListener() {
            @Override
            public boolean onEditorAction(TextView v, int actionId, KeyEvent event) {
                if (actionId == EditorInfo.IME_ACTION_GO || actionId == EditorInfo.IME_ACTION_DONE) {
                    navigate(urlInput.getText().toString());
                    return true;
                }
                return false;
            }
        });
        addrBar.addView(urlInput, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        TextView go = Theme.button(this, "GO", Theme.INDIGO, Theme.TEXT, new View.OnClickListener() {
            @Override
            public void onClick(View v) { navigate(urlInput.getText().toString()); }
        });
        LinearLayout.LayoutParams goLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        goLp.leftMargin = Theme.dp(this, 8);
        addrBar.addView(go, goLp);
        root.addView(addrBar);

        // Shield status strip
        LinearLayout strip = new LinearLayout(this);
        strip.setOrientation(LinearLayout.HORIZONTAL);
        strip.setGravity(Gravity.CENTER_VERTICAL);
        strip.setBackgroundColor(Theme.CARD);
        strip.setPadding(Theme.dp(this, 12), Theme.dp(this, 6), Theme.dp(this, 12), Theme.dp(this, 6));
        shieldPill = Theme.pill(this, "", Theme.withAlpha(Theme.EMERALD, 40), Theme.EMERALD);
        strip.addView(shieldPill);
        updateShieldBadge();

        View spacer = new View(this);
        strip.addView(spacer, new LinearLayout.LayoutParams(0, 1, 1f));

        TextView shredBtn = Theme.label(this, "Clear Session", 12, Theme.SAFFRON, true);
        shredBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                wipeBrowserSession();
                Toast.makeText(BharatWebViewActivity.this, "Browser cache & session wiped", Toast.LENGTH_SHORT).show();
            }
        });
        strip.addView(shredBtn);
        root.addView(strip);

        webView = new WebView(this);
        webView.setBackgroundColor(Theme.BG);
        WebSettings s = webView.getSettings();
        s.setJavaScriptEnabled(kernel.firewall.isJavascriptEnabled());
        s.setDomStorageEnabled(false);
        s.setDatabaseEnabled(false);
        s.setGeolocationEnabled(false);
        s.setAllowFileAccess(false);
        s.setAllowContentAccess(false);
        s.setCacheMode(WebSettings.LOAD_NO_CACHE);
        s.setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);
        s.setSaveFormData(false);
        s.setSupportMultipleWindows(false);

        CookieManager cm = CookieManager.getInstance();
        cm.setAcceptCookie(false);
        cm.removeAllCookies(null);

        webView.setWebViewClient(new WebViewClient() {
            @Override
            public WebResourceResponse shouldInterceptRequest(WebView view, WebResourceRequest request) {
                String url = request.getUrl().toString();
                if (!kernel.hasCapability("browser", BharatKernel.CAP_NET_BROWSER)
                        || !kernel.firewall.evaluateUrl(url)) {
                    runOnUiThread(new Runnable() {
                        @Override
                        public void run() { updateShieldBadge(); }
                    });
                    return new WebResourceResponse("text/plain", "UTF-8",
                            new ByteArrayInputStream("Blocked by Bharat-OS Firewall".getBytes(StandardCharsets.UTF_8)));
                }
                return super.shouldInterceptRequest(view, request);
            }

            @Override
            public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                String url = request.getUrl().toString();
                if (!kernel.hasCapability("browser", BharatKernel.CAP_NET_BROWSER)) {
                    showBlockedHtml("CAP_NET_BROWSER revoked in Sandbox Manager.");
                    return true;
                }
                if (!kernel.firewall.evaluateUrl(url)) {
                    updateShieldBadge();
                    showBlockedHtml("Blocked by Bharat-OS Firewall: " + url);
                    return true;
                }
                urlInput.setText(url);
                updateShieldBadge();
                return false;
            }
        });

        root.addView(webView, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));
        setContentView(root);

        showLandingPage();
    }

    private void navigate(String raw) {
        String url = raw == null ? "" : raw.trim();
        if (url.isEmpty()) return;
        if (!url.startsWith("http://") && !url.startsWith("https://")) {
            url = "https://" + url;
        }
        urlInput.setText(url);
        if (!kernel.hasCapability("browser", BharatKernel.CAP_NET_BROWSER)) {
            showBlockedHtml("Capability CAP_NET_BROWSER is revoked. Enable it in Sandbox Manager.");
            return;
        }
        if (!kernel.firewall.isNetworkEnabled()) {
            showBlockedHtml("Browser Network Kill-Switch is ON (air-gapped default). Enable Browser Network in Firewall to load external HTTPS sites.");
            return;
        }
        if (!kernel.firewall.evaluateUrl(url)) {
            updateShieldBadge();
            showBlockedHtml("Request blocked by Bharat-OS Firewall policy (HTTPS-only / Tracker Rule).");
            return;
        }
        webView.loadUrl(url);
        updateShieldBadge();
    }

    private void showLandingPage() {
        String netState = kernel.firewall.isNetworkEnabled() ? "FILTERED HTTPS ON" : "AIR-GAPPED (OFF)";
        String jsState = kernel.firewall.isJavascriptEnabled() ? "ON" : "OFF (Hardened)";
        String html = "<html><body style='background:#05070B;color:#F3F6FA;font-family:sans-serif;padding:24px'>"
                + "<div style='background:#141B26;border:1px solid #243144;border-radius:16px;padding:18px'>"
                + "<h2 style='margin:0 0 6px;color:#FF9933'>Bharat Private Browser</h2>"
                + "<p style='margin:0 0 14px;color:#93A2B8;font-size:13px'>Isolated WebView • Zero Cookies • No Persistent Storage</p>"
                + "<div style='font-size:13px;line-height:1.7'>"
                + "Network Gate: <b style='color:#18C37E'>" + netState + "</b><br>"
                + "JavaScript: <b>" + jsState + "</b><br>"
                + "Tracker Rules: <b>" + kernel.firewall.getTotalRuleCount() + " active</b><br>"
                + "Blocked Requests: <b style='color:#FF4D5E'>" + kernel.firewall.getBlockedCount() + "</b>"
                + "</div></div>"
                + "<p style='color:#93A2B8;font-size:12px;margin-top:16px'>Tip: Enable <b>Browser Network</b> in Firewall when you want to visit HTTPS sites. All telemetry and ad domains remain blocked.</p>"
                + "</body></html>";
        webView.loadDataWithBaseURL("about:blank", html, "text/html", "UTF-8", null);
    }

    private void showBlockedHtml(String reason) {
        String safe = reason.replace("<", "&lt;").replace(">", "&gt;");
        String html = "<html><body style='background:#05070B;color:#F3F6FA;font-family:sans-serif;padding:24px'>"
                + "<div style='background:#2A1215;border:1px solid #FF4D5E;border-radius:14px;padding:18px'>"
                + "<h3 style='margin:0 0 8px;color:#FF4D5E'>Connection Blocked</h3>"
                + "<p style='margin:0;color:#F3F6FA;font-size:13px'>" + safe + "</p>"
                + "</div></body></html>";
        webView.loadDataWithBaseURL("about:blank", html, "text/html", "UTF-8", null);
    }

    private void updateShieldBadge() {
        boolean net = kernel.firewall.isNetworkEnabled()
                && kernel.hasCapability("browser", BharatKernel.CAP_NET_BROWSER);
        shieldPill.setText((net ? "SHIELD ON" : "AIR-GAPPED") + "  •  "
                + kernel.firewall.getBlockedCount() + " blocked");
    }

    private void wipeBrowserSession() {
        if (webView != null) {
            webView.stopLoading();
            webView.clearCache(true);
            webView.clearFormData();
            webView.clearHistory();
        }
        CookieManager.getInstance().removeAllCookies(null);
        showLandingPage();
    }

    @Override
    protected void onDestroy() {
        wipeBrowserSession();
        if (webView != null) webView.destroy();
        kernel.markRunning("browser", false);
        super.onDestroy();
    }
}
