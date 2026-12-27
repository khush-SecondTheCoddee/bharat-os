#!/usr/bin/env bash
set -euo pipefail

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
IB_DIR="$ROOT_DIR/image-builder"
DIST_DIR="$ROOT_DIR/dist"
STAGE_DIR="$ROOT_DIR/build/image/rootfs"
BUNDLE_DIR="$ROOT_DIR/build/image/bundle"
OTA_KEY_DIR="$ROOT_DIR/scripts/.keys/ota"
OTA_CLI="$DIST_DIR/bharat-ota"

VERSION="2.0.0"
VERSION_CODE="200"
IMG_FILE="$DIST_DIR/bharat-os-arm64.img"
ZIP_FILE="$DIST_DIR/bharat-os-arm64-v${VERSION}.zip"
IMG_SIZE_MB=24

echo "[1/7] Cleaning image staging directories (Android APK remains pure emulator)..."
rm -rf "$ROOT_DIR/build/image"
mkdir -p "$STAGE_DIR"/{sbin,bin,etc/bharat-os,home/bharat,usr/bin,usr/share/doc/bharat-os,var/log,tmp,proc,sys,dev,data/app,data/local,system/priv-app}
mkdir -p "$BUNDLE_DIR" "$DIST_DIR"

echo "[2/7] Cross-compiling static ARM64 ELF binaries (CGO_ENABLED=0 GOOS=linux GOARCH=arm64)..."
(
  cd "$IB_DIR"
  for bin in bharatos-init bharatsh bharat-audit bharat-crypto; do
    echo "      -> $bin"
    CGO_ENABLED=0 GOOS=linux GOARCH=arm64 go build -trimpath -ldflags="-s -w" -o "$ROOT_DIR/build/image/$bin" "./cmd/$bin"
  done
)

cp "$ROOT_DIR/build/image/bharatos-init" "$STAGE_DIR/sbin/bharatos-init"
cp "$ROOT_DIR/build/image/bharatsh" "$STAGE_DIR/bin/bharatsh"
cp "$ROOT_DIR/build/image/bharat-audit" "$STAGE_DIR/bin/bharat-audit"
cp "$ROOT_DIR/build/image/bharat-crypto" "$STAGE_DIR/bin/bharat-crypto"
chmod 0755 "$STAGE_DIR/sbin/bharatos-init" "$STAGE_DIR/bin/"*

echo "[3/7] Populating Linux FHS + Bharat-OS v${VERSION} metadata..."
cat > "$STAGE_DIR/etc/bharat-os/os-release" <<EOF
NAME="Bharat-OS"
PRETTY_NAME="Bharat-OS 2.0.0 (Indra-Linux ARM64)"
ID=bharatos
VERSION="2.0.0"
VERSION_ID="2.0.0"
VERSION_CODENAME=indra-linux
ARCH=arm64-v8a
TARGET_DEVICE="Samsung Galaxy A53 5G (SM-A536B/E, s5e8825)"
HOME_URL="https://github.com/khush-SecondTheCoddee/bharat-os"
SECURITY_MODE=sandboxed-linux-fhs
APK_SUPPORT="Android Native Package Installer + Permission Auditor"
EOF
cp "$STAGE_DIR/etc/bharat-os/os-release" "$STAGE_DIR/etc/os-release"

cat > "$STAGE_DIR/etc/bharat-os/policy.json" <<EOF
{
  "os": "Bharat-OS",
  "version": "2.0.0",
  "cleartextHttp": false,
  "trackerBlocking": true,
  "cookiesAllowed": false,
  "backupExtraction": false,
  "flagSecure": true,
  "defaultDenyPermissions": true,
  "rootfsJail": true,
  "apkPermissionAudit": true
}
EOF

cp "$ROOT_DIR/os-blueprint/device/samsung/a53x/device_profile.json" "$STAGE_DIR/etc/bharat-os/a53x-profile.json"

cat > "$STAGE_DIR/etc/bharat-os/firewall-rules.txt" <<EOF
doubleclick.net
googlesyndication.com
google-analytics.com
googletagmanager.com
connect.facebook.net
pixel.facebook.com
scorecardresearch.com
appsflyer.com
adjust.com
mixpanel.com
hotjar.com
EOF

