# mwExtendedRoutes

Кроссплатформенный маршрутизатор для **Android (Non-Root)**, **Windows x64** и **Linux x64**:
- **Единое ядро маршрутизации**: `MetaCubeX/mihomo` latest (`libmwcore.so` на Android и `mwcore-desktop` на Windows/Linux, включая AmneziaWG 2.0), 100% совместимость с `config.yaml`, режимы **Rules / Только прил. / Global / Direct**, переключатель DNS **`fake-ip` / `redir-host`** в 1 клик, живое переключение узлов в `proxy-groups`, замер пинга, модульный экспорт/импорт YAML по **3 частям**, **точечный патч прокси** по профилям и отключаемый обход локальной сети (LAN / SMB)
- **Desktop-версия (Windows x64 & Linux x64)**: Compose Multiplatform + нативные системные шрифты ОС (**Segoe UI / Cascadia Mono** на Windows, **Inter / Ubuntu / Noto** на Linux) + мультиразмерные Mitchell-Netravali иконки (`16..256 px`) + компактная десктопная и адаптивная мобильная вертикальная вёрстка (`< 760 dp`, мин. `360×540`), режим Системного прокси и TUN (`wintun.dll` / `utun`), автозапуск с системой с правами администратора без UAC (`RunLevel Highest`, старт в трей), список процессов ОС и совместимость профилей через **JSON v1**
- **Zapret (только Desktop)** на базе `Flowseal/zapret-discord-youtube` (встроенная рекомендуемая версия **v2.0.0**): автопоиск `./zapret`, раскрытие `%LUA%` / `%BIN%` / `%LISTS%` / `%YoutubeWSOptions%` / `%YoutubeWSProfile%`, автовосстановление списков и Lua-скриптов, запрос прав администратора (UAC) на ходу, автообновление, настраиваемый список из 16+ сайтов и авто-тест всех стратегий с замером скорости Топ-3 / 5 / 10 / Все и отменой на ходу
- **TG-WS-Proxy (Android + Windows + Linux)** на базе `Flowseal/tg-ws-proxy` (встроенная Go-реализация **v1.12.0** с прогретым WSS-пулом ~70 мс): автономный запуск в 1 тумблер и кнопка «📲 Подключить в Telegram» (`tg://socks`) без необходимости прописывать в `config.yaml` или запускать основной VPN
- **Встроенный ByeDPI (`libciadpi.so` / `ciadpi`) и PWDTT (`libpwdtt.so` / `pwdtt`)**: полный паритет Android и Desktop — 65+ пресетов (`romanvht/ByeByeDPI`), синхронизация с GitHub, избранные/недавние/пользовательские пресеты, 4-поточный параллельный тестер стратегий/SNI/скорости, анти-петля TUN и конструктор цепочек прокси `dialer-proxy` с нумерацией шагов
- **Мониторинг в реальном времени (вкладка Log)** и **гибкая система тем**: адаптивная топология «Прокси → Активные адреса / Приложения», учёт трафика, акцентные темы с ползунками влияния **0–100%** для кнопок и фонов, профили по устройствам/сетям, подписки, Geo-базы и автообновление из GitHub Releases

---

## Быстрое разворачивание самой новой версии (Windows & Linux)

Команды ниже автоматически находят самый свежий релиз на GitHub (`releases/latest`), **запрашивают путь установки**, при скачивании в реальном времени отображают **прогресс (`%`, `МБ`) и скорость загрузки (`МБ/с`)**, распаковывают дистрибутив, **открывают папку с установленной программой** и **запускают приложение**.

### Windows x64 (PowerShell)

Скопируйте и вставьте команду в **PowerShell**:

