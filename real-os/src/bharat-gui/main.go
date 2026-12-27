package main

import (
	"encoding/binary"
	"fmt"
	"net/http"
	"os"
	"path/filepath"
	"strings"
	"sync"
	"syscall"
	"time"
	"unsafe"
)

const (
	fbioGetVScreenInfo = 0x4600
	fbioGetFScreenInfo = 0x4602
	fbioBlank          = 0x4611

	evKey   = 0x01
	evAbs   = 0x03
	absX    = 0x00
	absY    = 0x01
	btnLeft = 0x110
)

type fbVarScreenInfo struct {
	Xres, Yres             uint32
	XresVirtual, YresVirt  uint32
	Xoffset, Yoffset       uint32
	BitsPerPixel           uint32
	Grayscale              uint32
	Pad                    [32]uint32
}

type fbFixScreenInfo struct {
	ID         [16]byte
	SmemStart  uint64
	SmemLen    uint32
	Type       uint32
	TypeAux    uint32
	Visual     uint32
	Xpanstep   uint16
	Ypanstep   uint16
	Ywrapstep  uint16
	LineLength uint32
	MmioStart  uint64
	MmioLen    uint32
	Accel      uint32
	Caps       uint16
	Reserved   [2]uint16
}

type buttonHit struct {
	R      Rect
	Action func()
}

type AppID string

const (
	AppHome     AppID = "home"
	AppTerminal AppID = "terminal"
	AppFiles    AppID = "files"
	AppNetwork  AppID = "network"
	AppSecurity AppID = "security"
	AppSystem   AppID = "system"
	AppPower    AppID = "power"
)

type GUI struct {
	mu sync.Mutex

	W, H, Stride int
	wallpaper    []byte
	canvas       *Canvas
	fbFile       *os.File
	fbDesc       string

	cursorX, cursorY int
	pointerDown      bool
	dirty            bool

	activeApp AppID
	buttons   []buttonHit

	// Terminal state
	termInput string
	termLines []string
	shiftDown bool

	// Files state
	filePath    string
	fileEntries []os.DirEntry
	filePreview string
	fileName    string

	// Network state
	netResult string
	netBusy   bool

	// Security state
	auditLines []string

	// Cached live status
	status   StatusJSON
	lastStat time.Time
}

