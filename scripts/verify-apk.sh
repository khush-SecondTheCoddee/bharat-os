#!/usr/bin/env bash
set -euo pipefail

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
APK="${1:-$ROOT_DIR/dist/BharatOS-Sandbox-v1.0-arm64-a53.apk}"
SDK_ROOT="${ANDROID_HOME:-/opt/android-sdk}"
BUILD_TOOLS="$SDK_ROOT/build-tools/35.0.0"

echo "=== 1. APK Signature Verification (apksigner) ==="
"$BUILD_TOOLS/apksigner" verify --verbose --print-certs "$APK"

echo ""
echo "=== 2. Manifest Permissions Audit ==="
"$BUILD_TOOLS/aapt2" dump permissions "$APK"

echo ""
echo "=== 3. Badging & SDK Targets ==="
"$BUILD_TOOLS/aapt2" dump badging "$APK" | head -n 20

echo ""
echo "=== 4. SHA-256 Integrity Check ==="
(cd "$(dirname "$APK")" && sha256sum -c "$(basename "$APK").sha256")
