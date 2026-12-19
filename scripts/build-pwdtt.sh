#!/usr/bin/env bash
set -euo pipefail

export GOTOOLCHAIN=auto
NDK="${ANDROID_NDK_HOME:?ANDROID_NDK_HOME must point to Android NDK r26+}"
TOOLCHAIN="$NDK/toolchains/llvm/prebuilt/linux-x86_64/bin"
ROOT_DIR="$(pwd)"
OUT_DIR="$ROOT_DIR/app/src/main/jniLibs"
BUILD_DIR="$(mktemp -d)"
trap 'rm -rf "$BUILD_DIR"' EXIT

echo "[0/2] Клонирование Ivan4537/WDTT-Plus (TARVIS go_client)..."
git clone --depth 1 https://github.com/Ivan4537/WDTT-Plus.git "$BUILD_DIR/wdtt-plus"
WDTT_REV="$(git -C "$BUILD_DIR/wdtt-plus" rev-parse --short HEAD)"
echo "Используется Ivan4537/WDTT-Plus @ $WDTT_REV"

cd "$BUILD_DIR/wdtt-plus/go_client"

echo "[1/2] Сборка libpwdtt.so (WDTT-Plus go_client) для arm64-v8a (Android PIE, 16KB page size)..."
mkdir -p "$OUT_DIR/arm64-v8a"
CGO_ENABLED=1 GOOS=android GOARCH=arm64 \
  CC="$TOOLCHAIN/aarch64-linux-android29-clang" \
  go build -buildvcs=false -buildmode=pie -trimpath \
  -ldflags="-s -w -checklinkname=0 -linkmode=external -extldflags=-Wl,-z,max-page-size=16384 -buildid=" \
  -o "$OUT_DIR/arm64-v8a/libpwdtt.so" .
chmod +x "$OUT_DIR/arm64-v8a/libpwdtt.so"

echo "[2/2] Сборка libpwdtt.so (WDTT-Plus go_client) для x86_64 (Android PIE, 16KB page size)..."
mkdir -p "$OUT_DIR/x86_64"
CGO_ENABLED=1 GOOS=android GOARCH=amd64 \
  CC="$TOOLCHAIN/x86_64-linux-android29-clang" \
  go build -buildvcs=false -buildmode=pie -trimpath \
  -ldflags="-s -w -checklinkname=0 -linkmode=external -extldflags=-Wl,-z,max-page-size=16384 -buildid=" \
  -o "$OUT_DIR/x86_64/libpwdtt.so" .
chmod +x "$OUT_DIR/x86_64/libpwdtt.so"

ls -lh "$OUT_DIR/arm64-v8a/libpwdtt.so" "$OUT_DIR/x86_64/libpwdtt.so"
file "$OUT_DIR/arm64-v8a/libpwdtt.so" "$OUT_DIR/x86_64/libpwdtt.so"
echo "Готово: libpwdtt.so (Ivan4537/WDTT-Plus) собран для arm64-v8a и x86_64."
