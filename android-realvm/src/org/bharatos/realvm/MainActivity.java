package org.bharatos.realvm;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Typeface;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.webkit.WebChromeClient;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import org.bharatos.realvm.net.QmpClient;
import org.bharatos.realvm.net.SerialClient;
import org.bharatos.realvm.net.VncClient;
import org.bharatos.realvm.server.LocalCodeServer;
import org.bharatos.realvm.ui.Theme;
import org.bharatos.realvm.ui.VncSurfaceView;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.FileReader;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

/**
 * Bharat-OS RealVM v2.0 — Full-screen immersive Android GUI + Built-in Code & Server Studio.
 *
 * Includes:
 *   1. GUI tab: 3 live modes —
 *        - Studio (:8088): Built-in pure-Java HTTP server running inside this APK (always loads immediately)
 *        - Linux  (:8080): Live Bharat-OS 2.0 Web Desktop served directly from real ARM64 Linux kernel
 *        - VNC    (:5900): Live 1280x800 /dev/fb0 Desktop rendered by /sbin/bharat-gui over virtio-gpu-pci
 *   2. Code tab: Built-in local server control + real editable workspace (index.html/style.css/app.js/*.sh)
 *        + live request log + Run-in-Linux bridge.
 *   3. Console tab: Real bidirectional TCP serial shell (ttyAMA0 :4444).
 *   4. Control tab: Real QMP JSON control (:4445), endpoints, SLIRP NAT internet test, Termux & adb reverse.
 *   5. Images tab: GitHub HTTPS downloader + SHA-256 verifier for real ARM64 Linux images.
 */
public final class MainActivity extends Activity {
    private static final String PREFS = "bharatos_realvm_prefs";
    private static final String KEY_HOST = "vm_host";
    private static final String KEY_VNC_PORT = "vm_vnc_port";
    private static final String KEY_SERIAL_PORT = "vm_serial_port";
    private static final String KEY_QMP_PORT = "vm_qmp_port";
    private static final String KEY_LINUX_WEB_PORT = "vm_linux_web_port";
    private static final String KEY_APP_SERVER_PORT = "app_server_port";

    private static final String RELEASE_BASE_URL =
            "https://raw.githubusercontent.com/khush-SecondTheCoddee/bharat-os/main/releases/real-linux-v1.0/";
    private static final String TERMUX_SETUP_CMD =
            "curl -fL https://raw.githubusercontent.com/khush-SecondTheCoddee/bharat-os/main/real-os/setup-termux.sh | bash";
    private static final String ADB_FORWARD_CMD =
            "adb reverse tcp:5900 tcp:5900 && adb reverse tcp:4444 tcp:4444 && adb reverse tcp:4445 tcp:4445 && adb reverse tcp:8080 tcp:8080";

    private static final String[] IMAGE_FILES = new String[] {
            "SHA256SUMS",
            "bharat-os-real-Image-arm64",
            "bharat-os-real-initramfs.cpio.gz",
            "bharat-os-real-disk.img"
    };

    private static final int TAB_GUI = 0;
    private static final int TAB_CODE = 1;
    private static final int TAB_CONSOLE = 2;
    private static final int TAB_CONTROL = 3;
    private static final int TAB_IMAGES = 4;

    private static final int GUI_MODE_STUDIO = 0;
    private static final int GUI_MODE_LINUX_WEB = 1;
    private static final int GUI_MODE_VNC = 2;

    private final Handler ui = new Handler(Looper.getMainLooper());
    private final VncClient vncClient = new VncClient();
    private final SerialClient serialClient = new SerialClient();
    private final QmpClient qmpClient = new QmpClient();
    private LocalCodeServer localServer;

    private SharedPreferences prefs;
    private String vmHost = "127.0.0.1";
    private int vncPort = 5900;
    private int serialPort = 4444;
    private int qmpPort = 4445;
    private int linuxWebPort = 8080;
    private int appServerPort = 8088;

    private final View[] tabPages = new View[5];
    private final TextView[] tabButtons = new TextView[5];

    // Header
    private View statusDot;
    private TextView headerSub;
    private TextView pillSrv;
    private TextView pillVnc;
    private TextView pillSerial;

    // GUI tab
    private int guiMode = GUI_MODE_STUDIO;
    private final TextView[] guiModeBtns = new TextView[3];
    private View guiWebWrap;
    private WebView guiWebView;
    private TextView guiWebUrlText;
    private View guiVncWrap;
    private VncSurfaceView vncView;
    private TextView vncStatusText;
    private TextView vncConnectBtn;
    private LinearLayout vncEmptyOverlay;
    private EditText vncInput;

    // Code tab (Built-in Server & Editor)
    private TextView srvStatusBadge;
    private TextView srvToggleBtn;
    private EditText srvPortField;
    private LinearLayout fileChipsRow;
    private TextView activeFileLabel;
    private EditText codeEditor;
    private TextView srvLogView;
    private final StringBuilder srvLogBuf = new StringBuilder();
    private String activeFileName = "index.html";

    // Console tab
    private TextView serialOutput;
    private ScrollView serialScroll;
    private TextView serialStatusText;
    private TextView serialConnectBtn;
    private EditText serialInput;
    private final StringBuilder serialBuffer = new StringBuilder();
    private static final int MAX_SERIAL_CHARS = 32000;

    // Control tab
    private EditText hostField;
    private EditText vncPortField;
    private EditText serialPortField;
    private EditText qmpPortField;
    private EditText linuxWebPortField;
    private TextView qmpOutput;
    private TextView vmStateBadge;

    // Images tab
    private LinearLayout imagesListContainer;
    private ProgressBar imageProgressBar;
    private TextView imageProgressText;
    private TextView downloadBtn;
    private volatile boolean downloading = false;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        Theme.applyFullscreen(this);

        prefs = getSharedPreferences(PREFS, MODE_PRIVATE);
        vmHost = prefs.getString(KEY_HOST, "127.0.0.1");
        vncPort = prefs.getInt(KEY_VNC_PORT, 5900);
        serialPort = prefs.getInt(KEY_SERIAL_PORT, 4444);
        qmpPort = prefs.getInt(KEY_QMP_PORT, 4445);
        linuxWebPort = prefs.getInt(KEY_LINUX_WEB_PORT, 8080);
        appServerPort = prefs.getInt(KEY_APP_SERVER_PORT, 8088);