```powershell
$ErrorActionPreference = 'Stop'
[Net.ServicePointManager]::SecurityProtocol = [Net.SecurityProtocolType]::Tls12
$DefDir = Join-Path $env:LOCALAPPDATA 'mwExtendedRoutes'
$InDir = Read-Host "Введите путь установки mwExtendedRoutes (Enter = $DefDir)"
$InstallDir = if ([string]::IsNullOrWhiteSpace($InDir)) { $DefDir } else { $InDir.Trim('"').Trim() }
New-Item -ItemType Directory -Force -Path $InstallDir | Out-Null

Write-Host "Поиск самой новой версии mwar-ru/mwExtendedRoutes на GitHub..." -ForegroundColor Cyan
$Rel = Invoke-RestMethod -Uri 'https://api.github.com/repos/mwar-ru/mwExtendedRoutes/releases/latest' -Headers @{ 'User-Agent' = 'mwExtendedRoutes-Installer' }
$Asset = $Rel.assets | Where-Object { $_.name -match 'windows.*\.zip$' } | Select-Object -First 1
if (-not $Asset) { throw "Не найден Windows ZIP-архив в релизе $($Rel.tag_name)" }

$TmpZip = Join-Path $env:TEMP $Asset.name
Write-Host "Скачивание $($Asset.name) ($($Rel.tag_name))..." -ForegroundColor Cyan
$Req = [System.Net.HttpWebRequest]::Create($Asset.browser_download_url)
$Req.UserAgent = 'mwExtendedRoutes-Installer'
$Resp = $Req.GetResponse()
$TotalBytes = $Resp.ContentLength
$InStream = $Resp.GetResponseStream()
$OutStream = [System.IO.File]::Create($TmpZip)
$Buffer = New-Object byte[] 65536
$ReadBytes = 0L
$Sw = [System.Diagnostics.Stopwatch]::StartNew()
$LastTick = 0L
try {
    while (($n = $InStream.Read($Buffer, 0, $Buffer.Length)) -gt 0) {
        $OutStream.Write($Buffer, 0, $n)
        $ReadBytes += $n
        if ($Sw.ElapsedMilliseconds - $LastTick -ge 120 -or $ReadBytes -eq $TotalBytes) {
            $LastTick = $Sw.ElapsedMilliseconds
            $Sec = [Math]::Max($Sw.Elapsed.TotalSeconds, 0.05)
            $SpeedMb = ($ReadBytes / 1MB) / $Sec
            $Pct = if ($TotalBytes -gt 0) { [Math]::Min(100.0, ($ReadBytes * 100.0 / $TotalBytes)) } else { 0.0 }
            $Status = "{0:N1}% ({1:N2} / {2:N2} МБ) · {3:N2} МБ/с" -f $Pct, ($ReadBytes / 1MB), ([Math]::Max($TotalBytes, 0L) / 1MB), $SpeedMb
            Write-Progress -Activity "Загрузка $($Asset.name)" -Status $Status -PercentComplete ([int]$Pct)
            Write-Host ("`r  -> " + $Status + "      ") -NoNewline
        }
    }
    Write-Host ""
} finally {
    $OutStream.Close(); $InStream.Close(); $Resp.Close(); $Sw.Stop()
    Write-Progress -Activity "Загрузка $($Asset.name)" -Completed
}

Write-Host "Распаковка в $InstallDir..." -ForegroundColor Cyan
$BackupZapret = Join-Path $env:TEMP ("mw_zapret_bak_" + [guid]::NewGuid().ToString("N"))
$ExistingZapret = Get-ChildItem -Path $InstallDir -Directory -Filter "zapret" -Recurse -ErrorAction SilentlyContinue | Select-Object -First 1
if ($ExistingZapret -and (Get-ChildItem -Path $ExistingZapret.FullName -ErrorAction SilentlyContinue | Select-Object -First 1)) {
    Copy-Item -Path $ExistingZapret.FullName -Destination $BackupZapret -Recurse -Force
}
Expand-Archive -Path $TmpZip -DestinationPath $InstallDir -Force
Remove-Item -Force $TmpZip -ErrorAction SilentlyContinue

$Exe = Get-ChildItem -Path $InstallDir -Filter 'mwExtendedRoutes.exe' -Recurse | Select-Object -First 1
$AppDir = if ($Exe) { $Exe.DirectoryName } else { $InstallDir }
if (Test-Path $BackupZapret) {
    $TargetZapret = Join-Path $AppDir "zapret"
    $OldVerTxt = if (Test-Path (Join-Path $BackupZapret "zapret.version")) { (Get-Content (Join-Path $BackupZapret "zapret.version") -Raw).Trim().TrimStart('v','V') } else { "" }
    $NewVerTxt = if (Test-Path (Join-Path $TargetZapret "zapret.version")) { (Get-Content (Join-Path $TargetZapret "zapret.version") -Raw).Trim().TrimStart('v','V') } else { "" }
    $OldVerObj = $null; $NewVerObj = $null
    $ShouldUpdateZapret = ([version]::TryParse($NewVerTxt, [ref]$NewVerObj) -and [version]::TryParse($OldVerTxt, [ref]$OldVerObj) -and ($NewVerObj -gt $OldVerObj))
    if ($ShouldUpdateZapret) {
        Get-ChildItem -Path (Join-Path $BackupZapret "lists") -Filter "*-user.txt" -File -ErrorAction SilentlyContinue | ForEach-Object {
            Copy-Item -Path $_.FullName -Destination (Join-Path $TargetZapret "lists\$($_.Name)") -Force -ErrorAction SilentlyContinue
        }
    } else {
        Remove-Item -Path $TargetZapret -Recurse -Force -ErrorAction SilentlyContinue
        Copy-Item -Path $BackupZapret -Destination $TargetZapret -Recurse -Force
    }
    Remove-Item -Path $BackupZapret -Recurse -Force -ErrorAction SilentlyContinue
}
Write-Host "Готово! Открываем папку дистрибутива и запускаем mwExtendedRoutes $($Rel.tag_name)..." -ForegroundColor Green
Start-Process explorer.exe -ArgumentList $AppDir
if ($Exe) { Start-Process -FilePath $Exe.FullName -WorkingDirectory $AppDir }
```

### Linux x64 (Bash)

Скопируйте и вставьте команду в терминал **Bash**:

```bash
bash -c '
set -euo pipefail
DEFAULT_DIR="$HOME/mwExtendedRoutes"
read -r -p "Введите путь установки mwExtendedRoutes [Enter = $DEFAULT_DIR]: " INPUT_DIR </dev/tty || true
INSTALL_DIR="${INPUT_DIR:-$DEFAULT_DIR}"
INSTALL_DIR="${INSTALL_DIR/#\~/$HOME}"
mkdir -p "$INSTALL_DIR"

