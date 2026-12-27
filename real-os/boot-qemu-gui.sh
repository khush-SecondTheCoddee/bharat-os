#!/usr/bin/env bash
set -euo pipefail

# Launches Bharat-OS Real ARM64 Linux with:
#   - Shared main-OS internet via QEMU SLIRP NAT (virtio-net + DHCP)
#   - Live Serial Console TCP socket on 127.0.0.1:4444
#   - Live QMP JSON control socket on 127.0.0.1:4445
#   - Live VNC RFB 3.8 framebuffer on 127.0.0.1:5900 (virtio-gpu-pci)
# Connect using BharatOS-RealVM-v1.0-arm64-a53.apk!

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
DIST_DIR="${BHARAT_IMG_DIR:-$ROOT_DIR/dist}"

KERNEL="$DIST_DIR/bharat-os-real-Image-arm64"
INITRD="$DIST_DIR/bharat-os-real-initramfs.cpio.gz"
DISK="$DIST_DIR/bharat-os-real-disk.img"
RAM_MB="${BHARAT_RAM_MB:-1024}"
CPUS="${BHARAT_CPUS:-2}"
VNC_DISP="${BHARAT_VNC_DISPLAY:-0}"

for f in "$KERNEL" "$INITRD" "$DISK"; do
  if [ ! -f "$f" ]; then
    echo "ERROR: Missing $f — run ./real-os/build-real-os.sh or ./real-os/setup-termux.sh first." >&2
    exit 1
  fi
done

echo "[Bharat-OS VM] Starting ARM64 Linux 7.3.11 + Native Desktop GUI (RAM=${RAM_MB}M, CPUs=${CPUS})..."
echo "  VNC GUI : 127.0.0.1:$((5900 + VNC_DISP)) (1280x800 /dev/fb0)"
echo "  Web GUI : http://127.0.0.1:8080"
echo "  Serial  : 127.0.0.1:4444"
echo "  QMP     : 127.0.0.1:4445"
echo "  Network : QEMU SLIRP NAT (shared internet from main OS)"

exec qemu-system-aarch64 \
  -machine virt \
  -cpu cortex-a55 \
  -smp "$CPUS" \
  -m "$RAM_MB" \
  -device virtio-gpu-pci \
  -device qemu-xhci \
  -device usb-tablet \
  -device usb-kbd \
  -display "vnc=127.0.0.1:${VNC_DISP}" \
  -serial "tcp:127.0.0.1:4444,server,nowait" \
  -qmp "tcp:127.0.0.1:4445,server,nowait" \
  -no-reboot \
  -kernel "$KERNEL" \
  -initrd "$INITRD" \
  -drive "file=$DISK,format=raw,if=virtio,id=hd0" \
  -netdev "user,id=net0,hostfwd=tcp:127.0.0.1:8080-:8080" \
  -device "virtio-net-device,netdev=net0" \
  -append "console=tty0 console=ttyAMA0 rdinit=/init quiet loglevel=4"
