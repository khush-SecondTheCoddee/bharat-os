package org.bharatos.realvm.server;

import org.bharatos.realvm.net.QmpClient;
import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.URL;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.Arrays;
import java.util.Date;
import java.util.Locale;

/**
 * Built-in local HTTP/1.1 code & control server running directly inside BharatOS-RealVM.
 * Binds strictly to 127.0.0.1 so users can edit code, run a live web server & WebView GUI,
 * inspect workspace files, and bridge to real QEMU Linux sockets with ZERO external Termux dependency
 * for the app's own code/server environment.
 */
public final class LocalCodeServer {
    public interface Listener {
        void onStateChanged(boolean running, int port, String message);
        void onLog(String line);
    }

    private final File workspaceDir;
    private final QmpClient qmpClient = new QmpClient();
    private ServerSocket serverSocket;
    private volatile boolean running = false;
    private int port = 8088;
    private long startedAtMs = 0L;

    // Target VM endpoints (updated live from MainActivity)
    private volatile String vmHost = "127.0.0.1";
    private volatile int vncPort = 5900;
    private volatile int serialPort = 4444;
    private volatile int qmpPort = 4445;
    private volatile int linuxWebPort = 8080;

    private final Listener listener;

    public LocalCodeServer(File workspaceDir, Listener listener) {
        this.workspaceDir = workspaceDir;
        this.listener = listener;
        ensureWorkspaceSeeded();
    }

    public void setVmEndpoints(String host, int vnc, int serial, int qmp, int linuxWeb) {
        this.vmHost = host;
        this.vncPort = vnc;
        this.serialPort = serial;
        this.qmpPort = qmp;
        this.linuxWebPort = linuxWeb;
    }

    public boolean isRunning() {
        return running && serverSocket != null && !serverSocket.isClosed();
    }

    public int getPort() { return port; }
    public File getWorkspaceDir() { return workspaceDir; }

    public synchronized void start(final int requestedPort) {
        stop();
        this.port = requestedPort;
        running = true;
        startedAtMs = System.currentTimeMillis();
        new Thread(() -> {
            try {
                serverSocket = new ServerSocket();
                serverSocket.setReuseAddress(true);
                serverSocket.bind(new InetSocketAddress(InetAddress.getByName("127.0.0.1"), port), 16);
                emitState(true, "Listening on http://127.0.0.1:" + port);
                emitLog("Server started at http://127.0.0.1:" + port + " (root: workspace/)");
                while (running) {
                    final Socket client = serverSocket.accept();
                    new Thread(() -> handleClient(client)).start();
                }
            } catch (Exception e) {
                if (running) {
                    emitState(false, "Error: " + e.getMessage());
                    emitLog("Server error: " + e.getMessage());
                }
            } finally {
                running = false;
            }
        }).start();
    }

    public synchronized void stop() {
        running = false;
        try {
            if (serverSocket != null) serverSocket.close();
        } catch (Exception ignored) {}
        serverSocket = null;
        emitState(false, "Stopped");
    }

    private void emitState(boolean up, String msg) {
        if (listener != null) listener.onStateChanged(up, port, msg);
    }

    private void emitLog(String msg) {
        if (listener != null) {
            String ts = new SimpleDateFormat("HH:mm:ss", Locale.US).format(new Date());
            listener.onLog("[" + ts + "] " + msg);
        }
    }

