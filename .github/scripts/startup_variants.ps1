$ErrorActionPreference = 'Stop'
$root = "$env:LOCALAPPDATA\bench"; $temp = $env:RUNNER_TEMP
Set-TimeZone -Id 'Romance Standard Time'
Rename-Item app\build\compose\binaries\main-release\app app-built
foreach ($name in 'main', 'new') {
  $msi = (Get-ChildItem "$temp\msi\$name\*.msi")[0].FullName
  Write-Host "== $name $msi $((Get-Item $msi).Length / 1MB) MB"
  $p = Start-Process msiexec -ArgumentList "/i `"$msi`" /qn" -Wait -PassThru
  if ($p.ExitCode -ne 0) { throw "install failed: $($p.ExitCode)" }
  $exe = (Get-ChildItem "$env:LOCALAPPDATA\Echo Desktop", "$env:LOCALAPPDATA\Programs" -Filter 'Echo Desktop.exe' -Recurse -ErrorAction SilentlyContinue)[0]
  Get-ChildItem "$($exe.DirectoryName)\app\*.jar" | Select-Object -First 3 | ForEach-Object { Write-Host "$($_.Name) $($_.LastWriteTimeUtc.ToString('o'))" }
  if ($name -eq 'new') {
    Get-ChildItem app\build\compose\binaries\main-release\app-built\*\app\*.jar | Select-Object -First 3 | ForEach-Object { Write-Host "built $($_.Name) $($_.LastWriteTimeUtc.ToString('o'))" }
    Get-Content "$($exe.DirectoryName)\app\Echo Desktop.cfg" | Where-Object { $_ -notmatch 'classpath' } | Write-Host
  }
  # A first launch, as after an installation.
  Start-Process $exe.FullName; Start-Sleep 20; Get-Process 'Echo Desktop' | Stop-Process -Force; Start-Sleep 2
  robocopy $exe.DirectoryName "$root\$name" /E /COPY:DAT /NFL /NDL /NJH /NJS | Out-Null
  $env:JAVA_TOOL_OPTIONS = if ($name -eq 'new') { "-Xlog:aot:file=$temp\log-$name.txt" } else { "-Xlog:cds:file=$temp\log-$name.txt" }
  $p = Start-Process $exe.FullName -PassThru; Start-Sleep 12
  Get-Process 'Echo Desktop' | Stop-Process -Force; Start-Sleep 1; $env:JAVA_TOOL_OPTIONS = ''
  Get-Content "$temp\log-$name.txt" | Where-Object { $_ -match 'warning|error|mismatch|handling|graph|relocat|alternative' } | Select-Object -First 12 | Write-Host
  Get-Content "$env:LOCALAPPDATA\EchoDesktop\logs\echo.log" | Where-Object { $_ -match 'cache|Startup' } | Write-Host
  $p = Start-Process msiexec -ArgumentList "/x `"$msi`" /qn" -Wait -PassThru
}
# What the start of Java itself costs.
Write-Host "Defender: $((Get-MpComputerStatus -ErrorAction SilentlyContinue).RealTimeProtectionEnabled)  $((Get-CimInstance Win32_Processor)[0].Name)"
1..3 | ForEach-Object { Write-Host "read app.aot: $((Measure-Command { [IO.File]::ReadAllBytes("$root\new\app\app.aot") }).TotalMilliseconds) ms" }
robocopy "$root\new" "$root\reloc1" /E /COPY:DAT /NFL /NDL /NJH /NJS | Out-Null
$cfg = "$root\reloc1\app\Echo Desktop.cfg"; Set-Content $cfg (Get-Content $cfg | Where-Object { $_ -notmatch 'ArchiveRelocationMode' })
foreach ($v in 'new', 'reloc1', 'new', 'reloc1') {
  Remove-Item "$temp\t.txt" -ErrorAction SilentlyContinue
  $env:JAVA_TOOL_OPTIONS = "-Xlog:aot*=info,cds*=info,startuptime=info,init=info,gc+init=info,module*=info,class+load=info:file=$temp\t.txt:uptime,tags"
  Start-Process "$root\$v\Echo Desktop.exe"; Start-Sleep 6; Get-Process 'Echo Desktop' | Stop-Process -Force; Start-Sleep 1; $env:JAVA_TOOL_OPTIONS = ''
  Write-Host "== timeline $v"
  $last = 0.0; $prev = ''
  Get-Content "$temp\t.txt" | ForEach-Object { if ($_ -match '^\[(\d+\.\d+)s\]') { $t = [double]$Matches[1]; if ($t - $last -ge 0.012 -and $t -lt 2) { Write-Host ("+{0:N3} at {1:N3}: {2}  ->  {3}" -f ($t - $last), $t, $prev, $_.Substring(0, [math]::Min(130, $_.Length))) }; $last = $t; $prev = $_.Substring(0, [math]::Min(110, $_.Length)) } }
}
exit 0
