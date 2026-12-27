package org.bharatos.realvm;

import android.app.Activity;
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
import org.bharatos.realvm.ui.Theme;
import org.bharatos.realvm.ui.VncSurfaceView;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.FileReader;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.security.MessageDigest;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

/**
 * Full-screen immersive GUI client for Bharat-OS Real ARM64 Linux running inside QEMU.
 * Connects over real TCP sockets to:
 *   - VNC RFB 3.8 framebuffer (default 127.0.0.1:5900, virtio-gpu-pci)
 *   - Serial console ttyAMA0  (default 127.0.0.1:4444)
 *   - QMP JSON control socket (default 127.0.0.1:4445)
 *
 * Host internet is shared into the guest kernel via QEMU SLIRP NAT (-netdev user,id=net0)
 * with guest DHCP (udhcpc -> 10.0.2.15/24, DNS 10.0.2.3).
 */
public final class MainActivity extends Activity {
    private static final String PREFS = "bharatos_realvm_prefs";
    private static final String KEY_HOST = "vm_host";
    private static final String KEY_VNC_PORT = "vm_vnc_port";
    private static final String KEY_SERIAL_PORT = "vm_serial_port";
    private static final String KEY_QMP_PORT = "vm_qmp_port";

    private static final String RELEASE_BASE_URL =
            "https://raw.githubusercontent.com/khush-SecondTheCoddee/bharat-os/main/releases/real-linux-v1.0/";
    private static final String TERMUX_SETUP_CMD =
            "curl -fL https://raw.githubusercontent.com/khush-SecondTheCoddee/bharat-os/main/real-os/setup-termux.sh | bash";
    private static final String ADB_FORWARD_CMD =
            "adb reverse tcp:5900 tcp:5900 && adb reverse tcp:4444 tcp:4444 && adb reverse tcp:4445 tcp:4445";

    private static final String[] IMAGE_FILES = new String[] {
            "SHA256SUMS",
            "bharat-os-real-Image-arm64",
            "bharat-os-real-initramfs.cpio.gz",
            "bharat-os-real-disk.img"
    };

    private static final int TAB_DISPLAY = 0;
    private static final int TAB_CONSOLE = 1;
    private static final int TAB_CONTROL = 2;
    private static final int TAB_IMAGES = 3;

    private final Handler ui = new Handler(Looper.getMainLooper());
    private final VncClient vncClient = new VncClient();
    private final SerialClient serialClient = new SerialClient();
    private final QmpClient qmpClient = new QmpClient();

    private SharedPreferences prefs;
    private String vmHost = "127.0.0.1";
    private int vncPort = 5900;
    private int serialPort = 4444;
    private int qmpPort = 4445;

    private int currentTab = TAB_DISPLAY;
    private final View[] tabPages = new View[4];
    private final TextView[] tabButtons = new TextView[4];

    // Header indicators
    private View statusDot;
    private TextView headerSub;
    private TextView pillVnc;
    private TextView pillSerial;

