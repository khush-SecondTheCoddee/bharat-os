package main

import (
	"bytes"
	"encoding/json"
	"net/http"
	"os"
	"os/exec"
	"path/filepath"
	"strconv"
	"strings"
	"syscall"
	"time"
)

type StatusJSON struct {
	OS          string            `json:"os"`
	Kernel      string            `json:"kernel"`
	Hostname    string            `json:"hostname"`
	Arch        string            `json:"arch"`
	IP          string            `json:"ip"`
	DNS         string            `json:"dns"`
	UptimeSec   int64             `json:"uptimeSec"`
	MemTotalMB  int64             `json:"memTotalMB"`
	MemAvailMB  int64             `json:"memAvailMB"`
	DiskTotalMB int64             `json:"diskTotalMB"`
	DiskFreeMB  int64             `json:"diskFreeMB"`
	Sysctls     map[string]string `json:"sysctls"`
	FB          string            `json:"fb"`
}

func startWebServer(addr string, fbDesc string) {
	mux := http.NewServeMux()
	mux.HandleFunc("/", func(w http.ResponseWriter, r *http.Request) {
		if r.URL.Path != "/" {
			http.NotFound(w, r)
			return
		}
		w.Header().Set("Content-Type", "text/html; charset=utf-8")
		_, _ = w.Write([]byte(webDesktopHTML))
	})
	mux.HandleFunc("/api/status", func(w http.ResponseWriter, r *http.Request) {
		setCORS(w)
		w.Header().Set("Content-Type", "application/json")
		_ = json.NewEncoder(w).Encode(collectStatus(fbDesc))
	})
	mux.HandleFunc("/api/exec", func(w http.ResponseWriter, r *http.Request) {
		setCORS(w)
		if r.Method == http.MethodOptions {
			w.WriteHeader(http.StatusNoContent)
			return
		}
		if r.Method != http.MethodPost {
			http.Error(w, "POST required", http.StatusMethodNotAllowed)
			return
		}
		var req struct {
			Cmd string `json:"cmd"`
		}
		if err := json.NewDecoder(r.Body).Decode(&req); err != nil {
			http.Error(w, err.Error(), http.StatusBadRequest)
			return
		}
		out, errStr, code := runShell(req.Cmd, 10*time.Second)
		w.Header().Set("Content-Type", "application/json")
		_ = json.NewEncoder(w).Encode(map[string]any{
			"stdout":   out,
			"stderr":   errStr,
			"exitCode": code,
		})
	})
	mux.HandleFunc("/api/files", func(w http.ResponseWriter, r *http.Request) {
		setCORS(w)
		dir := r.URL.Query().Get("path")
		if dir == "" {
			dir = "/mnt/bharat"
		}
		clean := filepath.Clean(dir)
		readFile := r.URL.Query().Get("read") == "1"
		w.Header().Set("Content-Type", "application/json")
		if readFile {
			data, err := os.ReadFile(clean)
			if err != nil {
				_ = json.NewEncoder(w).Encode(map[string]any{"error": err.Error()})
				return
			}
			if len(data) > 32768 {
				data = data[:32768]
			}
			_ = json.NewEncoder(w).Encode(map[string]any{"path": clean, "content": string(data)})
			return
		}
		entries, err := os.ReadDir(clean)
		if err != nil {
			_ = json.NewEncoder(w).Encode(map[string]any{"path": clean, "error": err.Error()})
			return
		}
		type item struct {
			Name  string `json:"name"`
			IsDir bool   `json:"isDir"`
			Size  int64  `json:"size"`
		}
		list := make([]item, 0, len(entries))
		for _, e := range entries {
			info, _ := e.Info()
			var sz int64
			if info != nil {
				sz = info.Size()
			}
			list = append(list, item{Name: e.Name(), IsDir: e.IsDir(), Size: sz})
		}
		_ = json.NewEncoder(w).Encode(map[string]any{"path": clean, "entries": list})
	})

	go func() {
		_ = http.ListenAndServe(addr, mux)
	}()
}

