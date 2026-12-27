# Bharat-OS Sandbox Runtime Specification (v1.0)

## 1. Layered Architecture

```text
+-------------------------------------------------------------------+
|  Bharat-OS Mobile Shell (120 Hz AMOLED, 20:9, Punch-hole Aware)   |
|  HomeShell | LockScreen | BootView | QuickSecurityShade | Dock    |
+-------------------------------------------------------------------+
|  Sandboxed Mini-OS Applications                                   |
|  VaultFiles | SecureNotes | PrivateBrowser | Firewall | Terminal  |
|  SecurityCenter | SandboxManager | Calculator | Settings          |
+-------------------------------------------------------------------+
|  Bharat-OS Micro-Kernel Broker (Java, In-Process Capability Core) |
|  BharatKernel | ProcessTable | CapabilityRegistry | AuditRingBuf  |
+-------------------------------------------------------------------+
|  Security & Storage Substrate                                     |
|  CryptoVault (AES-256-GCM) | VirtualFS | FirewallEngine | Auditor |
|  PanicWipeManager (Cryptographic Shred + Keystore Zeroization)    |
+-------------------------------------------------------------------+
|  Samsung Galaxy A53 5G Host Layer (Stock One UI, Knox 0x0 Intact) |
|  Android UID Isolation | SELinux | TrustZone TEE / Keystore       |
+-------------------------------------------------------------------+
```

## 2. Capability Model

Each built-in app inside Bharat-OS runs under an explicit capability descriptor stored in `BharatKernel`:

- `CAP_FS_READ` — Read decrypted files from `VirtualFS`
- `CAP_FS_WRITE` — Write encrypted files to `VirtualFS`
- `CAP_NET_BROWSER` — Perform HTTPS requests via `BharatWebViewActivity` (filtered by `FirewallEngine`)
- `CAP_CRYPTO_SIGN` — Access key verification & SHA-256 digest tools
- `CAP_AUDIT_READ` — Read live security posture & audit events
- `CAP_SYSTEM_ADMIN` — Modify firewall rules, lock timeout, duress policy, or trigger panic wipe

Users can inspect and revoke runtime capabilities inside **Sandbox Manager** (`AppSandboxView`). Revoking `CAP_NET_BROWSER` immediately cuts network access inside the Private Browser; revoking `CAP_FS_WRITE` makes the Vault read-only.

## 3. Boot Sequence

1. **Integrity Check** — Verifies host APK package metadata, checks debugger attachment, detects suspicious root binaries.
2. **Hardware Attestation Probe** — Detects `arm64-v8a`, display Hz, memory, and probes Android Keystore / StrongBox / TEE.
3. **Vault Mount Check** — Checks if an encrypted `index.bos` and PBKDF2 PIN hash exist.
4. **Gate** — First run routes to **PIN Setup** (enforces 6+ digits); subsequent boots route to **LockScreenView**.
5. **Decryption & Shell Launch** — Unlocks `VirtualFS` in memory, seeds initial security policies on first boot, renders `HomeShellView`.
6. **Auto-Lock** — On `onPause()` / backgrounding (configurable timeout), Bharat-OS clears unlocked session state and requires PIN re-entry on resume.
