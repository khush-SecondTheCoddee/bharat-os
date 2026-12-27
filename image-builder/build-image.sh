#!/usr/bin/env bash
set -euo pipefail

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
IB_DIR="$ROOT_DIR/image-builder"
DIST_DIR="$ROOT_DIR/dist"
STAGE_DIR="$ROOT_DIR/build/image/rootfs"
BUNDLE_DIR="$ROOT_DIR/build/image/bundle"
OTA_KEY_DIR="$ROOT_DIR/scripts/.keys/ota"
OTA_CLI="$DIST_DIR/bharat-ota"

VERSION="3.0.0"
VERSION_CODE="300"
IMG_FILE="$DIST_DIR/bharat-os-arm64.img"
ZIP_FILE="$DIST_DIR/bharat-os-arm64-v${VERSION}.zip"
IMG_SIZE_MB=24

echo "[1/7] Cleaning image staging directories (pure emulator APK stays separate)..."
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

echo "[3/7] Populating Bharat-OS v${VERSION} (Indra-Immersive OTA #1)..."
cat > "$STAGE_DIR/etc/bharat-os/os-release" <<EOF
NAME="Bharat-OS"
PRETTY_NAME="Bharat-OS 3.0.0 (Indra-Immersive OTA)"
ID=bharatos
VERSION="3.0.0"
VERSION_ID="3.0.0"
VERSION_CODENAME=indra-immersive
ARCH=arm64-v8a
TARGET_DEVICE="Samsung Galaxy A53 5G (SM-A536B/E, s5e8825)"
HOME_URL="https://github.com/khush-SecondTheCoddee/bharat-os"
SECURITY_MODE=sandboxed-linux-fhs
UI_MODE=immersive-fullscreen-gestures
APK_SUPPORT="In-OS /data/app/ + HTML5 Sandbox + One UI ART"
EOF
cp "$STAGE_DIR/etc/bharat-os/os-release" "$STAGE_DIR/etc/os-release"

cat > "$STAGE_DIR/etc/bharat-os/ui-theme.json" <<EOF
{
  "immersiveFullscreen": true,
  "hideSystemStatusBar": true,
  "hideSystemNavButtons": true,
  "displayCutoutMode": "shortEdges",
  "wallpapers": ["aurora", "obsidian", "dusk", "slate"],
  "defaultWallpaper": "aurora",
  "launcherColumns": 4,
  "borderlessIcons": true,
  "floatingSearchPill": true,
  "liveBrightnessSlider": true
}
EOF

cat > "$STAGE_DIR/etc/bharat-os/policy.json" <<EOF
{
  "os": "Bharat-OS",
  "version": "3.0.0",
  "cleartextHttp": false,
  "trackerBlocking": true,
  "cookiesAllowed": false,
  "backupExtraction": false,
  "flagSecure": true,
  "defaultDenyPermissions": true,
  "rootfsJail": true,
  "apkPermissionAudit": true,
  "otaAntiRollback": true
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
cat > "$STAGE_DIR/usr/share/doc/bharat-os/CHANGELOG-v3.0.0.txt" <<EOF
Bharat-OS v3.0.0 (First Official GitHub OTA Release)
====================================================
- Realistic full-screen edge-to-edge UI (Aurora / Obsidian / Dusk / Slate wallpapers)
- System top bar & lower 3-button nav removed (immersive sticky mode + gesture pill)
- Live AMOLED brightness slider in Control Center
- Real System Monitor (RAM, UFS storage, battery temp & voltage, CPU, ext4 rootfs)
- Live search pill filtering OS apps & installed /data/app/ APKs
- Borderless squircle icon grid & frosted glass dock
- In-OS /data/app/ APK installs preserved across OTA upgrades
EOF
cat > "$STAGE_DIR/home/bharat/WELCOME.txt" <<EOF
Welcome to Bharat-OS v3.0.0 (Indra-Immersive OTA)!
Run 'cat /usr/share/doc/bharat-os/CHANGELOG-v3.0.0.txt' or 'cat /etc/bharat-os/ui-theme.json'.
EOF
cat > "$STAGE_DIR/data/app/README.txt" <<EOF
Installed APKs live inside /data/app/<package>/ and persist across OTA upgrades.
EOF
cat > "$STAGE_DIR/var/log/ota.log" <<EOF
[OTA] Bharat-OS v3.0.0 (code=300) — First Official UI & Real Functions OTA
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
  -url "https://raw.githubusercontent.com/khush-SecondTheCoddee/bharat-os/main/releases/v6.0.0/bharat-os-arm64.img" \
  -out "$BUNDLE_DIR/manifest.json"

(cd "$BUNDLE_DIR" && sha256sum bharat-os-arm64.img rootfs.tar manifest.json ota_ed25519.pub > SHA256SUMS)

echo "[7/7] Packaging signed OTA bundle ZIP: $(basename "$ZIP_FILE")..."
rm -f "$ZIP_FILE"
(cd "$BUNDLE_DIR" && zip -q -9 "$ZIP_FILE" bharat-os-arm64.img rootfs.tar manifest.json ota_ed25519.pub SHA256SUMS)
sha256sum "$IMG_FILE" > "$IMG_FILE.sha256"
sha256sum "$ZIP_FILE" > "$ZIP_FILE.sha256"

echo ""
echo "[SUCCESS] Image : $IMG_FILE ($(du -h "$IMG_FILE" | cut -f1))"
echo "[SUCCESS] Bundle: $ZIP_FILE ($(du -h "$ZIP_FILE" | cut -f1))"
