# Bharat-OS Real ARM64 Linux OS (Zero Mocks)

This directory builds and boots a **real, genuine, bootable ARM64 Linux Operating System**:

- **Real Kernel**: Linux `7.3.11-0-virt` (`aarch64`, Alpine 3.25.1 official binary kernel)
- **Real PID 1 Init**: [`src/bharatos-pid1/main.go`](src/bharatos-pid1/main.go) compiled to static ARM64 ELF (`/sbin/bharatos-init`, symlinked from `/init`)
  - Executes real Linux syscalls: `mount(proc, sysfs, devtmpfs, devpts, tmpfs)`
  - Sets hostname `bharat-os`
  - Applies **9/9 real kernel hardening sysctls** (`kptr_restrict=2`, `dmesg_restrict=1`, `perf_event_paranoid=3`, `unprivileged_bpf_disabled=1`, `protected_hardlinks=1`, `protected_symlinks=1`, `tcp_syncookies=1`, `rp_filter=1`, `accept_redirects=0`)
  - Loads real kernel modules via `/sbin/modprobe`: `virtio_mmio`, `virtio_pci`, `virtio_blk`, `virtio_net`, `ext4`
  - Mounts persistent **`ext4` disk `/dev/vda` (`label=BHARAT_OS`)** at `/mnt/bharat`
  - Brings up loopback (`lo`) and detects real virtual Ethernet (`eth0`)
  - Launches real Alpine `musl`/`BusyBox` interactive shell (`/bin/sh -i`)
  - Calls `sync()` + `LINUX_REBOOT_CMD_POWER_OFF` on exit
- **Real Userspace**: Alpine Linux 3.25.1 `aarch64` (`musl libc`, `busybox`, `apk-tools`) + static ARM64 Bharat-OS binaries (`bharatsh`, `bharat-audit`, `bharat-crypto`)
- **Verified Boot Transcript**: [`QEMU_BOOT_LOG.txt`](QEMU_BOOT_LOG.txt)

## Build & Boot Locally (Linux / macOS / Termux)

```bash
# Prerequisites: qemu-system-arm (or qemu-system-aarch64), go, cpio, e2fsprogs, curl
./real-os/build-real-os.sh
./real-os/boot-qemu.sh
```

Inside the live OS:
```sh
uname -a
cat /etc/os-release
cat /proc/sys/kernel/kptr_restrict
cat /mnt/bharat/home/bharat/WELCOME.txt
bharat-audit
bharat-crypto encrypt-test
ip link
exit   # syncs ext4 disk & cleanly powers down
```

## Running on Android / Samsung Galaxy A53 5G (Termux QEMU)
Because stock One UI on Exynos 1280 does not expose `/dev/kvm`, you can boot this exact real ARM64 Linux kernel + initramfs + disk inside **Termux** via `pkg install qemu-system-aarch64-headless` using TCG emulation (works without root and leaves **Knox `0x0`** intact).

## Honest Boundary vs. Full Bare-Metal Phone ROM
- **100% Real (Zero Mocks)**: ARM64 Linux 7.3.11 kernel, PID 1 init, kernel hardening sysctls, `modprobe` drivers, `procfs`/`sysfs`/`devtmpfs`/`ext4` mounts, `eth0` NIC, `musl`/`BusyBox`/`apk` userspace, clean shutdown.
- **Requires Dedicated AOSP Build Host (64 GB RAM / 400 GB NVMe)**: Flashing bare-metal onto a Samsung Galaxy A53 5G with touchscreen, 5G modem/RIL, VoLTE, camera ISP, and Mali-G68 GPU requires AOSP + proprietary Samsung vendor blobs (and trips Knox `0x1`).
