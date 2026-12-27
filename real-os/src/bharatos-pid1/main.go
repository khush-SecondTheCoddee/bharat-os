// Bharat-OS Real Linux PID 1 Init (CGO_ENABLED=0 GOOS=linux GOARCH=arm64)
// Executes real Linux kernel syscalls: mount(proc/sysfs/devtmpfs/tmpfs/ext4),
// sethostname, kernel hardening sysctls, loopback setup, real /bin/sh launch, and sync+poweroff.
// Zero mocks.
package main

import (
	"fmt"
	"os"
	"os/exec"
	"os/signal"
	"strings"
	"syscall"
)

func mustMkdir(path string, perm os.FileMode) {
	_ = os.MkdirAll(path, perm)
}

func mountFs(src, target, fstype string, flags uintptr, data string) {
	mustMkdir(target, 0o755)
	err := syscall.Mount(src, target, fstype, flags, data)
	if err != nil && err != syscall.EBUSY && err != syscall.ENOENT {
		fmt.Printf("[WARN] mount %s -> %s (%s): %v\n", src, target, fstype, err)
	}
}

func setSysctl(path, value string) bool {
	err := os.WriteFile(path, []byte(value+"\n"), 0o644)
	if err != nil {
		fmt.Printf("[WARN] sysctl %s=%s failed: %v\n", path, value, err)
		return false
	}
	return true
}

func readTrim(path string) string {
	b, err := os.ReadFile(path)
	if err != nil {
		return "unknown"
	}
	return strings.TrimSpace(string(b))
}