    private void handleClient(Socket s) {
        try (Socket sock = s) {
            sock.setSoTimeout(8000);
            BufferedInputStream in = new BufferedInputStream(sock.getInputStream());
            OutputStream out = sock.getOutputStream();

            String reqLine = readLineAscii(in);
            if (reqLine == null || reqLine.isEmpty()) return;
            String[] parts = reqLine.split(" ");
            if (parts.length < 2) return;
            String method = parts[0];
            String fullTarget = parts[1];

            int contentLength = 0;
            String line;
            while ((line = readLineAscii(in)) != null && !line.isEmpty()) {
                String lower = line.toLowerCase(Locale.US);
                if (lower.startsWith("content-length:")) {
                    try {
                        contentLength = Integer.parseInt(line.substring(15).trim());
                    } catch (Exception ignored) {}
                }
            }

            byte[] body = new byte[0];
            if (contentLength > 0 && contentLength < 2 * 1024 * 1024) {
                body = new byte[contentLength];
                int off = 0;
                while (off < contentLength) {
                    int n = in.read(body, off, contentLength - off);
                    if (n <= 0) break;
                    off += n;
                }
            }

            String path = fullTarget;
            String query = "";
            int qIdx = fullTarget.indexOf('?');
            if (qIdx >= 0) {
                path = fullTarget.substring(0, qIdx);
                query = fullTarget.substring(qIdx + 1);
            }
            path = URLDecoder.decode(path, "UTF-8");

            if ("OPTIONS".equals(method)) {
                sendResp(out, 204, "No Content", "text/plain", new byte[0]);
                return;
            }

            if (path.startsWith("/api/")) {
                handleApi(out, method, path, query, new String(body, StandardCharsets.UTF_8));
                emitLog(method + " " + path);
                return;
            }

            if ("/".equals(path)) path = "/index.html";
            File target = safeResolve(path.startsWith("/") ? path.substring(1) : path);
            if (target == null || !target.exists() || !target.isFile()) {
                sendResp(out, 404, "Not Found", "text/plain; charset=utf-8",
                        ("404 Not Found: " + path).getBytes(StandardCharsets.UTF_8));
                emitLog("404 " + path);
                return;
            }
            byte[] fileBytes = readFileBytes(target);
            sendResp(out, 200, "OK", mimeType(target.getName()), fileBytes);
            emitLog("200 " + path + " (" + fileBytes.length + "B)");
        } catch (Exception ignored) {}
    }

    private void handleApi(OutputStream out, String method, String path, String query, String body) throws Exception {
        if ("/api/health".equals(path)) {
            Runtime rt = Runtime.getRuntime();
            long usedMb = (rt.totalMemory() - rt.freeMemory()) / (1024 * 1024);
            long maxMb = rt.maxMemory() / (1024 * 1024);
            File[] files = workspaceDir.listFiles();
            JSONObject obj = new JSONObject();
            obj.put("server", "BharatOS-RealVM LocalCodeServer 2.0");
            obj.put("running", true);
            obj.put("port", port);
            obj.put("uptimeSec", (System.currentTimeMillis() - startedAtMs) / 1000L);
            obj.put("heapUsedMB", usedMb);
            obj.put("heapMaxMB", maxMb);
            obj.put("workspaceFiles", files == null ? 0 : files.length);
            JSONObject vm = new JSONObject();
            vm.put("host", vmHost);
            vm.put("vncUp", tcpProbe(vmHost, vncPort));
            vm.put("vncPort", vncPort);
            vm.put("serialUp", tcpProbe(vmHost, serialPort));
            vm.put("serialPort", serialPort);
            vm.put("qmpUp", tcpProbe(vmHost, qmpPort));
            vm.put("qmpPort", qmpPort);
            vm.put("linuxWebUp", tcpProbe(vmHost, linuxWebPort));
            vm.put("linuxWebPort", linuxWebPort);
            obj.put("vm", vm);
            sendJson(out, 200, obj.toString());
            return;
        }
        if ("/api/files".equals(path)) {
            JSONArray arr = new JSONArray();
            File[] list = workspaceDir.listFiles();
            if (list != null) {
                Arrays.sort(list, (a, b) -> a.getName().compareToIgnoreCase(b.getName()));
                for (File f : list) {
                    if (f.isFile()) {
                        arr.put(new JSONObject().put("name", f.getName()).put("size", f.length()));
                    }
                }
            }
            sendJson(out, 200, new JSONObject().put("files", arr).toString());
            return;
        }
        if ("/api/file".equals(path)) {
            if ("GET".equals(method)) {
                String name = queryParam(query, "name");
                File f = safeResolve(name);
                if (f == null || !f.exists() || !f.isFile()) {
                    sendJson(out, 404, new JSONObject().put("error", "File not found").toString());
                    return;
                }
                String content = new String(readFileBytes(f), StandardCharsets.UTF_8);
                sendJson(out, 200, new JSONObject().put("name", f.getName()).put("content", content).toString());
                return;
            }
            if ("POST".equals(method)) {
                JSONObject req = new JSONObject(body);
                String name = req.optString("name", "");
                String content = req.optString("content", "");
                File f = safeResolve(name);
                if (f == null) {
                    sendJson(out, 400, new JSONObject().put("error", "Invalid filename").toString());
                    return;
                }
                try (FileOutputStream fos = new FileOutputStream(f)) {
                    fos.write(content.getBytes(StandardCharsets.UTF_8));
                }
                sendJson(out, 200, new JSONObject().put("saved", f.getName()).put("size", f.length()).toString());
                return;
            }
        }
        if ("/api/vm/qmp".equals(path) && "POST".equals(method)) {
            try {
                JSONObject req = new JSONObject(body);
                String cmd = req.optString("cmd", "query-status");
                String resp = qmpClient.execute(vmHost, qmpPort, cmd);
                sendJson(out, 200, resp);
            } catch (Exception e) {
                sendJson(out, 502, new JSONObject().put("error", String.valueOf(e.getMessage())).toString());
            }
            return;
        }
        if ("/api/vm/status".equals(path)) {
            proxyToLinux(out, "GET", "/api/status", null);
            return;
        }
        if ("/api/vm/exec".equals(path) && "POST".equals(method)) {
            proxyToLinux(out, "POST", "/api/exec", body);
            return;
        }
        sendJson(out, 404, new JSONObject().put("error", "Unknown API route: " + path).toString());
    }