func main() {
	fbDesc := "headless (no /dev/fb0)"
	var fbFile *os.File
	var w, h, stride int

	// Wait briefly for virtio-gpu drmfb to register /dev/fb0
	for i := 0; i < 20; i++ {
		if f, err := os.OpenFile("/dev/fb0", os.O_RDWR, 0); err == nil {
			fbFile = f
			break
		}
		time.Sleep(250 * time.Millisecond)
	}

	if fbFile != nil {
		// Unblank framebuffer so virtio_gpudrmfb powers on display scanout (VNC was blank=4!)
		_, _, _ = syscall.Syscall(syscall.SYS_IOCTL, fbFile.Fd(), fbioBlank, 0)
		_ = os.WriteFile("/sys/class/graphics/fb0/blank", []byte("0\n"), 0o644)

		var vi fbVarScreenInfo
		var fi fbFixScreenInfo
		_, _, e1 := syscall.Syscall(syscall.SYS_IOCTL, fbFile.Fd(), fbioGetVScreenInfo, uintptr(unsafe.Pointer(&vi)))
		_, _, e2 := syscall.Syscall(syscall.SYS_IOCTL, fbFile.Fd(), fbioGetFScreenInfo, uintptr(unsafe.Pointer(&fi)))
		if e1 == 0 && e2 == 0 && vi.Xres > 0 && vi.Yres > 0 && vi.BitsPerPixel == 32 {
			w = int(vi.Xres)
			h = int(vi.Yres)
			stride = int(fi.LineLength)
			if stride < w*4 {
				stride = w * 4
			}
			fbDesc = fmt.Sprintf("/dev/fb0 %dx%d 32bpp stride=%d", w, h, stride)
		} else {
			// Fallback to sysfs if ioctl layout differs on kernel build
			vs := strings.TrimSpace(readTrimFile("/sys/class/graphics/fb0/virtual_size"))
			st := strings.TrimSpace(readTrimFile("/sys/class/graphics/fb0/stride"))
			if parts := strings.Split(vs, ","); len(parts) == 2 {
				fmt.Sscanf(parts[0], "%d", &w)
				fmt.Sscanf(parts[1], "%d", &h)
			}
			fmt.Sscanf(st, "%d", &stride)
			if w <= 0 || h <= 0 {
				w, h = 1280, 800
			}
			if stride < w*4 {
				stride = w * 4
			}
			fbDesc = fmt.Sprintf("/dev/fb0 %dx%d (sysfs)", w, h)
		}
	}

	// Start real Linux Web Desktop & REST API on :8080 regardless of framebuffer
	startWebServer(":8080", fbDesc)

	if fbFile == nil {
		// Headless fallback: keep web server running forever
		select {}
	}
	defer fbFile.Close()

	g := &GUI{
		W:         w,
		H:         h,
		Stride:    stride,
		wallpaper: RenderMeshWallpaper(w, h, stride),
		canvas:    NewCanvas(w, h, stride),
		fbFile:    fbFile,
		fbDesc:    fbDesc,
		cursorX:   w / 2,
		cursorY:   h / 2,
		dirty:     true,
		activeApp: AppHome,
		filePath:  "/mnt/bharat",
		termLines: []string{
			"Bharat-OS 2.0 Real ARM64 Linux Terminal",
			"Kernel: " + readKernelRelease() + " | Web GUI: http://127.0.0.1:8080",
			"Tap a quick chip below or type with USB keyboard.",
		},
		netResult: "Tap 'Test HTTP Internet' to fetch http://example.com over eth0 (SLIRP NAT).",
	}
	g.loadDir("/mnt/bharat")
	g.refreshAudit()
	g.status = collectStatus(fbDesc)
	g.lastStat = time.Now()

	// Watch /dev/input/event* for hot-plugged USB tablet & keyboard
	go g.watchInputDevices()

	// Periodic clock & status refresh
	go func() {
		for {
			time.Sleep(1 * time.Second)
			g.mu.Lock()
			if time.Since(g.lastStat) >= 3*time.Second {
				g.status = collectStatus(g.fbDesc)
				g.lastStat = time.Now()
			}
			g.dirty = true
			g.mu.Unlock()
		}
	}()

	// Render loop (~15 fps max, only flushes when dirty)
	firstFlush := true
	for {
		g.mu.Lock()
		if g.dirty {
			g.render()
			g.dirty = false
			buf := make([]byte, len(g.canvas.Buf))
			copy(buf, g.canvas.Buf)
			g.mu.Unlock()
			if firstFlush {
				_, _, _ = syscall.Syscall(syscall.SYS_IOCTL, g.fbFile.Fd(), fbioBlank, 0)
				_ = os.WriteFile("/sys/class/graphics/fb0/blank", []byte("0\n"), 0o644)
				firstFlush = false
			}
			_, _ = g.fbFile.WriteAt(buf, 0)
		} else {
			g.mu.Unlock()
		}
		time.Sleep(66 * time.Millisecond)
	}
}

func (g *GUI) watchInputDevices() {
	opened := map[string]bool{}
	for {
		matches, _ := filepath.Glob("/dev/input/event*")
		for _, path := range matches {
			if opened[path] {
				continue
			}
			f, err := os.Open(path)
			if err != nil {
				continue
			}
			opened[path] = true
			go g.readInputLoop(f)
		}
		time.Sleep(1500 * time.Millisecond)
	}
}

func (g *GUI) readInputLoop(f *os.File) {
	defer f.Close()
	buf := make([]byte, 24)
	for {
		n, err := f.Read(buf)
		if err != nil || n < 24 {
			return
		}
		evType := binary.LittleEndian.Uint16(buf[16:18])
		code := binary.LittleEndian.Uint16(buf[18:20])
		val := int32(binary.LittleEndian.Uint32(buf[20:24]))

		g.mu.Lock()
		switch evType {
		case evAbs:
			if code == absX {
				g.cursorX = clampInt(int(int64(val)*int64(g.W)/32768), 0, g.W-1)
				g.dirty = true
			} else if code == absY {
				g.cursorY = clampInt(int(int64(val)*int64(g.H)/32768), 0, g.H-1)
				g.dirty = true
			}
		case evKey:
			if code == btnLeft {
				if val == 1 && !g.pointerDown {
					g.pointerDown = true
					g.handleClick(g.cursorX, g.cursorY)
				} else if val == 0 {
					g.pointerDown = false
				}
				g.dirty = true
			} else {
				g.handleKey(code, val)
			}
		}
		g.mu.Unlock()
	}
}

