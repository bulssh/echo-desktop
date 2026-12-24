$ErrorActionPreference = 'Stop'
$temp = $env:RUNNER_TEMP; $root = 'C:\bench'; $data = "$env:LOCALAPPDATA\EchoDesktop"; $log = "$data\logs\echo.log"; $script:n = 0
Set-TimeZone -Id 'Tokyo Standard Time'
New-Item -ItemType Directory "$temp\oldlogs" -Force | Out-Null
function Install($version, $copies) {
  $msi = (Get-ChildItem "$temp\msi\$version\*.msi")[0].FullName
  Start-Process msiexec -ArgumentList "/i `"$msi`" /qn" -Wait
  $dir = (Get-ChildItem "$env:LOCALAPPDATA\Echo Desktop", "$env:LOCALAPPDATA\Programs" -Filter 'Echo Desktop.exe' -Recurse -ErrorAction SilentlyContinue)[0].DirectoryName
  foreach ($c in $copies) { robocopy $dir "$root\$c" /E /COPY:DAT /DCOPY:DAT /NFL /NDL /NJH /NJS | Out-Null }
}
function Cfg($name, $options) {
  $f = "$root\$name\app\Echo Desktop.cfg"
  $lines = @(Get-Content $f | Where-Object { $_ -notmatch 'SharedArchiveFile|AOTCache|AutoCreate|training-run' })
  $at = [array]::IndexOf($lines, '[JavaOptions]')
  $lines = @($lines[0..$at]) + @($options | ForEach-Object { "java-options=$_" }) + @($lines[($at + 1)..($lines.Count - 1)])
  [IO.File]::WriteAllLines($f, [string[]]$lines)
}
function Launch($name) {
  if (Test-Path $log) { $script:n++; Move-Item $log "$temp\oldlogs\$($script:n).log" }
  Start-Process "$root\$name\Echo Desktop.exe"
  $text = ''; $end = (Get-Date).AddSeconds(30)
  while ((Get-Date) -lt $end -and $text -notmatch 'first frame \d+ ms') { Start-Sleep -Milliseconds 300; if (Test-Path $log) { $text = [string](Get-Content $log -Raw) } }
  Get-Process 'Echo Desktop' -ErrorAction SilentlyContinue | Stop-Process -Force; Start-Sleep -Milliseconds 800
  $m = if ($text -match 'main entered (\d+) ms') { [int]$Matches[1] }; $f = if ($text -match 'first frame (\d+) ms') { [int]$Matches[1] }
  [pscustomobject]@{ Variant = $name; Main = $m; Frame = $f }
}
# A full visit of the screens, then a clean exit, which writes the archive.
function Train($name, $options) {
  Cfg $name ($options + '-Dcompose.aot.training-run=true')
  $t = Measure-Command { $p = Start-Process "$root\$name\Echo Desktop.exe" -PassThru; if (-not $p.WaitForExit(120000)) { Write-Host "RESULT train ${name}: still running"; Get-Process 'Echo Desktop' | Stop-Process -Force } }
  Write-Host "RESULT train ${name}: $([int]$t.TotalSeconds) s"
  Get-ChildItem "$root\$name\app" -Recurse -Include *.jsa, *.aot | ForEach-Object { Write-Host "RESULT   $($_.Name) $([int]($_.Length / 1MB)) MB" }
}
Install 'v0.4.0-dev.103' @('java25-shipped', 'java25-none', 'java25-local', 'java25-auto')
Install 'v0.4.0-dev.111' @('java21-shipped', 'java21-none', 'java21-auto')
$names = (Get-ChildItem $root -Directory).Name
Get-Content "$root\java21-shipped\app\Echo Desktop.cfg", "$root\java25-shipped\app\Echo Desktop.cfg" | Select-String 'Archive|AOT|Xshare' | ForEach-Object { Write-Host "RESULT cfg $_" }
Cfg 'java25-none' @(); Cfg 'java21-none' @()
# Puts back the times of the jars before anything is written from them.
foreach ($v in $names) { Launch $v | Out-Null }
$auto = @('-XX:+AutoCreateSharedArchive', '-XX:SharedArchiveFile=$APPDIR\local.jsa')
foreach ($v in 'java21-auto', 'java25-auto') { Train $v $auto; Cfg $v $auto }
Train 'java25-local' @('-XX:AOTCacheOutput=$APPDIR\local.aot'); Cfg 'java25-local' @('-XX:AOTCache=$APPDIR\local.aot')
$rows = foreach ($round in 0..6) { foreach ($v in $names) { $r = Launch $v; if ($round) { $r } } }
function Median($v) { $s = @($v | Where-Object { $_ } | Sort-Object); if ($s.Count) { $s[[int][math]::Floor(($s.Count - 1) / 2)] } }
$rows | Group-Object Variant | ForEach-Object { Write-Host "RESULT $($_.Name.PadRight(15)) main $(Median $_.Group.Main) frame $(Median $_.Group.Frame) | $($_.Group.Main -join ' ') | $($_.Group.Frame -join ' ')" }
# Every file operation of one launch with the shipped Java 25 cache.
Invoke-WebRequest https://download.sysinternals.com/files/ProcessMonitor.zip -OutFile "$temp\pm.zip"; Expand-Archive "$temp\pm.zip" "$temp\pm"
$pm = "$temp\pm\Procmon64.exe"
Start-Process $pm -ArgumentList "/AcceptEula /Quiet /Minimized /BackingFile $temp\trace.pml"; Start-Sleep 5
Launch 'java25-shipped' | Out-Null
Start-Process $pm -ArgumentList '/AcceptEula /Terminate' -Wait; Start-Sleep 3
Start-Process $pm -ArgumentList "/AcceptEula /Quiet /OpenLog $temp\trace.pml /SaveAs $temp\trace.csv" -Wait
$trace = Import-Csv "$temp\trace.csv" | Where-Object { $_.'Process Name' -eq 'Echo Desktop.exe' }
Write-Host "RESULT events $($trace.Count)"
$built = @($trace | Where-Object { $_.Path -like 'D:\*' })
$built | Group-Object Operation, Result | ForEach-Object { Write-Host "RESULT D: $($_.Count) $($_.Name)" }
$built | Group-Object Path | Sort-Object Count -Descending | Select-Object -First 8 | ForEach-Object { Write-Host "RESULT path $($_.Count) $($_.Name)" }
exit 0