    private void proxyToLinux(OutputStream out, String method, String linuxPath, String body) throws Exception {
        try {
            URL url = new URL("http://" + vmHost + ":" + linuxWebPort + linuxPath);
            HttpURLConnection conn = (HttpURLConnection) url.openConnection();
            conn.setConnectTimeout(1500);
            conn.setReadTimeout(8000);
            conn.setRequestMethod(method);
            if (body != null) {
                conn.setDoOutput(true);
                conn.setRequestProperty("Content-Type", "application/json");
                try (OutputStream os = conn.getOutputStream()) {
                    os.write(body.getBytes(StandardCharsets.UTF_8));
                }
            }
            int code = conn.getResponseCode();
            InputStream is = code >= 400 ? conn.getErrorStream() : conn.getInputStream();
            ByteArrayOutputStream baos = new ByteArrayOutputStream();
            if (is != null) {
                byte[] buf = new byte[4096];
                int n;
                while ((n = is.read(buf)) > 0) baos.write(buf, 0, n);
                is.close();
            }
            sendJson(out, code, baos.toString("UTF-8"));
        } catch (Exception e) {
            sendJson(out, 502, new JSONObject()
                    .put("error", "Real Linux Web GUI (:" + linuxWebPort + ") unreachable: " + e.getMessage())
                    .toString());
        }
    }