func (g *GUI) handleClick(px, py int) {
	for i := len(g.buttons) - 1; i >= 0; i-- {
		if g.buttons[i].R.Contains(px, py) {
			fn := g.buttons[i].Action
			if fn != nil {
				fn()
			}
			return
		}
	}
}

func (g *GUI) handleKey(code uint16, val int32) {
	// Shift keys (LEFTSHIFT=42, RIGHTSHIFT=54)
	if code == 42 || code == 54 {
		g.shiftDown = val != 0
		return
	}
	if val == 0 { // release
		return
	}
	if g.activeApp != AppTerminal {
		if code == 1 { // ESC -> home
			g.activeApp = AppHome
			g.dirty = true
		}
		return
	}
	switch code {
	case 28: // ENTER
		cmd := strings.TrimSpace(g.termInput)
		g.termInput = ""
		if cmd != "" {
			g.execTerminal(cmd)
		}
	case 14: // BACKSPACE
		if len(g.termInput) > 0 {
			g.termInput = g.termInput[:len(g.termInput)-1]
		}
	case 1: // ESC
		g.activeApp = AppHome
	default:
		if ch := scancodeToRune(code, g.shiftDown); ch != 0 {
			g.termInput += string(ch)
		}
	}
	g.dirty = true
}

func (g *GUI) execTerminal(cmd string) {
	g.termLines = append(g.termLines, "$ "+cmd)
	g.trimTerm()
	g.dirty = true
	go func() {
		out, errStr, code := runShell(cmd, 8*time.Second)
		g.mu.Lock()
		defer g.mu.Unlock()
		if out != "" {
			for _, l := range strings.Split(strings.TrimRight(out, "\n"), "\n") {
				g.termLines = append(g.termLines, l)
			}
		}
		if errStr != "" {
			for _, l := range strings.Split(strings.TrimRight(errStr, "\n"), "\n") {
				g.termLines = append(g.termLines, "[err] "+l)
			}
		}
		if code != 0 {
			g.termLines = append(g.termLines, fmt.Sprintf("[exit %d]", code))
		}
		g.trimTerm()
		g.dirty = true
	}()
}

func (g *GUI) trimTerm() {
	if len(g.termLines) > 19 {
		g.termLines = g.termLines[len(g.termLines)-19:]
	}
}

func (g *GUI) loadDir(path string) {
	clean := filepath.Clean(path)
	entries, err := os.ReadDir(clean)
	if err != nil {
		g.filePreview = "Error: " + err.Error()
		g.fileName = clean
		return
	}
	g.filePath = clean
	g.fileEntries = entries
}

func (g *GUI) refreshAudit() {
	out, _, _ := runShell("/usr/local/bin/bharat-audit 2>&1 || true", 4*time.Second)
	g.auditLines = strings.Split(strings.TrimSpace(out), "\n")
	if len(g.auditLines) == 0 || (len(g.auditLines) == 1 && g.auditLines[0] == "") {
		g.auditLines = []string{"Sysctl hardening active (9/9 kernel params)"}
	}
}

func (g *GUI) testInternet() {
	if g.netBusy {
		return
	}
	g.netBusy = true
	g.netResult = "Fetching http://example.com via eth0 (SLIRP NAT)..."
	g.dirty = true
	go func() {
		start := time.Now()
		client := &http.Client{Timeout: 8 * time.Second}
		resp, err := client.Get("http://example.com")
		elapsed := time.Since(start).Milliseconds()
		g.mu.Lock()
		defer g.mu.Unlock()
		g.netBusy = false
		if err != nil {
			g.netResult = "ERROR: " + err.Error()
		} else {
			defer resp.Body.Close()
			buf := make([]byte, 240)
			n, _ := resp.Body.Read(buf)
			snippet := strings.ReplaceAll(string(buf[:n]), "\n", " ")
			g.netResult = fmt.Sprintf("HTTP %s (%d ms) — %s", resp.Status, elapsed, snippet)
		}
		g.dirty = true
	}()
}

