# Medians of each start-up step, then where the threads are, in 5 ms samples. The archive is in place.
$ErrorActionPreference = 'Stop'
$log = "$env:LOCALAPPDATA\EchoDesktop\logs\echo.log"; $script:n = 0
New-Item -ItemType Directory C:\bench\logs -Force | Out-Null
robocopy 'app\build\compose\binaries\main-release\app\Echo Desktop' C:\bench\echo /E /NFL /NDL /NJH /NJS | Out-Null
Rename-Item app\build\compose\binaries\main-release\app app-built
$exe = 'C:\bench\echo\Echo Desktop.exe'
function Launch($until = 'first frame \d+ ms', $limit = 40) {
  if (Test-Path $log) { $script:n++; Move-Item $log "C:\bench\logs\$($script:n).log" }
  Start-Process $exe
  $text = ''; $end = (Get-Date).AddSeconds($limit)
  while ((Get-Date) -lt $end -and $text -notmatch $until) { Start-Sleep -Milliseconds 300; if (Test-Path $log) { $text = [string](Get-Content $log -Raw) } }
  Start-Sleep -Milliseconds 500
  Get-Process 'Echo Desktop' -ErrorAction SilentlyContinue | Stop-Process -Force; Start-Sleep -Milliseconds 800
  $text
}
Launch 'rchive (ready|not made)' 120 | Out-Null
Launch | Out-Null
$steps = 'main entered', 'logging ready', 'compose application', 'services ready', 'window created', 'window content', 'first frame'
$variants = [ordered]@{ before = '-Dskiko.rendering.laf.global=true'; after = '-Dbench=1' }
$rows = foreach ($i in 0..10) { foreach ($v in $variants.Keys) {
  $env:JAVA_TOOL_OPTIONS = $variants[$v]; $t = Launch
  if ($i) { [pscustomobject]@{ v = $v; ms = @($steps | ForEach-Object { if ($t -match "$_ (\d+) ms") { [int]$Matches[1] } else { -1 } }) } }
} }
foreach ($v in $variants.Keys) { for ($s = 0; $s -lt $steps.Count; $s++) {
  $x = @($rows | Where-Object v -eq $v | ForEach-Object { $_.ms[$s] } | Sort-Object); Write-Host "RESULT $($v.PadRight(7)) $($steps[$s].PadRight(20)) median $($x[4]) | $($x -join ' ')" } }
foreach ($i in 1..4) { $env:JAVA_TOOL_OPTIONS = "-Decho.startupProfile=C:\bench\logs\profile$i.txt"; Launch | Out-Null }
$env:JAVA_TOOL_OPTIONS = ''
python .github\scripts\startup_profile.py C:\bench\logs
# The samples themselves, to look at the other threads without running this again.
foreach ($i in 2..4) {
  tar -czf "C:\bench\p$i.tgz" -C C:\bench\logs "profile$i.txt"
  $b = [Convert]::ToBase64String([IO.File]::ReadAllBytes("C:\bench\p$i.tgz"))
  Write-Host "@@PROFILE $i"
  for ($o = 0; $o -lt $b.Length; $o += 4000) { Write-Host "@@B $($b.Substring($o, [math]::Min(4000, $b.Length - $o)))" }
}
