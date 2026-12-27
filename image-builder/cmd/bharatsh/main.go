// bharatsh: Static ARM64 sandboxed interactive shell for Bharat-OS rootfs images.
// Enforces rootfs jail boundaries for all filesystem operations (blocks '..' escapes).
package main

import (
	"bufio"
	"crypto/sha256"
	"encoding/hex"
	"fmt"
	"os"
	"path/filepath"
	"runtime"
	"sort"
	"strings"
	"time"
)

func getRoot() string {
	if r := os.Getenv("BHARAT_ROOTFS"); r != "" {
		abs, err := filepath.Abs(r)
		if err == nil {
			return abs
		}
		return r
	}
	return "/"
}

func safeResolve(root, virtualPath string) (string, error) {
	cleaned := filepath.Clean("/" + strings.TrimSpace(virtualPath))
	full := filepath.Join(root, strings.TrimPrefix(cleaned, "/"))
	absRoot, err := filepath.Abs(root)
	if err != nil {
		return "", err
	}
	absFull, err := filepath.Abs(full)
	if err != nil {
		return "", err
	}
	if absFull != absRoot && !strings.HasPrefix(absFull, absRoot+string(os.PathSeparator)) {
		return "", fmt.Errorf("sandbox violation: path escapes rootfs")
	}
	return absFull, nil
}

func execCmd(root, line string) bool {
	fields := strings.Fields(line)
	if len(fields) == 0 {
		return true
	}
	cmd := strings.ToLower(fields[0])
	arg := ""
	if len(fields) > 1 {
		arg = strings.Join(fields[1:], " ")
	}
	switch cmd {
	case "exit", "quit":
		fmt.Println("Session closed.")
		return false
	case "help":
		fmt.Println("Bharat-OS ARM64 Shell Commands:")
		fmt.Println("  help              Show this help")
		fmt.Println("  uname             Show OS, arch, and runtime")
		fmt.Println("  os-release        Print /etc/bharat-os/os-release")
		fmt.Println("  ls [path]         List directory inside mounted rootfs")
		fmt.Println("  cat <path>        Print file inside mounted rootfs")
		fmt.Println("  write <p> <txt>   Write file inside mounted rootfs /home")
		fmt.Println("  sha256 <text>     Compute SHA-256 digest")
		fmt.Println("  policy            Show /etc/bharat-os/policy.json")
		fmt.Println("  a53               Show Samsung Galaxy A53 5G profile")
		fmt.Println("  id                Show sandbox UID/GID & PID")
		fmt.Println("  date              Show UTC timestamp")
		fmt.Println("  exit              Quit shell")
	case "uname":
		fmt.Printf("Bharat-OS 1.0.0 Indra-Hardened %s/%s (PID %d)\n", runtime.GOOS, runtime.GOARCH, os.Getpid())
	case "os-release":
		p, err := safeResolve(root, "/etc/bharat-os/os-release")
		if err != nil {
			fmt.Println("error:", err)
			break
		}
		b, err := os.ReadFile(p)
		if err != nil {
			fmt.Println("error:", err)
			break
		}
		fmt.Print(string(b))
		if !strings.HasSuffix(string(b), "\n") {
			fmt.Println()
		}
	case "policy":
		p, _ := safeResolve(root, "/etc/bharat-os/policy.json")
		if b, err := os.ReadFile(p); err == nil {
			fmt.Println(string(b))
		} else {
			fmt.Println("policy not found:", err)
		}
	case "a53":
		p, _ := safeResolve(root, "/etc/bharat-os/a53x-profile.json")
		if b, err := os.ReadFile(p); err == nil {
			fmt.Println(string(b))
		} else {
			fmt.Println("a53x profile not found:", err)
		}
	case "ls":
		target := arg
		if target == "" {
			target = "/"
		}
		p, err := safeResolve(root, target)
		if err != nil {
			fmt.Println("error:", err)
			break
		}
		entries, err := os.ReadDir(p)
		if err != nil {
			fmt.Println("ls error:", err)
			break
		}
		names := make([]string, 0, len(entries))
		for _, e := range entries {
			n := e.Name()
			if e.IsDir() {
				n += "/"
			}
			names = append(names, n)
		}
		sort.Strings(names)
		for _, n := range names {
			fmt.Println(n)
		}
	case "cat":
		if arg == "" {
			fmt.Println("usage: cat <path>")
			break
		}
		p, err := safeResolve(root, arg)
		if err != nil {
			fmt.Println("error:", err)
			break
		}
		b, err := os.ReadFile(p)
		if err != nil {
			fmt.Println("cat error:", err)
			break
		}
		fmt.Println(string(b))
	case "write":
		if len(fields) < 3 {
			fmt.Println("usage: write <filename> <text>")
			break
		}
		name := filepath.Base(fields[1])
		content := strings.Join(fields[2:], " ")
		homeDir, err := safeResolve(root, "/home/bharat")
		if err != nil {
			fmt.Println("error:", err)
			break
		}
		_ = os.MkdirAll(homeDir, 0o700)
		dst := filepath.Join(homeDir, name)
		if err := os.WriteFile(dst, []byte(content+"\n"), 0o600); err != nil {
			fmt.Println("write error:", err)
			break
		}
		fmt.Printf("wrote /home/bharat/%s (%d bytes)\n", name, len(content)+1)
	case "sha256":
		if arg == "" {
			fmt.Println("usage: sha256 <text>")
			break
		}
		sum := sha256.Sum256([]byte(arg))
		fmt.Println(hex.EncodeToString(sum[:]))
	case "id":
		fmt.Printf("uid=%d(bharat) gid=%d(bharat) pid=%d rootfs=%s\n", os.Getuid(), os.Getgid(), os.Getpid(), root)
	case "date":
		fmt.Println(time.Now().UTC().Format(time.RFC3339))
	default:
		fmt.Printf("bharatsh: unknown command '%s' (try 'help')\n", cmd)
	}
	return true
}

func main() {
	root := getRoot()
	// One-shot mode: bharatsh -c "<cmd>"
	if len(os.Args) >= 3 && os.Args[1] == "-c" {
		execCmd(root, strings.Join(os.Args[2:], " "))
		return
	}
	fmt.Printf("bharatsh ready (%s/%s, rootfs=%s)\n", runtime.GOOS, runtime.GOARCH, root)
	scanner := bufio.NewScanner(os.Stdin)
	for {
		fmt.Print("bharat-arm64$ ")
		if !scanner.Scan() {
			break
		}
		if !execCmd(root, scanner.Text()) {
			break
		}
	}
}
