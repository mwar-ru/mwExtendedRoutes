#!/usr/bin/env bash
set -euo pipefail

export GOTOOLCHAIN=auto
NDK="${ANDROID_NDK_HOME:?ANDROID_NDK_HOME must point to Android NDK r26+}"
TOOLCHAIN="$NDK/toolchains/llvm/prebuilt/linux-x86_64/bin"
ROOT_DIR="$(pwd)"
OUT_DIR="$ROOT_DIR/app/src/main/jniLibs"
BUILD_DIR="$(mktemp -d)"
trap 'rm -rf "$BUILD_DIR"' EXIT

echo "[0/2] Клонирование luminescq/PWDTT (ядро wg-turn-client)..."
git clone --depth 1 https://github.com/luminescq/PWDTT.git "$BUILD_DIR/pwdtt"
PWDTT_REV="$(git -C "$BUILD_DIR/pwdtt" rev-parse --short HEAD)"
echo "Используется luminescq/PWDTT @ $PWDTT_REV"

WG_VER="$(grep -E 'golang\.zx2c4\.com/wireguard ' "$BUILD_DIR/pwdtt/go.mod" | awk '{print $2}' | head -n 1 || true)"
if [[ -z "$WG_VER" ]]; then
  WG_VER="latest"
fi

mkdir -p "$BUILD_DIR/pwdtt-cli"
cp -f "$ROOT_DIR/pwdtt-android/main.go" "$BUILD_DIR/pwdtt-cli/main.go"

GO_VER="$(grep -E '^go ' "$BUILD_DIR/pwdtt/core/go.mod" | awk '{print $2}' | head -n 1 || echo '1.26')"
cat > "$BUILD_DIR/pwdtt-cli/go.mod" <<EOF
module pwdtt-android

go $GO_VER

require wg-turn-client v0.0.0-00010101000000-000000000000

replace wg-turn-client => ../pwdtt/core
EOF

cd "$BUILD_DIR/pwdtt-cli"
go get "golang.zx2c4.com/wireguard@$WG_VER"
go mod tidy

echo "[1/2] Сборка libpwdtt.so для arm64-v8a (Android PIE)..."
mkdir -p "$OUT_DIR/arm64-v8a"
CGO_ENABLED=1 GOOS=android GOARCH=arm64 \
  CC="$TOOLCHAIN/aarch64-linux-android26-clang" \
  go build -buildmode=pie -trimpath -ldflags="-checklinkname=0 -s -w -buildid=" \
  -o "$OUT_DIR/arm64-v8a/libpwdtt.so" .
chmod +x "$OUT_DIR/arm64-v8a/libpwdtt.so"

echo "[2/2] Сборка libpwdtt.so для x86_64 (Android PIE)..."
mkdir -p "$OUT_DIR/x86_64"
CGO_ENABLED=1 GOOS=android GOARCH=amd64 \
  CC="$TOOLCHAIN/x86_64-linux-android26-clang" \
  go build -buildmode=pie -trimpath -ldflags="-checklinkname=0 -s -w -buildid=" \
  -o "$OUT_DIR/x86_64/libpwdtt.so" .
chmod +x "$OUT_DIR/x86_64/libpwdtt.so"

ls -lh "$OUT_DIR/arm64-v8a/libpwdtt.so" "$OUT_DIR/x86_64/libpwdtt.so"
file "$OUT_DIR/arm64-v8a/libpwdtt.so" "$OUT_DIR/x86_64/libpwdtt.so"
echo "Готово: libpwdtt.so собран для arm64-v8a и x86_64."
