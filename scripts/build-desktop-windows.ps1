$ErrorActionPreference = "Stop"

$RootDir = (Get-Location).Path
$OutDir = Join-Path $RootDir "desktop\runtime-bin\windows-x64"
$BinDir = Join-Path $OutDir "bin"
$ZapretDir = Join-Path $OutDir "zapret"
New-Item -ItemType Directory -Force -Path $BinDir, $ZapretDir | Out-Null

Write-Host "[1/5] Building mwcore-desktop.exe (mihomo + tg-ws-proxy v1.12.0) for windows/amd64..."
Push-Location (Join-Path $RootDir "core-go")
go get github.com/metacubex/mihomo@v1.19.35
go mod tidy
$MihomoVer = (go list -m -f '{{.Version}}' github.com/metacubex/mihomo).Trim()
$env:CGO_ENABLED = "0"
$env:GOOS = "windows"
$env:GOARCH = "amd64"
go build -tags "with_gvisor" -trimpath -ldflags "-s -w -buildid= -X github.com/metacubex/mihomo/constant.Version=$MihomoVer" -o (Join-Path $BinDir "mwcore-desktop.exe") ./cmd/mwcore-desktop
Pop-Location

$ByedpiVer = "0.17.3"
$PwdttVer = "1.6.0"
$TmpDir = Join-Path $env:TEMP ("mw_build_" + [guid]::NewGuid().ToString("N"))
New-Item -ItemType Directory -Force -Path $TmpDir | Out-Null
try {
    Write-Host "[2/5] Building or fetching ciadpi.exe (hufrea/byedpi) for windows/amd64..."
    try {
        $ByeRelMeta = Invoke-RestMethod -Uri "https://api.github.com/repos/hufrea/byedpi/releases/latest" -UseBasicParsing
        if ($ByeRelMeta.tag_name) { $ByedpiVer = $ByeRelMeta.tag_name.ToString().Trim().TrimStart('v', 'V') }
    } catch { }
    $CiadpiOut = Join-Path $BinDir "ciadpi.exe"
    try {
        git clone --depth 1 https://github.com/hufrea/byedpi.git (Join-Path $TmpDir "byedpi")
        Push-Location (Join-Path $TmpDir "byedpi")
        $TagOut = (git describe --tags --abbrev=0 2>$null)
        if ($TagOut -and $ByedpiVer -eq "0.17.3") { $ByedpiVer = $TagOut.Trim().TrimStart('v', 'V') }
        $Gcc = Get-Command gcc -ErrorAction SilentlyContinue
        if ($Gcc) {
            $SrcFiles = Get-ChildItem -Filter "*.c" | Where-Object { $_.Name -notmatch "test" } | ForEach-Object { $_.Name }
            & gcc -I. -std=c99 -O2 -D_WIN32_WINNT=0x0601 @SrcFiles -o $CiadpiOut -lws2_32 -lmswsock
        }
        Pop-Location
    } catch {
        if ((Get-Location).Path -ne $RootDir) { Set-Location $RootDir }
        Write-Warning "Local gcc build of ciadpi.exe failed, trying GitHub release fallback..."
    }
    if (-not (Test-Path $CiadpiOut)) {
        try {
            $Rel = Invoke-RestMethod -Uri "https://api.github.com/repos/hufrea/byedpi/releases/latest" -UseBasicParsing
            if ($Rel.tag_name) { $ByedpiVer = $Rel.tag_name.ToString().Trim().TrimStart('v', 'V') }
            $Asset = $Rel.assets | Where-Object { $_.name -match "x86_64.*w64.*\.zip$" } | Select-Object -First 1
            if ($Asset) {
                $ByeZip = Join-Path $TmpDir "byedpi-win64.zip"
                Invoke-WebRequest -Uri $Asset.browser_download_url -OutFile $ByeZip -UseBasicParsing
                Expand-Archive -Path $ByeZip -DestinationPath (Join-Path $TmpDir "byedpi-bin") -Force
                $FoundExe = Get-ChildItem -Path (Join-Path $TmpDir "byedpi-bin") -Filter "ciadpi.exe" -Recurse | Select-Object -First 1
                if ($FoundExe) {
                    Copy-Item -Force $FoundExe.FullName $CiadpiOut
                }
            }
        } catch {
            Write-Warning "Failed to fetch prebuilt ciadpi.exe: $($_)"
        }
    }

    Write-Host "[3/5] Building pwdtt.exe (luminescq/PWDTT + wireguard-go netstack) for windows/amd64..."
    $PwdttDir = Join-Path $TmpDir "pwdtt"
    $PwdttCliDir = Join-Path $TmpDir "pwdtt-cli"
    git clone --depth 1 https://github.com/luminescq/PWDTT.git $PwdttDir
    try {
        $PwdttRelMeta = Invoke-RestMethod -Uri "https://api.github.com/repos/luminescq/PWDTT/releases/latest" -UseBasicParsing
        if ($PwdttRelMeta.tag_name) { $PwdttVer = $PwdttRelMeta.tag_name.ToString().Trim().TrimStart('v', 'V') }
    } catch {
        $RemoteTag = (git ls-remote --tags --refs --sort=-v:refname https://github.com/luminescq/PWDTT.git 2>$null | Select-Object -First 1)
        if ($RemoteTag -and $RemoteTag -match "refs/tags/(.+)$") {
            $PwdttVer = $Matches[1].Trim().TrimStart('v', 'V')
        } else {
            $PwdttTagOut = (git -C $PwdttDir describe --tags --abbrev=0 2>$null)
            if ($PwdttTagOut) { $PwdttVer = $PwdttTagOut.Trim().TrimStart('v', 'V') }
        }
    }
    New-Item -ItemType Directory -Force -Path $PwdttCliDir | Out-Null
    Copy-Item -Force (Join-Path $RootDir "pwdtt-android\main.go") (Join-Path $PwdttCliDir "main.go")

    $WgVer = "latest"
    $RootGoMod = Join-Path $PwdttDir "go.mod"
    if (Test-Path $RootGoMod) {
        $WgLine = Select-String -Path $RootGoMod -Pattern "golang\.zx2c4\.com/wireguard\s+(\S+)" | Select-Object -First 1
        if ($WgLine -and $WgLine.Matches.Count -gt 0) {
            $WgVer = $WgLine.Matches[0].Groups[1].Value
        }
    }
    $GoVer = "1.24"
    $CoreGoMod = Join-Path $PwdttDir "core\go.mod"
    if (Test-Path $CoreGoMod) {
        $GoLine = Select-String -Path $CoreGoMod -Pattern "^go\s+(\S+)" | Select-Object -First 1
        if ($GoLine -and $GoLine.Matches.Count -gt 0) {
            $GoVer = $GoLine.Matches[0].Groups[1].Value
        }
    }
    $CliGoModContent = @"
module pwdtt-android

go $GoVer

require wg-turn-client v0.0.0-00010101000000-000000000000

replace wg-turn-client => ../pwdtt/core
"@
    Set-Content -Path (Join-Path $PwdttCliDir "go.mod") -Value $CliGoModContent -Encoding UTF8

    Push-Location $PwdttCliDir
    go get "golang.zx2c4.com/wireguard@$WgVer"
    go mod tidy
    $env:CGO_ENABLED = "0"
    $env:GOOS = "windows"
    $env:GOARCH = "amd64"
    go build -trimpath -ldflags "-checklinkname=0 -s -w -buildid=" -o (Join-Path $BinDir "pwdtt.exe") .
    Pop-Location

    $CleanMihomoVer = $MihomoVer.TrimStart('v', 'V')
    $ModulesJson = @"
{
  "mihomo": "$CleanMihomoVer",
  "tgws": "1.12.0",
  "byedpi": "$ByedpiVer",
  "zapret": "2.0.0",
  "pwdtt": "$PwdttVer"
}
"@
    Set-Content -Path (Join-Path $BinDir "modules.version.json") -Value $ModulesJson -Encoding UTF8

    Write-Host "[4/5] Downloading wintun.dll (amd64) for Windows TUN mode..."
    $WintunZip = Join-Path $TmpDir "wintun.zip"
    try {
        Invoke-WebRequest -Uri "https://www.wintun.net/builds/wintun-0.14.1.zip" -OutFile $WintunZip -UseBasicParsing
        Expand-Archive -Path $WintunZip -DestinationPath (Join-Path $TmpDir "wintun") -Force
        Copy-Item -Force (Join-Path $TmpDir "wintun\wintun\bin\amd64\wintun.dll") (Join-Path $BinDir "wintun.dll")
    } catch {
        Write-Warning "Failed to bundle wintun.dll: $($_)"
    }

    Write-Host "[5/5] Bundling recommended Flowseal/zapret-discord-youtube v2.0.0..."
    $ZapretVer = "2.0.0"
    $ZapretZip = Join-Path $TmpDir "zapret-$ZapretVer.zip"
    $ZapretUnpack = Join-Path $TmpDir "zapret-unpack"
    try {
        Invoke-WebRequest -Uri "https://github.com/Flowseal/zapret-discord-youtube/releases/download/$ZapretVer/zapret-discord-youtube-$ZapretVer.zip" -OutFile $ZapretZip -UseBasicParsing
        Expand-Archive -Path $ZapretZip -DestinationPath $ZapretUnpack -Force
        $Nested = Get-ChildItem -Path $ZapretUnpack -Directory | Where-Object { $_.Name -like "zapret-discord-youtube*" } | Select-Object -First 1
        $SrcRoot = if ($Nested) { $Nested.FullName } else { $ZapretUnpack }
        Copy-Item -Force -Recurse (Join-Path $SrcRoot "*") $ZapretDir
        $ListsDir = Join-Path $ZapretDir "lists"
        New-Item -ItemType Directory -Force -Path $ListsDir | Out-Null
        $UserListDefaults = @{
            "ipset-exclude-user.txt" = "203.0.113.113/32`n"
            "list-general-user.txt"  = "# Never leave this file empty`ndomain.example.abc`n"
            "list-exclude-user.txt"  = "domain.example.abc`n"
        }
        foreach ($uf in $UserListDefaults.Keys) {
            $ufPath = Join-Path $ListsDir $uf
            if (-not (Test-Path $ufPath) -or (Get-Item $ufPath).Length -eq 0) {
                Set-Content -Path $ufPath -Value $UserListDefaults[$uf] -NoNewline
            }
        }
    } catch {
        Write-Warning "Failed to pre-bundle zapret v${ZapretVer}: $($_) (user can install from app)"
    }
    Set-Content -Path (Join-Path $ZapretDir "zapret.version") -Value $ZapretVer -NoNewline
} finally {
    Set-Location $RootDir
    Remove-Item -Recurse -Force -ErrorAction SilentlyContinue $TmpDir
}

Get-ChildItem $BinDir
Write-Host "Done: desktop runtime-bin for windows-x64 ready."