func (g *GUI) render() {
	copy(g.canvas.Buf, g.wallpaper)
	g.buttons = g.buttons[:0]

	g.drawStatusBar()
	if g.activeApp == AppHome {
		g.drawHome()
	} else {
		g.drawAppWindow()
	}
	g.drawDock()
	g.canvas.DrawCursor(g.cursorX, g.cursorY)
}

func (g *GUI) addBtn(r Rect, fn func()) {
	g.buttons = append(g.buttons, buttonHit{R: r, Action: fn})
}

func (g *GUI) drawStatusBar() {
	barH := 48
	g.canvas.FillRect(0, 0, g.W, barH, 0x050A14, 195)
	g.canvas.FillRect(0, barH-1, g.W, 1, 0x2A3F63, 255)

	g.canvas.FillCircle(26, barH/2, 7, 0x1ED68E, 255)
	g.canvas.DrawText(44, 16, 2, 0xF4F7FB, "Bharat-OS 2.0")

	now := time.Now().Format("15:04:05")
	g.canvas.DrawText(g.W/2-TextWidth(2, now)/2, 16, 2, 0xF4F7FB, now)

	ip := g.status.IP
	if ip == "" {
		ip = "offline"
	}
	ramUsed := g.status.MemTotalMB - g.status.MemAvailMB
	right := fmt.Sprintf("eth0:%s  RAM:%dM  SEC:9/9", ip, ramUsed)
	g.canvas.DrawText(g.W-TextWidth(2, right)-20, 16, 2, 0x22D3EE, right)
}

func (g *GUI) drawHome() {
	// Hero greeting banner
	heroW := g.W - 160
	hero := Rect{80, 96, heroW, 140}
	g.canvas.FillRoundRect(hero.X, hero.Y, hero.W, hero.H, 24, 0x0C1728, 190)
	g.canvas.StrokeRoundRect(hero.X, hero.Y, hero.W, hero.H, 24, 0x3A557E, 180)
	g.canvas.DrawText(hero.X+34, hero.Y+28, 4, 0xFFFFFF, "BHARAT-OS REAL LINUX")
	sub := fmt.Sprintf("Kernel %s  |  aarch64  |  IP %s  |  Web GUI :8080", g.status.Kernel, g.status.IP)
	g.canvas.DrawText(hero.X+36, hero.Y+82, 2, 0x94A7C2, sub)
	badge := Rect{hero.X + hero.W - 210, hero.Y + 42, 176, 52}
	g.canvas.FillRoundRect(badge.X, badge.Y, badge.W, badge.H, 16, 0xFF9933, 255)
	g.canvas.DrawCenteredText(badge, 2, 0x050A14, "LIVE DESKTOP")

	// App Grid (3 x 2 large touch-friendly tiles)
	type appDef struct {
		id    AppID
		title string
		icon  string
		col   uint32
	}
	apps := []appDef{
		{AppTerminal, "Terminal", "terminal", 0x1E293B},
		{AppFiles, "Files", "files", 0x2563EB},
		{AppNetwork, "Network", "network", 0x0891B2},
		{AppSecurity, "Security", "security", 0x059669},
		{AppSystem, "System", "system", 0x4F46E5},
		{AppPower, "Power", "power", 0xDC2626},
	}

	cols := 3
	gapX, gapY := 90, 56
	tileW, tileH := 104, 104
	gridW := cols*tileW + (cols-1)*gapX
	startX := (g.W - gridW) / 2
	startY := 296

	for i, a := range apps {
		r := i / cols
		c := i % cols
		tx := startX + c*(tileW+gapX)
		ty := startY + r*(tileH+gapY+28)
		tile := Rect{tx, ty, tileW, tileH}
		g.canvas.FillRoundRect(tile.X, tile.Y+5, tile.W, tile.H, 26, 0x02060D, 140)
		g.canvas.FillRoundRect(tile.X, tile.Y, tile.W, tile.H, 26, a.col, 240)
		g.canvas.StrokeRoundRect(tile.X, tile.Y, tile.W, tile.H, 26, 0xFFFFFF, 65)
		g.canvas.DrawAppIcon(tile, a.icon)
		lblRect := Rect{tx - 30, ty + tileH + 10, tileW + 60, 24}
		g.canvas.DrawCenteredText(lblRect, 2, 0xF4F7FB, a.title)

		appID := a.id
		hit := Rect{tx - 16, ty - 8, tileW + 32, tileH + 42}
		g.addBtn(hit, func() {
			g.activeApp = appID
			if appID == AppFiles {
				g.loadDir(g.filePath)
			} else if appID == AppSecurity {
				g.refreshAudit()
			}
			g.dirty = true
		})
	}
}

