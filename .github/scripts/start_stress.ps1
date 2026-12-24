# Many launches in a row, to catch a start that hangs: without the archive, with it, and on one or two processors.
$ErrorActionPreference = 'Continue'
$log = "$env:LOCALAPPDATA\EchoDesktop\logs\echo.log"
New-Item -ItemType Directory C:\bench -Force | Out-Null
robocopy 'app\build\compose\binaries\main-release\app\Echo Desktop' C:\bench\echo /E /NFL /NDL /NJH /NJS | Out-Null
$exe = 'C:\bench\echo\Echo Desktop.exe'; $script:bad = 0
function Launch($mask, $until = 'first frame \d+ ms', $limit = 60) {
  Remove-Item $log -ErrorAction SilentlyContinue
  if ($mask) { Start-Process cmd.exe -WindowStyle Hidden -ArgumentList "/c start `"`" /affinity $mask `"$exe`"" } else { Start-Process $exe }
  $text = ''; $end = (Get-Date).AddSeconds($limit)
  while ((Get-Date) -lt $end -and $text -notmatch $until) { Start-Sleep -Milliseconds 250; if (Test-Path $log) { $text = [string](Get-Content $log -Raw) } }
  $ok = $text -match $until
  if (-not $ok) {
    $script:bad++; Write-Host "HANG mask=$mask"
    foreach ($q in Get-Process 'Echo Desktop' -ErrorAction SilentlyContinue) { & "$env:JAVA_HOME_25_X64\bin\jstack.exe" $q.Id 2>&1 | ForEach-Object { "STACK $_" } | Out-Host }
    $text -split "`n" | Select-Object -Last 20 | ForEach-Object { Write-Host "LOG $_" }
  }
  Get-Process 'Echo Desktop' -ErrorAction SilentlyContinue | Stop-Process -Force; Start-Sleep -Milliseconds 500
  if ($text -match 'first frame (\d+) ms') { [int]$Matches[1] } else { -1 }
}
function Series($name, $count, $mask) {
  $x = @(1..$count | ForEach-Object { Launch $mask } | Sort-Object)
  Write-Host "RESULT $name : $($x.Count) launches, $(@($x -lt 0).Count) hung, median $($x[[int]($count / 2)]) max $($x[-1])"
}
Series 'no archive, all processors' 20 0
Series 'no archive, 2 processors' 10 3
Series 'no archive, 1 processor' 10 1
$made = Launch 0 'rchive (ready|not made)' 150
Write-Host "RESULT archive: $(Test-Path C:\bench\echo\app\app.jsa)"
Series 'archive, all processors' 60 0
Series 'archive, 2 processors' 30 3
Series 'archive, 1 processor' 20 1
if ($script:bad) { exit 1 }
