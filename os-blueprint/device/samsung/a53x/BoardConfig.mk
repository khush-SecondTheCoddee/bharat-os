# Bharat-OS BoardConfig for Samsung Galaxy A53 5G (a53x / Exynos 1280 s5e8825)
# Bare-metal blueprint — NOTE: Unlocking bootloader permanently trips Samsung Knox (0x1).

TARGET_ARCH := arm64
TARGET_ARCH_VARIANT := armv8-2a
TARGET_CPU_ABI := arm64-v8a
TARGET_CPU_ABI2 :=
TARGET_CPU_VARIANT := generic
TARGET_CPU_VARIANT_RUNTIME := cortex-a78

TARGET_2ND_ARCH := arm
TARGET_2ND_ARCH_VARIANT := armv8-a
TARGET_2ND_CPU_ABI := armeabi-v7a
TARGET_2ND_CPU_ABI2 := armeabi
TARGET_2ND_CPU_VARIANT := generic
TARGET_2ND_CPU_VARIANT_RUNTIME := cortex-a55

TARGET_BOARD_PLATFORM := s5e8825
TARGET_BOOTLOADER_BOARD_NAME := s5e8825
TARGET_SOC := exynos1280
TARGET_SCREEN_WIDTH := 1080
TARGET_SCREEN_HEIGHT := 2400
TARGET_SCREEN_DENSITY := 405

# Verified Boot (AVB 2.0) — Custom signing keys MUST replace test keys before release
BOARD_AVB_ENABLE := true
BOARD_AVB_MAKE_VBMETA_IMAGE_ARGS += --flags 0
BOARD_AVB_RECOVERY_KEY_PATH := external/bharat-os/keys/avb_rsa4096.pem
BOARD_AVB_RECOVERY_ALGORITHM := SHA256_RSA4096

# Hardened Kernel Configuration
TARGET_KERNEL_ARCH := arm64
TARGET_KERNEL_CONFIG := s5e8825_defconfig bharat_hardening.config
BOARD_KERNEL_CMDLINE += slab_nomerge init_on_alloc=1 init_on_free=1 page_alloc.shuffle=1
BOARD_KERNEL_CMDLINE += pti=on randomize_kstack_offset=on vsyscall=none debugfs=off
BOARD_KERNEL_CMDLINE += lockdown=confidentiality oops=panic panic_on_warn=0

# Strict SELinux Enforcement
BOARD_SEPOLICY_DIRS += device/samsung/a53x/sepolicy
SELINUX_IGNORE_NEVERALLOWS := false
BOARD_KERNEL_CMDLINE += androidboot.selinux=enforcing

# Memory & Binder Hardening
MALLOC_SVELTE := false
ENABLE_HARDENED_MALLOC := true
BOARD_USES_METADATA_PARTITION := true
BOARD_USERDATAIMAGE_FILE_SYSTEM_TYPE := f2fs
BOARD_FILE_BASED_ENCRYPTION := true
