#!/usr/bin/env bash
set -euo pipefail

# Post-build Release Security Gate for Bharat-OS
# Validates that no test-keys or debuggable flags leaked into a production build.

BUILD_PROP="${1:-}"
OTA_ZIP="${2:-}"
OTA_MANIFEST="${3:-}"
OTA_PUBKEY="${4:-}"
MIN_CODE="${5:-1}"

if [ -n "$BUILD_PROP" ]; then
  echo "[Gate 1] Auditing build.prop security flags..."
  for bad in "ro.debuggable=1" "ro.secure=0" "ro.build.tags=test-keys" "ro.build.type=eng" "ro.build.type=userdebug"; do
    if grep -q "^${bad}$" "$BUILD_PROP"; then
      echo "FAIL: Forbidden production property found: $bad" >&2
      exit 1
    fi
  done
  echo "PASS: build.prop hardened (user / release-keys / non-debuggable)"
fi

if [ -n "$OTA_ZIP" ] && [ -n "$OTA_MANIFEST" ] && [ -n "$OTA_PUBKEY" ]; then
  echo "[Gate 2] Verifying Ed25519 OTA manifest and payload SHA-256..."
  bharat-ota verify \
    -pub "$OTA_PUBKEY" \
    -manifest "$OTA_MANIFEST" \
    -payload "$OTA_ZIP" \
    -min-code "$MIN_CODE"
fi
echo "[Release Gate] All provided checks passed."
