#!/usr/bin/env bash
set -euo pipefail

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
DIST_DIR="$ROOT_DIR/dist"

KERNEL="$DIST_DIR/bharat-os-real-Image-arm64"
INITRD="$DIST_DIR/bharat-os-real-initramfs.cpio.gz"
DISK="$DIST_DIR/bharat-os-real-disk.img"

exec qemu-system-aarch64 \
  -machine virt \
  -cpu cortex-a55 \
  -smp 2 \
  -m 512M \
  -nographic \
  -no-reboot \
  -kernel "$KERNEL" \
  -initrd "$INITRD" \
  -drive "file=$DISK,format=raw,if=virtio,id=hd0" \
  -netdev "user,id=net0" \
  -device "virtio-net-device,netdev=net0" \
  -append "console=ttyAMA0 rdinit=/init quiet loglevel=4"