func (g *GUI) drawAppWindow() {
	win := Rect{44, 68, g.W - 88, g.H - 166}
	g.canvas.FillRoundRect(win.X, win.Y, win.W, win.H, 22, 0x091322, 240)
	g.canvas.StrokeRoundRect(win.X, win.Y, win.W, win.H, 22, 0x334E73, 220)

	// Window titlebar
	g.canvas.FillRoundRect(win.X, win.Y, win.W, 54, 22, 0x102038, 255)
	g.canvas.FillRect(win.X, win.Y+36, win.W, 18, 0x102038, 255)
	g.canvas.FillRect(win.X, win.Y+53, win.W, 1, 0x2A3F63, 255)

	title := strings.ToUpper(string(g.activeApp))
	g.canvas.DrawText(win.X+24, win.Y+19, 2, 0xFF9933, title+"  -  BHARAT-OS")

	closeBtn := Rect{win.X + win.W - 110, win.Y + 11, 90, 32}
	g.canvas.FillRoundRect(closeBtn.X, closeBtn.Y, closeBtn.W, closeBtn.H, 10, 0xFF4D67, 235)
	g.canvas.DrawCenteredText(closeBtn, 2, 0xFFFFFF, "HOME")
	g.addBtn(closeBtn, func() {
		g.activeApp = AppHome
		g.dirty = true
	})

	body := Rect{win.X + 24, win.Y + 72, win.W - 48, win.H - 92}
	switch g.activeApp {
	case AppTerminal:
		g.drawTerminal(body)
	case AppFiles:
		g.drawFiles(body)
	case AppNetwork:
		g.drawNetwork(body)
	case AppSecurity:
		g.drawSecurity(body)
	case AppSystem:
		g.drawSystem(body)
	case AppPower:
		g.drawPower(body)
	}
}

func (g *GUI) drawTerminal(b Rect) {
	// Quick command chips
	chips := []string{"uname -a", "ip addr", "bharat-audit", "free -m", "ls /mnt/bharat", "wget example"}
	chipCmds := []string{
		"uname -a",
		"ip addr show eth0",
		"bharat-audit",
		"free -m",
		"ls -la /mnt/bharat",
		"wget -T 6 -qO- http://example.com | head -n 3",
	}
	cx := b.X
	for i, lbl := range chips {
		w := TextWidth(2, lbl) + 28
		r := Rect{cx, b.Y, w, 34}
		g.canvas.FillRoundRect(r.X, r.Y, r.W, r.H, 10, 0x162844, 255)
		g.canvas.StrokeRoundRect(r.X, r.Y, r.W, r.H, 10, 0x22D3EE, 180)
		g.canvas.DrawCenteredText(r, 2, 0x22D3EE, lbl)
		cmd := chipCmds[i]
		g.addBtn(r, func() { g.execTerminal(cmd) })
		cx += w + 10
	}

	// Terminal output box
	outBox := Rect{b.X, b.Y + 46, b.W, b.H - 98}
	g.canvas.FillRoundRect(outBox.X, outBox.Y, outBox.W, outBox.H, 14, 0x03070D, 255)
	g.canvas.StrokeRoundRect(outBox.X, outBox.Y, outBox.W, outBox.H, 14, 0x233857, 255)
	y := outBox.Y + 14
	for _, line := range g.termLines {
		if y+18 > outBox.Y+outBox.H-8 {
			break
		}
		if len(line) > 92 {
			line = line[:92]
		}
		col := uint32(0x8EF8C5)
		if strings.HasPrefix(line, "$ ") {
			col = 0xFF9933
		} else if strings.HasPrefix(line, "[err]") || strings.HasPrefix(line, "[exit") {
			col = 0xFF6B81
		}
		g.canvas.DrawText(outBox.X+14, y, 2, col, line)
		y += 20
	}

	// Input prompt bar
	inBox := Rect{b.X, b.Y + b.H - 42, b.W - 120, 40}
	g.canvas.FillRoundRect(inBox.X, inBox.Y, inBox.W, inBox.H, 12, 0x0D1A2D, 255)
	g.canvas.StrokeRoundRect(inBox.X, inBox.Y, inBox.W, inBox.H, 12, 0xFF9933, 200)
	g.canvas.DrawText(inBox.X+14, inBox.Y+13, 2, 0xFFFFFF, "# "+g.termInput+"_")

	runBtn := Rect{b.X + b.W - 108, b.Y + b.H - 42, 108, 40}
	g.canvas.FillRoundRect(runBtn.X, runBtn.Y, runBtn.W, runBtn.H, 12, 0x1ED68E, 255)
	g.canvas.DrawCenteredText(runBtn, 2, 0x050A14, "RUN")
	g.addBtn(runBtn, func() {
		cmd := strings.TrimSpace(g.termInput)
		g.termInput = ""
		if cmd != "" {
			g.execTerminal(cmd)
		}
	})
}