echo "Поиск самой новой версии mwar-ru/mwExtendedRoutes на GitHub..."
REL_JSON="$(curl -fsSL -H "User-Agent: mwExtendedRoutes-Installer" "https://api.github.com/repos/mwar-ru/mwExtendedRoutes/releases/latest")"
TAG_NAME="$(printf "%s" "$REL_JSON" | grep -m1 -oE "\"tag_name\":\\s*\"[^\"]+\"" | cut -d"\"" -f4)"
ASSET_URL="$(printf "%s" "$REL_JSON" | grep -oE "\"browser_download_url\":\\s*\"[^\"]+linux-x64[^\"]+\\.tar\\.gz\"" | head -n1 | cut -d"\"" -f4)"
if [[ -z "$ASSET_URL" ]]; then
  echo "Ошибка: не найден Linux tar.gz архив в релизе ${TAG_NAME:-latest}" >&2
  exit 1
fi

TMP_ARC="$(mktemp --suffix=.tar.gz)"
trap "rm -f \"$TMP_ARC\"" EXIT
echo "Скачивание $(basename "$ASSET_URL") ($TAG_NAME)..."
if command -v python3 >/dev/null 2>&1; then
  python3 - "$ASSET_URL" "$TMP_ARC" << "PYEOF"
import sys, time, urllib.request
url, dest = sys.argv[1], sys.argv[2]
req = urllib.request.Request(url, headers={"User-Agent": "mwExtendedRoutes-Installer"})
with urllib.request.urlopen(req) as resp, open(dest, "wb") as out:
    total = int(resp.headers.get("Content-Length") or 0)
    done = 0
    t0 = time.time()
    last = 0.0
    while True:
        chunk = resp.read(65536)
        if not chunk:
            break
        out.write(chunk)
        done += len(chunk)
        now = time.time()
        if now - last >= 0.1 or done == total:
            last = now
            dt = max(now - t0, 0.05)
            speed = (done / 1048576.0) / dt
            pct = (done * 100.0 / total) if total > 0 else 0.0
            bar_w = 24
            filled = int(bar_w * pct / 100.0) if total > 0 else 0
            bar = "#" * filled + "-" * (bar_w - filled)
            sys.stdout.write(f"\r  [{bar}] {pct:5.1f}% ({done/1048576.0:.2f} / {total/1048576.0:.2f} МБ) · {speed:.2f} МБ/с   ")
            sys.stdout.flush()
    print()
PYEOF
else
  curl -fL --progress-bar -o "$TMP_ARC" "$ASSET_URL"
fi

echo "Распаковка в $INSTALL_DIR..."
BAK_ZAPRET=""
if [[ -d "$INSTALL_DIR/zapret" && -n "$(ls -A "$INSTALL_DIR/zapret" 2>/dev/null)" ]]; then
  BAK_ZAPRET="$(mktemp -d)"
  cp -af "$INSTALL_DIR/zapret/." "$BAK_ZAPRET/"
