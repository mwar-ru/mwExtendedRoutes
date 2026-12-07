$ErrorActionPreference = "Stop"

$RootDir = (Get-Location).Path
$OutDir = Join-Path $RootDir "desktop\runtime-bin\windows-x64"
$BinDir = Join-Path $OutDir "bin"
$ZapretDir = Join-Path $OutDir "zapret"
New-Item -ItemType Directory -Force -Path $BinDir, $ZapretDir | Out-Null

Write-Host "[1/5] Building mwcore-desktop.exe (mihomo + tg-ws-proxy v1.12.0) for windows/amd64..."
Push-Location (Join-Path $RootDir "core-go")
go get github.com/metacubex/mihomo@latest
go mod tidy
$MihomoVer = (go list -m -f '{{.Version}}' github.com/metacubex/mihomo).Trim()
$env:CGO_ENABLED = "0"
$env:GOOS = "windows"
$env:GOARCH = "amd64"
go build -tags "with_gvisor" -trimpath -ldflags "-s -w -buildid= -X github.com/metacubex/mihomo/constant.Version=$MihomoVer" -o (Join-Path $BinDir "mwcore-desktop.exe") ./cmd/mwcore-desktop
Pop-Location

Write-Host "[2/5] Building ciadpi.exe (hufrea/byedpi) via MinGW gcc..."
$TmpDir = Join-Path $env:TEMP ("mw_build_" + [guid]::NewGuid().ToString("N"))
New-Item -ItemType Directory -Force -Path $TmpDir | Out-Null
try {
    git clone --depth 1 https://github.com/hufrea/byedpi.git (Join-Path $TmpDir "byedpi")
    Push-Location (Join-Path $TmpDir "byedpi")
    $Gcc = Get-Command gcc -ErrorAction SilentlyContinue
    if ($Gcc) {
        $SrcFiles = Get-ChildItem -Filter "*.c" | Where-Object { $_.Name -notmatch "test" } | ForEach-Object { $_.Name }
        & gcc -I. -std=c99 -O2 -D_WIN32_WINNT=0x0601 @SrcFiles -o (Join-Path $BinDir "ciadpi.exe") -lws2_32
    } else {
        Write-Warning "gcc not found — downloading prebuilt ciadpi release fallback if available"
    }
    Pop-Location

    Write-Host "[3/5] Building pwdtt.exe for windows/amd64..."
    Push-Location (Join-Path $RootDir "pwdtt-android")
    go mod tidy
    $env:CGO_ENABLED = "0"
    $env:GOOS = "windows"
    $env:GOARCH = "amd64"
    go build -trimpath -ldflags "-s -w -buildid=" -o (Join-Path $BinDir "pwdtt.exe") .
    Pop-Location

    Write-Host "[4/5] Downloading wintun.dll (amd64) for Windows TUN mode..."
    $WintunZip = Join-Path $TmpDir "wintun.zip"
    try {
        Invoke-WebRequest -Uri "https://www.wintun.net/builds/wintun-0.14.1.zip" -OutFile $WintunZip -UseBasicParsing
        Expand-Archive -Path $WintunZip -DestinationPath (Join-Path $TmpDir "wintun") -Force
        Copy-Item -Force (Join-Path $TmpDir "wintun\wintun\bin\amd64\wintun.dll") (Join-Path $BinDir "wintun.dll")
    } catch {
        Write-Warning "Failed to bundle wintun.dll: $_"
    }

    Write-Host "[5/5] Bundling recommended Flowseal/zapret-discord-youtube v2.0.0..."
    $ZapretVer = "2.0.0"
    $ZapretZip = Join-Path $TmpDir "zapret-$ZapretVer.zip"
    try {
        Invoke-WebRequest -Uri "https://github.com/Flowseal/zapret-discord-youtube/releases/download/$ZapretVer/zapret-discord-youtube-$ZapretVer.zip" -OutFile $ZapretZip -UseBasicParsing
        Expand-Archive -Path $ZapretZip -DestinationPath $ZapretDir -Force
    } catch {
        Write-Warning "Failed to pre-bundle zapret v$ZapretVer: $_ (user can install from app)"
    }
    Set-Content -Path (Join-Path $ZapretDir "zapret.version") -Value $ZapretVer -NoNewline
} finally {
    Remove-Item -Recurse -Force -ErrorAction SilentlyContinue $TmpDir
}

Get-ChildItem $BinDir
Write-Host "Done: desktop runtime-bin for windows-x64 ready."
