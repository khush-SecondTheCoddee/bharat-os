#!/usr/bin/env bash
set -euo pipefail

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
APP_DIR="$ROOT_DIR/android-sandbox"
BUILD_DIR="$ROOT_DIR/build/apk"
DIST_DIR="$ROOT_DIR/dist"
KEYSTORE_DIR="$ROOT_DIR/scripts/.keys"
KEYSTORE="$KEYSTORE_DIR/bharatos-release.jks"
KEY_ALIAS="bharatos"
KEY_PASS="bharatos-sandbox-key"

SDK_ROOT="${ANDROID_HOME:-/opt/android-sdk}"
BUILD_TOOLS="$SDK_ROOT/build-tools/35.0.0"
ANDROID_JAR="$SDK_ROOT/platforms/android-35/android.jar"

OUT_APK="$DIST_DIR/BharatOS-ImageRunner-v2.0-arm64-a53.apk"

echo "[Bharat-OS] Cleaning build workspace..."
rm -rf "$BUILD_DIR"
mkdir -p "$BUILD_DIR/gen" "$BUILD_DIR/obj" "$BUILD_DIR/dex" "$BUILD_DIR/compiled_res" "$BUILD_DIR/pkg" "$DIST_DIR" "$KEYSTORE_DIR"

echo "[1/6] Compiling resources with aapt2..."
"$BUILD_TOOLS/aapt2" compile --dir "$APP_DIR/res" -o "$BUILD_DIR/compiled_res/res.zip"

echo "[2/6] Linking resources, assets & generating R.java..."
EXTRA_ARGS=()
if [ -d "$APP_DIR/assets" ]; then
    EXTRA_ARGS+=(-A "$APP_DIR/assets")
fi
"$BUILD_TOOLS/aapt2" link \
    -o "$BUILD_DIR/unsigned-unaligned.apk" \
    -I "$ANDROID_JAR" \
    --manifest "$APP_DIR/AndroidManifest.xml" \
    --java "$BUILD_DIR/gen" \
    --auto-add-overlay \
    "${EXTRA_ARGS[@]}" \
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

echo "[5/6] Packaging classes.dex + ARM64 native OS binaries & running zipalign..."
cp "$BUILD_DIR/dex/classes.dex" "$BUILD_DIR/pkg/classes.dex"
if [ -d "$APP_DIR/jniLibs" ]; then
    mkdir -p "$BUILD_DIR/pkg/lib"
    cp -a "$APP_DIR/jniLibs/." "$BUILD_DIR/pkg/lib/"
fi
(cd "$BUILD_DIR/pkg" && zip -q -r -u "$BUILD_DIR/unsigned-unaligned.apk" classes.dex lib)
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
    --v1-signing-enabled true \
    --v2-signing-enabled true \
    --v3-signing-enabled true \
    --out "$OUT_APK" \
    "$BUILD_DIR/unsigned-aligned.apk"

SHA256="$(sha256sum "$OUT_APK" | awk '{print $1}')"
echo "$SHA256  $(basename "$OUT_APK")" > "$OUT_APK.sha256"
SIZE_BYTES="$(stat -c%s "$OUT_APK")"

cat > "$DIST_DIR/build-info.json" <<EOF
{
  "artifact": "$(basename "$OUT_APK")",
  "package": "org.bharatos.sandbox",
  "versionName": "2.0.0",
  "versionCode": 2,
  "minSdk": 26,
  "targetSdk": 35,
  "targetDevice": "Samsung Galaxy A53 5G (SM-A536B/E, Exynos 1280, arm64-v8a)",
  "bundledImage": "bharat-os-arm64-v1.0.0.zip",
  "bundledArm64Binaries": [
    "lib/arm64-v8a/libbharatos_init.so",
    "lib/arm64-v8a/libbharatsh.so",
    "lib/arm64-v8a/libbharat_audit.so",
    "lib/arm64-v8a/libbharat_crypto.so"
  ],
  "sizeBytes": $SIZE_BYTES,
  "sha256": "$SHA256",
  "signingSchemes": ["v1", "v2", "v3"]
}
EOF

echo ""
echo "[SUCCESS] Built: $OUT_APK ($SIZE_BYTES bytes)"
echo "[SHA-256] $SHA256"
