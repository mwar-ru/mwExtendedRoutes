#!/usr/bin/env bash
set -euo pipefail

NDK="${ANDROID_NDK_HOME:?ANDROID_NDK_HOME must point to Android NDK r26+}"
TOOLCHAIN="$NDK/toolchains/llvm/prebuilt/linux-x86_64/bin"
ROOT_DIR="$(pwd)"
OUT_DIR="$ROOT_DIR/app/src/main/jniLibs"
BUILD_DIR="$(mktemp -d)"
trap 'rm -rf "$BUILD_DIR"' EXIT

echo "[0/2] Клонирование hufrea/byedpi (ciadpi)..."
git clone --depth 1 https://github.com/hufrea/byedpi.git "$BUILD_DIR/byedpi"
cd "$BUILD_DIR/byedpi"
BYEDPI_REV="$(git rev-parse --short HEAD)"
echo "Используется hufrea/byedpi @ $BYEDPI_REV"

build_abi() {
  local abi="$1"
  local cc="$2"
  echo "Сборка libciadpi.so для $abi..."
  make clean >/dev/null 2>&1 || true
  make CC="$cc" \
    CFLAGS="-I. -std=c99 -Wall -Wno-unused -O2 -fPIE -DANDROID" \
    LDFLAGS="-pie"
  "$TOOLCHAIN/llvm-strip" ciadpi
  mkdir -p "$OUT_DIR/$abi"
  cp -f ciadpi "$OUT_DIR/$abi/libciadpi.so"
  chmod +x "$OUT_DIR/$abi/libciadpi.so"
}

echo "[1/2] arm64-v8a..."
build_abi "arm64-v8a" "$TOOLCHAIN/aarch64-linux-android26-clang"

echo "[2/2] x86_64..."
build_abi "x86_64" "$TOOLCHAIN/x86_64-linux-android26-clang"

ls -lh "$OUT_DIR/arm64-v8a/libciadpi.so" "$OUT_DIR/x86_64/libciadpi.so"
file "$OUT_DIR/arm64-v8a/libciadpi.so" "$OUT_DIR/x86_64/libciadpi.so"
echo "Готово: libciadpi.so собран для arm64-v8a и x86_64."