    // Display tab
    private VncSurfaceView vncView;
    private TextView vncStatusText;
    private TextView vncConnectBtn;
    private LinearLayout vncEmptyOverlay;
    private EditText vncInput;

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

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Theme.BG);

        root.addView(buildHeader(), new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        FrameLayout content = new FrameLayout(this);
        tabPages[TAB_DISPLAY] = buildDisplayTab();
        tabPages[TAB_CONSOLE] = buildConsoleTab();
        tabPages[TAB_CONTROL] = buildControlTab();
        tabPages[TAB_IMAGES] = buildImagesTab();
        for (int i = 0; i < tabPages.length; i++) {
            content.addView(tabPages[i], new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        }
        root.addView(content, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        root.addView(buildBottomNav(), new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        setContentView(root);
        selectTab(TAB_DISPLAY);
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
        super.onDestroy();
    }

    // -------------------------------------------------------------------------
    // Header & Navigation
    // -------------------------------------------------------------------------

    private View buildHeader() {
        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setBackgroundColor(Theme.SURFACE);
        bar.setPadding(Theme.dp(this, 14), Theme.dp(this, 12), Theme.dp(this, 14), Theme.dp(this, 10));

        statusDot = new View(this);
        statusDot.setBackground(Theme.roundBg(Theme.MUTED, 0, 6, this));
        LinearLayout.LayoutParams dotLp = new LinearLayout.LayoutParams(Theme.dp(this, 9), Theme.dp(this, 9));
        dotLp.rightMargin = Theme.dp(this, 10);
        bar.addView(statusDot, dotLp);

        LinearLayout titles = new LinearLayout(this);
        titles.setOrientation(LinearLayout.VERTICAL);
        TextView title = Theme.label(this, "Bharat-OS RealVM", 15.5f, Theme.TEXT, true);
        headerSub = Theme.mono(this, vmHost + "  •  SLIRP NAT", 10.5f, Theme.MUTED);
        titles.addView(title);
        titles.addView(headerSub);
        bar.addView(titles, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        pillVnc = buildStatusPill("VNC");
        pillSerial = buildStatusPill("SER");
        LinearLayout.LayoutParams pLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        pLp.leftMargin = Theme.dp(this, 6);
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
        TextView tv = Theme.mono(this, text, 9.5f, Theme.MUTED);
        tv.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
        tv.setPadding(Theme.dp(this, 8), Theme.dp(this, 4), Theme.dp(this, 8), Theme.dp(this, 4));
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
        row.setPadding(Theme.dp(this, 8), Theme.dp(this, 8), Theme.dp(this, 8), Theme.dp(this, 10));

        String[] names = new String[] { "Display", "Console", "Control", "Images" };
        for (int i = 0; i < names.length; i++) {
            final int idx = i;
            TextView tv = Theme.label(this, names[i], 12f, Theme.MUTED, true);
            tv.setGravity(Gravity.CENTER);
            tv.setPadding(Theme.dp(this, 8), Theme.dp(this, 10), Theme.dp(this, 8), Theme.dp(this, 10));
            tv.setOnClickListener(v -> selectTab(idx));
            tabButtons[i] = tv;
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            lp.leftMargin = Theme.dp(this, 4);
            lp.rightMargin = Theme.dp(this, 4);
            row.addView(tv, lp);
        }
        outer.addView(row);
        return outer;
    }

    private void selectTab(int idx) {
        currentTab = idx;
        for (int i = 0; i < tabPages.length; i++) {
            tabPages[i].setVisibility(i == idx ? View.VISIBLE : View.GONE);
            if (i == idx) {
                tabButtons[i].setTextColor(Theme.BG);
                tabButtons[i].setBackground(Theme.roundBg(i == TAB_DISPLAY ? Theme.SAFFRON : Theme.CYAN, 0, 14, this));
            } else {
                tabButtons[i].setTextColor(Theme.MUTED);
                tabButtons[i].setBackground(Theme.roundBg(Theme.CARD, Theme.BORDER, 14, this));
            }
        }
        if (idx == TAB_IMAGES) {
            refreshImageList();
        }
    }

    private void refreshHeader() {
        boolean vOk = vncClient.isConnected();
        boolean sOk = serialClient.isConnected();
        headerSub.setText(vmHost + "  •  SLIRP NAT");
        statusDot.setBackground(Theme.roundBg((vOk || sOk) ? Theme.EMERALD : Theme.MUTED, 0, 6, this));

        pillVnc.setTextColor(vOk ? Theme.EMERALD : Theme.MUTED);
        pillVnc.setBackground(Theme.roundBg(vOk ? Theme.alpha(Theme.EMERALD, 36) : Theme.CARD,
                vOk ? Theme.EMERALD : Theme.BORDER, 10, this));

        pillSerial.setTextColor(sOk ? Theme.CYAN : Theme.MUTED);
        pillSerial.setBackground(Theme.roundBg(sOk ? Theme.alpha(Theme.CYAN, 36) : Theme.CARD,
                sOk ? Theme.CYAN : Theme.BORDER, 10, this));
    }

    // -------------------------------------------------------------------------
    // Tab 1: Display (Real VNC RFB 3.8 Framebuffer)
    // -------------------------------------------------------------------------

    private View buildDisplayTab() {
        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);

        // Top control strip
        LinearLayout topStrip = new LinearLayout(this);
        topStrip.setOrientation(LinearLayout.HORIZONTAL);
        topStrip.setGravity(Gravity.CENTER_VERTICAL);
        topStrip.setPadding(Theme.dp(this, 12), Theme.dp(this, 8), Theme.dp(this, 12), Theme.dp(this, 8));
        topStrip.setBackgroundColor(Theme.alpha(Theme.SURFACE, 230));

        vncStatusText = Theme.mono(this, "VNC disconnected  (" + vmHost + ":" + vncPort + ")", 10.5f, Theme.MUTED);
        topStrip.addView(vncStatusText, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        vncConnectBtn = Theme.btn(this, "Connect", Theme.SAFFRON, Theme.BG, v -> toggleVnc());
        vncConnectBtn.setPadding(Theme.dp(this, 14), Theme.dp(this, 7), Theme.dp(this, 14), Theme.dp(this, 7));
        topStrip.addView(vncConnectBtn);
        page.addView(topStrip);

        // Framebuffer area with overlay when disconnected
        FrameLayout fbFrame = new FrameLayout(this);
        fbFrame.setBackgroundColor(0xFF030509);

        vncView = new VncSurfaceView(this);
        vncView.attachClient(vncClient);
        vncView.setPlaceholder("Live virtio-gpu-pci VNC framebuffer");
        fbFrame.addView(vncView, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        vncEmptyOverlay = Theme.card(this);
        vncEmptyOverlay.setBackground(Theme.roundBg(Theme.alpha(Theme.CARD, 235), Theme.BORDER, 18, this));
        vncEmptyOverlay.setGravity(Gravity.CENTER_HORIZONTAL);
        TextView ovTitle = Theme.label(this, "Ready to Boot Real ARM64 Linux", 16f, Theme.TEXT, true);
        ovTitle.setGravity(Gravity.CENTER);
        TextView ovBody = Theme.label(this,
                "This app renders a real QEMU virtual machine over VNC (:" + vncPort
                        + "), Serial (:" + serialPort + "), and QMP (:" + qmpPort
                        + ") with shared host internet via SLIRP NAT.",
                12f, Theme.MUTED, false);
        ovBody.setGravity(Gravity.CENTER);
        ovBody.setPadding(0, Theme.dp(this, 8), 0, Theme.dp(this, 14));

        LinearLayout ovBtns = new LinearLayout(this);
        ovBtns.setOrientation(LinearLayout.HORIZONTAL);
        TextView bLaunch = Theme.btn(this, "Launch in Termux", Theme.EMERALD, Theme.BG, v -> launchTermuxVm());
        TextView bImgs = Theme.btn(this, "OS Images", Theme.INDIGO, Theme.TEXT, v -> selectTab(TAB_IMAGES));
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        blp.rightMargin = Theme.dp(this, 6);
        LinearLayout.LayoutParams brp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        brp.leftMargin = Theme.dp(this, 6);
        ovBtns.addView(bLaunch, blp);
        ovBtns.addView(bImgs, brp);

        TextView bConsole = Theme.btn(this, "Open Serial Console Instead", Theme.SURFACE, Theme.CYAN,
                v -> selectTab(TAB_CONSOLE));
        bConsole.setBackground(Theme.roundBg(Theme.SURFACE, Theme.CYAN, 12, this));
        LinearLayout.LayoutParams bcp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        bcp.topMargin = Theme.dp(this, 8);

        vncEmptyOverlay.addView(ovTitle);
        vncEmptyOverlay.addView(ovBody);
        vncEmptyOverlay.addView(ovBtns, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        vncEmptyOverlay.addView(bConsole, bcp);

        FrameLayout.LayoutParams ovLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER);
        ovLp.leftMargin = Theme.dp(this, 22);
        ovLp.rightMargin = Theme.dp(this, 22);
        fbFrame.addView(vncEmptyOverlay, ovLp);

        page.addView(fbFrame, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        // Keyboard input strip for VNC
        LinearLayout keyBar = new LinearLayout(this);
        keyBar.setOrientation(LinearLayout.VERTICAL);
        keyBar.setBackgroundColor(Theme.SURFACE);
        keyBar.setPadding(Theme.dp(this, 10), Theme.dp(this, 8), Theme.dp(this, 10), Theme.dp(this, 8));

        HorizontalScrollView chipScroll = new HorizontalScrollView(this);
        chipScroll.setHorizontalScrollBarEnabled(false);
        LinearLayout chips = new LinearLayout(this);
        chips.setOrientation(LinearLayout.HORIZONTAL);
        chips.addView(keyChip("Enter", () -> sendVncTap(0xFF0D)));
        chips.addView(keyChip("Tab", () -> sendVncTap(0xFF09)));
        chips.addView(keyChip("Esc", () -> sendVncTap(0xFF1B)));
        chips.addView(keyChip("Bksp", () -> sendVncTap(0xFF08)));
        chips.addView(keyChip("Ctrl+C", () -> vncClient.sendKeyCombo(0xFFE3, 'c')));
        chips.addView(keyChip("Ctrl+D", () -> vncClient.sendKeyCombo(0xFFE3, 'd')));
        chips.addView(keyChip("↑", () -> sendVncTap(0xFF52)));
        chips.addView(keyChip("↓", () -> sendVncTap(0xFF54)));
        chipScroll.addView(chips);
        keyBar.addView(chipScroll);

        LinearLayout inputRow = new LinearLayout(this);
        inputRow.setOrientation(LinearLayout.HORIZONTAL);
        inputRow.setGravity(Gravity.CENTER_VERTICAL);
        inputRow.setPadding(0, Theme.dp(this, 6), 0, 0);

        vncInput = styledInput("Type text to send over VNC keyboard...", InputType.TYPE_CLASS_TEXT);
        inputRow.addView(vncInput, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView sendVncBtn = Theme.btn(this, "Send", Theme.INDIGO, Theme.TEXT, v -> {
            String t = vncInput.getText().toString();
            if (!t.isEmpty()) {
                if (!vncClient.isConnected()) {
                    toast("Connect VNC first");
                    return;
                }
                vncClient.sendText(t + "\n");
                vncInput.setText("");
            }
        });
        LinearLayout.LayoutParams sLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        sLp.leftMargin = Theme.dp(this, 8);
        inputRow.addView(sendVncBtn, sLp);

        keyBar.addView(inputRow);
        page.addView(keyBar);
        return page;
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
            vncStatusText.setText("VNC disconnected  (" + vmHost + ":" + vncPort + ")");
            vncStatusText.setTextColor(Theme.MUTED);
            vncConnectBtn.setText("Connect");
            vncConnectBtn.setBackground(Theme.roundBg(Theme.SAFFRON, 0, 12, this));
            vncConnectBtn.setTextColor(Theme.BG);
            vncEmptyOverlay.setVisibility(View.VISIBLE);
            refreshHeader();
            return;
        }
        vncStatusText.setText("Connecting to " + vmHost + ":" + vncPort + "...");
        vncStatusText.setTextColor(Theme.SAFFRON);
        vncConnectBtn.setText("Cancel");
        vncClient.connect(vmHost, vncPort, new VncClient.Listener() {
            @Override
            public void onConnected(int width, int height, String desktopName) {
                ui.post(() -> {
                    vncStatusText.setText("Live " + width + "×" + height + "  •  " + desktopName);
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
    // Tab 2: Console (Real Serial TCP ttyAMA0)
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

        // Terminal output card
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

        // Quick real Linux command chips
        HorizontalScrollView chipScroll = new HorizontalScrollView(this);
        chipScroll.setHorizontalScrollBarEnabled(false);
        LinearLayout chips = new LinearLayout(this);
        chips.setOrientation(LinearLayout.HORIZONTAL);
        String[] cmds = new String[] {
                "uname -a",
                "ip addr show eth0",
                "cat /etc/resolv.conf",
                "wget -T 8 -qO- http://example.com | head -n 5",
                "bharat-audit",
                "bharat-crypto encrypt-test",
                "ls -la /mnt/bharat",
                "free -m",
                "df -h",
                "cat /etc/os-release",
                "poweroff"
        };
        for (String c : cmds) {
            final String cmd = c;
            String label = cmd.length() > 22 ? cmd.substring(0, 20) + "…" : cmd;
            chips.addView(keyChip(label, () -> sendSerialCmd(cmd)));
        }
        chipScroll.addView(chips);
        page.addView(chipScroll);

        // Input row
        LinearLayout inRow = new LinearLayout(this);
        inRow.setOrientation(LinearLayout.HORIZONTAL);
        inRow.setGravity(Gravity.CENTER_VERTICAL);
        inRow.setPadding(0, Theme.dp(this, 8), 0, 0);

        TextView ctrlC = keyChip("^C", () -> {
            if (serialClient.isConnected()) serialClient.sendRaw(new byte[] { 0x03 });
            else toast("Connect serial first");
        });
        inRow.addView(ctrlC);

        serialInput = styledInput("Enter Linux shell command...", InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        inRow.addView(serialInput, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView runBtn = Theme.btn(this, "Run", Theme.CYAN, Theme.BG, v -> {
            String cmd = serialInput.getText().toString();
            sendSerialCmd(cmd);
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
                    // Prompt shell cleanly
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
    // Tab 3: Control (Real QMP JSON + Termux Engine + Shared Internet)
    // -------------------------------------------------------------------------

    private View buildControlTab() {
        ScrollView sv = new ScrollView(this);
        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setPadding(Theme.dp(this, 12), Theme.dp(this, 12), Theme.dp(this, 12), Theme.dp(this, 20));

        // 1. VM Endpoint Card
        LinearLayout epCard = Theme.card(this);
        epCard.addView(Theme.label(this, "QEMU Socket Endpoints", 14.5f, Theme.TEXT, true));
        TextView epHint = Theme.label(this, "Use 127.0.0.1 for Termux or ADB reverse, or your PC's LAN IP.", 11f, Theme.MUTED, false);
        epHint.setPadding(0, Theme.dp(this, 2), 0, Theme.dp(this, 10));
        epCard.addView(epHint);

        hostField = styledInput("Host (e.g. 127.0.0.1)", InputType.TYPE_CLASS_TEXT);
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
        LinearLayout.LayoutParams pLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        pLp.rightMargin = Theme.dp(this, 6);
        LinearLayout.LayoutParams pLpMid = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        pLpMid.leftMargin = Theme.dp(this, 3);
        pLpMid.rightMargin = Theme.dp(this, 3);
        LinearLayout.LayoutParams pLpEnd = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        pLpEnd.leftMargin = Theme.dp(this, 6);
        portsRow.addView(labeledField("VNC", vncPortField), pLp);
        portsRow.addView(labeledField("Serial", serialPortField), pLpMid);
        portsRow.addView(labeledField("QMP", qmpPortField), pLpEnd);
        epCard.addView(portsRow);

        LinearLayout epBtns = new LinearLayout(this);
        epBtns.setOrientation(LinearLayout.HORIZONTAL);
        epBtns.setPadding(0, Theme.dp(this, 10), 0, 0);
        TextView saveBtn = Theme.btn(this, "Save Endpoints", Theme.CARD, Theme.TEXT, v -> saveEndpoints());
        saveBtn.setBackground(Theme.roundBg(Theme.SURFACE, Theme.BORDER, 12, this));
        TextView connAllBtn = Theme.btn(this, "Connect All", Theme.EMERALD, Theme.BG, v -> {
            saveEndpoints();
            if (!vncClient.isConnected()) toggleVnc();
            if (!serialClient.isConnected()) toggleSerial();
            runQmp("query-status");
        });
        LinearLayout.LayoutParams b1 = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        b1.rightMargin = Theme.dp(this, 6);
        LinearLayout.LayoutParams b2 = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        b2.leftMargin = Theme.dp(this, 6);
        epBtns.addView(saveBtn, b1);
        epBtns.addView(connAllBtn, b2);
        epCard.addView(epBtns);
        page.addView(epCard, cardMargins());

        // 2. QMP Power & State Card
        LinearLayout qmpCard = Theme.card(this);
        LinearLayout qmpHead = new LinearLayout(this);
        qmpHead.setOrientation(LinearLayout.HORIZONTAL);
        qmpHead.setGravity(Gravity.CENTER_VERTICAL);
        qmpHead.addView(Theme.label(this, "QMP Hypervisor Control", 14.5f, Theme.TEXT, true),
                new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        vmStateBadge = buildStatusPill("UNKNOWN");
        qmpHead.addView(vmStateBadge);
        qmpCard.addView(qmpHead);

        LinearLayout row1 = new LinearLayout(this);
        row1.setOrientation(LinearLayout.HORIZONTAL);
        row1.setPadding(0, Theme.dp(this, 10), 0, Theme.dp(this, 6));
        row1.addView(qmpBtn("Status", Theme.CYAN, Theme.BG, "query-status"), weightBtnLp(0, 4));
        row1.addView(qmpBtn("Pause", Theme.SAFFRON, Theme.BG, "stop"), weightBtnLp(4, 4));
        row1.addView(qmpBtn("Resume", Theme.EMERALD, Theme.BG, "cont"), weightBtnLp(4, 0));
        qmpCard.addView(row1);

        LinearLayout row2 = new LinearLayout(this);
        row2.setOrientation(LinearLayout.HORIZONTAL);
        row2.setPadding(0, 0, 0, Theme.dp(this, 10));
        row2.addView(qmpBtn("Reset", Theme.INDIGO, Theme.TEXT, "system_reset"), weightBtnLp(0, 4));
        row2.addView(qmpBtn("Power Down", Theme.DANGER, Theme.TEXT, "system_powerdown"), weightBtnLp(4, 4));
        row2.addView(qmpBtn("Force Quit", 0xFF5A1E2B, Theme.TEXT, "quit"), weightBtnLp(4, 0));
        qmpCard.addView(row2);

        qmpOutput = Theme.mono(this, "QMP response will appear here...", 10.5f, Theme.MUTED);
        qmpOutput.setBackground(Theme.roundBg(0xFF040810, Theme.BORDER, 10, this));
        qmpOutput.setPadding(Theme.dp(this, 10), Theme.dp(this, 8), Theme.dp(this, 10), Theme.dp(this, 8));
        qmpOutput.setTextIsSelectable(true);
        qmpCard.addView(qmpOutput);
        page.addView(qmpCard, cardMargins());

        // 3. Shared Host Internet Card
        LinearLayout netCard = Theme.card(this);
        netCard.addView(Theme.label(this, "Shared Main-OS Internet (SLIRP NAT)", 14.5f, Theme.TEXT, true));
        TextView netInfo = Theme.label(this,
                "QEMU forwards guest traffic through Android's active Wi-Fi or 5G connection "
                        + "with no extra VPN or root required.\n"
                        + "• NIC: virtio-net-device (-netdev user,id=net0)\n"
                        + "• Guest IP: 10.0.2.15/24  • Gateway: 10.0.2.2  • DNS: 10.0.2.3",
                11.5f, Theme.MUTED, false);
        netInfo.setPadding(0, Theme.dp(this, 6), 0, Theme.dp(this, 10));
        netCard.addView(netInfo);

        TextView testNetBtn = Theme.btn(this, "Test Live Internet in Guest", Theme.CYAN, Theme.BG, v -> {
            selectTab(TAB_CONSOLE);
            if (!serialClient.isConnected()) {
                toggleSerial();
                ui.postDelayed(() -> sendSerialCmd("ip addr show eth0; wget -T 8 -qO- http://example.com | head -n 4"), 1200);
            } else {
                sendSerialCmd("ip addr show eth0; wget -T 8 -qO- http://example.com | head -n 4");
            }
        });
        netCard.addView(testNetBtn);
        page.addView(netCard, cardMargins());

        // 4. Execution Engine Card (Termux / PC)
        LinearLayout engCard = Theme.card(this);
        engCard.addView(Theme.label(this, "Run Real QEMU Engine", 14.5f, Theme.TEXT, true));
        TextView engDesc = Theme.label(this,
                "Android blocks direct KVM on stock One UI (Knox 0x0). Start real qemu-system-aarch64 "
                        + "either inside Termux on your Galaxy A53 5G (TCG software emulation) or on a PC "
                        + "forwarded over USB with adb reverse.",
                11.5f, Theme.MUTED, false);
        engDesc.setPadding(0, Theme.dp(this, 6), 0, Theme.dp(this, 10));
        engCard.addView(engDesc);

        engCard.addView(Theme.btn(this, "1-Tap Launch VM in Termux", Theme.EMERALD, Theme.BG, v -> launchTermuxVm()));
        TextView copyTermux = Theme.btn(this, "Copy Termux Setup Command", Theme.SURFACE, Theme.TEXT,
                v -> copyText("Termux command", TERMUX_SETUP_CMD));
        copyTermux.setBackground(Theme.roundBg(Theme.SURFACE, Theme.BORDER, 12, this));
        LinearLayout.LayoutParams cLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        cLp.topMargin = Theme.dp(this, 8);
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
        qmpOutput.setText("Sending QMP '" + command + "' to " + vmHost + ":" + qmpPort + "...");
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
                    } else if (resp.contains("\"shutdown\"")) {
                        vmStateBadge.setText("STOPPED");
                        vmStateBadge.setTextColor(Theme.DANGER);
                    }
                });
            } catch (Exception e) {
                ui.post(() -> {
                    qmpOutput.setText("Error: " + (e.getMessage() == null ? e.toString() : e.getMessage()));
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
        prefs.edit()
                .putString(KEY_HOST, vmHost)
                .putInt(KEY_VNC_PORT, vncPort)
                .putInt(KEY_SERIAL_PORT, serialPort)
                .putInt(KEY_QMP_PORT, qmpPort)
                .apply();
        refreshHeader();
        toast("Saved " + vmHost + " (" + vncPort + "/" + serialPort + "/" + qmpPort + ")");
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
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                startForegroundService(intent);
            } else {
                startService(intent);
            }
            toast("Sent launch command to Termux. Return here & tap Connect once booted.");
        } catch (Exception e) {
            copyText("Termux command", TERMUX_SETUP_CMD);
            toast("Termux not ready — setup command copied to clipboard!");
        }
    }

    // -------------------------------------------------------------------------
    // Tab 4: Images (Real GitHub HTTPS Downloader + SHA-256 Verifier)
    // -------------------------------------------------------------------------

    private View buildImagesTab() {
        ScrollView sv = new ScrollView(this);
        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setPadding(Theme.dp(this, 12), Theme.dp(this, 12), Theme.dp(this, 12), Theme.dp(this, 20));

        LinearLayout hero = Theme.card(this);
        hero.addView(Theme.label(this, "Bharat-OS Real ARM64 Linux Images", 15f, Theme.TEXT, true));
        TextView desc = Theme.label(this,
                "Official Linux 7.3.11-0-virt + static Go PID 1 (9/9 hardening sysctls) + Alpine 3.25.1 "
                        + "aarch64 rootfs + ext4 persistent disk. Verified against GitHub SHA256SUMS.",
                11.5f, Theme.MUTED, false);
        desc.setPadding(0, Theme.dp(this, 6), 0, Theme.dp(this, 10));
        hero.addView(desc);

        TextView urlText = Theme.mono(this, RELEASE_BASE_URL, 9.8f, Theme.CYAN);
        urlText.setTextIsSelectable(true);
        hero.addView(urlText);

        imageProgressBar = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        imageProgressBar.setMax(100);
        imageProgressBar.setProgress(0);
        LinearLayout.LayoutParams pbLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Theme.dp(this, 8));
        pbLp.topMargin = Theme.dp(this, 12);
        hero.addView(imageProgressBar, pbLp);

        imageProgressText = Theme.mono(this, "Idle — stored in app-private noBackupFilesDir/real-os/", 10.5f, Theme.MUTED);
        imageProgressText.setPadding(0, Theme.dp(this, 6), 0, Theme.dp(this, 10));
        hero.addView(imageProgressText);

        LinearLayout btns = new LinearLayout(this);
        btns.setOrientation(LinearLayout.HORIZONTAL);
        downloadBtn = Theme.btn(this, "Download & Verify All", Theme.SAFFRON, Theme.BG, v -> startImageDownload());
        TextView deleteBtn = Theme.btn(this, "Clear Cache", Theme.SURFACE, Theme.DANGER, v -> clearImageCache());
        deleteBtn.setBackground(Theme.roundBg(Theme.SURFACE, Theme.BORDER, 12, this));
        LinearLayout.LayoutParams b1 = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.5f);
        b1.rightMargin = Theme.dp(this, 6);
        LinearLayout.LayoutParams b2 = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        b2.leftMargin = Theme.dp(this, 6);
        btns.addView(downloadBtn, b1);
        btns.addView(deleteBtn, b2);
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
            row.addView(Theme.mono(this, name, 12f, Theme.TEXT));
            if (f.exists() && f.length() > 0) {
                String status = String.format(Locale.US, "Cached • %.2f MB", f.length() / (1024.0 * 1024.0));
                int color = Theme.EMERALD;
                String exp = expected.get(name);
                if (exp != null) {
                    status += " • SHA expected " + exp.substring(0, Math.min(12, exp.length())) + "…";
                }
                TextView st = Theme.label(this, status, 11f, color, false);
                st.setPadding(0, Theme.dp(this, 4), 0, 0);
                row.addView(st);
            } else {
                TextView st = Theme.label(this, "Not downloaded yet", 11f, Theme.MUTED, false);
                st.setPadding(0, Theme.dp(this, 4), 0, 0);
                row.addView(st);
            }
            imagesListContainer.addView(row, cardMargins());
        }
    }

    private void clearImageCache() {
        if (downloading) {
            toast("Wait for download to finish");
            return;
        }
        File dir = imageDir();
        File[] files = dir.listFiles();
        if (files != null) {
            for (File f : files) f.delete();
        }
        imageProgressBar.setProgress(0);
        imageProgressText.setText("Cache cleared.");
        refreshImageList();
    }

    private void startImageDownload() {
        if (downloading) return;
        downloading = true;
        downloadBtn.setText("Downloading...");
        imageProgressBar.setProgress(0);
        imageProgressText.setTextColor(Theme.MUTED);
        new Thread(() -> {
            File dir = imageDir();
            File activeTmp = null;
            try {
                for (int i = 0; i < IMAGE_FILES.length; i++) {
                    final String name = IMAGE_FILES[i];
                    final int fileIdx = i;
                    ui.post(() -> imageProgressText.setText(
                            "Downloading " + name + " (" + (fileIdx + 1) + "/" + IMAGE_FILES.length + ")..."));

                    File tmp = new File(dir, name + ".part");
                    activeTmp = tmp;
                    File dst = new File(dir, name);
                    URL url = new URL(RELEASE_BASE_URL + name);
                    HttpURLConnection conn = (HttpURLConnection) url.openConnection();
                    conn.setConnectTimeout(15000);
                    conn.setReadTimeout(30000);
                    conn.setInstanceFollowRedirects(true);
                    int code = conn.getResponseCode();
                    if (code != 200) {
                        throw new IllegalStateException("HTTP " + code + " for " + name);
                    }
                    long total = conn.getContentLengthLong();
                    long readTotal = 0;
                    try (InputStream in = conn.getInputStream();
                         FileOutputStream fos = new FileOutputStream(tmp)) {
                        byte[] buf = new byte[16384];
                        int n;
                        long lastUpdate = 0;
                        while ((n = in.read(buf)) > 0) {
                            fos.write(buf, 0, n);
                            readTotal += n;
                            long now = System.currentTimeMillis();
                            if (now - lastUpdate > 150) {
                                lastUpdate = now;
                                final int pct = total > 0
                                        ? (int) (((fileIdx + (double) readTotal / total) / IMAGE_FILES.length) * 100)
                                        : (int) (((fileIdx + 0.5) / IMAGE_FILES.length) * 100);
                                final long mb = readTotal / 1024;
                                ui.post(() -> {
                                    imageProgressBar.setProgress(Math.min(100, Math.max(0, pct)));
                                    imageProgressText.setText(name + " • " + mb + " KB");
                                });
                            }
                        }
                    }
                    if (dst.exists()) dst.delete();
                    if (!tmp.renameTo(dst)) {
                        throw new IllegalStateException("Failed to move " + name);
                    }
                }

                // Verify SHA-256 against SHA256SUMS
                ui.post(() -> imageProgressText.setText("Verifying SHA-256 checksums..."));
                Map<String, String> sums = parseSha256Sums(new File(dir, "SHA256SUMS"));
                if (sums.isEmpty()) {
                    throw new IllegalStateException("SHA256SUMS was empty or invalid");
                }
                for (Map.Entry<String, String> entry : sums.entrySet()) {
                    File f = new File(dir, entry.getKey());
                    if (!f.exists()) throw new IllegalStateException("Missing " + entry.getKey());
                    String actual = sha256Hex(f);
                    if (!actual.equalsIgnoreCase(entry.getValue())) {
                        throw new IllegalStateException("SHA-256 mismatch for " + entry.getKey());
                    }
                }

                ui.post(() -> {
                    imageProgressBar.setProgress(100);
                    imageProgressText.setText("Verified all " + sums.size() + " images (SHA-256 MATCH)!");
                    imageProgressText.setTextColor(Theme.EMERALD);
                    downloadBtn.setText("Download & Verify All");
                    downloading = false;
                    refreshImageList();
                    toast("All Bharat-OS Real Linux images verified!");
                });
            } catch (Exception e) {
                if (activeTmp != null && activeTmp.exists()) activeTmp.delete();
                ui.post(() -> {
                    imageProgressText.setText("Error: " + (e.getMessage() == null ? e.toString() : e.getMessage()));
                    imageProgressText.setTextColor(Theme.DANGER);
                    downloadBtn.setText("Download & Verify All");
                    downloading = false;
                    refreshImageList();
                });
            }
        }).start();
    }

    private Map<String, String> parseSha256Sums(File sumsFile) {
        Map<String, String> map = new HashMap<>();
        if (!sumsFile.exists()) return map;
        try (BufferedReader br = new BufferedReader(new FileReader(sumsFile))) {
            String line;
            while ((line = br.readLine()) != null) {
                String trimmed = line.trim();
                if (trimmed.isEmpty()) continue;
                String[] parts = trimmed.split("\\s+");
                if (parts.length >= 2) {
                    String hash = parts[0].trim();
                    String fname = parts[parts.length - 1].replaceFirst("^\\*", "").trim();
                    if (hash.length() == 64) map.put(fname, hash);
                }
            }
        } catch (Exception ignored) {}
        return map;
    }

    private String sha256Hex(File f) throws Exception {
        MessageDigest md = MessageDigest.getInstance("SHA-256");
        try (FileInputStream fis = new FileInputStream(f)) {
            byte[] buf = new byte[16384];
            int n;
            while ((n = fis.read(buf)) > 0) md.update(buf, 0, n);
        }
        byte[] digest = md.digest();
        StringBuilder sb = new StringBuilder(64);
        for (byte b : digest) sb.append(String.format(Locale.US, "%02x", b & 0xFF));
        return sb.toString();
    }

    // -------------------------------------------------------------------------
    // UI Helpers
    // -------------------------------------------------------------------------

    private TextView keyChip(String text, final Runnable action) {
        TextView tv = Theme.mono(this, text, 10.5f, Theme.TEXT);
        tv.setBackground(Theme.roundBg(Theme.CARD, Theme.BORDER, 10, this));
        tv.setPadding(Theme.dp(this, 10), Theme.dp(this, 7), Theme.dp(this, 10), Theme.dp(this, 7));
        tv.setSingleLine(true);
        tv.setEllipsize(TextUtils.TruncateAt.END);
        tv.setOnClickListener(v -> action.run());
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.rightMargin = Theme.dp(this, 6);
        tv.setLayoutParams(lp);
        return tv;
    }

    private EditText styledInput(String hint, int inputType) {
        EditText et = new EditText(this);
        et.setHint(hint);
        et.setHintTextColor(Theme.MUTED);
        et.setTextColor(Theme.TEXT);
        et.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        et.setTypeface(Typeface.MONOSPACE);
        et.setSingleLine(true);
        et.setInputType(inputType);
        et.setBackground(Theme.roundBg(0xFF07101E, Theme.BORDER, 12, this));
        et.setPadding(Theme.dp(this, 12), Theme.dp(this, 9), Theme.dp(this, 12), Theme.dp(this, 9));
        return et;
    }

    private LinearLayout labeledField(String caption, View field) {
        LinearLayout ll = new LinearLayout(this);
        ll.setOrientation(LinearLayout.VERTICAL);
        TextView lbl = Theme.label(this, caption, 10.5f, Theme.MUTED, true);
        lbl.setPadding(Theme.dp(this, 2), Theme.dp(this, 6), 0, Theme.dp(this, 3));
        ll.addView(lbl);
        ll.addView(field);
        return ll;
    }

    private LinearLayout.LayoutParams cardMargins() {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = Theme.dp(this, 12);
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
            toast("Copied " + label + " to clipboard");
        }
    }

    private void toast(String msg) {
        Toast.makeText(this, msg, Toast.LENGTH_SHORT).show();
    }
}
