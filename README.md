# Bharat-OS — Sovereign Hardened Mobile Operating System

**Bharat-OS** is a zero-trust, privacy-first mobile operating system architecture and working **Android Sandbox Runtime APK**, engineered specifically for the **Samsung Galaxy A53 5G (`SM-A536B / SM-A536E`, Exynos 1280 `s5e8825`)**.

> **Engineering Reality Note (No-Hype Guarantee):**
> Compiling a full flashable bare-metal Android/Linux ROM image (AOSP + custom Exynos 1280 kernel + proprietary modem/Mali-G68 blobs) requires ~300 GB+ of source, multi-hour builds, and unlocking the A53 bootloader — which permanently trips **Samsung Knox e-fuse (`0x1`)**.
>
> Instead, this repository delivers **two complementary, real layers**:
> 1. **Working, Signed Android Sandbox APK (`dist/BharatOS-Sandbox-v1.0-arm64-a53.apk`)** — Runs **Bharat-OS** as an isolated, encrypted, zero-telemetry mobile OS environment directly inside stock Android/One UI on the Samsung A53 **with zero root, zero bootloader unlock, and Knox intact (`0x0`)**.
> 2. **Bare-Metal OS Blueprint (`os-blueprint/`)** — Hardened AOSP/Linux board configs, kernel hardening fragments, SELinux domains, init scripts, and build setup script for engineers who want to build a dedicated bare-metal image.

---

## Directory Structure

```text
bharat-os/
├── README.md
├── architecture/
│   ├── SECURITY_MODEL.md                 # Zero-trust threat model, crypto design, defense-in-depth
│   ├── SAMSUNG_A53_HARDWARE_PROFILE.md   # Exynos 1280 specs, Knox, AVF/pKVM limitation & mitigation
│   └── SANDBOX_RUNTIME_SPEC.md           # Userspace micro-OS architecture & IPC broker design
├── os-blueprint/
│   ├── device/samsung/a53x/
│   │   ├── BoardConfig.mk                # Hardened ARM64 board config
│   │   ├── bharat_a53x.mk                # De-Googled product manifest
│   │   └── device_profile.json           # Machine-readable A53 profile
│   ├── kernel/
│   │   └── bharat_hardening.config       # Hardened Linux arm64 LTS kernel config fragment
│   ├── sepolicy/
│   │   ├── bharat_sandbox.te             # Strict SELinux domain for sandboxed processes
│   │   └── bharat_vault.te               # Isolated vault storage domain
│   └── init/
│       └── init.bharat.rc                # Early boot hardening & zero-telemetry sysctls
├── android-sandbox/                      # Full Android APK source (org.bharatos.sandbox)
│   ├── AndroidManifest.xml               # Ultra-minimal manifest (only INTERNET, allowBackup=false)
│   ├── build.gradle.kts                  # Android Studio compatible
│   ├── settings.gradle.kts
│   ├── res/                              # Vector icon, themes, strict network_security_config.xml
│   └── src/org/bharatos/sandbox/         # Real Java source (CryptoVault, VirtualFS, Firewall, Shell, Apps)
├── scripts/
│   ├── build-apk.sh                      # Deterministic CLI build (aapt2 + javac + d8 + zipalign + apksigner)
│   ├── verify-apk.sh                     # Signature, badging, permission audit & SHA-256 checksum
│   └── setup-aosp-tree.sh                # Bare-metal AOSP 15/16 + Bharat-OS overlay setup reference
└── dist/
    ├── BharatOS-Sandbox-v1.0-arm64-a53.apk
    └── BharatOS-Sandbox-v1.0-arm64-a53.apk.sha256
```

## Key Features Implemented in the Bharat-OS Sandbox APK

| Component | Real Implementation |
| --- | --- |
| **Hardware-Backed Encryption** | `CryptoVault` uses **AES-256-GCM** via `AndroidKeyStore`, probing **StrongBox** first and falling back to **ARM TrustZone / TEE**. |
| **Encrypted Virtual Filesystem** | `VirtualFS` stores all OS files and notes encrypted inside `noBackupFilesDir` (excluded from Smart Switch & cloud backups). |
| **Verified Boot & Lock Screen** | Animated integrity boot checks + `PBKDF2-HMAC-SHA256` (120,000 iterations, random 16-byte salt, constant-time compare), brute-force lockout, and **Duress PIN** panic wipe. |
| **Anti-Screenshot & Recents Lock** | `FLAG_SECURE` enabled by default to block screenshots, screen recorders, and Android task-switcher leaks. |
| **Local Firewall & Tracker Blocker** | `FirewallEngine` blocks analytics/ad/telemetry domains inside the isolated **Bharat Browser** (`shouldInterceptRequest`), enforces HTTPS-only, disables cookies/cache/history. |
| **Samsung A53 Hardware Profiler** | `DeviceProfiler` detects SoC/ABI (`arm64-v8a`), display refresh rate (120 Hz), RAM, Android Keystore hardware level, and live Knox/security posture. |
| **Live Security Auditor** | `SecurityAuditor` checks root indicators, debugger attachment, test-keys build tags, lock screen, encryption state, and manifest permission hygiene. |
| **Cryptographic Panic Wipe** | `PanicWipeManager` destroys the AndroidKeyStore master key, overwrites and unlinks VirtualFS blocks, clears preferences, and resets cleanly. |
| **Interactive Micro-OS Shell** | `TerminalView` implements real commands: `help`, `uname`, `a53`, `audit`, `ps`, `ls`, `cat`, `sha256`, `fw`, `net`, `free`, `date`, `encrypt`, `wipe`, `lock`, `clear`. |
| **Full Mobile OS Shell** | Status bar, live security shield pill, app grid, dock, gesture navigation bar, Quick Security Shade, plus 8 working apps: **Vault Files**, **Secure Notes**, **Firewall**, **Security Center**, **Private Browser**, **Terminal**, **Sandbox Manager**, **Calculator**, and **Settings**. |

## Quick Build & Install (Samsung Galaxy A53 5G)

### Build APK on Linux
```bash
chmod +x scripts/build-apk.sh scripts/verify-apk.sh
./scripts/build-apk.sh
./scripts/verify-apk.sh
```

### Install on Samsung Galaxy A53 via ADB
```bash
adb install -r dist/BharatOS-Sandbox-v1.0-arm64-a53.apk
```
Or copy `dist/BharatOS-Sandbox-v1.0-arm64-a53.apk` to your Galaxy A53 and install it directly.

### First Boot Default PIN
On first launch, **Bharat-OS** guides you through setting your own **6-digit OS PIN** (and optional **Duress PIN** for instant panic wipe) — no hardcoded backdoor credentials exist.
