#!/usr/bin/env bash
set -euo pipefail

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
IB_DIR="$ROOT_DIR/image-builder"
DIST_DIR="$ROOT_DIR/dist"
STAGE_DIR="$ROOT_DIR/build/image/rootfs"
BUNDLE_DIR="$ROOT_DIR/build/image/bundle"
JNILIBS_DIR="$ROOT_DIR/android-sandbox/jniLibs/arm64-v8a"
ASSETS_DIR="$ROOT_DIR/android-sandbox/assets"
OTA_KEY_DIR="$ROOT_DIR/scripts/.keys/ota"
OTA_CLI="$DIST_DIR/bharat-ota"

VERSION="1.0.0"
VERSION_CODE="100"
IMG_FILE="$DIST_DIR/bharat-os-arm64.img"
ZIP_FILE="$DIST_DIR/bharat-os-arm64-v${VERSION}.zip"
IMG_SIZE_MB=24

echo "[1/7] Cleaning image staging directories..."
rm -rf "$ROOT_DIR/build/image" "$JNILIBS_DIR" "$ASSETS_DIR"
mkdir -p "$STAGE_DIR"/{sbin,bin,etc/bharat-os,home/bharat,usr/share/bharat-os,var/log,tmp,proc,sys,dev}
mkdir -p "$BUNDLE_DIR" "$JNILIBS_DIR" "$ASSETS_DIR" "$DIST_DIR"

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

# Package ARM64 binaries into Android jniLibs (lib*.so) so Android 10-15 allows execve via nativeLibraryDir
cp "$ROOT_DIR/build/image/bharatos-init" "$JNILIBS_DIR/libbharatos_init.so"
cp "$ROOT_DIR/build/image/bharatsh" "$JNILIBS_DIR/libbharatsh.so"
cp "$ROOT_DIR/build/image/bharat-audit" "$JNILIBS_DIR/libbharat_audit.so"
cp "$ROOT_DIR/build/image/bharat-crypto" "$JNILIBS_DIR/libbharat_crypto.so"
chmod 0755 "$JNILIBS_DIR/"*.so

echo "[3/7] Populating /etc/bharat-os metadata & hardened defaults..."
cat > "$STAGE_DIR/etc/bharat-os/os-release" <<EOF
NAME="Bharat-OS"
PRETTY_NAME="Bharat-OS 1.0.0 (Indra-Hardened ARM64)"
ID=bharatos
VERSION="1.0.0"
VERSION_ID="1.0.0"
VERSION_CODENAME=indra-hardened
ARCH=arm64-v8a
TARGET_DEVICE="Samsung Galaxy A53 5G (SM-A536B/E, s5e8825)"
HOME_URL="https://bharatos.org"
SECURITY_MODE=sandboxed-micro-os
EOF

cat > "$STAGE_DIR/etc/bharat-os/policy.json" <<EOF
{
  "cleartextHttp": false,
  "trackerBlocking": true,
  "cookiesAllowed": false,
  "backupExtraction": false,
  "flagSecure": true,
  "defaultDenyPermissions": true,
  "rootfsJail": true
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
bharat:x:1000:1000:Bharat Sandbox User:/home/bharat:/bin/bharatsh
EOF
cat > "$STAGE_DIR/etc/group" <<EOF
bharat:x:1000:
EOF
cat > "$STAGE_DIR/etc/hosts" <<EOF
127.0.0.1 localhost bharat-os
::1       localhost bharat-os
EOF
cat > "$STAGE_DIR/usr/share/bharat-os/README.txt" <<EOF
Bharat-OS 1.0.0 ARM64 Micro-OS RootFS Image
Built for Samsung Galaxy A53 5G (Exynos 1280, arm64-v8a, Knox 0x0 intact).
Binaries: /sbin/bharatos-init, /bin/bharatsh, /bin/bharat-audit, /bin/bharat-crypto
EOF
cat > "$STAGE_DIR/home/bharat/WELCOME.txt" <<EOF
Welcome to the live Bharat-OS ARM64 rootfs environment!
EOF

echo "[4/7] Building portable rootfs.tar (configs + metadata for Android userspace extract)..."
(cd "$STAGE_DIR" && tar -cf "$BUNDLE_DIR/rootfs.tar" etc home usr var)
cp "$BUNDLE_DIR/rootfs.tar" "$ASSETS_DIR/rootfs.tar"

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
cp "$OTA_KEY_DIR/ota_ed25519.pub" "$ASSETS_DIR/ota_ed25519.pub"
cp "$IMG_FILE" "$BUNDLE_DIR/bharat-os-arm64.img"

"$OTA_CLI" sign \
  -key "$OTA_KEY_DIR/ota_ed25519.priv" \
  -payload "$IMG_FILE" \
  -version "$VERSION" \
  -code "$VERSION_CODE" \
  -device a53x \
  -channel stable \
  -url "https://ota.bharatos.org/a53x/bharat-os-arm64.img" \
  -out "$BUNDLE_DIR/manifest.json"
cp "$BUNDLE_DIR/manifest.json" "$ASSETS_DIR/manifest.json"

(cd "$BUNDLE_DIR" && sha256sum bharat-os-arm64.img rootfs.tar manifest.json ota_ed25519.pub > SHA256SUMS)

echo "[7/7] Packaging signed bundle ZIP: $(basename "$ZIP_FILE")..."
rm -f "$ZIP_FILE"
(cd "$BUNDLE_DIR" && zip -q -9 "$ZIP_FILE" bharat-os-arm64.img rootfs.tar manifest.json ota_ed25519.pub SHA256SUMS)
sha256sum "$IMG_FILE" > "$IMG_FILE.sha256"
sha256sum "$ZIP_FILE" > "$ZIP_FILE.sha256"

# Store a tiny ext4 header snapshot summary in assets so app can display bundled img metadata immediately
python3 - <<PY
import json, os, struct, hashlib
img = "$IMG_FILE"
with open(img, "rb") as f:
    f.seek(1024)
    sb = f.read(256)
magic = struct.unpack_from("<H", sb, 0x38)[0]
inodes = struct.unpack_from("<I", sb, 0x00)[0]
blocks = struct.unpack_from("<I", sb, 0x04)[0]
log_bs = struct.unpack_from("<I", sb, 0x18)[0]
label = sb[0x78:0x88].split(b"\x00", 1)[0].decode("utf-8", "replace")
with open(img, "rb") as f:
    sha = hashlib.sha256(f.read()).hexdigest()
meta = {
    "imageName": os.path.basename(img),
    "bundleName": os.path.basename("$ZIP_FILE"),
    "fsType": "ext4" if magic == 0xEF53 else "unknown",
    "magicHex": f"0x{magic:04X}",
    "label": label,
    "blockSize": 1024 << log_bs,
    "blocks": blocks,
    "inodes": inodes,
    "sizeBytes": os.path.getsize(img),
    "sha256": sha,
    "arch": "arm64-v8a",
    "version": "$VERSION",
    "versionCode": int("$VERSION_CODE")
}
with open("$ASSETS_DIR/bundled-image-meta.json", "w") as out:
    json.dump(meta, out, indent=2)
print("Embedded image metadata:", json.dumps(meta))
PY

echo ""
echo "[SUCCESS] Image : $IMG_FILE ($(du -h "$IMG_FILE" | cut -f1))"
echo "[SUCCESS] Bundle: $ZIP_FILE ($(du -h "$ZIP_FILE" | cut -f1))"
