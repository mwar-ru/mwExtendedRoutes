param(
  [Parameter(Mandatory = $true)][string]$StepName,
  [Parameter(Mandatory = $true)][string]$Command
)

$ErrorActionPreference = "Continue"
$LogFile = Join-Path $env:TEMP ("ci-step-" + [Guid]::NewGuid().ToString("N") + ".log")

try {
  Invoke-Expression $Command *> $LogFile
  $ExitCode = if ($null -ne $LASTEXITCODE) { [int]$LASTEXITCODE } elseif ($?) { 0 } else { 1 }
} catch {
  $_ | Out-File -FilePath $LogFile -Append -Encoding utf8
  $ExitCode = 1
}

$RawLines = if (Test-Path $LogFile) { Get-Content -Path $LogFile -ErrorAction SilentlyContinue } else { @() }

if ($ExitCode -eq 0) {
  Write-Host "::group::Лог сборки: $StepName (нажмите чтобы развернуть)"
  $RawLines | ForEach-Object { Write-Host $_ }
  Write-Host "::endgroup::"
  Write-Host "✅ [OK] $StepName"
  Remove-Item -Force $LogFile -ErrorAction SilentlyContinue
  exit 0
}

Write-Host "::group::Полный сырой лог: $StepName (развернуть только при необходимости)"
$RawLines | ForEach-Object { Write-Host $_ }
Write-Host "::endgroup::"

function Shorten-CiLine([string]$line) {
  $s = $line -replace 'file:///[A-Za-z]:/a/[^/]+/[^/]+/', ''
  $s = $s -replace '[A-Za-z]:\\a\\[^\\]+\\[^\\]+\\', ''
  $s = $s -replace 'desktop/src/main/kotlin/ru/mwar/extendedroutes/desktop/', 'desktop/'
  $s = $s -replace 'app/src/main/java/ru/mwar/extendedroutes/', 'app/'
  return $s.TrimEnd()
}

$FailedTasks = @(
  $RawLines | Where-Object { $_ -match '^> Task .* FAILED' } | Select-Object -Unique
)

$PrimaryErrors = @(
  $RawLines |
    Where-Object {
      $_ -match '(^e:s+|(error|fatal|exception|undefined):|Caused by:|MethodTooLarge|ClassTooLarge|OutOfMemoryError|Execution failed for task)' -and
      $_ -notmatch '(Cannot infer type for this parameter|Not enough information to infer type argument|Run with --stacktrace|To honour the JVM settings)'
    } |
    ForEach-Object { Shorten-CiLine $_ } |
    Select-Object -Unique -First 30
)

if ($PrimaryErrors.Count -eq 0) {
  $PrimaryErrors = @(
    $RawLines |
      Where-Object {
        $_.Trim().Length -gt 0 -and
        $_ -notmatch '(Run with --stacktrace|Run with --info|To honour the JVM settings|Daemon will be stopped|For more on this|> Task .* (SKIPPED|NO-SOURCE|UP-TO-DATE)|^Download https?://)'
      } |
      ForEach-Object { Shorten-CiLine $_ } |
      Select-Object -Last 20
  )
}

Write-Host ""
Write-Host "================ КРАТКАЯ СВОДКА ОШИБКИ (КОПИРУЙТЕ ЭТОТ БЛОК) ================"
Write-Host "Шаг: $StepName (код выхода: $ExitCode)"
if ($FailedTasks.Count -gt 0) {
  $FailedTasks | ForEach-Object { Write-Host $_ }
}
Write-Host "-----------------------------------------------------------------------------"
$PrimaryErrors | ForEach-Object { Write-Host $_ }
Write-Host "============================================================================="

if ($env:GITHUB_STEP_SUMMARY) {
  $md = @()
  $md += "### ❌ Ошибка: $StepName"
  if ($FailedTasks.Count -gt 0) {
    $md += ('`' + ($FailedTasks -join ', ') + '`')
  }
  $md += '```text'
  $md += $PrimaryErrors
  $md += '```'
  Add-Content -Path $env:GITHUB_STEP_SUMMARY -Value ($md -join [Environment]::NewLine) -Encoding utf8
}

Remove-Item -Force $LogFile -ErrorAction SilentlyContinue
exit $ExitCode