    private boolean tcpProbe(String host, int p) {
        try (Socket s = new Socket()) {
            s.connect(new InetSocketAddress(host, p), 220);
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    private File safeResolve(String rel) {
        if (rel == null || rel.trim().isEmpty()) return null;
        try {
            File base = workspaceDir.getCanonicalFile();
            File f = new File(base, rel.trim()).getCanonicalFile();
            if (!f.getPath().startsWith(base.getPath() + File.separator) && !f.equals(base)) {
                return null;
            }
            return f;
        } catch (Exception e) {
            return null;
        }
    }

    private void sendJson(OutputStream out, int code, String json) throws Exception {
        String reason = code == 200 ? "OK" : (code == 404 ? "Not Found" : "Error");
        sendResp(out, code, reason, "application/json; charset=utf-8", json.getBytes(StandardCharsets.UTF_8));
    }

    private void sendResp(OutputStream out, int code, String reason, String contentType, byte[] body) throws Exception {
        String hdr = "HTTP/1.1 " + code + " " + reason + "\r\n"
                + "Content-Type: " + contentType + "\r\n"
                + "Content-Length: " + body.length + "\r\n"
                + "Access-Control-Allow-Origin: *\r\n"
                + "Access-Control-Allow-Methods: GET, POST, OPTIONS\r\n"
                + "Access-Control-Allow-Headers: Content-Type\r\n"
                + "Cache-Control: no-store\r\n"
                + "Connection: close\r\n\r\n";
        out.write(hdr.getBytes(StandardCharsets.US_ASCII));
        if (body.length > 0) out.write(body);
        out.flush();
    }

    private String readLineAscii(BufferedInputStream in) throws Exception {
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        int prev = -1;
        while (true) {
            int b = in.read();
            if (b == -1) return baos.size() == 0 ? null : baos.toString("US-ASCII");
            if (b == '\n') {
                byte[] arr = baos.toByteArray();
                int len = arr.length;
                if (len > 0 && prev == '\r') len--;
                return new String(arr, 0, len, StandardCharsets.US_ASCII);
            }
            baos.write(b);
            prev = b;
            if (baos.size() > 8192) break;
        }
        return baos.toString("US-ASCII");
    }

    private byte[] readFileBytes(File f) throws Exception {
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        try (FileInputStream fis = new FileInputStream(f)) {
            byte[] buf = new byte[8192];
            int n;
            while ((n = fis.read(buf)) > 0) baos.write(buf, 0, n);
        }
        return baos.toByteArray();
    }

    private String queryParam(String query, String key) {
        if (query == null || query.isEmpty()) return "";
        for (String pair : query.split("&")) {
            int eq = pair.indexOf('=');
            if (eq > 0 && pair.substring(0, eq).equals(key)) {
                try {
                    return URLDecoder.decode(pair.substring(eq + 1), "UTF-8");
                } catch (Exception e) {
                    return pair.substring(eq + 1);
                }
            }
        }
        return "";
    }

    private String mimeType(String name) {
        String n = name.toLowerCase(Locale.US);
        if (n.endsWith(".html") || n.endsWith(".htm")) return "text/html; charset=utf-8";
        if (n.endsWith(".css")) return "text/css; charset=utf-8";
        if (n.endsWith(".js")) return "application/javascript; charset=utf-8";
        if (n.endsWith(".json")) return "application/json; charset=utf-8";
        if (n.endsWith(".svg")) return "image/svg+xml";
        if (n.endsWith(".png")) return "image/png";
        return "text/plain; charset=utf-8";
    }

    public void ensureWorkspaceSeeded() {
        if (!workspaceDir.exists()) workspaceDir.mkdirs();
        seedIfMissing("index.html", STARTER_HTML);
        seedIfMissing("style.css", STARTER_CSS);
        seedIfMissing("app.js", STARTER_JS);
        seedIfMissing("vm-check.sh", STARTER_SH);
    }

    private void seedIfMissing(String name, String content) {
        File f = new File(workspaceDir, name);
        if (f.exists()) return;
        try (FileOutputStream fos = new FileOutputStream(f)) {
            fos.write(content.getBytes(StandardCharsets.UTF_8));
        } catch (Exception ignored) {}
    }

    private static final String STARTER_HTML =
            "<!doctype html>\n"
                    + "<html lang=\"en\"><head>\n"
                    + "<meta charset=\"utf-8\"/>\n"
                    + "<meta name=\"viewport\" content=\"width=device-width,initial-scale=1\"/>\n"
                    + "<title>Bharat-OS RealVM Studio</title>\n"
                    + "<link rel=\"stylesheet\" href=\"/style.css\"/>\n"
                    + "</head><body>\n"
                    + "<header class=\"top\">\n"
                    + "  <div class=\"brand\"><span class=\"dot\"></span>Bharat-OS Studio</div>\n"
                    + "  <span class=\"pill\" id=\"srvBadge\">:8088 LIVE</span>\n"
                    + "</header>\n"
                    + "<section class=\"hero\">\n"
                    + "  <h1>Built-in App Server & Code Environment</h1>\n"
                    + "  <p>Edit <code>index.html</code>, <code>style.css</code>, <code>app.js</code>, or <code>.sh</code> scripts in the <b>Code</b> tab — served live from <code>127.0.0.1:8088</code> inside this app (zero Termux needed).</p>\n"
                    + "</section>\n"
                    + "<section class=\"grid\">\n"
                    + "  <div class=\"card\"><div class=\"k\">App Server</div><div class=\"v\" id=\"sSrv\">Checking...</div></div>\n"
                    + "  <div class=\"card\"><div class=\"k\">Workspace Files</div><div class=\"v\" id=\"sFiles\">-</div></div>\n"
                    + "  <div class=\"card\"><div class=\"k\">QEMU VNC (:5900)</div><div class=\"v\" id=\"sVnc\">Checking...</div></div>\n"
                    + "  <div class=\"card\"><div class=\"k\">Linux Web (:8080)</div><div class=\"v\" id=\"sWeb\">Checking...</div></div>\n"
                    + "</section>\n"
                    + "<section class=\"panel\">\n"
                    + "  <div class=\"rowhead\"><b>Live Real Linux Bridge</b><button id=\"btnTest\">Refresh</button></div>\n"
                    + "  <div class=\"term\" id=\"out\">Checking live VM sockets...</div>\n"
                    + "  <div class=\"inrow\">\n"
                    + "    <input id=\"cmd\" placeholder=\"Run real Linux cmd via :8080...\"/>\n"
                    + "    <button id=\"btnRun\">Run</button>\n"
                    + "  </div>\n"
                    + "</section>\n"
                    + "<section class=\"panel\">\n"
                    + "  <b>How Full Linux GUI Boots (Termux / PC)</b>\n"
                    + "  <p class=\"small\">Bharat-OS 2.0 Linux now includes its own <b>1280x800 /dev/fb0 Desktop GUI</b> and <b>:8080 Web Desktop</b>. Because Android doesn't allow shipping an uncompiled KVM hypervisor, start QEMU via Termux (or PC <code>adb reverse</code>) and switch the top pill above to <b>VNC :5900</b> or <b>Linux :8080</b>.</p>\n"
                    + "</section>\n"
                    + "<script src=\"/app.js\"></script>\n"
                    + "</body></html>\n";

    private static final String STARTER_CSS =
            ":root{--bg:#050a14;--card:rgba(16,28,48,.85);--bd:rgba(148,167,194,.22);--txt:#f4f7fb;--mut:#94a7c2;--saf:#ff9933;--em:#1ed68e;--cy:#22d3ee}\n"
                    + "*{box-sizing:border-box;margin:0;padding:0}\n"
                    + "body{font-family:system-ui,-apple-system,sans-serif;color:var(--txt);padding:12px 12px 24px;min-height:100vh;\n"
                    + "background:radial-gradient(circle at 12% 10%,rgba(255,153,51,.25),transparent 42%),\n"
                    + "radial-gradient(circle at 88% 20%,rgba(93,139,255,.28),transparent 45%),var(--bg)}\n"
                    + ".top{display:flex;justify-content:space-between;align-items:center;padding:10px 14px;background:var(--card);border:1px solid var(--bd);border-radius:16px;margin-bottom:12px}\n"
                    + ".brand{font-weight:800;display:flex;align-items:center;gap:8px}\n"
                    + ".dot{width:9px;height:9px;border-radius:50%;background:var(--em);box-shadow:0 0 10px var(--em)}\n"
                    + ".pill{font-family:ui-monospace,monospace;font-size:11px;color:var(--em);background:rgba(30,214,142,.12);border:1px solid rgba(30,214,142,.4);padding:3px 9px;border-radius:99px}\n"
                    + ".hero{background:var(--card);border:1px solid var(--bd);border-radius:18px;padding:16px;margin-bottom:12px}\n"
                    + ".hero h1{font-size:18px;margin-bottom:6px;color:var(--saf)}\n"
                    + ".hero p,.small{font-size:12.5px;color:var(--mut);line-height:1.45}\n"
                    + "code{color:var(--cy);font-family:ui-monospace,monospace;font-size:11.5px}\n"
                    + ".grid{display:grid;grid-template-columns:1fr 1fr;gap:10px;margin-bottom:12px}\n"
                    + ".card{background:var(--card);border:1px solid var(--bd);border-radius:14px;padding:12px}\n"
                    + ".k{font-size:10px;color:var(--mut);text-transform:uppercase;margin-bottom:4px}\n"
                    + ".v{font-family:ui-monospace,monospace;font-size:12.5px;font-weight:700}\n"
                    + ".panel{background:var(--card);border:1px solid var(--bd);border-radius:16px;padding:14px;margin-bottom:12px}\n"
                    + ".rowhead{display:flex;justify-content:space-between;align-items:center;margin-bottom:8px}\n"
                    + ".term{background:#03070e;border:1px solid var(--bd);border-radius:12px;padding:10px;font-family:ui-monospace,monospace;font-size:11.5px;color:#8ef8c5;min-height:110px;max-height:220px;overflow:auto;white-space:pre-wrap;margin-bottom:8px}\n"
                    + ".inrow{display:flex;gap:8px}\n"
                    + "input{flex:1;background:#071120;border:1px solid var(--bd);border-radius:10px;color:var(--txt);padding:9px 11px;font-family:ui-monospace,monospace;font-size:12px}\n"
                    + "button{background:var(--saf);color:#050a14;border:0;border-radius:10px;padding:8px 13px;font-weight:800;font-size:12px;cursor:pointer}\n";

    private static final String STARTER_JS =
            "async function refresh(){\n"
                    + "  try{\n"
                    + "    const r=await fetch('/api/health');const d=await r.json();\n"
                    + "    document.getElementById('sSrv').textContent='UP ('+d.uptimeSec+'s, '+d.heapUsedMB+'MB)';\n"
                    + "    document.getElementById('sFiles').textContent=d.workspaceFiles+' files';\n"
                    + "    const v=d.vm||{};\n"
                    + "    const vEl=document.getElementById('sVnc');\n"
                    + "    vEl.textContent=v.vncUp?'ONLINE :'+v.vncPort:'OFFLINE :'+v.vncPort;\n"
                    + "    vEl.style.color=v.vncUp?'#1ed68e':'#ff9933';\n"
                    + "    const wEl=document.getElementById('sWeb');\n"
                    + "    wEl.textContent=v.linuxWebUp?'ONLINE :'+v.linuxWebPort:'OFFLINE :'+v.linuxWebPort;\n"
                    + "    wEl.style.color=v.linuxWebUp?'#1ed68e':'#ff9933';\n"
                    + "    const out=document.getElementById('out');\n"
                    + "    if(v.linuxWebUp){\n"
                    + "      const sr=await fetch('/api/vm/status');const sd=await sr.json();\n"
                    + "      out.textContent='Connected to REAL ARM64 Linux!\\nKernel: '+sd.kernel+'\\nIP: '+sd.ip+'\\nDNS: '+sd.dns+'\\nFB: '+sd.fb;\n"
                    + "    }else{\n"
                    + "      out.textContent='App Server :8088 is LIVE inside this APK.\\nStart QEMU (Termux or PC adb reverse) to bridge VNC :5900, Serial :4444, QMP :4445 & Linux Web :8080.';\n"
                    + "    }\n"
                    + "  }catch(e){document.getElementById('out').textContent='Error: '+e;}\n"
                    + "}\n"
                    + "async function runCmd(){\n"
                    + "  const inp=document.getElementById('cmd');const cmd=inp.value.trim();if(!cmd)return;\n"
                    + "  const out=document.getElementById('out');out.textContent+='\\n$ '+cmd+'\\n';\n"
                    + "  const r=await fetch('/api/vm/exec',{method:'POST',headers:{'Content-Type':'application/json'},body:JSON.stringify({cmd})});\n"
                    + "  const d=await r.json();out.textContent+=d.stdout||d.stderr||d.error||'';inp.value='';\n"
                    + "}\n"
                    + "document.getElementById('btnTest').onclick=refresh;\n"
                    + "document.getElementById('btnRun').onclick=runCmd;\n"
                    + "refresh();setInterval(refresh,5000);\n";

    private static final String STARTER_SH =
            "#!/bin/sh\n"
                    + "# Tap 'Run in Linux' in the Code tab to run this inside real ARM64 Linux!\n"
                    + "uname -a\n"
                    + "ip addr show eth0\n"
                    + "cat /etc/resolv.conf\n"
                    + "bharat-audit\n"
                    + "wget -T 6 -qO- http://example.com | head -n 4\n";
}