func setCORS(w http.ResponseWriter) {
	w.Header().Set("Access-Control-Allow-Origin", "*")
	w.Header().Set("Access-Control-Allow-Methods", "GET, POST, OPTIONS")
	w.Header().Set("Access-Control-Allow-Headers", "Content-Type")
}

func collectStatus(fbDesc string) StatusJSON {
	totMB, availMB := readMemMB()
	dTot, dFree := readDiskMB("/mnt/bharat")
	host, _ := os.Hostname()
	return StatusJSON{
		OS:          "Bharat-OS 2.0 (Real ARM64 Linux)",
		Kernel:      readKernelRelease(),
		Hostname:    host,
		Arch:        "aarch64",
		IP:          readEth0IP(),
		DNS:         readDNS(),
		UptimeSec:   readUptimeSec(),
		MemTotalMB:  totMB,
		MemAvailMB:  availMB,
		DiskTotalMB: dTot,
		DiskFreeMB:  dFree,
		Sysctls:     readHardeningSysctls(),
		FB:          fbDesc,
	}
}

func runShell(cmd string, timeout time.Duration) (string, string, int) {
	c := exec.Command("/bin/sh", "-c", cmd)
	var stdout, stderr bytes.Buffer
	c.Stdout = &stdout
	c.Stderr = &stderr
	if err := c.Start(); err != nil {
		return "", err.Error(), -1
	}
	done := make(chan error, 1)
	go func() { done <- c.Wait() }()
	select {
	case err := <-done:
		code := 0
		if err != nil {
			if ee, ok := err.(*exec.ExitError); ok {
				code = ee.ExitCode()
			} else {
				code = -1
			}
		}
		return trimOut(stdout.String(), 16384), trimOut(stderr.String(), 4096), code
	case <-time.After(timeout):
		_ = c.Process.Kill()
		return trimOut(stdout.String(), 16384), "Timed out", 124
	}
}

func trimOut(s string, max int) string {
	if len(s) > max {
		return s[:max] + "\n...[truncated]"
	}
	return s
}

func readTrimFile(path string) string {
	b, err := os.ReadFile(path)
	if err != nil {
		return ""
	}
	return strings.TrimSpace(string(b))
}

func readKernelRelease() string {
	v := readTrimFile("/proc/sys/kernel/osrelease")
	if v == "" {
		return "unknown"
	}
	return v
}

func readEth0IP() string {
	out, _, _ := runShell("ip -4 -o addr show eth0 2>/dev/null | awk '{print $4}' | head -n1", 2*time.Second)
	out = strings.TrimSpace(out)
	if out == "" {
		return "offline"
	}
	return out
}

func readDNS() string {
	lines := strings.Split(readTrimFile("/etc/resolv.conf"), "\n")
	for _, l := range lines {
		l = strings.TrimSpace(l)
		if strings.HasPrefix(l, "nameserver ") {
			return strings.TrimSpace(strings.TrimPrefix(l, "nameserver "))
		}
	}
	return "none"
}

func readUptimeSec() int64 {
	raw := readTrimFile("/proc/uptime")
	parts := strings.Fields(raw)
	if len(parts) == 0 {
		return 0
	}
	if dot := strings.IndexByte(parts[0], '.'); dot >= 0 {
		parts[0] = parts[0][:dot]
	}
	n, _ := strconv.ParseInt(parts[0], 10, 64)
	return n
}

func readMemMB() (int64, int64) {
	raw := readTrimFile("/proc/meminfo")
	var tot, avail int64
	for _, line := range strings.Split(raw, "\n") {
		f := strings.Fields(line)
		if len(f) < 2 {
			continue
		}
		v, _ := strconv.ParseInt(f[1], 10, 64)
		switch f[0] {
		case "MemTotal:":
			tot = v / 1024
		case "MemAvailable:":
			avail = v / 1024
		}
	}
	return tot, avail
}