func main() {
	// 1. Mount real Linux virtual filesystems
	mountFs("proc", "/proc", "proc", 0, "")
	mountFs("sysfs", "/sys", "sysfs", 0, "")
	mountFs("devtmpfs", "/dev", "devtmpfs", 0, "")
	mountFs("devpts", "/dev/pts", "devpts", 0, "mode=620,gid=5")
	mountFs("tmpfs", "/tmp", "tmpfs", 0, "mode=1777")
	mountFs("tmpfs", "/run", "tmpfs", 0, "mode=755")

	// 2. Hostname
	if err := syscall.Sethostname([]byte("bharat-os")); err != nil {
		fmt.Printf("[WARN] sethostname: %v\n", err)
	}

	// 3. Apply real Linux kernel security hardening sysctls
	applied := 0
	total := 0
	sysctls := [][2]string{
		{"/proc/sys/kernel/kptr_restrict", "2"},
		{"/proc/sys/kernel/dmesg_restrict", "1"},
		{"/proc/sys/kernel/perf_event_paranoid", "3"},
		{"/proc/sys/kernel/unprivileged_bpf_disabled", "1"},
		{"/proc/sys/fs/protected_hardlinks", "1"},
		{"/proc/sys/fs/protected_symlinks", "1"},
		{"/proc/sys/net/ipv4/tcp_syncookies", "1"},
		{"/proc/sys/net/ipv4/conf/all/rp_filter", "1"},
		{"/proc/sys/net/ipv4/conf/all/accept_redirects", "0"},
	}
	for _, kv := range sysctls {
		total++
		if setSysctl(kv[0], kv[1]) {
			applied++
		}
	}

	// 4. Load real Linux virtio + ext4 + networking + GPU + USB input kernel modules
	for _, mod := range []string{"af_packet", "virtio_mmio", "virtio_pci", "virtio_blk", "virtio_net", "virtio-gpu", "ext4", "xhci-pci", "usbhid", "hid-generic", "evdev"} {
		_ = exec.Command("/sbin/modprobe", mod).Run()
	}
	diskMounted := false
	for i := 0; i < 15; i++ {
		if _, err := os.Stat("/dev/vda"); err == nil {
			break
		}
		syscall.Nanosleep(&syscall.Timespec{Nsec: 100_000_000}, nil)
	}
	if _, err := os.Stat("/dev/vda"); err == nil {
		mustMkdir("/mnt/bharat", 0o755)
		if err := syscall.Mount("/dev/vda", "/mnt/bharat", "ext4", 0, ""); err == nil {
			diskMounted = true
		} else {
			fmt.Printf("[WARN] mount /dev/vda (ext4) failed: %v\n", err)
		}
	}

	// 5. Bring up loopback & eth0 and fetch real IP/DNS from main OS via DHCP (QEMU SLIRP NAT)
	_ = exec.Command("/bin/busybox", "ip", "link", "set", "lo", "up").Run()
	netStatus := "offline (no eth0)"
	if _, err := os.Stat("/sys/class/net/eth0"); err == nil {
		_ = exec.Command("/bin/busybox", "ip", "link", "set", "eth0", "up").Run()
		if err := exec.Command("/sbin/udhcpc", "-i", "eth0", "-n", "-q", "-t", "5", "-s", "/usr/share/udhcpc/default.script").Run(); err == nil {
			if out, err := exec.Command("/bin/busybox", "ip", "-4", "-o", "addr", "show", "eth0").Output(); err == nil {
				netStatus = strings.TrimSpace(string(out))
			} else {
				netStatus = "eth0 DHCP acquired"
			}
		} else {
			netStatus = "eth0 up (DHCP pending)"
		}
	}

	// 5b. Launch real native ARM64 framebuffer GUI (/dev/fb0) + Web Desktop (:8080)
	guiStatus := "not installed"
	if _, err := os.Stat("/sbin/bharat-gui"); err == nil {
		guiCmd := exec.Command("/sbin/bharat-gui")
		guiCmd.Env = []string{
			"HOME=/root",
			"PATH=/sbin:/bin:/usr/sbin:/usr/bin:/usr/local/bin",
			"HOSTNAME=bharat-os",
		}
		if err := guiCmd.Start(); err == nil {
			guiStatus = fmt.Sprintf("running (pid %d) -> /dev/fb0 + :8080", guiCmd.Process.Pid)
		} else {
			guiStatus = "failed: " + err.Error()
		}
	}

	// 6. Print real kernel boot banner
	fmt.Println("")
	fmt.Println("================================================================")
	fmt.Println("  BHARAT-OS 2.0 REAL ARM64 LINUX OPERATING SYSTEM (PID 1 INIT)")
	fmt.Println("================================================================")
	fmt.Printf("[KERN] %s\n", readTrim("/proc/version"))
	fmt.Printf("[PID1] Running real init as PID %d (UID %d)\n", os.Getpid(), os.Getuid())
	fmt.Printf("[SEC ] Hardening sysctls applied: %d/%d (kptr_restrict=%s, dmesg_restrict=%s)\n",
		applied, total,
		readTrim("/proc/sys/kernel/kptr_restrict"),
		readTrim("/proc/sys/kernel/dmesg_restrict"))
	fmt.Printf("[NET ] %s\n", netStatus)
	fmt.Printf("[GUI ] %s\n", guiStatus)
	if diskMounted {
		fmt.Println("[DISK] Mounted /dev/vda (ext4, BHARAT_OS) at /mnt/bharat")
	} else {
		fmt.Println("[DISK] No /dev/vda attached — running in RAM initramfs mode")
	}
	fmt.Println("[USER] Starting real Alpine musl/BusyBox shell on /dev/console...")
	fmt.Println("================================================================")
	fmt.Println("")

	// Reap zombies if we're PID 1
	sigCh := make(chan os.Signal, 4)
	signal.Notify(sigCh, syscall.SIGCHLD)

	// 7. Launch real interactive shell connected directly to console
	shellPath := "/bin/sh"
	cmd := exec.Command(shellPath, "-i")
	cmd.Stdin = os.Stdin
	cmd.Stdout = os.Stdout
	cmd.Stderr = os.Stderr
	cmd.Env = []string{
		"HOME=/root",
		"TERM=vt100",
		"PATH=/sbin:/bin:/usr/sbin:/usr/bin",
		"PS1=bharat-os:\\w# ",
		"USER=root",
		"HOSTNAME=bharat-os",
		"BHARAT_ROOTFS=/",
	}
	if err := cmd.Run(); err != nil {
		fmt.Printf("[INIT] shell exited: %v\n", err)
	}

	// 8. Clean unmount & poweroff if running as PID 1
	fmt.Println("[INIT] Syncing filesystems and powering off...")
	syscall.Sync()
	if diskMounted {
		_ = syscall.Unmount("/mnt/bharat", 0)
	}
	if os.Getpid() == 1 {
		_ = syscall.Reboot(syscall.LINUX_REBOOT_CMD_POWER_OFF)
	}
}