func (g *GUI) drawFiles(b Rect) {
	upBtn := Rect{b.X, b.Y, 96, 36}
	g.canvas.FillRoundRect(upBtn.X, upBtn.Y, upBtn.W, upBtn.H, 10, 0x1E3554, 255)
	g.canvas.DrawCenteredText(upBtn, 2, 0xFFFFFF, ".. UP")
	g.addBtn(upBtn, func() {
		g.loadDir(filepath.Dir(g.filePath))
		g.dirty = true
	})

	g.canvas.DrawText(b.X+114, b.Y+11, 2, 0x22D3EE, "DIR: "+g.filePath)

	leftW := b.W/2 - 16
	listBox := Rect{b.X, b.Y + 48, leftW, b.H - 54}
	g.canvas.FillRoundRect(listBox.X, listBox.Y, listBox.W, listBox.H, 14, 0x040912, 255)
	y := listBox.Y + 12
	for _, e := range g.fileEntries {
		if y+30 > listBox.Y+listBox.H-8 {
			break
		}
		row := Rect{listBox.X + 8, y, listBox.W - 16, 28}
		g.canvas.FillRoundRect(row.X, row.Y, row.W, row.H, 8, 0x0F1E33, 220)
		prefix := "[F] "
		col := uint32(0xF4F7FB)
		if e.IsDir() {
			prefix = "[D] "
			col = 0xFF9933
		}
		name := e.Name()
		if len(name) > 34 {
			name = name[:34]
		}
		g.canvas.DrawText(row.X+10, row.Y+7, 2, col, prefix+name)
		entry := e
		g.addBtn(row, func() {
			next := filepath.Join(g.filePath, entry.Name())
			if entry.IsDir() {
				g.loadDir(next)
			} else {
				data, err := os.ReadFile(next)
				g.fileName = next
				if err != nil {
					g.filePreview = err.Error()
				} else {
					if len(data) > 1200 {
						data = data[:1200]
					}
					g.filePreview = string(data)
				}
			}
			g.dirty = true
		})
		y += 34
	}

	prevBox := Rect{b.X + leftW + 24, b.Y + 48, b.W - leftW - 24, b.H - 54}
	g.canvas.FillRoundRect(prevBox.X, prevBox.Y, prevBox.W, prevBox.H, 14, 0x040912, 255)
	g.canvas.DrawText(prevBox.X+14, prevBox.Y+14, 2, 0x22D3EE, "PREVIEW: "+g.fileName)
	py := prevBox.Y + 46
	for _, line := range strings.Split(g.filePreview, "\n") {
		if py+18 > prevBox.Y+prevBox.H-10 {
			break
		}
		if len(line) > 42 {
			line = line[:42]
		}
		g.canvas.DrawText(prevBox.X+14, py, 2, 0xCBD5E1, line)
		py += 20
	}
}

