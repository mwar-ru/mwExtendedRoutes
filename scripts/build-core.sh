#!/usr/bin/env bash
set -euo pipefail

NDK="${ANDROID_NDK_HOME:?ANDROID_NDK_HOME must point to Android NDK r26+}"
TOOLCHAIN="$NDK/toolchains/llvm/prebuilt/linux-x86_64/bin"
OUT_DIR="../app/src/main/jniLibs"

cd core-go
rm -f jni_bridge.h

export GOTOOLCHAIN=auto
echo "[0/2] Установка MetaCubeX/mihomo v1.19.36 (поддержка AmneziaWG 2.0)..."
go get github.com/metacubex/mihomo@v1.19.36
go mod tidy
MIHOMO_VER=$(go list -m -f '{{.Version}}' github.com/metacubex/mihomo)
echo "Используется MetaCubeX/mihomo: $MIHOMO_VER (Go: $(go version))"
LDFLAGS="-checklinkname=0 -s -w -buildid= -X github.com/metacubex/mihomo/constant.Version=$MIHOMO_VER"

echo "[1/2] Сборка libmwcore.so для arm64-v8a (with_gvisor,cmfa — Non-Root Android)..."
mkdir -p "$OUT_DIR/arm64-v8a"
CGO_ENABLED=1 GOOS=android GOARCH=arm64 \
  CC="$TOOLCHAIN/aarch64-linux-android26-clang" \
  go build -tags="with_gvisor,cmfa" -buildmode=c-shared -trimpath \
  -ldflags="$LDFLAGS" \
  -o "$OUT_DIR/arm64-v8a/libmwcore.so" .
rm -f "$OUT_DIR/arm64-v8a/libmwcore.h"

echo "[2/2] Сборка libmwcore.so для x86_64 (with_gvisor,cmfa — Non-Root Android)..."
mkdir -p "$OUT_DIR/x86_64"
CGO_ENABLED=1 GOOS=android GOARCH=amd64 \
  CC="$TOOLCHAIN/x86_64-linux-android26-clang" \
  go build -tags="with_gvisor,cmfa" -buildmode=c-shared -trimpath \
  -ldflags="$LDFLAGS" \
  -o "$OUT_DIR/x86_64/libmwcore.so" .
rm -f "$OUT_DIR/x86_64/libmwcore.h"

ls -lh "$OUT_DIR/arm64-v8a/libmwcore.so" "$OUT_DIR/x86_64/libmwcore.so"
echo "Готово: libmwcore.so собран для arm64-v8a и x86_64."
