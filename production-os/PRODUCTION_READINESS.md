# Bharat-OS 1.0 — Production Operating System Readiness & Engineering Guide

## 1. Straightforward Reality Check: Why a Real Flashable OS Isn't Built in a Single Chat Session

Shipping a **true production mobile OS** (on par with GrapheneOS, LineageOS, or CalyxOS) requires:
- **Source tree**: ~150–300+ GB (AOSP 15/16 + kernel + vendor HALs).
- **Build hardware**: **64 GB+ RAM**, **16+ CPU cores**, **400 GB+ NVMe SSD**, and **1.5–4 hours** per clean build.
- **Proprietary hardware blobs**: Legally extracted from matching device stock firmware (modem/RIL, Mali-G68 GPU, camera ISP, Wi-Fi/BT, TEE trustlets).
- **Ongoing maintenance**: Monthly Android Security Bulletin (ASB) & Linux LTS CVE patching via signed A/B OTA updates.

Because this cloud VM has **15 GB RAM**, **4 vCPUs**, and **85 GB free disk**, it cannot physically compile `system.img` / `vendor.img` / `boot.img`. Instead, this folder provides the **production-grade release infrastructure, signing tools, overlays, Soong integration, and CI pipeline** ready to run on a dedicated AOSP build server.

---

## 2. Critical Hardware Security Decision: Samsung Galaxy A53 5G vs. Re-Lockable Devices

If your #1 goal is **"the most secure mobile OS"**, read this carefully before buying/flashing hardware:

| Requirement | Samsung Galaxy A53 5G (`a53x`) | Pixel 8 / 8a / 9 (Reference Security Tier) |
| --- | --- | --- |
| **Custom Verified Boot (AVB 2.0) + Bootloader Re-Lock** | **Not supported** — bootloader stays unlocked | **Supported** — custom RSA-4096 AVB root key, yellow boot state |
| **Hardware e-Fuse Impact** | Permanently blows **Samsung Knox `0x1`** | Reversible (stock can be re-locked cleanly) |
| **Hardware Root of Trust** | ARM TrustZone / Knox Vault (broken for OS-level attestation when unlocked) | Titan M2 + StrongBox Weaver rate-limiting |
| **Indian Banking / UPI Apps (BHIM, GPay, PhonePe, HDFC, SBI)** | Many **fail** Play Integrity / Knox checks once bootloader is unlocked | Sandboxed Play can satisfy basic checks; strict `MEETS_STRONG_INTEGRITY` apps may still fail |
| **Recommended Bharat-OS Mode** | **Unlocked dev build** (testing only) OR **`BharatOS-Sandbox` APK** (daily Knox-safe) | **Full Bare-Metal Production Bharat-OS** with re-locked AVB |

---

## 3. What Is Ready Right Now in `production-os/`

| Component | Path | Status |
| --- | --- | --- |
| AOSP / LineageOS Local Manifest Template | `local_manifests/bharat_os_a53x.xml` | Template ready (verify upstream repo branches before syncing) |
| Hardened Framework Overlay | `overlays/frameworks/base/core/res/res/values/config.xml` | Valid XML — disables silent telemetry, background scanning, USB data when locked |
| Soong System App Blueprint | `system-apps/Android.bp` + `privapp-permissions-bharatos.xml` | Ready to embed `BharatOSSandbox` in `/system_ext/priv-app/` |
| Production Key Ceremony Script | `scripts/generate-release-keys.sh` | Generates RSA-4096 Android/AVB + Ed25519 OTA keys |
| Full ROM Build & Sign Pipeline | `scripts/build-production-rom.sh` | Preflight hardware check + `sign_target_files_apks` + `ota_from_target_files` |
| Post-Build Release Security Gate | `scripts/verify-release.sh` | Rejects `test-keys`, `ro.debuggable=1`, bad signatures, rollbacks |
| **Compiled `bharat-ota` Signer/Verifier** | `ota/main.go` + `ota/ota_test.go` | **Compiled & unit-tested** (pure Go Ed25519 + SHA-256) |
| GitHub Actions CI Pipeline | `ci/build-bharat-os.yml` | Ready for a self-hosted AOSP runner |

---

## 4. Exact Steps to Produce Your First Flashable Production Build

1. **Provision a Build Host**:
   - Local workstation or cloud server (Ubuntu 24.04 x86_64, 16+ cores, 64 GB RAM, 400+ GB NVMe SSD).
2. **Generate Offline Production Signing Keys** (run on an air-gapped machine, back up encrypted):
   ```bash
   ./production-os/scripts/generate-release-keys.sh /secure/bharat-release-keys
   ```
3. **Sync AOSP / LineageOS Source & Proprietary Blobs**:
   - Copy `production-os/local_manifests/bharat_os_a53x.xml` to `$AOSP_DIR/.repo/local_manifests/` after confirming exact upstream repo names/branches.
   - Copy `os-blueprint/device/samsung/a53x`, `os-blueprint/kernel/bharat_hardening.config`, `os-blueprint/sepolicy/*.te`, `os-blueprint/init/init.bharat.rc`, and `production-os/overlays/`.
   - Copy `android-sandbox/` + `production-os/system-apps/*` to `vendor/bharat/apps/BharatOSSandbox/`.
   - Extract matching proprietary vendor blobs from official `SM-A536B`/`SM-A536E` firmware.
4. **Build, Sign & Verify**:
   ```bash
   ./production-os/scripts/build-production-rom.sh /srv/bharat-aosp /secure/bharat-release-keys a53x 1.0.0 100
   ./production-os/scripts/verify-release.sh ...
   ```
5. **Host Signed OTA Endpoint**:
   - Serve `bharat-*-ota.zip` and `ota-manifest-*.json` over HTTPS (TLS 1.3). Embed only `ota_ed25519.pub` inside Bharat-OS's updater app.

---

## 5. Production Security Checklist Before Public Users

- [ ] Replace placeholder domains (`connectivity.bharatos.org`, `ota.bharatos.org`) with owned, monitored HTTPS infrastructure.
- [ ] Run independent **third-party security audit** & **SELinux `neverallow` verification**.
- [ ] Commit to **monthly ASB CVE merges** (stale Android kernels are less secure than stock One UI).
- [ ] Enable **reproducible builds** and publish signed **SBOM + SHA-256 attestations** per release.
- [ ] Set up a **responsible disclosure policy** (`security.txt` + PGP key).
- [ ] Validate emergency calling (112 in India), VoLTE/5G modem stability, Wi-Fi/BT, and camera HAL on real hardware.
