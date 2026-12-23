# Compares the start-up of several copies of the packaged application, launched in turn.
param([Parameter(Mandatory)][string]$Root, [int]$Rounds = 8, [string[]]$Only)
$ErrorActionPreference = 'Stop'
$logs = "$env:LOCALAPPDATA\EchoDesktop\logs"
$steps = 'main entered', 'logging ready', 'services ready', 'compose application', 'window created', 'window content', 'first frame'
$variants = Get-ChildItem $Root -Directory | Where-Object { -not $Only -or $_.Name -in $Only }
$rows = foreach ($round in 0..$Rounds) {
  foreach ($v in $variants) {
    for ($i = 0; $i -lt 20 -and (Test-Path "$logs\echo.log"); $i++) { Remove-Item "$logs\*" -Force -ErrorAction SilentlyContinue; Start-Sleep -Milliseconds 100 }
    $app = Start-Process "$($v.FullName)\Echo Desktop.exe" -PassThru
    $deadline = (Get-Date).AddSeconds(40); $text = ''
    while ((Get-Date) -lt $deadline -and $text -notmatch 'first frame \d+ ms') {
      Start-Sleep -Milliseconds 300
      if (Test-Path "$logs\echo.log") { $text = Get-Content "$logs\echo.log" -Raw }
    }
    Start-Sleep -Milliseconds 1500
    # Opening it again while it runs hands over to the first one: how long that takes.
    $again = Measure-Command { Start-Process "$($v.FullName)\Echo Desktop.exe" -Wait }
    $procs = Get-Process 'Echo Desktop' -ErrorAction SilentlyContinue
    $cpu = ($procs | Measure-Object CPU -Sum).Sum
    $ram = ($procs | Measure-Object WorkingSet64 -Sum).Sum / 1MB
    $procs | Stop-Process -Force
    Start-Sleep -Milliseconds 700
    if ($round -eq 0) { continue } # Reads the files into the disk cache.
    $text = Get-Content "$logs\echo.log" -Raw -ErrorAction SilentlyContinue
    if ($text -notmatch 'first frame \d+ ms') { Write-Host "$($v.Name) $round no first frame: $($text.Length) $(Get-ChildItem $logs | Out-String)"; Write-Host ($text -split "`n" | Select-String 'Startup' | Out-String) }
    $row = [ordered]@{ Variant = $v.Name; Round = $round }
    foreach ($s in $steps) { $row[$s] = if ($text -match "$s (\d+) ms") { [int]$Matches[1] } else { $null } }
    $row['again'] = [int]$again.TotalMilliseconds; $row['cpu'] = [math]::Round($cpu, 2); $row['ram'] = [math]::Round($ram)
    [pscustomobject]$row
  }
}
function Median($values) { $s = @($values | Where-Object { $null -ne $_ } | Sort-Object); if ($s.Count) { $s[[int][math]::Floor(($s.Count - 1) / 2)] } }
$rows | Group-Object Variant | ForEach-Object {
  $g = $_.Group; $o = [ordered]@{ Variant = $_.Name; N = @($g | Where-Object 'first frame').Count }
  foreach ($s in $steps + 'again' + 'cpu' + 'ram') { $o[$s -replace ' (entered|ready|application)', ''] = Median $g.$s }
  $f = $g.'first frame' | Measure-Object -Minimum -Maximum
  $o['min'] = $f.Minimum; $o['max'] = $f.Maximum
  [pscustomobject]$o
} | Format-Table -AutoSize | Out-String -Width 200 | Write-Host