fi
tar -xzf "$TMP_ARC" -C "$INSTALL_DIR" --strip-components=1 2>/dev/null || tar -xzf "$TMP_ARC" -C "$INSTALL_DIR"
if [[ -n "$BAK_ZAPRET" && -d "$BAK_ZAPRET" ]]; then
  OLD_ZVER="$(cat "$BAK_ZAPRET/zapret.version" 2>/dev/null | tr -d 'vV[:space:]' || true)"
  NEW_ZVER="$(cat "$INSTALL_DIR/zapret/zapret.version" 2>/dev/null | tr -d 'vV[:space:]' || true)"
  if [[ -n "$OLD_ZVER" && -n "$NEW_ZVER" && "$OLD_ZVER" != "$NEW_ZVER" && "$(printf '%s\n%s\n' "$OLD_ZVER" "$NEW_ZVER" | sort -V | tail -n1)" == "$NEW_ZVER" ]]; then
    cp -af "$BAK_ZAPRET/lists/"*-user.txt "$INSTALL_DIR/zapret/lists/" 2>/dev/null || true
  else
    rm -rf "$INSTALL_DIR/zapret"
    mkdir -p "$INSTALL_DIR/zapret"
    cp -af "$BAK_ZAPRET/." "$INSTALL_DIR/zapret/"
  fi
  rm -rf "$BAK_ZAPRET"
fi
find "$INSTALL_DIR" -type f \( -name "mwExtendedRoutes" -o -name "mwcore-desktop" -o -name "ciadpi" -o -name "pwdtt" \) -exec chmod +x {} + 2>/dev/null || true

EXE_PATH="$(find "$INSTALL_DIR" -type f -name "mwExtendedRoutes" | head -n1 || true)"
APP_DIR="$(if [[ -n "$EXE_PATH" ]]; then dirname "$(dirname "$EXE_PATH")"; else printf "%s" "$INSTALL_DIR"; fi)"
CORE_BIN="$APP_DIR/bin/mwcore-desktop"
if [[ -f "$CORE_BIN" ]]; then
  SETCAP_BIN="$(command -v setcap 2>/dev/null || ([[ -x /usr/sbin/setcap ]] && echo /usr/sbin/setcap) || ([[ -x /sbin/setcap ]] && echo /sbin/setcap) || true)"
  CUR_USER="${SUDO_USER:-$(id -un)}"
  PRIV_SCRIPT="set -e
[ -n '$SETCAP_BIN' ] && '$SETCAP_BIN' cap_net_admin,cap_net_bind_service,cap_net_raw=+ep '$CORE_BIN' || true
if [ -d /etc/polkit-1/rules.d ]; then
  cat > /etc/polkit-1/rules.d/49-mwextendedroutes-resolved.rules << 'EOF_PR'
polkit.addRule(function(action, subject) {
    if (subject.user === "$CUR_USER" &&
        (action.id === "org.freedesktop.resolve1.set-dns-servers" ||
         action.id === "org.freedesktop.resolve1.set-domains" ||
         action.id === "org.freedesktop.resolve1.set-default-route" ||
         action.id === "org.freedesktop.resolve1.set-dnssec" ||
         action.id === "org.freedesktop.resolve1.set-dns-over-tls" ||
         action.id === "org.freedesktop.resolve1.set-llmnr" ||
         action.id === "org.freedesktop.resolve1.set-mdns" ||
         action.id === "org.freedesktop.resolve1.revert")) {
        return polkit.Result.YES;
    }
});
EOF_PR
  chmod 644 /etc/polkit-1/rules.d/49-mwextendedroutes-resolved.rules 2>/dev/null || true
fi
if [ -d /etc/polkit-1/localauthority/50-local.d ]; then
  cat > /etc/polkit-1/localauthority/50-local.d/49-mwextendedroutes-resolved.pkla << 'EOF_PK'
[mwExtendedRoutes systemd-resolved]
Identity=unix-user:$CUR_USER
Action=org.freedesktop.resolve1.set-dns-servers;org.freedesktop.resolve1.set-domains;org.freedesktop.resolve1.set-default-route;org.freedesktop.resolve1.set-dnssec;org.freedesktop.resolve1.set-dns-over-tls;org.freedesktop.resolve1.set-llmnr;org.freedesktop.resolve1.set-mdns;org.freedesktop.resolve1.revert
ResultAny=yes
ResultInactive=yes
ResultActive=yes
EOF_PK
  chmod 644 /etc/polkit-1/localauthority/50-local.d/49-mwextendedroutes-resolved.pkla 2>/dev/null || true
fi"
  if [[ "$(id -u)" == "0" ]]; then
    /bin/sh -c "$PRIV_SCRIPT" 2>/dev/null || true
  elif command -v sudo >/dev/null 2>&1; then
    echo "Выдача прав TUN (setcap) и правила systemd-resolved за 1 подтверждение..."
    sudo /bin/sh -c "$PRIV_SCRIPT" 2>/dev/null || true
  elif command -v pkexec >/dev/null 2>&1; then
    pkexec /bin/sh -c "$PRIV_SCRIPT" 2>/dev/null || true
  fi