func readDiskMB(path string) (int64, int64) {
	var st syscall.Statfs_t
	if err := syscall.Statfs(path, &st); err != nil {
		return 0, 0
	}
	tot := int64(st.Blocks) * int64(st.Bsize) / (1024 * 1024)
	free := int64(st.Bavail) * int64(st.Bsize) / (1024 * 1024)
	return tot, free
}

var hardeningKeys = []string{
	"kernel.kptr_restrict",
	"kernel.dmesg_restrict",
	"kernel.perf_event_paranoid",
	"kernel.unprivileged_bpf_disabled",
	"fs.protected_hardlinks",
	"fs.protected_symlinks",
	"net.ipv4.tcp_syncookies",
	"net.ipv4.conf.all.rp_filter",
	"net.ipv4.conf.all.accept_redirects",
}

func readHardeningSysctls() map[string]string {
	m := make(map[string]string, len(hardeningKeys))
	for _, k := range hardeningKeys {
		p := "/proc/sys/" + strings.ReplaceAll(k, ".", "/")
		v := readTrimFile(p)
		if v == "" {
			v = "n/a"
		}
		m[k] = v
	}
	return m
}

const webDesktopHTML = `<!doctype html>
<html lang="en">
<head>
<meta charset="utf-8"/>
<meta name="viewport" content="width=device-width,initial-scale=1,maximum-scale=1,user-scalable=no"/>
<title>Bharat-OS 2.0 Web Desktop</title>
<style>
:root{--bg:#050a14;--card:rgba(15,27,46,.82);--bd:rgba(148,167,194,.22);--txt:#f4f7fb;--mut:#94a7c2;--saf:#ff9933;--em:#1ed68e;--cy:#22d3ee;--ind:#5d8bff}
*{box-sizing:border-box;margin:0;padding:0;-webkit-tap-highlight-color:transparent}
body{font-family:system-ui,-apple-system,sans-serif;color:var(--txt);min-height:100vh;padding:12px 12px 84px;
background:radial-gradient(circle at 15% 15%,rgba(255,153,51,.28),transparent 42%),
radial-gradient(circle at 85% 25%,rgba(93,139,255,.30),transparent 45%),
radial-gradient(circle at 50% 95%,rgba(30,214,142,.20),transparent 45%),var(--bg)}
.top{display:flex;align-items:center;justify-content:space-between;background:var(--card);border:1px solid var(--bd);border-radius:16px;padding:10px 14px;backdrop-filter:blur(14px);margin-bottom:12px}
.brand{font-weight:800;font-size:15px;display:flex;align-items:center;gap:8px}
.dot{width:9px;height:9px;border-radius:50%;background:var(--em);box-shadow:0 0 10px var(--em)}
.pill{font-family:ui-monospace,monospace;font-size:11px;color:var(--cy);background:rgba(34,211,238,.12);border:1px solid rgba(34,211,238,.35);padding:3px 8px;border-radius:99px}
.grid{display:grid;grid-template-columns:repeat(2,1fr);gap:10px;margin-bottom:12px}
.stat{background:var(--card);border:1px solid var(--bd);border-radius:16px;padding:12px}
.k{font-size:10px;color:var(--mut);text-transform:uppercase;letter-spacing:.6px;margin-bottom:4px}
.v{font-family:ui-monospace,monospace;font-size:13px;font-weight:700}
.card{background:var(--card);border:1px solid var(--bd);border-radius:16px;padding:14px;margin-bottom:12px}
.title{font-size:14px;font-weight:700;margin-bottom:8px;display:flex;justify-content:space-between;align-items:center}
.chips{display:flex;gap:6px;overflow-x:auto;padding-bottom:8px;scrollbar-width:none}
.chip{white-space:nowrap;font-family:ui-monospace,monospace;font-size:11px;background:#0d1a2e;border:1px solid var(--bd);color:var(--txt);padding:6px 10px;border-radius:10px;cursor:pointer}
.term{background:#03070e;border:1px solid var(--bd);border-radius:12px;padding:10px;font-family:ui-monospace,monospace;font-size:11.5px;color:#8ef8c5;min-height:170px;max-height:280px;overflow:auto;white-space:pre-wrap;word-break:break-word;margin-bottom:8px}
.row{display:flex;gap:8px}
input{flex:1;background:#071120;border:1px solid var(--bd);border-radius:12px;color:var(--txt);padding:10px 12px;font-family:ui-monospace,monospace;font-size:12.5px}
button{background:var(--saf);color:#050a14;border:0;border-radius:12px;padding:10px 14px;font-weight:800;font-size:12px;cursor:pointer}
button.alt{background:#12243e;color:var(--cy);border:1px solid rgba(34,211,238,.4)}
.file{display:flex;justify-content:space-between;padding:8px 6px;border-bottom:1px solid rgba(255,255,255,.06);font-family:ui-monospace,monospace;font-size:12px;cursor:pointer}
.file:last-child{border-bottom:0}
.sec{display:flex;justify-content:space-between;font-family:ui-monospace,monospace;font-size:11.5px;padding:4px 0;border-bottom:1px solid rgba(255,255,255,.05)}
.dock{position:fixed;left:12px;right:12px;bottom:10px;background:rgba(10,18,32,.92);border:1px solid var(--bd);border-radius:18px;padding:6px;display:flex;gap:6px;backdrop-filter:blur(18px)}
.tab{flex:1;text-align:center;padding:9px 4px;border-radius:12px;font-size:11.5px;font-weight:700;color:var(--mut);cursor:pointer}
.tab.on{background:var(--saf);color:#050a14}
.hide{display:none}
</style>
</head>
<body>
<div class="top">
  <div class="brand"><span class="dot"></span>Bharat-OS 2.0</div>
  <span class="pill" id="ipPill">eth0 ...</span>
</div>

<div id="p-home">
  <div class="grid">
    <div class="stat"><div class="k">Kernel</div><div class="v" id="sKern">...</div></div>
    <div class="stat"><div class="k">RAM Free</div><div class="v" id="sRam">...</div></div>
    <div class="stat"><div class="k">Disk (/mnt/bharat)</div><div class="v" id="sDisk">...</div></div>
    <div class="stat"><div class="k">Uptime</div><div class="v" id="sUp">...</div></div>
  </div>
  <div class="card">
    <div class="title"><span>Live Linux Terminal</span><button class="alt" onclick="runCmd('wget -T 6 -qO- http://example.com | head -n 4')">Test Internet</button></div>
    <div class="chips">
      <div class="chip" onclick="runCmd('uname -a')">uname -a</div>
      <div class="chip" onclick="runCmd('ip addr show eth0')">ip addr</div>
      <div class="chip" onclick="runCmd('bharat-audit')">bharat-audit</div>
      <div class="chip" onclick="runCmd('bharat-crypto encrypt-test')">crypto</div>
      <div class="chip" onclick="runCmd('ls -la /mnt/bharat')">/mnt/bharat</div>
      <div class="chip" onclick="runCmd('free -m')">free -m</div>
    </div>
    <div class="term" id="termOut">Bharat-OS Real ARM64 Linux Web Desktop connected.\nTap any chip or run a command below.\n</div>
    <div class="row">
      <input id="cmdIn" placeholder="Enter real Linux command..." onkeydown="if(event.key==='Enter')sendCmd()"/>
      <button onclick="sendCmd()">Run</button>
    </div>
  </div>
</div>

<div id="p-files" class="hide">
  <div class="card">
    <div class="title"><span id="curDir">/mnt/bharat</span><button class="alt" onclick="goUp()">Up</button></div>
    <div id="fileList">Loading...</div>
  </div>
  <div class="card hide" id="filePreviewCard">
    <div class="title"><span id="previewName">File</span><button class="alt" onclick="document.getElementById('filePreviewCard').classList.add('hide')">Close</button></div>
    <div class="term" id="filePreview"></div>
  </div>
</div>

<div id="p-sec" class="hide">
  <div class="card">
    <div class="title"><span>Kernel Hardening Sysctls</span><button class="alt" onclick="loadStatus()">Refresh</button></div>
    <div id="secList"></div>
  </div>
  <div class="card">
    <div class="title"><span>Framebuffer & System</span></div>
    <div class="term" id="sysInfo" style="min-height:90px"></div>
  </div>
</div>

<div class="dock">
  <div class="tab on" onclick="showTab('home',this)">Desktop</div>
  <div class="tab" onclick="showTab('files',this)">Files</div>
  <div class="tab" onclick="showTab('sec',this)">Security</div>
</div>

<script>
let curPath='/mnt/bharat';
function showTab(id,el){
  ['home','files','sec'].forEach(p=>document.getElementById('p-'+p).classList.toggle('hide',p!==id));
  document.querySelectorAll('.tab').forEach(t=>t.classList.remove('on'));
  el.classList.add('on');
  if(id==='files') loadFiles(curPath);
  if(id==='sec') loadStatus();
}
async function loadStatus(){
  try{
    const r=await fetch('/api/status');const d=await r.json();
    document.getElementById('ipPill').textContent=d.ip;
    document.getElementById('sKern').textContent=d.kernel;
    document.getElementById('sRam').textContent=(d.memTotalMB-d.memAvailMB)+' / '+d.memTotalMB+' MB';
    document.getElementById('sDisk').textContent=d.diskFreeMB+' / '+d.diskTotalMB+' MB';
    document.getElementById('sUp').textContent=d.uptimeSec+'s';
    const sl=document.getElementById('secList');
    sl.innerHTML=Object.entries(d.sysctls||{}).map(([k,v])=>'<div class="sec"><span>'+k+'</span><span style="color:#1ed68e">'+v+'</span></div>').join('');
    document.getElementById('sysInfo').textContent='OS: '+d.os+'\nHost: '+d.hostname+' ('+d.arch+')\nDNS: '+d.dns+'\nFB: '+d.fb;
  }catch(e){}
}
async function runCmd(cmd){
  const t=document.getElementById('termOut');
  t.textContent+='\n$ '+cmd+'\n';
  t.scrollTop=t.scrollHeight;
  try{
    const r=await fetch('/api/exec',{method:'POST',headers:{'Content-Type':'application/json'},body:JSON.stringify({cmd})});
    const d=await r.json();
    t.textContent+=(d.stdout||'')+(d.stderr?'\n[stderr] '+d.stderr:'')+(d.exitCode?'[exit '+d.exitCode+']\n':'');
  }catch(e){t.textContent+='[error] '+e+'\n';}
  t.scrollTop=t.scrollHeight;
}
function sendCmd(){const i=document.getElementById('cmdIn');if(!i.value.trim())return;const c=i.value;i.value='';runCmd(c);}
async function loadFiles(p){
  curPath=p;document.getElementById('curDir').textContent=p;
  const r=await fetch('/api/files?path='+encodeURIComponent(p));const d=await r.json();
  const box=document.getElementById('fileList');
  if(d.error){box.textContent=d.error;return;}
  box.innerHTML=(d.entries||[]).map(e=>'<div class="file" onclick="openEntry(\''+e.name.replace(/'/g,"")+'\','+e.isDir+')"><span>'+(e.isDir?'📁 ':'📄 ')+e.name+'</span><span style="color:#94a7c2">'+(e.isDir?'DIR':e.size+'B')+'</span></div>').join('')||'<div class="k">Empty directory</div>';
}
async function openEntry(name,isDir){
  const next=(curPath==='/'?'':curPath)+'/'+name;
  if(isDir){loadFiles(next);return;}
  const r=await fetch('/api/files?read=1&path='+encodeURIComponent(next));const d=await r.json();
  document.getElementById('previewName').textContent=next;
  document.getElementById('filePreview').textContent=d.content||d.error||'';
  document.getElementById('filePreviewCard').classList.remove('hide');
}
function goUp(){if(curPath==='/')return;const parts=curPath.split('/').filter(Boolean);parts.pop();loadFiles('/'+parts.join('/'));}
loadStatus();setInterval(loadStatus,4000);
</script>
</body>
</html>`
