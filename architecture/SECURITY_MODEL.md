# Bharat-OS Security Model & Threat Analysis

Bharat-OS follows a **zero-trust, least-privilege, cryptographic-first** security philosophy inspired by GrapheneOS, seL4 capability systems, and hardware-backed Android StrongBox/TEE isolation.

## 1. Security Principles

1. **Default-Deny Permissions**
   - The `BharatOS-Sandbox` host APK requests **zero** sensitive Android runtime permissions (no Contacts, SMS, Call Log, Location, Camera, Microphone, External Storage, or `QUERY_ALL_PACKAGES`).
   - Only `android.permission.INTERNET` is declared in the manifest, strictly gated by `FirewallEngine` and disabled by default inside the OS until the user enables Browser Network.
2. **Hardware-Rooted Confidentiality**
   - Every object in `VirtualFS` is encrypted with **AES-256-GCM** using a 256-bit master key generated inside **Android Keystore** (`PURPOSE_ENCRYPT | PURPOSE_DECRYPT`, `BLOCK_MODE_GCM`, `ENCRYPTION_PADDING_NONE`).
   - Fresh 12-byte randomized IVs are used per write; tampering with ciphertext or metadata triggers an `AEADBadTagException`.
   - When hardware supports it, StrongBox is requested; otherwise the key stays non-exportable inside the **ARM TrustZone TEE** on the Samsung Exynos 1280.
3. **Zero Backup & Forensic Minimization**
   - `android:allowBackup="false"` and `android:fullBackupContent="false"` disable ADB/cloud/Smart Switch extraction.
   - All encrypted OS state resides in `Context.getNoBackupFilesDir()`.
   - `FLAG_SECURE` prevents screen capture, casting leaks, and recent-apps thumbnail exposure.
4. **Authentication & Duress Protection**
   - User PINs are never stored in plaintext or fast hashes. They are stretched via **`PBKDF2WithHmacSHA256`** (120,000 iterations, 16-byte `SecureRandom` salt) and verified with constant-time comparison (`MessageDigest.isEqual`).
   - Progressive brute-force backoff slows guessing attacks, and an optional **auto-wipe threshold** triggers cryptographic shredding after repeated failures.
   - An optional **Duress PIN** performs immediate key destruction (`AndroidKeyStore.deleteEntry`) and file overwrite before booting into a clean decoy shell.
5. **Network Isolation & Zero Telemetry**
   - `network_security_config.xml` enforces `cleartextTrafficPermitted="false"` globally.
   - `BharatWebViewActivity` blocks cookies, DOM storage persistence, geolocation, file access (`setAllowFileAccess(false)`), mixed content, and known tracking/analytics/ad domains via `shouldInterceptRequest`.
   - No third-party SDKs, no Firebase, no Google Play Services, no crash reporters.

## 2. Threat Model

| Threat | Mitigation in Sandbox Mode (A53, No Root) | Additional Mitigation in Bare-Metal Mode |
| --- | --- | --- |
| Lost/stolen locked phone | AES-256-GCM + Keystore/TEE + PBKDF2 PIN + `noBackupFilesDir` | Hardware FBE + Verified Boot + Titan/StrongBox Weaver |
| Malicious Android app reading files | Android UID/SELinux sandbox + AES-256-GCM ciphertext | Dedicated Bharat-OS OS boundary (zero untrusted apps) |
| Screen scraping / Recents spyware | `FLAG_SECURE` window protection | Hardened WindowManager / compositor isolation |
| Network trackers / MITM | HTTPS-only + domain blocklist + strict WebView | Kernel `nftables` / eBPF per-UID egress firewall |
| Coerced unlock | Duress PIN -> instant cryptographic shred | Hardware-backed rollback counter + panic button |
| Compromised host Android kernel | **Out of scope** for userspace sandbox (host kernel owns memory) | Addressed only by bare-metal hardened kernel + AVB |

## 3. Cryptographic Envelope Format (`VirtualFS` v1)

```text
Offset  Length   Field
------  ------   -----------------------------------------
0       1 byte   Format version (0x01)
1       1 byte   IV length (12 bytes for GCM)
2       12 bytes Cryptographically random IV (Keystore CSPRNG)
14      N bytes  AES-256-GCM ciphertext + 16-byte auth tag
```

All metadata (file index, app state, notes registry) is serialized to JSON and sealed using the same envelope under `index.bos`.