fi
if [[ -n "$EXE_PATH" ]]; then
  DESKTOP_DIR="${XDG_DATA_HOME:-$HOME/.local/share}/applications"
  ICON_PATH="$APP_DIR/mwextendedroutes.png"
  mkdir -p "$DESKTOP_DIR" 2>/dev/null || true
  for f in "$DESKTOP_DIR"/*.desktop; do
    [[ -f "$f" ]] || continue
    [[ "$(basename "$f")" == "mwextendedroutes.desktop" ]] && continue
    if grep -qiE '^(Name|StartupWMClass)=mwExtendedRoutes|mwExtendedRoutes' "$f" 2>/dev/null; then
      rm -f "$f" 2>/dev/null || true
    fi
  done
  cat > "$DESKTOP_DIR/mwextendedroutes.desktop" << EOF_DESK
[Desktop Entry]
Type=Application
Version=1.0
Name=mwExtendedRoutes
GenericName=Proxy & DPI Router
Comment=Маршрутизатор Mihomo + ByeDPI + Zapret + TG-WS + PWDTT
Exec="$EXE_PATH"
TryExec=$EXE_PATH
Path=$APP_DIR
Icon=$ICON_PATH
Terminal=false
Categories=Network;Security;Utility;
Keywords=proxy;vpn;mihomo;byedpi;zapret;routing;mwextendedroutes;
StartupNotify=true
StartupWMClass=mwExtendedRoutes
EOF_DESK
  chmod +x "$DESKTOP_DIR/mwextendedroutes.desktop" 2>/dev/null || true
  update-desktop-database "$DESKTOP_DIR" 2>/dev/null || true
  xdg-desktop-menu forceupdate 2>/dev/null || true
  kbuildsycoca6 --noincremental 2>/dev/null || kbuildsycoca5 --noincremental 2>/dev/null || true
fi
echo "Готово! Открываем папку $APP_DIR и запускаем mwExtendedRoutes $TAG_NAME..."
if command -v xdg-open >/dev/null 2>&1; then
  xdg-open "$APP_DIR" >/dev/null 2>&1 &
fi
if [[ -n "$EXE_PATH" ]]; then
  (cd "$APP_DIR" && nohup "$EXE_PATH" >/dev/null 2>&1 &)
fi
'
```

---

## Текущий статус — v0.9.15
- [x] Этапы 1–5: VpnService, `libmwcore.so`, Non-Root `PROCESS-NAME`, ByeDPI + тестеры + тест скорости, PWDTT, цепочки прокси, живая топология/использование (`v0.1.0`–`v0.4.8`)
- [x] Этап 6: Профили по устройствам/сетям, JSON v1 синхронизация, подписки, Geo-базы, 5-вкладочный UI, тональные акцентные темы с ползунками 0–100%, адаптивная топология, нумерованный конструктор цепочек (`v0.5.0`–`v0.5.4`)
- [x] Этап 7: **Windows x64 & Linux x64 Desktop** (Compose Multiplatform + `mwcore-desktop`), единый блок **ByeDPI + Zapret v2.0.0** с общим прокси `ByeDPI` и фильтром стратегий по сайтам, встроенный **TG-WS-Proxy v1.12.0** (~70 мс), мобильная вертикальная вёрстка на ПК, нативные шрифты ОС, Mitchell-Netravali мультиразмерная иконка, 3-секционный экспорт/импорт YAML с подсветкой синтаксиса, точечный патч прокси по профилям, автозапуск на ПК с правами админа без UAC и полный паритет Android ↔ ПК (`v0.6.0`–`v0.9.15`)

## Облачная сборка и релизы (GitHub Actions)
При каждом push / теге `v*` автоматически собираются все 3 платформы:
- **Android**: подписанный Release APK (`arm64-v8a` + `x86_64`)
- **Windows x64**: портативный архив (`mwExtendedRoutes-windows-x64-v0.9.15.zip`, включая `mwcore-desktop.exe`, `ciadpi.exe`, `pwdtt.exe`, `wintun.dll` и рекомендуемый `zapret v2.0.0`)
- **Linux x64**: портативный архив (`mwExtendedRoutes-linux-x64-v0.9.15.tar.gz`, включая `mwcore-desktop`, `ciadpi`, `pwdtt` и `zapret v2.0.0`)
- [Actions](https://github.com/mwar-ru/mwExtendedRoutes/actions) · [Releases](https://github.com/mwar-ru/mwExtendedRoutes/releases)
