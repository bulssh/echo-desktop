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
$null = Variant 'noexports' @('add-exports')
$null = Variant 'serial' @('G1') @('-XX:+UseSerialGC')
$null = Variant 'c1only' @() @('-XX:TieredStopAtLevel=1')
$null = Variant 'software' @() @('-Dskiko.renderApi=SOFTWARE')
$null = Variant 'nosplash' @('-splash')
$null = Variant 'reloc0' @() @('-XX:ArchiveRelocationMode=0')
# Where the classes come from.
$d = Variant 'classes' @() @("-Xlog:class+load:file=$env:RUNNER_TEMP\classes.txt", "-Xlog:cds:file=$env:RUNNER_TEMP\cds.txt") "$env:RUNNER_TEMP"
Launch $d 12
Get-Content "$env:RUNNER_TEMP\classes.txt" | ForEach-Object { if ($_ -match 'source: (shared objects file( \(top\))?|jrt:|file:|\S+)') { $Matches[1] } } | Group-Object | Sort-Object Count -Descending | Select-Object -First 8 Count, Name | Format-Table | Out-String | Write-Host
Get-Content "$env:RUNNER_TEMP\classes.txt" | Where-Object { $_ -notmatch 'shared objects' } | Select-Object -First 1500 | ForEach-Object { ($_ -split ' ')[0..3] -join ' ' } | Group-Object { if ($_ -match '\] (\S+?)[\$\.]([A-Za-z0-9_]+)') { $Matches[0] } } | Sort-Object Count -Descending | Select-Object -First 25 Count, Name | Format-Table | Out-String | Write-Host
Get-Content "$env:RUNNER_TEMP\cds.txt" -TotalCount 40 | Write-Host
# One static archive for everything.
$d = Variant 'static' @('SharedArchiveFile') @("-XX:DumpLoadedClassList=$env:RUNNER_TEMP\list.txt", '-Dcompose.aot.training-run=true', '-Xshare:off')
Launch $d
$cp = (Get-Content "$d\app\Echo Desktop.cfg" | Where-Object { $_ -like 'app.classpath*' } | ForEach-Object { ($_ -split '=', 2)[1] -replace [regex]::Escape('$APPDIR'), "$d\app" }) -join ';'
& "$d\runtime\bin\java.exe" -XX:+UnlockDiagnosticVMOptions -Xshare:dump "-XX:SharedClassListFile=$env:RUNNER_TEMP\list.txt" "-XX:SharedArchiveFile=$d\app\static.jsa" -XX:+UseG1GC -cp $cp 2>&1 | Select-Object -Last 5 | Out-String | Write-Host
$cfg = "$d\app\Echo Desktop.cfg"
Set-Content $cfg (@(Get-Content $cfg | Where-Object { $_ -notmatch 'DumpLoaded|training-run|Xshare' }) + 'java-options=-XX:SharedArchiveFile=$APPDIR\static.jsa')
# Newer Java with an ahead-of-time cache.
$modules = (& "$src\runtime\bin\java.exe" --list-modules | ForEach-Object { ($_ -split '@')[0] }) -join ','
foreach ($j in @(@('aot25', $Lts), @('aot27', $New))) {
  foreach ($e in $true, $false) {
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
    Launch $d 12
    Write-Host "== $name"; Get-ChildItem "$d\app\*.aot" | Format-Table Name, Length | Out-String | Write-Host
    Get-Content "$env:RUNNER_TEMP\run-$name.txt" -TotalCount 25 -ErrorAction SilentlyContinue | Write-Host
  }
}
# Where the time goes.
$d = Variant 'profile' @() @("-Decho.startupProfile=$env:RUNNER_TEMP\profile.txt") "$env:RUNNER_TEMP"
1..3 | ForEach-Object { Launch $d 9 }
$in = [IO.File]::ReadAllBytes("$env:RUNNER_TEMP\profile.txt"); $ms = New-Object IO.MemoryStream
$gz = New-Object IO.Compression.GZipStream($ms, [IO.Compression.CompressionLevel]::SmallestSize); $gz.Write($in, 0, $in.Length); $gz.Close()
$b = [Convert]::ToBase64String($ms.ToArray()); for ($i = 0; $i -lt $b.Length; $i += 4000) { Write-Host "PROF:$($b.Substring($i, [math]::Min(4000, $b.Length - $i)))" }
exit 0
