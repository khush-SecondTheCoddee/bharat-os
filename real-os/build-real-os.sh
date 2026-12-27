#!/usr/bin/env bash
set -euo pipefail

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
REAL_DIR="$ROOT_DIR/real-os"
CACHE_DIR="$ROOT_DIR/build/real-os-cache"
INITRAMFS_DIR="$ROOT_DIR/build/real-os/initramfs"
DISK_STAGE="$ROOT_DIR/build/real-os/disk"
DIST_DIR="$ROOT_DIR/dist"

ALPINE_BRANCH="v3.25"
ALPINE_VER="3.25.1"
KERNEL_APK="linux-virt-7.3.11-r0.apk"
ROOTFS_TAR="alpine-minirootfs-${ALPINE_VER}-aarch64.tar.gz"
ROOTFS_URL="https://dl-cdn.alpinelinux.org/alpine/${ALPINE_BRANCH}/releases/aarch64/${ROOTFS_TAR}"
KERNEL_URL="https://dl-cdn.alpinelinux.org/alpine/${ALPINE_BRANCH}/main/aarch64/${KERNEL_APK}"

mkdir -p "$CACHE_DIR" "$DIST_DIR"
rm -rf "$ROOT_DIR/build/real-os"
mkdir -p "$INITRAMFS_DIR" "$DISK_STAGE"

echo "[1/6] Downloading real Alpine ${ALPINE_VER} aarch64 minirootfs + ${KERNEL_APK}..."
if [ ! -f "$CACHE_DIR/$ROOTFS_TAR" ]; then
  curl -fL --retry 3 -o "$CACHE_DIR/$ROOTFS_TAR" "$ROOTFS_URL"
fi
if [ ! -f "$CACHE_DIR/$KERNEL_APK" ]; then
  curl -fL --retry 3 -o "$CACHE_DIR/$KERNEL_APK" "$KERNEL_URL"
fi

echo "[2/6] Extracting real ARM64 Linux kernel (vmlinuz-virt)..."
mkdir -p "$ROOT_DIR/build/real-os/kernel-apk"
# Alpine .apk files are concatenated gzipped tar archives
tar -xzf "$CACHE_DIR/$KERNEL_APK" -C "$ROOT_DIR/build/real-os/kernel-apk" --warning=no-unknown-keyword 2>/dev/null || \
  tar -xzf "$CACHE_DIR/$KERNEL_APK" -C "$ROOT_DIR/build/real-os/kernel-apk"
KERNEL_SRC="$ROOT_DIR/build/real-os/kernel-apk/boot/vmlinuz-virt"
if [ ! -f "$KERNEL_SRC" ]; then
  echo "ERROR: vmlinuz-virt not found inside $KERNEL_APK" >&2
  ls -la "$ROOT_DIR/build/real-os/kernel-apk/boot" >&2 || true
  exit 1
fi
cp "$KERNEL_SRC" "$DIST_DIR/bharat-os-real-vmlinuz-arm64"
echo "      Kernel file type: $(file "$DIST_DIR/bharat-os-real-vmlinuz-arm64")"

# If kernel is gzipped (vmlinuz), also keep an uncompressed Image for QEMU -kernel compatibility
if file "$DIST_DIR/bharat-os-real-vmlinuz-arm64" | grep -qi "gzip"; then
  zcat "$DIST_DIR/bharat-os-real-vmlinuz-arm64" > "$DIST_DIR/bharat-os-real-Image-arm64"
  echo "      Decompressed ARM64 Image: $(du -h "$DIST_DIR/bharat-os-real-Image-arm64" | cut -f1)"
else
  cp "$DIST_DIR/bharat-os-real-vmlinuz-arm64" "$DIST_DIR/bharat-os-real-Image-arm64"
fi

echo "[3/6] Extracting real Alpine aarch64 userspace (musl + busybox + apk-tools)..."
tar -xzf "$CACHE_DIR/$ROOTFS_TAR" -C "$INITRAMFS_DIR"

echo "[4/6] Cross-compiling real Bharat-OS PID 1 init + static ARM64 ELF tools..."
(
  cd "$REAL_DIR/src/bharatos-pid1"
  CGO_ENABLED=0 GOOS=linux GOARCH=arm64 go build -trimpath -ldflags="-s -w" -o "$INITRAMFS_DIR/sbin/bharatos-init" .
)
(
  cd "$REAL_DIR/src/bharat-gui"
  CGO_ENABLED=0 GOOS=linux GOARCH=arm64 go build -trimpath -ldflags="-s -w" -o "$INITRAMFS_DIR/sbin/bharat-gui" .
)
ln -sf /sbin/bharatos-init "$INITRAMFS_DIR/init"
chmod 0755 "$INITRAMFS_DIR/sbin/bharatos-init" "$INITRAMFS_DIR/sbin/bharat-gui"

