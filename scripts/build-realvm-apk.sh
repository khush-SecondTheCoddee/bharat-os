#!/usr/bin/env bash
set -euo pipefail

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
APP_DIR="$ROOT_DIR/android-realvm"
BUILD_DIR="$ROOT_DIR/build/realvm-apk"
DIST_DIR="$ROOT_DIR/dist"
KEYSTORE_DIR="$ROOT_DIR/scripts/.keys"
KEYSTORE="$KEYSTORE_DIR/bharatos-release.jks"
KEY_ALIAS="bharatos"
KEY_PASS="bharatos-sandbox-key"

SDK_ROOT="${ANDROID_HOME:-/opt/android-sdk}"
BUILD_TOOLS="$SDK_ROOT/build-tools/35.0.0"
ANDROID_JAR="$SDK_ROOT/platforms/android-35/android.jar"

OUT_APK="$DIST_DIR/BharatOS-RealVM-v2.0-arm64-a53.apk"

echo "[Bharat-OS RealVM] Cleaning build workspace..."
rm -rf "$BUILD_DIR"
mkdir -p "$BUILD_DIR/gen" "$BUILD_DIR/obj" "$BUILD_DIR/dex" "$BUILD_DIR/compiled_res" "$DIST_DIR" "$KEYSTORE_DIR"

echo "[1/6] Compiling resources with aapt2..."
"$BUILD_TOOLS/aapt2" compile --dir "$APP_DIR/res" -o "$BUILD_DIR/compiled_res/res.zip"

echo "[2/6] Linking resources & generating R.java..."
"$BUILD_TOOLS/aapt2" link \
    -o "$BUILD_DIR/unsigned-unaligned.apk" \
    -I "$ANDROID_JAR" \
    --manifest "$APP_DIR/AndroidManifest.xml" \
    --java "$BUILD_DIR/gen" \
    --auto-add-overlay \
    "$BUILD_DIR/compiled_res/res.zip"

echo "[3/6] Compiling Java sources (target bytecode 11)..."
mapfile -t JAVA_FILES < <(find "$APP_DIR/src" "$BUILD_DIR/gen" -name "*.java" | sort)
javac \
    --release 11 \
    -Xlint:-deprecation \
    -classpath "$ANDROID_JAR" \
    -d "$BUILD_DIR/obj" \
    "${JAVA_FILES[@]}"

echo "[4/6] Converting bytecode to classes.dex with d8..."
mapfile -t CLASS_FILES < <(find "$BUILD_DIR/obj" -name "*.class" | sort)
"$BUILD_TOOLS/d8" \
    --lib "$ANDROID_JAR" \
    --min-api 26 \
    --output "$BUILD_DIR/dex" \
    "${CLASS_FILES[@]}"

echo "[5/6] Packaging classes.dex & zipalign..."
(cd "$BUILD_DIR/dex" && zip -q -u "$BUILD_DIR/unsigned-unaligned.apk" classes.dex)
"$BUILD_TOOLS/zipalign" -f -p 4 "$BUILD_DIR/unsigned-unaligned.apk" "$BUILD_DIR/unsigned-aligned.apk"

if [ ! -f "$KEYSTORE" ]; then
    echo "[Keygen] Generating RSA-4096 signing keystore..."
    keytool -genkeypair -noprompt \
        -keystore "$KEYSTORE" \
        -storetype JKS \
        -alias "$KEY_ALIAS" \
        -keyalg RSA -keysize 4096 -validity 9125 \
        -storepass "$KEY_PASS" -keypass "$KEY_PASS" \
        -dname "CN=Bharat-OS Project, OU=Security Engineering, O=Bharat-OS, C=IN" >/dev/null
fi

echo "[6/6] Signing APK (v1 + v2 + v3 schemes)..."
"$BUILD_TOOLS/apksigner" sign \
    --ks "$KEYSTORE" \
    --ks-key-alias "$KEY_ALIAS" \
    --ks-pass "pass:$KEY_PASS" \
    --key-pass "pass:$KEY_PASS" \
    --v1-signing-enabled false \
    --v2-signing-enabled true \
    --v3-signing-enabled true \
    --out "$OUT_APK" \
    "$BUILD_DIR/unsigned-aligned.apk"

SHA256="$(sha256sum "$OUT_APK" | awk '{print $1}')"
echo "$SHA256  $(basename "$OUT_APK")" > "$OUT_APK.sha256"
SIZE_BYTES="$(stat -c%s "$OUT_APK")"

cat > "$DIST_DIR/realvm-build-info.json" <<EOF
{
  "artifact": "$(basename "$OUT_APK")",
  "package": "org.bharatos.realvm",
  "versionName": "2.0.0",
  "versionCode": 2,
  "mode": "real-qemu-gui-plus-builtin-code-server",
  "containsBundledOS": false,
  "containsEmbeddedQemuBinary": false,
  "containsBuiltinCodeServer": true,
  "executionEngine": "Built-in LocalCodeServer (127.0.0.1:8088) for apps/code + external qemu-system-aarch64 (Termux/PC) for full ARM64 Linux 7.3.11",
  "features": [
    "Full-screen immersive sticky GUI with 3 live modes: Studio (:8088), Linux Web (:8080), VNC 1280x800 (:5900)",
    "Built-in pure-Java HTTP/1.1 LocalCodeServer (127.0.0.1:8088) with editable workspace & live request log",
    "In-app Code tab: create/edit/save HTML/CSS/JS/sh files, Preview Live in WebView, Run in Linux bridge",
    "Real VNC RFB 3.8 client for Bharat-OS 2.0 native /dev/fb0 desktop (/sbin/bharat-gui)",
    "Real bidirectional Serial TCP console (ttyAMA0 :4444) + QMP JSON control (:4445)",
    "Shared host internet via QEMU SLIRP NAT + hostfwd :8080 for Linux Web Desktop",
    "GitHub HTTPS downloader & SHA-256 verifier for bharat-os-real-* images"
  ],
  "minSdk": 26,
  "targetSdk": 35,
  "targetDevice": "Samsung Galaxy A53 5G (SM-A536B/E, Exynos 1280, arm64-v8a)",
  "sizeBytes": $SIZE_BYTES,
  "sha256": "$SHA256",
  "signingSchemes": ["v2", "v3"]
}
EOF

echo ""
echo "[SUCCESS] Built RealVM APK: $OUT_APK ($SIZE_BYTES bytes)"
echo "[SHA-256] $SHA256"