        File workspaceDir = new File(getFilesDir(), "workspace");
        localServer = new LocalCodeServer(workspaceDir, new LocalCodeServer.Listener() {
            @Override
            public void onStateChanged(boolean running, int port, String message) {
                ui.post(() -> {
                    if (srvStatusBadge != null) {
                        srvStatusBadge.setText(running ? "LIVE :" + port : "STOPPED");
                        srvStatusBadge.setTextColor(running ? Theme.EMERALD : Theme.DANGER);
                        srvStatusBadge.setBackground(Theme.roundBg(
                                running ? Theme.alpha(Theme.EMERALD, 36) : Theme.CARD,
                                running ? Theme.EMERALD : Theme.BORDER, 10, MainActivity.this));
                    }
                    if (srvToggleBtn != null) {
                        srvToggleBtn.setText(running ? "Stop" : "Start");
                        srvToggleBtn.setBackground(Theme.roundBg(running ? Theme.DANGER : Theme.EMERALD, 0, 10, MainActivity.this));
                        srvToggleBtn.setTextColor(running ? Theme.TEXT : Theme.BG);
                    }
                    refreshHeader();
                });
            }

            @Override
            public void onLog(String line) {
                ui.post(() -> appendServerLog(line));
            }
        });
        localServer.setVmEndpoints(vmHost, vncPort, serialPort, qmpPort, linuxWebPort);
        localServer.start(appServerPort);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Theme.BG);

        root.addView(buildHeader(), new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        FrameLayout content = new FrameLayout(this);
        tabPages[TAB_GUI] = buildGuiTab();
        tabPages[TAB_CODE] = buildCodeTab();
        tabPages[TAB_CONSOLE] = buildConsoleTab();
        tabPages[TAB_CONTROL] = buildControlTab();
        tabPages[TAB_IMAGES] = buildImagesTab();
        for (View p : tabPages) {
            content.addView(p, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        }
        root.addView(content, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        root.addView(buildBottomNav(), new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        setContentView(root);
        selectTab(TAB_GUI);
        setGuiMode(GUI_MODE_STUDIO);
        refreshWorkspaceChips();
        openWorkspaceFile("index.html");
        refreshHeader();
        refreshImageList();
    }

    @Override
    protected void onResume() {
        super.onResume();
        Theme.applyFullscreen(this);
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus) Theme.applyFullscreen(this);
    }

    @Override
    protected void onDestroy() {
        vncClient.disconnect();
        serialClient.disconnect();
        if (localServer != null) localServer.stop();
        if (guiWebView != null) {
            guiWebView.destroy();
            guiWebView = null;
        }
        super.onDestroy();
    }

    // -------------------------------------------------------------------------
    // Header & Bottom Navigation
    // -------------------------------------------------------------------------

    private View buildHeader() {
        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setBackgroundColor(Theme.SURFACE);
        bar.setPadding(Theme.dp(this, 12), Theme.dp(this, 10), Theme.dp(this, 12), Theme.dp(this, 9));

        statusDot = new View(this);
        statusDot.setBackground(Theme.roundBg(Theme.EMERALD, 0, 6, this));
        LinearLayout.LayoutParams dotLp = new LinearLayout.LayoutParams(Theme.dp(this, 9), Theme.dp(this, 9));
        dotLp.rightMargin = Theme.dp(this, 9);
        bar.addView(statusDot, dotLp);

        LinearLayout titles = new LinearLayout(this);
        titles.setOrientation(LinearLayout.VERTICAL);
        titles.addView(Theme.label(this, "Bharat-OS RealVM", 14.5f, Theme.TEXT, true));
        headerSub = Theme.mono(this, vmHost + " • v2.0 Studio", 9.8f, Theme.MUTED);
        titles.addView(headerSub);
        bar.addView(titles, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        pillSrv = buildStatusPill("SRV");
        pillVnc = buildStatusPill("VNC");
        pillSerial = buildStatusPill("SER");
        LinearLayout.LayoutParams pLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        pLp.leftMargin = Theme.dp(this, 5);
        bar.addView(pillSrv, pLp);
        bar.addView(pillVnc, pLp);
        bar.addView(pillSerial, pLp);

        LinearLayout wrap = new LinearLayout(this);
        wrap.setOrientation(LinearLayout.VERTICAL);
        wrap.addView(bar);
        View divider = new View(this);
        divider.setBackgroundColor(Theme.BORDER);
        wrap.addView(divider, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 1));
        return wrap;
    }

    private TextView buildStatusPill(String text) {
        TextView tv = Theme.mono(this, text, 9f, Theme.MUTED);
        tv.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
        tv.setPadding(Theme.dp(this, 7), Theme.dp(this, 3), Theme.dp(this, 7), Theme.dp(this, 3));
        tv.setBackground(Theme.roundBg(Theme.CARD, Theme.BORDER, 10, this));
        return tv;
    }

    private View buildBottomNav() {
        LinearLayout outer = new LinearLayout(this);
        outer.setOrientation(LinearLayout.VERTICAL);
        outer.setBackgroundColor(Theme.SURFACE);

        View topBorder = new View(this);
        topBorder.setBackgroundColor(Theme.BORDER);
        outer.addView(topBorder, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 1));

        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setPadding(Theme.dp(this, 6), Theme.dp(this, 7), Theme.dp(this, 6), Theme.dp(this, 9));

        String[] names = new String[] { "GUI", "Code", "Console", "Control", "Images" };
        for (int i = 0; i < names.length; i++) {
            final int idx = i;
            TextView tv = Theme.label(this, names[i], 11.2f, Theme.MUTED, true);
            tv.setGravity(Gravity.CENTER);
            tv.setPadding(Theme.dp(this, 4), Theme.dp(this, 9), Theme.dp(this, 4), Theme.dp(this, 9));
            tv.setOnClickListener(v -> selectTab(idx));
            tabButtons[i] = tv;
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            lp.leftMargin = Theme.dp(this, 3);
            lp.rightMargin = Theme.dp(this, 3);
            row.addView(tv, lp);
        }
        outer.addView(row);
        return outer;
    }

    private void selectTab(int idx) {
        for (int i = 0; i < tabPages.length; i++) {
            tabPages[i].setVisibility(i == idx ? View.VISIBLE : View.GONE);
            if (i == idx) {
                tabButtons[i].setTextColor(Theme.BG);
                int accent = (i == TAB_GUI) ? Theme.SAFFRON : (i == TAB_CODE ? Theme.EMERALD : Theme.CYAN);
                tabButtons[i].setBackground(Theme.roundBg(accent, 0, 13, this));
            } else {
                tabButtons[i].setTextColor(Theme.MUTED);
                tabButtons[i].setBackground(Theme.roundBg(Theme.CARD, Theme.BORDER, 13, this));
            }
        }
        if (idx == TAB_IMAGES) refreshImageList();
        if (idx == TAB_CODE) refreshWorkspaceChips();
    }

    private void refreshHeader() {
        boolean srvOk = localServer != null && localServer.isRunning();
        boolean vOk = vncClient.isConnected();
        boolean sOk = serialClient.isConnected();
        headerSub.setText(vmHost + " • SRV:" + appServerPort + " • VM:" + linuxWebPort);
        statusDot.setBackground(Theme.roundBg((srvOk || vOk || sOk) ? Theme.EMERALD : Theme.MUTED, 0, 6, this));
        stylePill(pillSrv, srvOk, Theme.EMERALD);
        stylePill(pillVnc, vOk, Theme.SAFFRON);
        stylePill(pillSerial, sOk, Theme.CYAN);
    }

    private void stylePill(TextView tv, boolean on, int accent) {
        tv.setTextColor(on ? accent : Theme.MUTED);
        tv.setBackground(Theme.roundBg(on ? Theme.alpha(accent, 36) : Theme.CARD,
                on ? accent : Theme.BORDER, 10, this));
    }

    // -------------------------------------------------------------------------
    // Tab 1: GUI (Studio :8088 | Linux Web :8080 | VNC :5900)
    // -------------------------------------------------------------------------

    @SuppressLint("SetJavaScriptEnabled")
    private View buildGuiTab() {
        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);

        // Mode switcher pills
        LinearLayout modeBar = new LinearLayout(this);
        modeBar.setOrientation(LinearLayout.HORIZONTAL);
        modeBar.setBackgroundColor(Theme.alpha(Theme.SURFACE, 240));
        modeBar.setPadding(Theme.dp(this, 8), Theme.dp(this, 7), Theme.dp(this, 8), Theme.dp(this, 7));

        String[] labels = new String[] { "Studio :" + appServerPort, "Linux :" + linuxWebPort, "VNC :" + vncPort };
        for (int i = 0; i < 3; i++) {
            final int m = i;
            TextView tv = Theme.mono(this, labels[i], 10.5f, Theme.MUTED);
            tv.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
            tv.setGravity(Gravity.CENTER);
            tv.setPadding(Theme.dp(this, 6), Theme.dp(this, 8), Theme.dp(this, 6), Theme.dp(this, 8));
            tv.setOnClickListener(v -> setGuiMode(m));
            guiModeBtns[i] = tv;
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            lp.leftMargin = Theme.dp(this, 3);
            lp.rightMargin = Theme.dp(this, 3);
            modeBar.addView(tv, lp);
        }
        page.addView(modeBar);

        FrameLayout stage = new FrameLayout(this);

        // Mode A/B: Live WebView (Studio :8088 or Linux Web Desktop :8080)
        LinearLayout webWrap = new LinearLayout(this);
        webWrap.setOrientation(LinearLayout.VERTICAL);

        LinearLayout urlBar = new LinearLayout(this);
        urlBar.setOrientation(LinearLayout.HORIZONTAL);
        urlBar.setGravity(Gravity.CENTER_VERTICAL);
        urlBar.setBackgroundColor(0xFF081220);
        urlBar.setPadding(Theme.dp(this, 10), Theme.dp(this, 6), Theme.dp(this, 10), Theme.dp(this, 6));
        guiWebUrlText = Theme.mono(this, "http://127.0.0.1:" + appServerPort + "/", 10.5f, Theme.CYAN);
        guiWebUrlText.setSingleLine(true);
        guiWebUrlText.setEllipsize(TextUtils.TruncateAt.END);
        urlBar.addView(guiWebUrlText, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView reloadBtn = Theme.btn(this, "Reload", Theme.CARD, Theme.TEXT, v -> loadActiveWebUrl());
        reloadBtn.setBackground(Theme.roundBg(Theme.CARD, Theme.BORDER, 9, this));
        reloadBtn.setPadding(Theme.dp(this, 10), Theme.dp(this, 5), Theme.dp(this, 10), Theme.dp(this, 5));
        urlBar.addView(reloadBtn);
        webWrap.addView(urlBar);

        guiWebView = new WebView(this);
        guiWebView.setBackgroundColor(Theme.BG);
        WebSettings ws = guiWebView.getSettings();
        ws.setJavaScriptEnabled(true);
        ws.setDomStorageEnabled(true);
        ws.setCacheMode(WebSettings.LOAD_NO_CACHE);
        ws.setAllowFileAccess(false);
        guiWebView.setWebViewClient(new WebViewClient() {
            @Override
            public void onReceivedError(WebView view, int errorCode, String description, String failingUrl) {
                if (failingUrl != null && failingUrl.contains(":" + linuxWebPort)) {
                    String html = "<html><body style='background:#050a14;color:#f4f7fb;font-family:sans-serif;padding:24px'>"
                            + "<h2 style='color:#ff9933'>Linux Web GUI (:" + linuxWebPort + ") Not Running Yet</h2>"
                            + "<p style='color:#94a7c2;line-height:1.5'>Start Bharat-OS 2.0 in Termux or on PC with <code>adb reverse</code> to connect to the live Linux kernel's web desktop.</p>"
                            + "<p style='color:#22d3ee;font-family:monospace;font-size:12px'>" + description + "</p>"
                            + "<p style='color:#1ed68e;margin-top:16px'>Tip: Switch to <b>Studio :" + appServerPort + "</b> for the built-in app server running right now inside this APK.</p>"
                            + "</body></html>";
                    view.loadDataWithBaseURL(null, html, "text/html", "UTF-8", null);
                }
            }
        });
        guiWebView.setWebChromeClient(new WebChromeClient());
        webWrap.addView(guiWebView, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        guiWebWrap = webWrap;
        stage.addView(guiWebWrap, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        // Mode C: Live VNC Framebuffer (/dev/fb0 1280x800)
        LinearLayout vncWrap = new LinearLayout(this);
        vncWrap.setOrientation(LinearLayout.VERTICAL);

        LinearLayout topStrip = new LinearLayout(this);
        topStrip.setOrientation(LinearLayout.HORIZONTAL);
        topStrip.setGravity(Gravity.CENTER_VERTICAL);
        topStrip.setPadding(Theme.dp(this, 10), Theme.dp(this, 7), Theme.dp(this, 10), Theme.dp(this, 7));
        topStrip.setBackgroundColor(0xFF081220);

        vncStatusText = Theme.mono(this, "VNC offline (" + vmHost + ":" + vncPort + ")", 10f, Theme.MUTED);
        topStrip.addView(vncStatusText, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        vncConnectBtn = Theme.btn(this, "Connect", Theme.SAFFRON, Theme.BG, v -> toggleVnc());
        vncConnectBtn.setPadding(Theme.dp(this, 12), Theme.dp(this, 6), Theme.dp(this, 12), Theme.dp(this, 6));
        topStrip.addView(vncConnectBtn);
        vncWrap.addView(topStrip);

        FrameLayout fbFrame = new FrameLayout(this);
        fbFrame.setBackgroundColor(0xFF030509);
        vncView = new VncSurfaceView(this);
        vncView.attachClient(vncClient);
        vncView.setPlaceholder("Bharat-OS 2.0 1280x800 /dev/fb0 Desktop");
        fbFrame.addView(vncView, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        vncEmptyOverlay = Theme.card(this);
        vncEmptyOverlay.setBackground(Theme.roundBg(Theme.alpha(Theme.CARD, 238), Theme.BORDER, 18, this));
        TextView ovTitle = Theme.label(this, "Live Linux Desktop (VNC :" + vncPort + ")", 15f, Theme.TEXT, true);
        ovTitle.setGravity(Gravity.CENTER);
        TextView ovBody = Theme.label(this,
                "Bharat-OS 2.0 now ships /sbin/bharat-gui — a real 1280×800 /dev/fb0 desktop with Terminal, Files, Network, Security & Power apps. Launch QEMU in Termux (or PC), then tap Connect.",
                11.5f, Theme.MUTED, false);
        ovBody.setGravity(Gravity.CENTER);
        ovBody.setPadding(0, Theme.dp(this, 8), 0, Theme.dp(this, 12));

        LinearLayout ovBtns = new LinearLayout(this);
        ovBtns.setOrientation(LinearLayout.HORIZONTAL);
        ovBtns.addView(Theme.btn(this, "Launch Termux", Theme.EMERALD, Theme.BG, v -> launchTermuxVm()), weightBtnLp(0, 5));
        ovBtns.addView(Theme.btn(this, "Use App Studio", Theme.INDIGO, Theme.TEXT, v -> setGuiMode(GUI_MODE_STUDIO)), weightBtnLp(5, 0));

        vncEmptyOverlay.addView(ovTitle);
        vncEmptyOverlay.addView(ovBody);
        vncEmptyOverlay.addView(ovBtns, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        FrameLayout.LayoutParams ovLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER);
        ovLp.leftMargin = Theme.dp(this, 20);
        ovLp.rightMargin = Theme.dp(this, 20);
        fbFrame.addView(vncEmptyOverlay, ovLp);
        vncWrap.addView(fbFrame, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        LinearLayout keyBar = new LinearLayout(this);
        keyBar.setOrientation(LinearLayout.VERTICAL);
        keyBar.setBackgroundColor(Theme.SURFACE);
        keyBar.setPadding(Theme.dp(this, 8), Theme.dp(this, 6), Theme.dp(this, 8), Theme.dp(this, 6));
        HorizontalScrollView chipScroll = new HorizontalScrollView(this);
        chipScroll.setHorizontalScrollBarEnabled(false);
        LinearLayout chips = new LinearLayout(this);
        chips.addView(keyChip("Enter", () -> sendVncTap(0xFF0D)));
        chips.addView(keyChip("Tab", () -> sendVncTap(0xFF09)));
        chips.addView(keyChip("Esc", () -> sendVncTap(0xFF1B)));
        chips.addView(keyChip("Bksp", () -> sendVncTap(0xFF08)));
        chips.addView(keyChip("Ctrl+C", () -> vncClient.sendKeyCombo(0xFFE3, 'c')));
        chipScroll.addView(chips);
        keyBar.addView(chipScroll);

        LinearLayout inRow = new LinearLayout(this);
        inRow.setOrientation(LinearLayout.HORIZONTAL);
        inRow.setPadding(0, Theme.dp(this, 5), 0, 0);
        vncInput = styledInput("Send keys to Linux GUI...", InputType.TYPE_CLASS_TEXT);
        inRow.addView(vncInput, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView sendVnc = Theme.btn(this, "Send", Theme.INDIGO, Theme.TEXT, v -> {
            String t = vncInput.getText().toString();
            if (!t.isEmpty() && vncClient.isConnected()) {
                vncClient.sendText(t + "\n");
                vncInput.setText("");
            } else if (!vncClient.isConnected()) {
                toast("Connect VNC first");
            }
        });
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        slp.leftMargin = Theme.dp(this, 6);
        inRow.addView(sendVnc, slp);
        keyBar.addView(inRow);
        vncWrap.addView(keyBar);

        guiVncWrap = vncWrap;
        stage.addView(guiVncWrap, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        page.addView(stage, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        return page;
    }

    private void setGuiMode(int mode) {
        guiMode = mode;
        guiModeBtns[0].setText("Studio :" + appServerPort);
        guiModeBtns[1].setText("Linux :" + linuxWebPort);
        guiModeBtns[2].setText("VNC :" + vncPort);
        for (int i = 0; i < 3; i++) {
            boolean on = i == mode;
            guiModeBtns[i].setTextColor(on ? Theme.BG : Theme.MUTED);
            int c = (i == GUI_MODE_STUDIO) ? Theme.EMERALD : (i == GUI_MODE_LINUX_WEB ? Theme.CYAN : Theme.SAFFRON);
            guiModeBtns[i].setBackground(Theme.roundBg(on ? c : Theme.CARD, on ? 0 : Theme.BORDER, 10, this));
        }
        if (mode == GUI_MODE_VNC) {
            guiWebWrap.setVisibility(View.GONE);
            guiVncWrap.setVisibility(View.VISIBLE);
        } else {
            guiVncWrap.setVisibility(View.GONE);
            guiWebWrap.setVisibility(View.VISIBLE);
            loadActiveWebUrl();
        }
    }

    private void loadActiveWebUrl() {
        if (guiWebView == null) return;
        String url = (guiMode == GUI_MODE_STUDIO)
                ? "http://127.0.0.1:" + appServerPort + "/"
                : "http://" + vmHost + ":" + linuxWebPort + "/";
        guiWebUrlText.setText(url);
        guiWebView.loadUrl(url);
    }

    private void sendVncTap(int keysym) {
        if (!vncClient.isConnected()) {
            toast("Connect VNC first");
            return;
        }
        vncClient.sendKeySym(keysym, true);
        vncClient.sendKeySym(keysym, false);
    }

    private void toggleVnc() {
        if (vncClient.isConnected()) {
            vncClient.disconnect();
            vncStatusText.setText("VNC offline (" + vmHost + ":" + vncPort + ")");
            vncStatusText.setTextColor(Theme.MUTED);
            vncConnectBtn.setText("Connect");
            vncConnectBtn.setBackground(Theme.roundBg(Theme.SAFFRON, 0, 12, this));
            vncConnectBtn.setTextColor(Theme.BG);
            vncEmptyOverlay.setVisibility(View.VISIBLE);
            refreshHeader();
            return;
        }
        vncStatusText.setText("Connecting " + vmHost + ":" + vncPort + "...");
        vncStatusText.setTextColor(Theme.SAFFRON);
        vncConnectBtn.setText("Cancel");
        vncClient.connect(vmHost, vncPort, new VncClient.Listener() {
            @Override
            public void onConnected(int width, int height, String desktopName) {
                ui.post(() -> {
                    vncStatusText.setText("Live " + width + "×" + height + " • " + desktopName);
                    vncStatusText.setTextColor(Theme.EMERALD);
                    vncConnectBtn.setText("Disconnect");
                    vncConnectBtn.setBackground(Theme.roundBg(Theme.DANGER, 0, 12, MainActivity.this));
                    vncConnectBtn.setTextColor(Theme.TEXT);
                    vncEmptyOverlay.setVisibility(View.GONE);
                    refreshHeader();
                });
            }

            @Override
            public void onFrameUpdated(int[] pixels, int width, int height) {
                ui.post(() -> vncView.updateFrame(pixels, width, height));
            }

            @Override
            public void onError(String message) {
                ui.post(() -> {
                    vncStatusText.setText("VNC error: " + message);
                    vncStatusText.setTextColor(Theme.DANGER);
                    vncConnectBtn.setText("Connect");
                    vncConnectBtn.setBackground(Theme.roundBg(Theme.SAFFRON, 0, 12, MainActivity.this));
                    vncConnectBtn.setTextColor(Theme.BG);
                    vncEmptyOverlay.setVisibility(View.VISIBLE);
                    refreshHeader();
                });
            }
        });
    }

    // -------------------------------------------------------------------------
    // Tab 2: Code (Built-in Local HTTP Server & Editable Workspace)
    // -------------------------------------------------------------------------

    private View buildCodeTab() {
        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setPadding(Theme.dp(this, 10), Theme.dp(this, 10), Theme.dp(this, 10), Theme.dp(this, 8));

        // Server control bar
        LinearLayout srvCard = Theme.card(this);
        srvCard.setPadding(Theme.dp(this, 12), Theme.dp(this, 10), Theme.dp(this, 12), Theme.dp(this, 10));
        LinearLayout srvTop = new LinearLayout(this);
        srvTop.setOrientation(LinearLayout.HORIZONTAL);
        srvTop.setGravity(Gravity.CENTER_VERTICAL);
        srvTop.addView(Theme.label(this, "Built-in App Server", 13.5f, Theme.TEXT, true),
                new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        srvStatusBadge = buildStatusPill("LIVE :" + appServerPort);
        srvTop.addView(srvStatusBadge);
        srvCard.addView(srvTop);

        LinearLayout srvRow = new LinearLayout(this);
        srvRow.setOrientation(LinearLayout.HORIZONTAL);
        srvRow.setGravity(Gravity.CENTER_VERTICAL);
        srvRow.setPadding(0, Theme.dp(this, 8), 0, 0);
        srvPortField = styledInput("8088", InputType.TYPE_CLASS_NUMBER);
        srvPortField.setText(String.valueOf(appServerPort));
        srvRow.addView(srvPortField, new LinearLayout.LayoutParams(Theme.dp(this, 78), ViewGroup.LayoutParams.WRAP_CONTENT));

        srvToggleBtn = Theme.btn(this, "Stop", Theme.DANGER, Theme.TEXT, v -> toggleLocalServer());
        srvRow.addView(srvToggleBtn, weightBtnLp(6, 4));
        srvRow.addView(Theme.btn(this, "Preview Live", Theme.CYAN, Theme.BG, v -> {
            saveActiveWorkspaceFile();
            selectTab(TAB_GUI);
            setGuiMode(GUI_MODE_STUDIO);
        }), weightBtnLp(4, 0));
        srvCard.addView(srvRow);
        page.addView(srvCard, cardMarginsSmall());

        // Workspace file chips + actions
        HorizontalScrollView fileScroll = new HorizontalScrollView(this);
        fileScroll.setHorizontalScrollBarEnabled(false);
        fileChipsRow = new LinearLayout(this);
        fileChipsRow.setOrientation(LinearLayout.HORIZONTAL);
        fileScroll.addView(fileChipsRow);
        page.addView(fileScroll);

        LinearLayout fileActions = new LinearLayout(this);
        fileActions.setOrientation(LinearLayout.HORIZONTAL);
        fileActions.setGravity(Gravity.CENTER_VERTICAL);
        fileActions.setPadding(0, Theme.dp(this, 7), 0, Theme.dp(this, 6));
        activeFileLabel = Theme.mono(this, "workspace/index.html", 10.8f, Theme.SAFFRON);
        fileActions.addView(activeFileLabel, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        fileActions.addView(smallActionBtn("+ New", Theme.CARD, Theme.TEXT, this::promptNewFile));
        fileActions.addView(smallActionBtn("Save", Theme.EMERALD, Theme.BG, this::saveActiveWorkspaceFile));
        fileActions.addView(smallActionBtn("Run Linux", Theme.INDIGO, Theme.TEXT, this::runActiveFileInLinux));
        page.addView(fileActions);

        // Code editor
        codeEditor = new EditText(this);
        codeEditor.setTextColor(0xFFE6EDF7);
        codeEditor.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
        codeEditor.setTypeface(Typeface.MONOSPACE);
        codeEditor.setGravity(Gravity.TOP | Gravity.START);
        codeEditor.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        codeEditor.setBackground(Theme.roundBg(0xFF03070E, Theme.BORDER, 12, this));
        codeEditor.setPadding(Theme.dp(this, 10), Theme.dp(this, 10), Theme.dp(this, 10), Theme.dp(this, 10));
        page.addView(codeEditor, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        // Live server request log
        srvLogView = Theme.mono(this, "HTTP request log (127.0.0.1:" + appServerPort + ")\n", 9.6f, 0xFF8EF8C5);
        srvLogView.setBackground(Theme.roundBg(0xFF040A13, Theme.BORDER, 10, this));
        srvLogView.setPadding(Theme.dp(this, 8), Theme.dp(this, 6), Theme.dp(this, 8), Theme.dp(this, 6));
        srvLogView.setMaxLines(5);
        LinearLayout.LayoutParams logLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Theme.dp(this, 78));
        logLp.topMargin = Theme.dp(this, 6);
        page.addView(srvLogView, logLp);

        return page;
    }

    private TextView smallActionBtn(String label, int bg, int fg, Runnable onClick) {
        TextView tv = Theme.label(this, label, 11f, fg, true);
        tv.setBackground(Theme.roundBg(bg, bg == Theme.CARD ? Theme.BORDER : 0, 9, this));
        tv.setPadding(Theme.dp(this, 9), Theme.dp(this, 5), Theme.dp(this, 9), Theme.dp(this, 5));
        tv.setOnClickListener(v -> onClick.run());
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.leftMargin = Theme.dp(this, 5);
        tv.setLayoutParams(lp);
        return tv;
    }

    private void toggleLocalServer() {
        if (localServer.isRunning()) {
            localServer.stop();
        } else {
            int p = parsePort(srvPortField.getText().toString(), 8088);
            appServerPort = p;
            prefs.edit().putInt(KEY_APP_SERVER_PORT, p).apply();
            localServer.start(p);
            guiModeBtns[0].setText("Studio :" + appServerPort);
        }
    }

    private void refreshWorkspaceChips() {
        if (fileChipsRow == null || localServer == null) return;
        fileChipsRow.removeAllViews();
        File[] files = localServer.getWorkspaceDir().listFiles();
        if (files == null) return;
        Arrays.sort(files, (a, b) -> a.getName().compareToIgnoreCase(b.getName()));
        for (File f : files) {
            if (!f.isFile()) continue;
            final String name = f.getName();
            boolean on = name.equals(activeFileName);
            TextView chip = Theme.mono(this, name, 10.5f, on ? Theme.BG : Theme.TEXT);
            chip.setBackground(Theme.roundBg(on ? Theme.SAFFRON : Theme.CARD, on ? 0 : Theme.BORDER, 9, this));
            chip.setPadding(Theme.dp(this, 10), Theme.dp(this, 6), Theme.dp(this, 10), Theme.dp(this, 6));
            chip.setOnClickListener(v -> openWorkspaceFile(name));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.rightMargin = Theme.dp(this, 5);
            fileChipsRow.addView(chip, lp);
        }
    }

    private void openWorkspaceFile(String name) {
        File f = new File(localServer.getWorkspaceDir(), name);
        if (!f.exists()) return;
        try (FileInputStream fis = new FileInputStream(f)) {
            byte[] buf = new byte[(int) Math.min(f.length(), 256 * 1024)];
            int n = fis.read(buf);
            activeFileName = name;
            activeFileLabel.setText("workspace/" + name);
            codeEditor.setText(n > 0 ? new String(buf, 0, n, StandardCharsets.UTF_8) : "");
            refreshWorkspaceChips();
        } catch (Exception e) {
            toast("Read error: " + e.getMessage());
        }
    }

    private void saveActiveWorkspaceFile() {
        File f = new File(localServer.getWorkspaceDir(), activeFileName);
        try (FileOutputStream fos = new FileOutputStream(f)) {
            fos.write(codeEditor.getText().toString().getBytes(StandardCharsets.UTF_8));
            toast("Saved workspace/" + activeFileName);
            appendServerLog("Saved " + activeFileName + " (" + f.length() + "B)");
        } catch (Exception e) {
            toast("Save error: " + e.getMessage());
        }
    }

    private void promptNewFile() {
        final EditText input = styledInput("e.g. demo.html or test.sh", InputType.TYPE_CLASS_TEXT);
        new AlertDialog.Builder(this)
                .setTitle("New Workspace File")
                .setView(input)
                .setPositiveButton("Create", (d, w) -> {
                    String name = input.getText().toString().trim().replace("/", "");
                    if (name.isEmpty()) return;
                    File f = new File(localServer.getWorkspaceDir(), name);
                    try (FileOutputStream fos = new FileOutputStream(f)) {
                        fos.write("".getBytes(StandardCharsets.UTF_8));
                        openWorkspaceFile(name);
                    } catch (Exception e) {
                        toast("Error: " + e.getMessage());
                    }
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void runActiveFileInLinux() {
        saveActiveWorkspaceFile();
        String script = codeEditor.getText().toString().trim();
        if (script.isEmpty()) {
            toast("File is empty");
            return;
        }
        if (serialClient.isConnected()) {
            selectTab(TAB_CONSOLE);
            for (String line : script.split("\n")) {
                String t = line.trim();
                if (!t.isEmpty() && !t.startsWith("#")) serialClient.sendLine(t);
            }
            toast("Sent script lines to Serial :4444");
            return;
        }
        // Try real Linux :8080/api/exec
        new Thread(() -> {
            try {
                URL url = new URL("http://" + vmHost + ":" + linuxWebPort + "/api/exec");
                HttpURLConnection conn = (HttpURLConnection) url.openConnection();
                conn.setConnectTimeout(1500);
                conn.setReadTimeout(8000);
                conn.setRequestMethod("POST");
                conn.setDoOutput(true);
                conn.setRequestProperty("Content-Type", "application/json");
                String payload = new org.json.JSONObject().put("cmd", script).toString();
                try (OutputStream os = conn.getOutputStream()) {
                    os.write(payload.getBytes(StandardCharsets.UTF_8));
                }
                int code = conn.getResponseCode();
                InputStream is = code >= 400 ? conn.getErrorStream() : conn.getInputStream();
                byte[] buf = new byte[4096];
                int n = is == null ? 0 : is.read(buf);
                String out = n > 0 ? new String(buf, 0, n, StandardCharsets.UTF_8) : "";
                ui.post(() -> {
                    appendServerLog("Linux exec -> " + out.replace("\n", " "));
                    toast("Executed in real Linux (:8080)");
                });
            } catch (Exception e) {
                ui.post(() -> toast("Connect Serial :4444 or boot Linux :8080 to run scripts"));
            }
        }).start();
    }

    private void appendServerLog(String line) {
        if (srvLogView == null) return;
        srvLogBuf.append(line).append('\n');
        if (srvLogBuf.length() > 4000) {
            srvLogBuf.delete(0, srvLogBuf.length() - 4000);
        }
        String[] lines = srvLogBuf.toString().split("\n");
        int start = Math.max(0, lines.length - 5);
        StringBuilder tail = new StringBuilder();
        for (int i = start; i < lines.length; i++) tail.append(lines[i]).append('\n');
        srvLogView.setText(tail.toString().trim());
    }

    // -------------------------------------------------------------------------
    // Tab 3: Console (Real Serial TCP ttyAMA0)
    // -------------------------------------------------------------------------

    private View buildConsoleTab() {
        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setPadding(Theme.dp(this, 10), Theme.dp(this, 10), Theme.dp(this, 10), Theme.dp(this, 8));

        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);
        serialStatusText = Theme.mono(this, "Serial offline (" + vmHost + ":" + serialPort + ")", 10.5f, Theme.MUTED);
        top.addView(serialStatusText, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView clearBtn = Theme.btn(this, "Clear", Theme.CARD, Theme.MUTED, v -> {
            serialBuffer.setLength(0);
            serialOutput.setText("");
        });
        clearBtn.setBackground(Theme.roundBg(Theme.CARD, Theme.BORDER, 10, this));
        clearBtn.setPadding(Theme.dp(this, 10), Theme.dp(this, 6), Theme.dp(this, 10), Theme.dp(this, 6));
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        clp.rightMargin = Theme.dp(this, 6);
        top.addView(clearBtn, clp);

        serialConnectBtn = Theme.btn(this, "Connect", Theme.CYAN, Theme.BG, v -> toggleSerial());
        serialConnectBtn.setPadding(Theme.dp(this, 14), Theme.dp(this, 6), Theme.dp(this, 14), Theme.dp(this, 6));
        top.addView(serialConnectBtn);
        page.addView(top);

        serialScroll = new ScrollView(this);
        serialScroll.setBackground(Theme.roundBg(0xFF03070D, Theme.BORDER, 14, this));
        serialScroll.setPadding(Theme.dp(this, 12), Theme.dp(this, 10), Theme.dp(this, 12), Theme.dp(this, 10));
        serialOutput = Theme.mono(this,
                "Bharat-OS RealVM Serial Console (ttyAMA0)\n"
                        + "Tap Connect to attach to real QEMU TCP serial on " + vmHost + ":" + serialPort + ".\n\n",
                11.2f, 0xFF9DF8C8);
        serialOutput.setTextIsSelectable(true);
        serialScroll.addView(serialOutput);
        LinearLayout.LayoutParams termLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f);
        termLp.topMargin = Theme.dp(this, 8);
        termLp.bottomMargin = Theme.dp(this, 8);
        page.addView(serialScroll, termLp);

        HorizontalScrollView chipScroll = new HorizontalScrollView(this);
        chipScroll.setHorizontalScrollBarEnabled(false);
        LinearLayout chips = new LinearLayout(this);
        String[] cmds = new String[] {
                "uname -a", "ip addr show eth0", "cat /etc/resolv.conf",
                "wget -T 8 -qO- http://example.com | head -n 5",
                "ps | grep bharat-gui", "bharat-audit",
                "bharat-crypto encrypt-test", "ls -la /mnt/bharat", "free -m", "poweroff"
        };
        for (String c : cmds) {
            String label = c.length() > 22 ? c.substring(0, 20) + "…" : c;
            chips.addView(keyChip(label, () -> sendSerialCmd(c)));
        }
        chipScroll.addView(chips);
        page.addView(chipScroll);

        LinearLayout inRow = new LinearLayout(this);
        inRow.setOrientation(LinearLayout.HORIZONTAL);
        inRow.setGravity(Gravity.CENTER_VERTICAL);
        inRow.setPadding(0, Theme.dp(this, 8), 0, 0);
        inRow.addView(keyChip("^C", () -> {
            if (serialClient.isConnected()) serialClient.sendRaw(new byte[] { 0x03 });
            else toast("Connect serial first");
        }));
        serialInput = styledInput("Enter Linux shell command...", InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        inRow.addView(serialInput, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView runBtn = Theme.btn(this, "Run", Theme.CYAN, Theme.BG, v -> {
            sendSerialCmd(serialInput.getText().toString());
            serialInput.setText("");
        });
        LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rlp.leftMargin = Theme.dp(this, 8);
        inRow.addView(runBtn, rlp);
        page.addView(inRow);
        return page;
    }

    private void sendSerialCmd(String cmd) {
        if (!serialClient.isConnected()) {
            toast("Connect serial console first");
            return;
        }
        serialClient.sendLine(cmd);
    }

    private void appendSerial(String text) {
        serialBuffer.append(text);
        if (serialBuffer.length() > MAX_SERIAL_CHARS) {
            serialBuffer.delete(0, serialBuffer.length() - MAX_SERIAL_CHARS);
        }
        serialOutput.setText(serialBuffer.toString());
        serialScroll.post(() -> serialScroll.fullScroll(View.FOCUS_DOWN));
    }

    private void toggleSerial() {
        if (serialClient.isConnected()) {
            serialClient.disconnect();
            serialStatusText.setText("Serial offline (" + vmHost + ":" + serialPort + ")");
            serialStatusText.setTextColor(Theme.MUTED);
            serialConnectBtn.setText("Connect");
            serialConnectBtn.setBackground(Theme.roundBg(Theme.CYAN, 0, 12, this));
            serialConnectBtn.setTextColor(Theme.BG);
            refreshHeader();
            return;
        }
        serialStatusText.setText("Connecting " + vmHost + ":" + serialPort + "...");
        serialStatusText.setTextColor(Theme.SAFFRON);
        serialClient.connect(vmHost, serialPort, new SerialClient.Listener() {
            @Override
            public void onConnected(String endpoint) {
                ui.post(() -> {
                    serialStatusText.setText("Connected • " + endpoint);
                    serialStatusText.setTextColor(Theme.EMERALD);
                    serialConnectBtn.setText("Disconnect");
                    serialConnectBtn.setBackground(Theme.roundBg(Theme.DANGER, 0, 12, MainActivity.this));
                    serialConnectBtn.setTextColor(Theme.TEXT);
                    appendSerial("[Connected to real QEMU serial at " + endpoint + "]\n");
                    refreshHeader();
                    serialClient.sendLine("");
                });
            }

            @Override
            public void onData(String text) {
                ui.post(() -> appendSerial(text));
            }

            @Override
            public void onClosed(String reason) {
                ui.post(() -> {
                    serialStatusText.setText("Serial closed: " + reason);
                    serialStatusText.setTextColor(Theme.MUTED);
                    serialConnectBtn.setText("Connect");
                    serialConnectBtn.setBackground(Theme.roundBg(Theme.CYAN, 0, 12, MainActivity.this));
                    serialConnectBtn.setTextColor(Theme.BG);
                    refreshHeader();
                });
            }
        });
    }

    // -------------------------------------------------------------------------
    // Tab 4: Control (QMP + Endpoints + Termux + Shared Internet)
    // -------------------------------------------------------------------------

    private View buildControlTab() {
        ScrollView sv = new ScrollView(this);
        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setPadding(Theme.dp(this, 12), Theme.dp(this, 12), Theme.dp(this, 12), Theme.dp(this, 20));

        LinearLayout epCard = Theme.card(this);
        epCard.addView(Theme.label(this, "QEMU Socket Endpoints", 14.5f, Theme.TEXT, true));
        hostField = styledInput("127.0.0.1", InputType.TYPE_CLASS_TEXT);
        hostField.setText(vmHost);
        epCard.addView(labeledField("Host / IP", hostField));

        LinearLayout portsRow = new LinearLayout(this);
        portsRow.setOrientation(LinearLayout.HORIZONTAL);
        vncPortField = styledInput("5900", InputType.TYPE_CLASS_NUMBER);
        vncPortField.setText(String.valueOf(vncPort));
        serialPortField = styledInput("4444", InputType.TYPE_CLASS_NUMBER);
        serialPortField.setText(String.valueOf(serialPort));
        qmpPortField = styledInput("4445", InputType.TYPE_CLASS_NUMBER);
        qmpPortField.setText(String.valueOf(qmpPort));
        linuxWebPortField = styledInput("8080", InputType.TYPE_CLASS_NUMBER);
        linuxWebPortField.setText(String.valueOf(linuxWebPort));
        portsRow.addView(labeledField("VNC", vncPortField), weightBtnLp(0, 3));
        portsRow.addView(labeledField("SER", serialPortField), weightBtnLp(3, 3));
        portsRow.addView(labeledField("QMP", qmpPortField), weightBtnLp(3, 3));
        portsRow.addView(labeledField("WEB", linuxWebPortField), weightBtnLp(3, 0));
        epCard.addView(portsRow);

        LinearLayout epBtns = new LinearLayout(this);
        epBtns.setOrientation(LinearLayout.HORIZONTAL);
        epBtns.setPadding(0, Theme.dp(this, 10), 0, 0);
        TextView saveBtn = Theme.btn(this, "Save", Theme.SURFACE, Theme.TEXT, v -> saveEndpoints());
        saveBtn.setBackground(Theme.roundBg(Theme.SURFACE, Theme.BORDER, 12, this));
        epBtns.addView(saveBtn, weightBtnLp(0, 5));
        epBtns.addView(Theme.btn(this, "Connect All", Theme.EMERALD, Theme.BG, v -> {
            saveEndpoints();
            if (!vncClient.isConnected()) toggleVnc();
            if (!serialClient.isConnected()) toggleSerial();
            runQmp("query-status");
        }), weightBtnLp(5, 0));
        epCard.addView(epBtns);
        page.addView(epCard, cardMargins());

        LinearLayout qmpCard = Theme.card(this);
        LinearLayout qmpHead = new LinearLayout(this);
        qmpHead.setOrientation(LinearLayout.HORIZONTAL);
        qmpHead.setGravity(Gravity.CENTER_VERTICAL);
        qmpHead.addView(Theme.label(this, "QMP Hypervisor Control", 14.5f, Theme.TEXT, true),
                new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        vmStateBadge = buildStatusPill("UNKNOWN");
        qmpHead.addView(vmStateBadge);
        qmpCard.addView(qmpHead);

        LinearLayout r1 = new LinearLayout(this);
        r1.setPadding(0, Theme.dp(this, 10), 0, Theme.dp(this, 6));
        r1.addView(qmpBtn("Status", Theme.CYAN, Theme.BG, "query-status"), weightBtnLp(0, 4));
        r1.addView(qmpBtn("Pause", Theme.SAFFRON, Theme.BG, "stop"), weightBtnLp(4, 4));
        r1.addView(qmpBtn("Resume", Theme.EMERALD, Theme.BG, "cont"), weightBtnLp(4, 0));
        qmpCard.addView(r1);

        LinearLayout r2 = new LinearLayout(this);
        r2.setPadding(0, 0, 0, Theme.dp(this, 10));
        r2.addView(qmpBtn("Reset", Theme.INDIGO, Theme.TEXT, "system_reset"), weightBtnLp(0, 4));
        r2.addView(qmpBtn("Power Down", Theme.DANGER, Theme.TEXT, "system_powerdown"), weightBtnLp(4, 4));
        r2.addView(qmpBtn("Force Quit", 0xFF5A1E2B, Theme.TEXT, "quit"), weightBtnLp(4, 0));
        qmpCard.addView(r2);

        qmpOutput = Theme.mono(this, "QMP response will appear here...", 10.5f, Theme.MUTED);
        qmpOutput.setBackground(Theme.roundBg(0xFF040810, Theme.BORDER, 10, this));
        qmpOutput.setPadding(Theme.dp(this, 10), Theme.dp(this, 8), Theme.dp(this, 10), Theme.dp(this, 8));
        qmpOutput.setTextIsSelectable(true);
        qmpCard.addView(qmpOutput);
        page.addView(qmpCard, cardMargins());

        LinearLayout engCard = Theme.card(this);
        engCard.addView(Theme.label(this, "Launch Real QEMU Kernel", 14.5f, Theme.TEXT, true));
        TextView engDesc = Theme.label(this,
                "This APK runs its own built-in Code & HTTP Server (127.0.0.1:" + appServerPort + "). "
                        + "To boot the full ARM64 Linux 7.3.11 kernel with 1280×800 /dev/fb0 GUI, launch qemu-system-aarch64 "
                        + "in Termux (Knox 0x0 safe) or on a PC with adb reverse.",
                11.5f, Theme.MUTED, false);
        engDesc.setPadding(0, Theme.dp(this, 6), 0, Theme.dp(this, 10));
        engCard.addView(engDesc);
        engCard.addView(Theme.btn(this, "1-Tap Launch VM in Termux", Theme.EMERALD, Theme.BG, v -> launchTermuxVm()));
        LinearLayout.LayoutParams cLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        cLp.topMargin = Theme.dp(this, 8);
        TextView copyTermux = Theme.btn(this, "Copy Termux Setup Command", Theme.SURFACE, Theme.TEXT,
                v -> copyText("Termux command", TERMUX_SETUP_CMD));
        copyTermux.setBackground(Theme.roundBg(Theme.SURFACE, Theme.BORDER, 12, this));
        engCard.addView(copyTermux, cLp);
        TextView copyAdb = Theme.btn(this, "Copy PC adb reverse Command", Theme.SURFACE, Theme.CYAN,
                v -> copyText("ADB reverse", ADB_FORWARD_CMD));
        copyAdb.setBackground(Theme.roundBg(Theme.SURFACE, Theme.BORDER, 12, this));
        engCard.addView(copyAdb, cLp);
        page.addView(engCard, cardMargins());

        sv.addView(page);
        return sv;
    }

    private View qmpBtn(String label, int bg, int fg, final String command) {
        return Theme.btn(this, label, bg, fg, v -> runQmp(command));
    }

    private void runQmp(final String command) {
        qmpOutput.setText("Sending QMP '" + command + "'...");
        qmpOutput.setTextColor(Theme.SAFFRON);
        new Thread(() -> {
            try {
                String resp = qmpClient.execute(vmHost, qmpPort, command);
                ui.post(() -> {
                    qmpOutput.setText(resp);
                    qmpOutput.setTextColor(Theme.EMERALD);
                    if (resp.contains("\"running\"")) {
                        vmStateBadge.setText("RUNNING");
                        vmStateBadge.setTextColor(Theme.EMERALD);
                    } else if (resp.contains("\"paused\"")) {
                        vmStateBadge.setText("PAUSED");
                        vmStateBadge.setTextColor(Theme.SAFFRON);
                    } else if (resp.contains("\"shutdown\"") || "quit".equals(command)) {
                        vmStateBadge.setText("STOPPED");
                        vmStateBadge.setTextColor(Theme.DANGER);
                    }
                });
            } catch (Exception e) {
                ui.post(() -> {
                    qmpOutput.setText("Error: " + e.getMessage());
                    qmpOutput.setTextColor(Theme.DANGER);
                    vmStateBadge.setText("OFFLINE");
                    vmStateBadge.setTextColor(Theme.DANGER);
                });
            }
        }).start();
    }

    private void saveEndpoints() {
        String h = hostField.getText().toString().trim();
        if (h.isEmpty()) h = "127.0.0.1";
        vmHost = h;
        vncPort = parsePort(vncPortField.getText().toString(), 5900);
        serialPort = parsePort(serialPortField.getText().toString(), 4444);
        qmpPort = parsePort(qmpPortField.getText().toString(), 4445);
        linuxWebPort = parsePort(linuxWebPortField.getText().toString(), 8080);
        prefs.edit()
                .putString(KEY_HOST, vmHost)
                .putInt(KEY_VNC_PORT, vncPort)
                .putInt(KEY_SERIAL_PORT, serialPort)
                .putInt(KEY_QMP_PORT, qmpPort)
                .putInt(KEY_LINUX_WEB_PORT, linuxWebPort)
                .apply();
        localServer.setVmEndpoints(vmHost, vncPort, serialPort, qmpPort, linuxWebPort);
        guiModeBtns[1].setText("Linux :" + linuxWebPort);
        guiModeBtns[2].setText("VNC :" + vncPort);
        refreshHeader();
        toast("Saved " + vmHost + " (" + vncPort + "/" + serialPort + "/" + qmpPort + "/" + linuxWebPort + ")");
    }

    private int parsePort(String s, int fallback) {
        try {
            int p = Integer.parseInt(s.trim());
            return (p >= 1 && p <= 65535) ? p : fallback;
        } catch (Exception e) {
            return fallback;
        }
    }

    private void launchTermuxVm() {
        try {
            Intent intent = new Intent();
            intent.setComponent(new ComponentName("com.termux", "com.termux.app.RunCommandService"));
            intent.setAction("com.termux.RUN_COMMAND");
            intent.putExtra("com.termux.RUN_COMMAND_PATH", "/data/data/com.termux/files/usr/bin/bash");
            intent.putExtra("com.termux.RUN_COMMAND_ARGUMENTS", new String[] { "-lc", TERMUX_SETUP_CMD });
            intent.putExtra("com.termux.RUN_COMMAND_WORKDIR", "/data/data/com.termux/files/home");
            intent.putExtra("com.termux.RUN_COMMAND_BACKGROUND", false);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) startForegroundService(intent);
            else startService(intent);
            toast("Launched in Termux. Return & tap VNC :5900 or Linux :8080.");
        } catch (Exception e) {
            copyText("Termux command", TERMUX_SETUP_CMD);
            toast("Termux not ready — setup command copied!");
        }
    }

    // -------------------------------------------------------------------------
    // Tab 5: Images (GitHub HTTPS Downloader + SHA-256 Verifier)
    // -------------------------------------------------------------------------

    private View buildImagesTab() {
        ScrollView sv = new ScrollView(this);
        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setPadding(Theme.dp(this, 12), Theme.dp(this, 12), Theme.dp(this, 12), Theme.dp(this, 20));

        LinearLayout hero = Theme.card(this);
        hero.addView(Theme.label(this, "Bharat-OS 2.0 Real ARM64 Images", 15f, Theme.TEXT, true));
        TextView desc = Theme.label(this,
                "Linux 7.3.11-0-virt + Go PID 1 (9/9 hardening) + native /sbin/bharat-gui "
                        + "(1280×800 /dev/fb0 desktop + :8080 Web GUI) + Alpine 3.25.1 + ext4 disk.",
                11.5f, Theme.MUTED, false);
        desc.setPadding(0, Theme.dp(this, 6), 0, Theme.dp(this, 8));
        hero.addView(desc);

        TextView urlText = Theme.mono(this, RELEASE_BASE_URL, 9.5f, Theme.CYAN);
        urlText.setTextIsSelectable(true);
        hero.addView(urlText);

        imageProgressBar = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        imageProgressBar.setMax(100);
        LinearLayout.LayoutParams pbLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Theme.dp(this, 8));
        pbLp.topMargin = Theme.dp(this, 12);
        hero.addView(imageProgressBar, pbLp);

        imageProgressText = Theme.mono(this, "Idle — noBackupFilesDir/real-os/", 10.2f, Theme.MUTED);
        imageProgressText.setPadding(0, Theme.dp(this, 6), 0, Theme.dp(this, 10));
        hero.addView(imageProgressText);

        LinearLayout btns = new LinearLayout(this);
        downloadBtn = Theme.btn(this, "Download & Verify", Theme.SAFFRON, Theme.BG, v -> startImageDownload());
        TextView delBtn = Theme.btn(this, "Clear", Theme.SURFACE, Theme.DANGER, v -> clearImageCache());
        delBtn.setBackground(Theme.roundBg(Theme.SURFACE, Theme.BORDER, 12, this));
        btns.addView(downloadBtn, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.8f));
        LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        dlp.leftMargin = Theme.dp(this, 8);
        btns.addView(delBtn, dlp);
        hero.addView(btns);
        page.addView(hero, cardMargins());

        imagesListContainer = new LinearLayout(this);
        imagesListContainer.setOrientation(LinearLayout.VERTICAL);
        page.addView(imagesListContainer);

        sv.addView(page);
        return sv;
    }

    private File imageDir() {
        File d = new File(getNoBackupFilesDir(), "real-os");
        if (!d.exists()) d.mkdirs();
        return d;
    }

    private void refreshImageList() {
        if (imagesListContainer == null) return;
        imagesListContainer.removeAllViews();
        File dir = imageDir();
        Map<String, String> expected = parseSha256Sums(new File(dir, "SHA256SUMS"));
        for (String name : IMAGE_FILES) {
            File f = new File(dir, name);
            LinearLayout row = Theme.card(this);
            row.addView(Theme.mono(this, name, 11.8f, Theme.TEXT));
            if (f.exists() && f.length() > 0) {
                String st = String.format(Locale.US, "Cached • %.2f MB", f.length() / (1024.0 * 1024.0));
                String exp = expected.get(name);
                if (exp != null) st += " • SHA " + exp.substring(0, 12) + "…";
                row.addView(Theme.label(this, st, 11f, Theme.EMERALD, false));
            } else {
                row.addView(Theme.label(this, "Not downloaded yet", 11f, Theme.MUTED, false));
            }
            imagesListContainer.addView(row, cardMargins());
        }
    }

    private void clearImageCache() {
        if (downloading) return;
        File[] files = imageDir().listFiles();
        if (files != null) for (File f : files) f.delete();
        imageProgressBar.setProgress(0);
        imageProgressText.setText("Cache cleared.");
        refreshImageList();
    }

    private void startImageDownload() {
        if (downloading) return;
        downloading = true;
        downloadBtn.setText("Downloading...");
        imageProgressText.setTextColor(Theme.MUTED);
        new Thread(() -> {
            File dir = imageDir();
            File activeTmp = null;
            try {
                for (int i = 0; i < IMAGE_FILES.length; i++) {
                    final String name = IMAGE_FILES[i];
                    final int idx = i;
                    File tmp = new File(dir, name + ".part");
                    activeTmp = tmp;
                    File dst = new File(dir, name);
                    HttpURLConnection conn = (HttpURLConnection) new URL(RELEASE_BASE_URL + name).openConnection();
                    conn.setConnectTimeout(15000);
                    conn.setReadTimeout(30000);
                    if (conn.getResponseCode() != 200) {
                        throw new IllegalStateException("HTTP " + conn.getResponseCode() + " for " + name);
                    }
                    long total = conn.getContentLengthLong();
                    long read = 0;
                    try (InputStream in = conn.getInputStream(); FileOutputStream fos = new FileOutputStream(tmp)) {
                        byte[] buf = new byte[16384];
                        int n;
                        long last = 0;
                        while ((n = in.read(buf)) > 0) {
                            fos.write(buf, 0, n);
                            read += n;
                            long now = System.currentTimeMillis();
                            if (now - last > 150) {
                                last = now;
                                final int pct = total > 0
                                        ? (int) (((idx + (double) read / total) / IMAGE_FILES.length) * 100)
                                        : (int) (((idx + 0.5) / IMAGE_FILES.length) * 100);
                                final long kb = read / 1024;
                                ui.post(() -> {
                                    imageProgressBar.setProgress(Math.min(100, pct));
                                    imageProgressText.setText(name + " • " + kb + " KB");
                                });
                            }
                        }
                    }
                    if (dst.exists()) dst.delete();
                    if (!tmp.renameTo(dst)) throw new IllegalStateException("Rename failed: " + name);
                }
                Map<String, String> sums = parseSha256Sums(new File(dir, "SHA256SUMS"));
                for (Map.Entry<String, String> e : sums.entrySet()) {
                    String actual = sha256Hex(new File(dir, e.getKey()));
                    if (!actual.equalsIgnoreCase(e.getValue())) {
                        throw new IllegalStateException("SHA-256 mismatch: " + e.getKey());
                    }
                }
                ui.post(() -> {
                    imageProgressBar.setProgress(100);
                    imageProgressText.setText("Verified all " + sums.size() + " images (SHA-256 OK)!");
                    imageProgressText.setTextColor(Theme.EMERALD);
                    downloadBtn.setText("Download & Verify");
                    downloading = false;
                    refreshImageList();
                });
            } catch (Exception e) {
                if (activeTmp != null && activeTmp.exists()) activeTmp.delete();
                ui.post(() -> {
                    imageProgressText.setText("Error: " + e.getMessage());
                    imageProgressText.setTextColor(Theme.DANGER);
                    downloadBtn.setText("Download & Verify");
                    downloading = false;
                    refreshImageList();
                });
            }
        }).start();
    }

    private Map<String, String> parseSha256Sums(File f) {
        Map<String, String> m = new HashMap<>();
        if (!f.exists()) return m;
        try (BufferedReader br = new BufferedReader(new FileReader(f))) {
            String l;
            while ((l = br.readLine()) != null) {
                String[] p = l.trim().split("\\s+");
                if (p.length >= 2 && p[0].length() == 64) {
                    m.put(p[p.length - 1].replaceFirst("^\\*", ""), p[0]);
                }
            }
        } catch (Exception ignored) {}
        return m;
    }

    private String sha256Hex(File f) throws Exception {
        MessageDigest md = MessageDigest.getInstance("SHA-256");
        try (FileInputStream fis = new FileInputStream(f)) {
            byte[] buf = new byte[16384];
            int n;
            while ((n = fis.read(buf)) > 0) md.update(buf, 0, n);
        }
        StringBuilder sb = new StringBuilder(64);
        for (byte b : md.digest()) sb.append(String.format(Locale.US, "%02x", b & 0xFF));
        return sb.toString();
    }

    // -------------------------------------------------------------------------
    // Helpers
    // -------------------------------------------------------------------------

    private TextView keyChip(String text, final Runnable action) {
        TextView tv = Theme.mono(this, text, 10.5f, Theme.TEXT);
        tv.setBackground(Theme.roundBg(Theme.CARD, Theme.BORDER, 10, this));
        tv.setPadding(Theme.dp(this, 10), Theme.dp(this, 6), Theme.dp(this, 10), Theme.dp(this, 6));
        tv.setOnClickListener(v -> action.run());
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.rightMargin = Theme.dp(this, 5);
        tv.setLayoutParams(lp);
        return tv;
    }

    private EditText styledInput(String hint, int inputType) {
        EditText et = new EditText(this);
        et.setHint(hint);
        et.setHintTextColor(Theme.MUTED);
        et.setTextColor(Theme.TEXT);
        et.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
        et.setTypeface(Typeface.MONOSPACE);
        et.setSingleLine(true);
        et.setInputType(inputType);
        et.setBackground(Theme.roundBg(0xFF07101E, Theme.BORDER, 11, this));
        et.setPadding(Theme.dp(this, 10), Theme.dp(this, 8), Theme.dp(this, 10), Theme.dp(this, 8));
        return et;
    }

    private LinearLayout labeledField(String caption, View field) {
        LinearLayout ll = new LinearLayout(this);
        ll.setOrientation(LinearLayout.VERTICAL);
        TextView lbl = Theme.label(this, caption, 10f, Theme.MUTED, true);
        lbl.setPadding(Theme.dp(this, 2), Theme.dp(this, 5), 0, Theme.dp(this, 2));
        ll.addView(lbl);
        ll.addView(field);
        return ll;
    }

    private LinearLayout.LayoutParams cardMargins() {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = Theme.dp(this, 10);
        return lp;
    }

    private LinearLayout.LayoutParams cardMarginsSmall() {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = Theme.dp(this, 8);
        return lp;
    }

    private LinearLayout.LayoutParams weightBtnLp(int leftDp, int rightDp) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        lp.leftMargin = Theme.dp(this, leftDp);
        lp.rightMargin = Theme.dp(this, rightDp);
        return lp;
    }

    private void copyText(String label, String text) {
        ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
        if (cm != null) {
            cm.setPrimaryClip(ClipData.newPlainText(label, text));
            toast("Copied " + label);
        }
    }

    private void toast(String msg) {
        Toast.makeText(this, msg, Toast.LENGTH_SHORT).show();
    }
}
