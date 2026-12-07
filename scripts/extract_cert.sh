#!/usr/bin/env bash
set -euo pipefail

if [ $# -lt 1 ]; then
  echo "用法: bash scripts/extract_cert.sh <keystore.jks>"
  exit 1
fi

JKS_PATH="$1"
TMP_DIR="$(mktemp -d)"
trap 'rm -rf "$TMP_DIR"' EXIT

echo "[1/3] JKS -> PKCS12 ..."
keytool -importkeystore   -srckeystore "$JKS_PATH"   -destkeystore "$TMP_DIR/keystore.p12"   -srcstoretype jks   -deststoretype pkcs12

echo "[2/3] PKCS12 -> PEM ..."
openssl pkcs12 -nodes -in "$TMP_DIR/keystore.p12" -out "$TMP_DIR/keystore.pem"

awk '/-----BEGIN PRIVATE KEY-----/,/-----END PRIVATE KEY-----/' "$TMP_DIR/keystore.pem" > "$TMP_DIR/private.pem"
awk '/-----BEGIN CERTIFICATE-----/,/-----END CERTIFICATE-----/' "$TMP_DIR/keystore.pem" > "$TMP_DIR/certificate.pem"

if [ ! -s "$TMP_DIR/private.pem" ] || [ ! -s "$TMP_DIR/certificate.pem" ]; then
  echo "错误：未提取到 private.pem 或 certificate.pem，请检查密码和证书格式。"
  exit 1
fi

echo "[3/3] 写入 vela-band-app/sign/{debug,release}/ ..."
SCRIPT_DIR="$(cd "$(dirname "$0")" && pwd)"
ROOT_DIR="$(dirname "$SCRIPT_DIR")"
for target in debug release; do
  mkdir -p "$ROOT_DIR/vela-band-app/sign/$target"
  cp "$TMP_DIR/private.pem" "$ROOT_DIR/vela-band-app/sign/$target/private.pem"
  cp "$TMP_DIR/certificate.pem" "$ROOT_DIR/vela-band-app/sign/$target/certificate.pem"
done

echo "完成！双端签名文件已就绪（请勿将私钥提交至公开仓库）。"
