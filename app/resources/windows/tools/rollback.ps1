<#
.SYNOPSIS
  Installs another version of Echo Desktop (older or newer), for a quick rollback.

.DESCRIPTION
  Windows Installer refuses to install an older MSI over a newer one, so this script first
  uninstalls the current Echo Desktop (per-user install, no administrator rights needed),
  then installs the chosen MSI. Settings, accounts, downloads and logs live in
  %LOCALAPPDATA%\EchoDesktop and are kept.

  Without -Msi, it lists the installers kept in %LOCALAPPDATA%\EchoDesktop\installers
  (newest first) and asks which one to install.

.EXAMPLE
  powershell -ExecutionPolicy Bypass -File rollback.ps1
  powershell -ExecutionPolicy Bypass -File rollback.ps1 -Msi C:\path\EchoDesktop-0.1.0-dev.70-x64.msi
#>
param(
    [string]$Msi,
    # "Echo Test" for the trial edition.
    [string]$Name = 'Echo Desktop',
    [switch]$Yes
)
$ErrorActionPreference = 'Stop'
$data = Join-Path $env:LOCALAPPDATA ($Name -replace ' ', '')
$archive = Join-Path $data 'installers'
$logDir = Join-Path $data 'logs'
New-Item -ItemType Directory -Force -Path $archive, $logDir | Out-Null

if (-not $Msi) {
    $kept = @(Get-ChildItem -Path $archive -Filter '*.msi' | Sort-Object LastWriteTime -Descending)
    if ($kept.Count -eq 0) {
        Write-Host "No installer kept in $archive. Pass one with -Msi <file>."
        exit 1
    }
    for ($i = 0; $i -lt $kept.Count; $i++) {
        Write-Host ("[{0}] {1}  ({2:yyyy-MM-dd HH:mm})" -f ($i + 1), $kept[$i].Name, $kept[$i].LastWriteTime)
    }
    $choice = Read-Host 'Number of the version to install'
    $index = 0
    if (-not [int]::TryParse($choice, [ref]$index) -or $index -lt 1 -or $index -gt $kept.Count) {
        Write-Host 'Cancelled.'
        exit 1
    }
    $Msi = $kept[$index - 1].FullName
}

$Msi = (Resolve-Path -LiteralPath $Msi).Path
if ([IO.Path]::GetExtension($Msi) -ne '.msi') { throw "Not an .msi file: $Msi" }
$hash = (Get-FileHash -Algorithm SHA256 -LiteralPath $Msi).Hash
Write-Host "Installer: $Msi"
Write-Host "SHA-256:   $hash"

# Keep a copy so this version stays available for a later rollback.
$copy = Join-Path $archive (Split-Path -Leaf $Msi)
if (-not (Test-Path -LiteralPath $copy)) { Copy-Item -LiteralPath $Msi -Destination $copy }

if (-not $Yes) {
    $answer = Read-Host "Close $Name, then type Y to replace the installed version"
    if ($answer -notmatch '^[yYoO]') { Write-Host 'Cancelled.'; exit 1 }
}

Get-Process -Name $Name -ErrorAction SilentlyContinue | Stop-Process -ErrorAction SilentlyContinue

$stamp = Get-Date -Format 'yyyyMMdd-HHmmss'
# The MSI registers itself under HKLM even for this per-user install, so look everywhere.
$keys = @(
    'HKCU:\Software\Microsoft\Windows\CurrentVersion\Uninstall\*',
    'HKLM:\Software\Microsoft\Windows\CurrentVersion\Uninstall\*',
    'HKLM:\Software\WOW6432Node\Microsoft\Windows\CurrentVersion\Uninstall\*'
)
$installed = @(Get-ItemProperty -Path $keys -ErrorAction SilentlyContinue | Where-Object { $_.DisplayName -eq $Name })
if ($installed.Count -eq 0) { Write-Host "No installed $Name found, installing directly." }
foreach ($app in $installed) {
    Write-Host "Uninstalling $Name $($app.DisplayVersion)..."
    $code = $app.PSChildName
    $p = Start-Process msiexec -ArgumentList "/x $code /qn /l*v `"$logDir\uninstall-$stamp.log`"" -Wait -PassThru
    if ($p.ExitCode -ne 0) { throw "Uninstall failed (code $($p.ExitCode)), see $logDir\uninstall-$stamp.log" }
}

Write-Host 'Installing...'
$p = Start-Process msiexec -ArgumentList "/i `"$Msi`" /qn /l*v `"$logDir\install-$stamp.log`"" -Wait -PassThru
if ($p.ExitCode -ne 0) { throw "Install failed (code $($p.ExitCode)), see $logDir\install-$stamp.log" }
$now = Get-ItemProperty -Path $keys -ErrorAction SilentlyContinue | Where-Object { $_.DisplayName -eq $Name } | Select-Object -First 1
Write-Host "Done: $Name $($now.DisplayVersion) is installed."
