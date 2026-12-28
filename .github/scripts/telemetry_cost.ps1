# Fails if telemetry writes while it is off, or nothing while it is on; prints what it costs.
param([Parameter(Mandatory)][string]$Exe, [int]$Rounds = 1)
$ErrorActionPreference = 'Stop'
$name = [IO.Path]::GetFileNameWithoutExtension($Exe)
$data = "$env:LOCALAPPDATA\$($name -replace ' ', '')"
$folder = "$data\dev-telemetry"
$log = (Get-ChildItem "$data\logs" -Filter *.log | Select-Object -First 1).FullName
# Same launch with telemetry on and off in turn, all warm: the difference is what it costs.
$cost = foreach ($round in 1..$Rounds) {
  foreach ($on in $true, $false) {
    Set-Content "$folder\config.json" "{`"enabled`": $("$on".ToLower())}"
    $before = (Get-Item "$folder\telemetry.db*" | ForEach-Object { "$($_.Name) $($_.Length) $($_.LastWriteTimeUtc.Ticks)" }) -join ';'
    $app = Start-Process $Exe -PassThru
    Start-Sleep -Seconds 8
    if ($app.HasExited) { throw "application exited early with telemetry $on" }
    $cpu = (Get-Process $name | Measure-Object -Property CPU -Sum).Sum
    $ram = (Get-Process $name | Measure-Object -Property WorkingSet64 -Sum).Sum / 1MB
    Stop-Process -Id $app.Id -Force
    Start-Sleep -Seconds 1
    $after = (Get-Item "$folder\telemetry.db*" | ForEach-Object { "$($_.Name) $($_.Length) $($_.LastWriteTimeUtc.Ticks)" }) -join ';'
    if ($on -eq ($before -eq $after)) { throw "telemetry $on, but the journal went from $before to $after" }
    $ms = @{}
    foreach ($step in "services ready", "first frame") {
      $ms[$step] = [int](Select-String -Path $log -Pattern "Startup: $step (\d+) ms" | Select-Object -Last 1).Matches[0].Groups[1].Value
    }
    [pscustomobject]@{ Telemetry = $on; ServicesMs = $ms["services ready"]; FirstFrameMs = $ms["first frame"]; CpuSeconds = [math]::Round($cpu, 2); RamMb = [math]::Round($ram) }
  }
}
$cost | Format-Table | Out-String | Write-Host