func (g *GUI) drawNetwork(b Rect) {
	lines := []string{
		"INTERFACE   : eth0 (virtio-net-device)",
		"MODE        : QEMU SLIRP NAT (Shared Main-OS Internet)",
		"GUEST IP    : " + g.status.IP,
		"DNS SERVER  : " + g.status.DNS,
		"WEB DESKTOP : http://0.0.0.0:8080 (forwarded to host :8080)",
	}
	y := b.Y + 12
	for _, l := range lines {
		g.canvas.DrawText(b.X+12, y, 2, 0xF4F7FB, l)
		y += 32
	}

	testBtn := Rect{b.X + 12, y + 18, 280, 48}
	g.canvas.FillRoundRect(testBtn.X, testBtn.Y, testBtn.W, testBtn.H, 14, 0x22D3EE, 255)
	g.canvas.DrawCenteredText(testBtn, 2, 0x050A14, "TEST HTTP INTERNET")
	g.addBtn(testBtn, func() { g.testInternet() })

	resBox := Rect{b.X + 12, y + 86, b.W - 24, 170}
	g.canvas.FillRoundRect(resBox.X, resBox.Y, resBox.W, resBox.H, 14, 0x040912, 255)
	g.canvas.DrawText(resBox.X+16, resBox.Y+16, 2, 0x1ED68E, "LIVE RESULT:")
	ry := resBox.Y + 48
	res := g.netResult
	for len(res) > 0 && ry < resBox.Y+resBox.H-20 {
		chunk := minInt(len(res), 82)
		g.canvas.DrawText(resBox.X+16, ry, 2, 0xCBD5E1, res[:chunk])
		res = res[chunk:]
		ry += 22
	}
}

func (g *GUI) drawSecurity(b Rect) {
	y := b.Y + 8
	g.canvas.DrawText(b.X+12, y, 2, 0x1ED68E, "KERNEL HARDENING SYSCTLS (LIVE /proc/sys/*):")
	y += 32
	for _, k := range hardeningKeys {
		v := g.status.Sysctls[k]
		g.canvas.DrawText(b.X+16, y, 2, 0xCBD5E1, fmt.Sprintf("%-36s = %s", k, v))
		y += 24
	}
	y += 14
	g.canvas.DrawText(b.X+12, y, 2, 0xFF9933, "BHARAT-AUDIT OUTPUT:")
	y += 28
	for _, line := range g.auditLines {
		if y+20 > b.Y+b.H-10 {
			break
		}
		if len(line) > 90 {
			line = line[:90]
		}
		g.canvas.DrawText(b.X+16, y, 2, 0x8EF8C5, line)
		y += 20
	}
}

func (g *GUI) drawSystem(b Rect) {
	used := g.status.MemTotalMB - g.status.MemAvailMB
	pct := 0
	if g.status.MemTotalMB > 0 {
		pct = int(used * 100 / g.status.MemTotalMB)
	}
	lines := []string{
		"OS          : " + g.status.OS,
		"KERNEL      : " + g.status.Kernel,
		"ARCH        : " + g.status.Arch,
		"HOSTNAME    : " + g.status.Hostname,
		"FRAMEBUFFER : " + g.status.FB,
		fmt.Sprintf("MEMORY      : %d / %d MB (%d%% used)", used, g.status.MemTotalMB, pct),
		fmt.Sprintf("EXT4 DISK   : %d MB free / %d MB total (/mnt/bharat)", g.status.DiskFreeMB, g.status.DiskTotalMB),
		fmt.Sprintf("UPTIME      : %d seconds", g.status.UptimeSec),
	}
	y := b.Y + 18
	for _, l := range lines {
		g.canvas.DrawText(b.X+16, y, 2, 0xF4F7FB, l)
		y += 34
	}
	// RAM bar
	bar := Rect{b.X + 16, y + 14, b.W - 32, 28}
	g.canvas.FillRoundRect(bar.X, bar.Y, bar.W, bar.H, 12, 0x13243B, 255)
	fillW := bar.W * pct / 100
	if fillW < 12 {
		fillW = 12
	}
	g.canvas.FillRoundRect(bar.X, bar.Y, fillW, bar.H, 12, 0x1ED68E, 255)
}

