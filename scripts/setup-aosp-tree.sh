#!/usr/bin/env bash
set -euo pipefail

# Reference script to bootstrap a bare-metal Bharat-OS AOSP build tree
# targeting Samsung Galaxy A53 5G (a53x / Exynos 1280 s5e8825).
#
# Requirements on build workstation:
#   - 64 GB RAM recommended, >= 350 GB free NVMe SSD
#   - Ubuntu 22.04/24.04 x86_64, repo, git, python3, clang
#
# WARNING: Flashing bare-metal images onto SM-A536B/E requires unlocking the
# bootloader, which permanently trips Samsung Knox e-fuse (0x1).

AOSP_DIR="${1:-$HOME/bharat-aosp}"
SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
BLUEPRINT_DIR="$(cd "$SCRIPT_DIR/../os-blueprint" && pwd)"

echo "[Bharat-OS] Target directory: $AOSP_DIR"
echo "[Bharat-OS] Blueprint overlay: $BLUEPRINT_DIR"
echo ""
echo "Steps executed when run on a full AOSP build host:"
echo "  1. mkdir -p '$AOSP_DIR' && cd '$AOSP_DIR'"
echo "  2. repo init -u https://android.googlesource.com/platform/manifest -b android-15.0.0_r1 --depth=1"
echo "  3. repo sync -c -j\$(nproc) --no-tags --no-clone-bundle"
echo "  4. Copy $BLUEPRINT_DIR/device/samsung/a53x -> device/samsung/a53x"
echo "  5. Copy $BLUEPRINT_DIR/kernel/bharat_hardening.config -> kernel/samsung/s5e8825/"
echo "  6. Copy $BLUEPRINT_DIR/init/init.bharat.rc -> system/core/rootdir/"
echo "  7. Add proprietary vendor blobs extracted from matching SM-A536B firmware"
echo "  8. source build/envsetup.sh && lunch bharat_a53x-user && m"
echo ""
echo "Dry-run complete (no 300GB AOSP download started automatically)."