cat > "$STAGE_DIR/etc/passwd" <<EOF
root:x:0:0:root:/root:/bin/bharatsh
bharat:x:1000:1000:Bharat User:/home/bharat:/bin/bharatsh
EOF
cat > "$STAGE_DIR/etc/group" <<EOF
root:x:0:
bharat:x:1000:
inet:x:3003:bharat
EOF
cat > "$STAGE_DIR/etc/hosts" <<EOF
127.0.0.1 localhost bharat-os
::1       localhost bharat-os
EOF
cat > "$STAGE_DIR/etc/hostname" <<EOF
bharat-os-a53
EOF
cat > "$STAGE_DIR/proc/version" <<EOF
Linux version 5.10-bharat-os-arm64 (hardened@bharatos.org) (clang) #1 SMP PREEMPT
EOF
cat > "$STAGE_DIR/usr/share/doc/bharat-os/README.txt" <<EOF
Bharat-OS v2.0.0 (Indra-Linux ARM64 FHS RootFS Image)
=====================================================
Target: Samsung Galaxy A53 5G (SM-A536B/E, Exynos 1280, Knox 0x0 intact)
Shell : ls, cd, pwd, cat, head, grep, mkdir, touch, rm, write, echo, uname, id, env, free, df, img, sha256
APKs  : Audit, install (via One UI Package Installer), and launch Android APKs inside Bharat-OS Emulator v4.0
EOF
cat > "$STAGE_DIR/home/bharat/WELCOME.txt" <<EOF
Welcome to Bharat-OS v2.0.0 Linux FHS Environment!
Try running:
  os-release
  ls /etc/bharat-os
  cat /usr/share/doc/bharat-os/README.txt
  df
  id
EOF
cat > "$STAGE_DIR/data/app/README.txt" <<EOF
Imported & audited Android APKs are managed safely by Bharat-OS Emulator's APK Manager.
EOF
cat > "$STAGE_DIR/var/log/boot.log" <<EOF
[BOOT] Bharat-OS v2.0.0 Linux FHS image initialized
[SEC ] Default-deny firewall and AES-256-GCM Keystore ready
EOF

echo "[4/7] Building portable Linux FHS rootfs.tar..."
(cd "$STAGE_DIR" && tar -cf "$BUNDLE_DIR/rootfs.tar" etc home usr var data proc system)

echo "[5/7] Building real ext4 filesystem image: $(basename "$IMG_FILE") (${IMG_SIZE_MB} MB)..."
rm -f "$IMG_FILE"
truncate -s "${IMG_SIZE_MB}M" "$IMG_FILE"
/usr/sbin/mkfs.ext4 -q -F -L BHARAT_OS -d "$STAGE_DIR" "$IMG_FILE"

echo "[6/7] Signing image manifest with Ed25519 (bharat-ota)..."
mkdir -p "$OTA_KEY_DIR"
if [ ! -f "$OTA_KEY_DIR/ota_ed25519.priv" ]; then
  "$OTA_CLI" keygen -out "$OTA_KEY_DIR"
fi
cp "$OTA_KEY_DIR/ota_ed25519.pub" "$BUNDLE_DIR/ota_ed25519.pub"
cp "$IMG_FILE" "$BUNDLE_DIR/bharat-os-arm64.img"

"$OTA_CLI" sign \
  -key "$OTA_KEY_DIR/ota_ed25519.priv" \
  -payload "$IMG_FILE" \
  -version "$VERSION" \
  -code "$VERSION_CODE" \
  -device a53x \
  -channel stable \
  -url "https://github.com/khush-SecondTheCoddee/bharat-os/raw/main/releases/v4.0.0/bharat-os-arm64.img" \
  -out "$BUNDLE_DIR/manifest.json"

(cd "$BUNDLE_DIR" && sha256sum bharat-os-arm64.img rootfs.tar manifest.json ota_ed25519.pub > SHA256SUMS)

echo "[7/7] Packaging signed Linux FHS bundle ZIP: $(basename "$ZIP_FILE")..."
rm -f "$ZIP_FILE"
(cd "$BUNDLE_DIR" && zip -q -9 "$ZIP_FILE" bharat-os-arm64.img rootfs.tar manifest.json ota_ed25519.pub SHA256SUMS)
sha256sum "$IMG_FILE" > "$IMG_FILE.sha256"
sha256sum "$ZIP_FILE" > "$ZIP_FILE.sha256"

echo ""
echo "[SUCCESS] Image : $IMG_FILE ($(du -h "$IMG_FILE" | cut -f1))"
echo "[SUCCESS] Bundle: $ZIP_FILE ($(du -h "$ZIP_FILE" | cut -f1))"