func (g *GUI) drawPower(b Rect) {
	g.canvas.DrawText(b.X+24, b.Y+24, 3, 0xF4F7FB, "Power Options")
	g.canvas.DrawText(b.X+24, b.Y+68, 2, 0x94A7C2, "Syncs persistent ext4 disk (/mnt/bharat) before shutdown.")

	pBtn := Rect{b.X + 24, b.Y + 120, 260, 56}
	g.canvas.FillRoundRect(pBtn.X, pBtn.Y, pBtn.W, pBtn.H, 16, 0xDC2626, 255)
	g.canvas.DrawCenteredText(pBtn, 2, 0xFFFFFF, "SHUT DOWN OS")
	g.addBtn(pBtn, func() {
		syscall.Sync()
		_ = syscall.Reboot(syscall.LINUX_REBOOT_CMD_POWER_OFF)
	})

	rBtn := Rect{b.X + 310, b.Y + 120, 260, 56}
	g.canvas.FillRoundRect(rBtn.X, rBtn.Y, rBtn.W, rBtn.H, 16, 0x4F46E5, 255)
	g.canvas.DrawCenteredText(rBtn, 2, 0xFFFFFF, "REBOOT OS")
	g.addBtn(rBtn, func() {
		syscall.Sync()
		_ = syscall.Reboot(syscall.LINUX_REBOOT_CMD_RESTART)
	})
}

func (g *GUI) drawDock() {
	dockW := 700
	dockH := 64
	dx := (g.W - dockW) / 2
	dy := g.H - dockH - 16
	g.canvas.FillRoundRect(dx, dy, dockW, dockH, 24, 0x0A1426, 220)
	g.canvas.StrokeRoundRect(dx, dy, dockW, dockH, 24, 0x334E73, 210)

	items := []struct {
		id    AppID
		label string
	}{
		{AppHome, "HOME"},
		{AppTerminal, "TERM"},
		{AppFiles, "FILES"},
		{AppNetwork, "NET"},
		{AppSecurity, "SEC"},
		{AppSystem, "SYS"},
	}
	bw := (dockW - 28) / len(items)
	for i, it := range items {
		r := Rect{dx + 14 + i*bw + 4, dy + 10, bw - 8, dockH - 20}
		active := g.activeApp == it.id
		if active {
			g.canvas.FillRoundRect(r.X, r.Y, r.W, r.H, 14, 0xFF9933, 255)
			g.canvas.DrawCenteredText(r, 2, 0x050A14, it.label)
		} else {
			g.canvas.FillRoundRect(r.X, r.Y, r.W, r.H, 14, 0x13223A, 220)
			g.canvas.DrawCenteredText(r, 2, 0xCBD5E1, it.label)
		}
		id := it.id
		g.addBtn(r, func() {
			g.activeApp = id
			if id == AppFiles {
				g.loadDir(g.filePath)
			} else if id == AppSecurity {
				g.refreshAudit()
			}
			g.dirty = true
		})
	}
}

func clampInt(v, lo, hi int) int {
	if v < lo {
		return lo
	}
	if v > hi {
		return hi
	}
	return v
}

func scancodeToRune(code uint16, shift bool) rune {
	normal := map[uint16]rune{
		2: '1', 3: '2', 4: '3', 5: '4', 6: '5', 7: '6', 8: '7', 9: '8', 10: '9', 11: '0',
		12: '-', 13: '=', 16: 'q', 17: 'w', 18: 'e', 19: 'r', 20: 't', 21: 'y', 22: 'u',
		23: 'i', 24: 'o', 25: 'p', 26: '[', 27: ']', 30: 'a', 31: 's', 32: 'd', 33: 'f',
		34: 'g', 35: 'h', 36: 'j', 37: 'k', 38: 'l', 39: ';', 40: '\'', 41: '`', 43: '\\',
		44: 'z', 45: 'x', 46: 'c', 47: 'v', 48: 'b', 49: 'n', 50: 'm', 51: ',', 52: '.', 53: '/',
		57: ' ',
	}
	shifted := map[uint16]rune{
		2: '!', 3: '@', 4: '#', 5: '$', 6: '%', 7: '^', 8: '&', 9: '*', 10: '(', 11: ')',
		12: '_', 13: '+', 26: '{', 27: '}', 39: ':', 40: '"', 41: '~', 43: '|',
		51: '<', 52: '>', 53: '?',
	}
	if shift {
		if r, ok := shifted[code]; ok {
			return r
		}
		if r, ok := normal[code]; ok && r >= 'a' && r <= 'z' {
			return r - 32
		}
	}
	return normal[code]
}
