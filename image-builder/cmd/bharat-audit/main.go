// bharat-audit: Static ARM64 security posture checker for Bharat-OS rootfs images.
package main

import (
	"fmt"
	"os"
	"path/filepath"
	"runtime"
	"strings"
)

func main() {
	root := os.Getenv("BHARAT_ROOTFS")
	if root == "" {
		root = "/"
	}
	fmt.Printf("[AUDIT] Bharat-OS ARM64 Security Auditor (%s/%s)\n", runtime.GOOS, runtime.GOARCH)
	score := 0
	check := func(name string, ok bool, pts int, detail string) {
		status := "WARN"
		if ok {
			status = "PASS"
			score += pts
		}
		fmt.Printf("  [%s] %-32s %s\n", status, name, detail)
	}

	_, errRel := os.Stat(filepath.Join(root, "etc/bharat-os/os-release"))
	check("OS Release Metadata", errRel == nil, 25, "etc/bharat-os/os-release")

	polBytes, errPol := os.ReadFile(filepath.Join(root, "etc/bharat-os/policy.json"))
	pol := string(polBytes)
	check("Cleartext HTTP Disabled", errPol == nil && strings.Contains(pol, `"cleartextHttp": false`), 25, "policy.json")
	check("Tracker Blocking Enabled", errPol == nil && strings.Contains(pol, `"trackerBlocking": true`), 25, "policy.json")

	notRoot := os.Getuid() != 0
	check("Unprivileged Sandbox UID", notRoot, 25, fmt.Sprintf("uid=%d", os.Getuid()))
	fmt.Printf("[SCORE] %d/100\n", score)
}
