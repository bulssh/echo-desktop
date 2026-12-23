param($New, $Lts)
$ErrorActionPreference = 'Stop'
$src = (Get-ChildItem app\build\compose\binaries\main-release\app -Directory)[0].FullName
$root = "$env:LOCALAPPDATA\bench"
$log = "$env:LOCALAPPDATA\EchoDesktop\logs\echo.log"
Get-Content "$src\app\Echo Desktop.cfg" | Where-Object { $_ -notmatch 'classpath' } | Write-Host
Get-ChildItem "$src\app\*.jsa", "$src\runtime\bin\server" | Format-Table Name, Length | Out-String | Write-Host
function Variant($name, [string[]]$drop, [string[]]$add, $to = $root) {
  robocopy $src "$to\$name" /E /COPY:DAT /NFL /NDL /NJH /NJS | Out-Null
  $cfg = "$to\$name\app\Echo Desktop.cfg"
  $lines = @(Get-Content $cfg | Where-Object { $l = $_; -not ($drop | Where-Object { $l -like "*$_*" }) })
  $lines += $add | Where-Object { $_ } | ForEach-Object { "java-options=$_" }
  Set-Content $cfg $lines
  "$to\$name"
}
function Launch($dir, [int]$seconds = 60) {
  $p = Start-Process "$dir\Echo Desktop.exe" -PassThru
  if (-not $p.WaitForExit($seconds * 1000)) { Get-Process 'Echo Desktop' | Stop-Process -Force; Start-Sleep 1 }
}
$null = Variant 'base'
$null = Variant 'c1only' @() @('-XX:TieredStopAtLevel=1')
# Newer Java with an ahead-of-time cache.
$modules = (& "$src\runtime\bin\java.exe" --list-modules | ForEach-Object { ($_ -split '@')[0] }) -join ','
foreach ($j in @(@('aot25', $Lts), @('aot27', $New))) {
  foreach ($e in @($true)) {
    $name = $j[0] + $(if (-not $e) { '-noexports' })
    $d = Variant $name (@('SharedArchiveFile') + $(if (-not $e) { 'add-exports' })) @('-XX:AOTCacheOutput=$APPDIR\app.aot', '-Dcompose.aot.training-run=true', "-Xlog:aot:file=$env:RUNNER_TEMP\$name.txt")
    Remove-Item "$d\runtime" -Recurse -Force; Remove-Item "$d\app\app.jsa" -Force
    & "$($j[1])\bin\jlink.exe" --add-modules $modules --output "$d\runtime" --no-man-pages --no-header-files --strip-debug --generate-cds-archive | Select-Object -Last 3
    Launch $d 120
    for ($i = 0; $i -lt 90 -and -not (Test-Path "$d\app\app.aot"); $i++) { Start-Sleep 1 }
    Start-Sleep 5
    Get-Content "$env:RUNNER_TEMP\$name.txt" -Tail 8 -ErrorAction SilentlyContinue | Write-Host
    $cfg = "$d\app\Echo Desktop.cfg"
    Set-Content $cfg (@(Get-Content $cfg | Where-Object { $_ -notmatch 'AOTCacheOutput|training-run|Xlog' }) + 'java-options=-XX:AOTCache=$APPDIR\app.aot' + "java-options=-Xlog:aot:file=$env:RUNNER_TEMP\run-$name.txt")
    if ($name -eq 'aot25') { robocopy $d "$env:RUNNER_TEMP\profile" /E /COPY:DAT /NFL /NDL /NJH /NJS | Out-Null }
    Launch $d 12
    Write-Host "== $name"; Get-ChildItem "$d\app\*.aot" | Format-Table Name, Length | Out-String | Write-Host
    Get-Content "$env:RUNNER_TEMP\run-$name.txt" -TotalCount 25 -ErrorAction SilentlyContinue | Write-Host
  }
}
# Windows Installer keeps file times to 2 seconds: is the cache still accepted?
$d = "$root\aot25-msi"
robocopy "$env:RUNNER_TEMP\profile" $d /E /COPY:DAT /NFL /NDL /NJH /NJS | Out-Null
Get-ChildItem "$d\app\*.jar" | ForEach-Object { $_.IsReadOnly = $false; $t = $_.LastWriteTimeUtc.Ticks; $_.LastWriteTimeUtc = [datetime]::new($t - $t % 20000000, 'Utc') }
$cfg = "$d\app\Echo Desktop.cfg"
$plain = Get-Content $cfg
Set-Content $cfg ($plain -replace 'run-aot25', 'run-msi')
Launch $d 12
Write-Host '== times rounded'; Get-Content "$env:RUNNER_TEMP\run-msi.txt" | Where-Object { $_ -match 'warning|error|mismatch|modif|disabled|enabled|not the' } | Select-Object -First 15 | Write-Host
Get-ChildItem $root -Recurse -Filter 'Echo Desktop.cfg' | ForEach-Object { Set-Content $_.FullName (Get-Content $_.FullName | Where-Object { $_ -notmatch 'Xlog:aot' }) }
# Where the time goes.
$d = "$env:RUNNER_TEMP\profile"
Add-Content "$d\app\Echo Desktop.cfg" "java-options=-Decho.startupProfile=$env:RUNNER_TEMP\profile.txt"
1..3 | ForEach-Object { Launch $d 9 }
$in = [IO.File]::ReadAllBytes("$env:RUNNER_TEMP\profile.txt"); $ms = New-Object IO.MemoryStream
$gz = New-Object IO.Compression.GZipStream($ms, [IO.Compression.CompressionLevel]::SmallestSize); $gz.Write($in, 0, $in.Length); $gz.Close()
$b = [Convert]::ToBase64String($ms.ToArray()); for ($i = 0; $i -lt $b.Length; $i += 4000) { Write-Host "PROF:$($b.Substring($i, [math]::Min(4000, $b.Length - $i)))" }
exit 0