(
  cd "$ROOT_DIR/image-builder"
  for bin in bharatsh bharat-audit bharat-crypto; do
    CGO_ENABLED=0 GOOS=linux GOARCH=arm64 go build -trimpath -ldflags="-s -w" -o "$INITRAMFS_DIR/usr/local/bin/$bin" "./cmd/$bin"
  done
)
chmod 0755 "$INITRAMFS_DIR/sbin/bharatos-init" "$INITRAMFS_DIR/usr/local/bin/"*

# Branding & hardened OS metadata (preserving real Alpine musl/apk files)
mkdir -p "$INITRAMFS_DIR"/{etc/bharat-os,mnt/bharat,proc,sys,dev,run,tmp}
cat > "$INITRAMFS_DIR/etc/os-release" <<EOF
NAME="Bharat-OS"
PRETTY_NAME="Bharat-OS 1.0 Real ARM64 Linux (Hardened)"
ID=bharatos
ID_LIKE=alpine
VERSION="1.0.0"
VERSION_ID="1.0.0"
VERSION_CODENAME=indra-real
ARCH=aarch64
HOME_URL="https://github.com/khush-SecondTheCoddee/bharat-os"
KERNEL_BASE="Linux-virt (ARM64)"
EOF
cp "$INITRAMFS_DIR/etc/os-release" "$INITRAMFS_DIR/etc/bharat-os/os-release"
cp "$ROOT_DIR/os-blueprint/device/samsung/a53x/device_profile.json" "$INITRAMFS_DIR/etc/bharat-os/a53x-profile.json"
echo "bharat-os" > "$INITRAMFS_DIR/etc/hostname"
cat > "$INITRAMFS_DIR/etc/bharat-os/policy.json" <<EOF
{
  "os": "Bharat-OS",
  "mode": "real-linux-arm64",
  "cleartextHttp": false,
  "trackerBlocking": true,
  "kptrRestrict": 2,
  "dmesgRestrict": 1,
  "tcpSyncookies": 1
}
EOF
cat > "$INITRAMFS_DIR/etc/motd" <<EOF
Welcome to Bharat-OS 1.0 (Real ARM64 Linux Kernel + PID 1 + Alpine musl/BusyBox)!
Try: uname -a | bharat-audit | bharat-crypto encrypt-test | cat /etc/os-release | ls /mnt/bharat
EOF

# Include minimal virtio/ext4 kernel modules inside initramfs if kernel built them modular
MOD_SRC="$ROOT_DIR/build/real-os/kernel-apk/lib/modules"
if [ -d "$MOD_SRC" ]; then
  mkdir -p "$INITRAMFS_DIR/lib/modules"
  cp -a "$MOD_SRC/." "$INITRAMFS_DIR/lib/modules/"
fi

# Create convenience symlink into /bin for bharat tools
ln -sf /usr/local/bin/bharatsh "$INITRAMFS_DIR/bin/bharatsh"
ln -sf /usr/local/bin/bharat-audit "$INITRAMFS_DIR/bin/bharat-audit"
ln -sf /usr/local/bin/bharat-crypto "$INITRAMFS_DIR/bin/bharat-crypto"

echo "[5/6] Packing real Linux initramfs (cpio -H newc | gzip)..."
(cd "$INITRAMFS_DIR" && find . -print0 | cpio --null -o -H newc --quiet | gzip -9 > "$DIST_DIR/bharat-os-real-initramfs.cpio.gz")

echo "[6/6] Creating persistent 32 MB ext4 disk image (bharat-os-real-disk.img)..."
mkdir -p "$DISK_STAGE"/{etc/bharat-os,home/bharat,var/log,data/app}
cp "$INITRAMFS_DIR/etc/os-release" "$DISK_STAGE/etc/bharat-os/os-release"
cp "$INITRAMFS_DIR/etc/bharat-os/policy.json" "$DISK_STAGE/etc/bharat-os/policy.json"
echo "Persistent ext4 disk mounted on /dev/vda -> /mnt/bharat" > "$DISK_STAGE/home/bharat/WELCOME.txt"
rm -f "$DIST_DIR/bharat-os-real-disk.img"
truncate -s 32M "$DIST_DIR/bharat-os-real-disk.img"
/usr/sbin/mkfs.ext4 -q -F -L BHARAT_OS -d "$DISK_STAGE" "$DIST_DIR/bharat-os-real-disk.img"
/usr/sbin/e2fsck -fn "$DIST_DIR/bharat-os-real-disk.img"

echo ""
echo "[SUCCESS] Real ARM64 Kernel   : $DIST_DIR/bharat-os-real-Image-arm64 ($(du -h "$DIST_DIR/bharat-os-real-Image-arm64" | cut -f1))"
echo "[SUCCESS] Real Initramfs      : $DIST_DIR/bharat-os-real-initramfs.cpio.gz ($(du -h "$DIST_DIR/bharat-os-real-initramfs.cpio.gz" | cut -f1))"
echo "[SUCCESS] Real ext4 Disk Img  : $DIST_DIR/bharat-os-real-disk.img ($(du -h "$DIST_DIR/bharat-os-real-disk.img" | cut -f1))"
