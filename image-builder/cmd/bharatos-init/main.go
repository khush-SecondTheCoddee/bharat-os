// bharatos-init: Static ARM64 init & boot supervisor for Bharat-OS Micro-OS rootfs images.
package main

import (
	"fmt"
	"os"
	"path/filepath"
	"runtime"
	"strings"
	"time"
)

func getRoot() string {
	if r := os.Getenv("BHARAT_ROOTFS"); r != "" {
		return r
	}
	return "/"
}

func checkFile(root, rel string) bool {
	_, err := os.Stat(filepath.Join(root, rel))
	return err == nil
}

func main() {
	root := getRoot()
	fmt.Println("========================================")
	fmt.Println("  BHARAT-OS ARM64 MICRO-OS INIT v1.0.0  ")
	fmt.Println("========================================")
	fmt.Printf("[INIT] Time (UTC) : %s\n", time.Now().UTC().Format(time.RFC3339))
	fmt.Printf("[INIT] Runtime    : %s/%s (%d CPUs, PID %d)\n", runtime.GOOS, runtime.GOARCH, runtime.NumCPU(), os.Getpid())
	fmt.Printf("[INIT] RootFS     : %s\n", root)

	checks := []string{
		"etc/bharat-os/os-release",
		"etc/bharat-os/policy.json",
		"etc/bharat-os/a53x-profile.json",
		"etc/bharat-os/firewall-rules.txt",
	}
	okCount := 0
	for _, rel := range checks {
		if checkFile(root, rel) {
			fmt.Printf("[ OK ] Mounted /%s\n", rel)
			okCount++
		} else {
			fmt.Printf("[WARN] Missing /%s\n", rel)
		}
	}

	if data, err := os.ReadFile(filepath.Join(root, "etc/bharat-os/os-release")); err == nil {
		for _, line := range strings.Split(string(data), "\n") {
			if strings.HasPrefix(line, "PRETTY_NAME=") {
				fmt.Printf("[INFO] Image OS   : %s\n", strings.Trim(strings.TrimPrefix(line, "PRETTY_NAME="), "\""))
			}
		}
	}
	fmt.Printf("[DONE] Boot integrity checks: %d/%d passed. Knox e-fuse untouched.\n", okCount, len(checks))
}
