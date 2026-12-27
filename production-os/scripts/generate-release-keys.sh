#!/usr/bin/env bash
set -euo pipefail

# Bharat-OS Production Release Key Ceremony Script
# Generates dedicated offline signing keys for:
#   - Android platform/releasekey/shared/media/networkstack (RSA-4096)
#   - Android Verified Boot (AVB 2.0) vbmeta signing (RSA-4096)
#   - Bharat-OS OTA Manifest signing (Ed25519 via bharat-ota)
#
# PRODUCTION WARNING:
#   Store generated private keys on an air-gapped machine / hardware HSM (YubiHSM,
#   Cloud KMS, or offline encrypted LUKS volume). NEVER commit keys to Git!

OUT_DIR="${1:-./bharat-release-keys}"
SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
OTA_DIR="$(cd "$SCRIPT_DIR/../ota" && pwd)"

if [ -d "$OUT_DIR" ] && [ "$(ls -A "$OUT_DIR" 2>/dev/null || true)" ]; then
  echo "ERROR: '$OUT_DIR' is not empty. Refusing to overwrite existing production keys." >&2
  exit 1
fi

umask 077
mkdir -p "$OUT_DIR/android" "$OUT_DIR/avb" "$OUT_DIR/ota"

SUBJECT="/C=IN/ST=India/O=Bharat-OS Project/OU=Release Security"
for name in releasekey platform shared media networkstack sdk_sandbox bluetooth; do
  echo "[Keygen] Generating Android $name RSA-4096 key..."
  openssl genrsa -out "$OUT_DIR/android/${name}.pem" 4096 2>/dev/null
  openssl req -new -x509 -sha256 \
    -key "$OUT_DIR/android/${name}.pem" \
    -out "$OUT_DIR/android/${name}.x509.pem" \
    -days 9125 \
    -subj "${SUBJECT}/CN=Bharat-OS ${name}" 2>/dev/null
  openssl pkcs8 -topk8 -inform PEM -outform DER -nocrypt \
    -in "$OUT_DIR/android/${name}.pem" \
    -out "$OUT_DIR/android/${name}.pk8"
done

echo "[Keygen] Generating AVB 2.0 RSA-4096 signing key..."
openssl genrsa -out "$OUT_DIR/avb/avb_rsa4096.pem" 4096 2>/dev/null
openssl rsa -in "$OUT_DIR/avb/avb_rsa4096.pem" -pubout \
  -out "$OUT_DIR/avb/avb_rsa4096.pub.pem" 2>/dev/null

if command -v go >/dev/null 2>&1; then
  echo "[Keygen] Generating Ed25519 OTA signing key..."
  (cd "$OTA_DIR" && go run . keygen -out "$OUT_DIR/ota")
else
  echo "[WARN] Go not installed; skipped Ed25519 OTA keygen."
fi

echo ""
echo "[DONE] Production keys generated under: $OUT_DIR"
echo "       Move private keys to offline HSM/LUKS storage before releasing!"
