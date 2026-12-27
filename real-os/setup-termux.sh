#!/data/data/com.termux/files/usr/bin/bash
set -euo pipefail

# One-shot setup script for Termux on Samsung Galaxy A53 5G (no root, Knox 0x0 safe).
# Installs real qemu-system-aarch64, fetches Bharat-OS real Linux 7.3.11 images from GitHub,
# verifies SHA256SUMS, and boots with VNC (5900), Serial (4444), QMP (4445), & shared internet!

INSTALL_DIR="$HOME/bharat-os-vm"
BASE_URL="https://raw.githubusercontent.com/khush-SecondTheCoddee/bharat-os/main/releases/real-linux-v1.0"

echo "[1/4] Installing qemu-system-aarch64-headless and curl in Termux..."
pkg update -y
pkg install -y qemu-system-aarch64-headless curl coreutils

echo "[2/4] Downloading Bharat-OS Real ARM64 Linux kernel, initramfs & ext4 disk..."
mkdir -p "$INSTALL_DIR"
cd "$INSTALL_DIR"
for f in bharat-os-real-Image-arm64 bharat-os-real-initramfs.cpio.gz bharat-os-real-disk.img SHA256SUMS; do
  echo "  -> $f"
  curl -fL --retry 3 -o "$f" "$BASE_URL/$f"
done

echo "[3/4] Verifying SHA-256 integrity..."
sha256sum -c SHA256SUMS

echo "[4/4] Launching Bharat-OS 2.0 Real Linux + Desktop GUI + Web (:8080)..."
exec qemu-system-aarch64 \
  -machine virt \
  -cpu cortex-a55 \
  -smp 2 \
  -m 1024M \
  -device virtio-gpu-pci \
  -device qemu-xhci \
  -device usb-tablet \
  -device usb-kbd \
  -display vnc=127.0.0.1:0 \
  -serial tcp:127.0.0.1:4444,server,nowait \
  -qmp tcp:127.0.0.1:4445,server,nowait \
  -no-reboot \
  -kernel "$INSTALL_DIR/bharat-os-real-Image-arm64" \
  -initrd "$INSTALL_DIR/bharat-os-real-initramfs.cpio.gz" \
  -drive "file=$INSTALL_DIR/bharat-os-real-disk.img,format=raw,if=virtio,id=hd0" \
  -netdev user,id=net0,hostfwd=tcp:127.0.0.1:8080-:8080 \
  -device virtio-net-device,netdev=net0 \
  -append "console=tty0 console=ttyAMA0 rdinit=/init quiet loglevel=4"
