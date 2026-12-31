#!/usr/bin/env bash
set -euo pipefail

ROOT_DIR="$(pwd)"
OUT_DIR="$ROOT_DIR/desktop/runtime-bin/linux-x64"
mkdir -p "$OUT_DIR/bin" "$OUT_DIR/zapret"

echo "[1/4] Сборка mwcore-desktop (mihomo + tg-ws-proxy v1.12.0) для linux/amd64..."
(
  cd "$ROOT_DIR/core-go"
  export GOTOOLCHAIN=auto
  go get github.com/metacubex/mihomo@v1.19.36
  go mod tidy
  MIHOMO_VER=$(go list -m -f '{{.Version}}' github.com/metacubex/mihomo)
  CGO_ENABLED=0 GOOS=linux GOARCH=amd64 go build \
    -tags="with_gvisor" -trimpath \
    -ldflags="-s -w -buildid= -X github.com/metacubex/mihomo/constant.Version=$MIHOMO_VER" \
    -o "$OUT_DIR/bin/mwcore-desktop" ./cmd/mwcore-desktop
  chmod +x "$OUT_DIR/bin/mwcore-desktop"
)

echo "[2/4] Сборка ciadpi (hufrea/byedpi) для linux/amd64..."
BUILD_DIR="$(mktemp -d)"
trap 'rm -rf "$BUILD_DIR"' EXIT
git clone --depth 1 https://github.com/hufrea/byedpi.git "$BUILD_DIR/byedpi"
(
  cd "$BUILD_DIR/byedpi"
  make CC=gcc CFLAGS="-I. -std=c99 -O2"
  strip ciadpi || true
  cp -f ciadpi "$OUT_DIR/bin/ciadpi"
  chmod +x "$OUT_DIR/bin/ciadpi"
)
BYEDPI_VER=$(curl -fsSL "https://api.github.com/repos/hufrea/byedpi/releases/latest" 2>/dev/null | sed -n 's/.*"tag_name"[[:space:]]*:[[:space:]]*"\([^"]*\)".*/\1/p' | head -n 1 || true)
if [[ -z "$BYEDPI_VER" ]]; then
  BYEDPI_VER=$(git ls-remote --tags --refs --sort=-v:refname https://github.com/hufrea/byedpi.git 2>/dev/null | head -n 1 | sed 's|.*/||' || true)
fi
if [[ -z "$BYEDPI_VER" ]]; then
  BYEDPI_VER=$(git -C "$BUILD_DIR/byedpi" describe --tags --abbrev=0 2>/dev/null || echo "0.17.3")
fi

echo "[3/4] Сборка pwdtt (Ivan4537/WDTT-Plus go_client) для linux/amd64..."
git clone --depth 1 https://github.com/Ivan4537/WDTT-Plus.git "$BUILD_DIR/wdtt-plus"
PWDTT_VER=$(curl -fsSL "https://api.github.com/repos/Ivan4537/WDTT-Plus/releases/latest" 2>/dev/null | sed -n 's/.*"tag_name"[[:space:]]*:[[:space:]]*"\([^"]*\)".*/\1/p' | head -n 1 || true)
if [[ -z "$PWDTT_VER" ]]; then
  PWDTT_VER=$(git ls-remote --tags --refs --sort=-v:refname https://github.com/Ivan4537/WDTT-Plus.git 2>/dev/null | head -n 1 | sed 's|.*/||' || true)
fi
if [[ -z "$PWDTT_VER" ]]; then
  PWDTT_VER="24"
fi
(
  cd "$BUILD_DIR/wdtt-plus/go_client"
  GOTOOLCHAIN=auto CGO_ENABLED=0 GOOS=linux GOARCH=amd64 go build -buildvcs=false -trimpath \
    -ldflags="-checklinkname=0 -s -w -buildid=" \
    -o "$OUT_DIR/bin/pwdtt" .
  chmod +x "$OUT_DIR/bin/pwdtt"
)

echo "[4/4] Загрузка рекомендуемого набора стратегий Flowseal/zapret-discord-youtube v2.0.0..."
ZAPRET_VER="2.0.0"
ZAPRET_ZIP="$BUILD_DIR/zapret-${ZAPRET_VER}.zip"
ZAPRET_TMP="$BUILD_DIR/zapret-unpack"
mkdir -p "$ZAPRET_TMP"
if curl -fsSL "https://github.com/Flowseal/zapret-discord-youtube/releases/download/${ZAPRET_VER}/zapret-discord-youtube-${ZAPRET_VER}.zip" -o "$ZAPRET_ZIP"; then
  unzip -qo "$ZAPRET_ZIP" -d "$ZAPRET_TMP"
  SUBDIR=$(find "$ZAPRET_TMP" -mindepth 1 -maxdepth 1 -type d -name "zapret-discord-youtube*" | head -n 1 || true)
  if [[ -n "$SUBDIR" ]]; then
    cp -af "$SUBDIR/." "$OUT_DIR/zapret/"
  else
    cp -af "$ZAPRET_TMP/." "$OUT_DIR/zapret/"
  fi
  mkdir -p "$OUT_DIR/zapret/lists"
  [[ -s "$OUT_DIR/zapret/lists/ipset-exclude-user.txt" ]] || printf "203.0.113.113/32\n" > "$OUT_DIR/zapret/lists/ipset-exclude-user.txt"
  [[ -s "$OUT_DIR/zapret/lists/list-general-user.txt" ]] || printf "# Never leave this file empty\ndomain.example.abc\n" > "$OUT_DIR/zapret/lists/list-general-user.txt"
  [[ -s "$OUT_DIR/zapret/lists/list-exclude-user.txt" ]] || printf "domain.example.abc\n" > "$OUT_DIR/zapret/lists/list-exclude-user.txt"
else
  echo "::warning::Не удалось скачать архив zapret v${ZAPRET_VER} на этапе CI — пользователь сможет скачать его из приложения."
fi
printf "%s\n" "$ZAPRET_VER" > "$OUT_DIR/zapret/zapret.version"

echo "[4b/4] Загрузка нативного бинарника nfqws (bol-van/zapret) для linux/amd64..."
NFQWS_URL=$(curl -fsSL "https://api.github.com/repos/bol-van/zapret/releases/latest" 2>/dev/null | grep -oE 'https://github\.com/bol-van/zapret/releases/download/[^"]+\.tar\.gz' | grep -v 'openwrt' | head -n 1 || true)
if [[ -n "$NFQWS_URL" ]]; then
  NFQWS_ARC="$BUILD_DIR/bol-van-zapret.tar.gz"
  NFQWS_TMP="$BUILD_DIR/bol-van-zapret"
  mkdir -p "$NFQWS_TMP" "$OUT_DIR/zapret/bin"
  if curl -fsSL "$NFQWS_URL" -o "$NFQWS_ARC" && tar -xzf "$NFQWS_ARC" -C "$NFQWS_TMP" 2>/dev/null; then
    NFQWS_BIN=$(find "$NFQWS_TMP" -type f -path '*/binaries/linux-x86_64/nfqws' | head -n 1 || true)
    if [[ -n "$NFQWS_BIN" && -f "$NFQWS_BIN" ]]; then
      cp -f "$NFQWS_BIN" "$OUT_DIR/zapret/bin/nfqws"
      chmod +x "$OUT_DIR/zapret/bin/nfqws"
      echo "Встроен Linux nfqws: $NFQWS_BIN"
    else
      echo "::warning::В архиве bol-van/zapret не найден binaries/linux-x86_64/nfqws"
    fi
  else
    echo "::warning::Не удалось скачать или распаковать bol-van/zapret для Linux nfqws"
  fi
fi

MIHOMO_BUILT_VER=$(cd "$ROOT_DIR/core-go" && GOTOOLCHAIN=auto go list -m -f '{{.Version}}' github.com/metacubex/mihomo 2>/dev/null || echo "v1.19.36")
cat > "$OUT_DIR/bin/modules.version.json" <<EOF
{
  "mihomo": "${MIHOMO_BUILT_VER#v}",
  "tgws": "1.12.0",
  "byedpi": "${BYEDPI_VER#v}",
  "zapret": "${ZAPRET_VER#v}",
  "pwdtt": "${PWDTT_VER#v}"
}
EOF

ls -lh "$OUT_DIR/bin"
echo "Готово: desktop runtime-bin для linux-x64 собран."
