#!/usr/bin/env bash
set -euo pipefail

# Bharat-OS 1.0 Production ROM Build Pipeline (runs on dedicated AOSP build host)
# Recommended Host: Ubuntu 22.04/24.04 x86_64, 16+ cores, >= 64 GB RAM, >= 400 GB NVMe SSD.
#
# Usage:
#   ./build-production-rom.sh <aosp_dir> <keys_dir> <target_device> <version> <version_code>

AOSP_DIR="${1:-$HOME/bharat-aosp}"
KEYS_DIR="${2:-$HOME/bharat-release-keys}"
DEVICE="${3:-a53x}"
VERSION="${4:-1.0.0}"
VERSION_CODE="${5:-100}"

MIN_RAM_GB=48
MIN_DISK_GB=300

AVAIL_RAM_GB=$(awk '/MemTotal/ {print int($2/1024/1024)}' /proc/meminfo)
AVAIL_DISK_GB=$(df -BG "$PWD" | awk 'NR==2 {gsub("G","",$4); print $4}')

echo "[Preflight] Host RAM: ${AVAIL_RAM_GB} GB | Free Disk: ${AVAIL_DISK_GB} GB"
if [ "$AVAIL_RAM_GB" -lt "$MIN_RAM_GB" ] || [ "$AVAIL_DISK_GB" -lt "$MIN_DISK_GB" ]; then
  echo "ERROR: Full production AOSP build requires >= ${MIN_RAM_GB}GB RAM and >= ${MIN_DISK_GB}GB free disk." >&2
  echo "       Provision a dedicated build host (e.g., AWS c7i.8xlarge / Hetzner AX102 / local workstation)." >&2
  exit 1
fi

for req in "$KEYS_DIR/android/releasekey.pk8" "$KEYS_DIR/avb/avb_rsa4096.pem" "$KEYS_DIR/ota/ota_ed25519.priv"; do
  if [ ! -f "$req" ]; then
    echo "ERROR: Missing required signing key: $req" >&2
    exit 1
  fi
done

echo "[1/5] Preparing AOSP environment for bharat_${DEVICE}-user..."
cd "$AOSP_DIR"
export USE_CCACHE=1
export CCACHE_EXEC=/usr/bin/ccache
export TARGET_BUILD_VARIANT=user
# shellcheck disable=SC1091
source build/envsetup.sh
lunch "bharat_${DEVICE}-user"

echo "[2/5] Building signed target-files package..."
m target-files-package otatools

echo "[3/5] Signing APKs and AVB 2.0 images with production keys..."
out/host/linux-x86/bin/sign_target_files_apks \
  -o -d "$KEYS_DIR/android" \
  --avb_vbmeta_key "$KEYS_DIR/avb/avb_rsa4096.pem" \
  --avb_vbmeta_algorithm SHA256_RSA4096 \
  "out/target/product/${DEVICE}/obj/PACKAGING/target_files_intermediates/"*-target_files-*.zip \
  "out/release/bharat-${VERSION}-${DEVICE}-signed-target_files.zip"

echo "[4/5] Generating A/B OTA update package & factory fastboot zip..."
out/host/linux-x86/bin/ota_from_target_files \
  -k "$KEYS_DIR/android/releasekey" \
  "out/release/bharat-${VERSION}-${DEVICE}-signed-target_files.zip" \
  "out/release/bharat-${VERSION}-${DEVICE}-ota.zip"

echo "[5/5] Generating Ed25519-signed Bharat-OS OTA manifest & SHA-256..."
bharat-ota sign \
  -key "$KEYS_DIR/ota/ota_ed25519.priv" \
  -payload "out/release/bharat-${VERSION}-${DEVICE}-ota.zip" \
  -version "$VERSION" \
  -code "$VERSION_CODE" \
  -device "$DEVICE" \
  -channel stable \
  -url "https://ota.bharatos.org/${DEVICE}/bharat-${VERSION}-${DEVICE}-ota.zip" \
  -out "out/release/ota-manifest-${DEVICE}.json"

sha256sum "out/release/bharat-${VERSION}-${DEVICE}-ota.zip" > "out/release/bharat-${VERSION}-${DEVICE}-ota.zip.sha256"
echo "[COMPLETE] Production release ready in $AOSP_DIR/out/release/"
