# Bharat-OS Product Makefile for Samsung Galaxy A53 5G (a53x)
$(call inherit-product, $(SRC_TARGET_DIR)/product/core_64_bit_only.mk)
$(call inherit-product, $(SRC_TARGET_DIR)/product/full_base_telephony.mk)

PRODUCT_NAME := bharat_a53x
PRODUCT_DEVICE := a53x
PRODUCT_BRAND := BharatOS
PRODUCT_MODEL := Bharat-OS on Galaxy A53 5G
PRODUCT_MANUFACTURER := Samsung

# Zero-Bloat / De-Googled Default Surface
PRODUCT_PACKAGES += \
    BharatOSSandbox \
    BharatOSLauncher \
    BharatOSFirewall \
    BharatOSVault \
    BharatOSAuditor

# Disable telemetry, crash uploads, and legacy insecure protocols
PRODUCT_SYSTEM_DEFAULT_PROPERTIES += \
    ro.bharatos.version=1.0.0 \
    ro.bharatos.codename=Indra-Hardened \
    ro.bharatos.target_device=SM-A536B/a53x \
    ro.bharatos.hardening=strict \
    ro.adb.secure=1 \
    persist.sys.usb.config=none \
    ro.telephony.default_network=26 \
    ro.com.google.locationfeatures=0 \
    ro.debuggable=0 \
    ro.secure=1 \
    persist.traced.enable=0 \
    ro.setupwizard.mode=DISABLED

# Strict privacy-preserving default DNS-over-TLS
PRODUCT_PROPERTY_OVERRIDES += \
    ro.bharatos.default_dns=cloudflare-dns.com \
    ro.bharatos.auto_reboot_hours=72
