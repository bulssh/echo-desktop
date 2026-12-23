$ErrorActionPreference = 'Stop'
$root = "$env:LOCALAPPDATA\bench"; $temp = $env:RUNNER_TEMP
Set-TimeZone -Id 'Romance Standard Time'
Rename-Item app\build\compose\binaries\main-release\app app-built
foreach ($name in @('new')) {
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
foreach ($v in @(@('nolink', '-XX:-AOTClassLinking'), @('home', '-Decho.trainHome=1'), @('homenolink', '-Decho.trainHome=1 -XX:-AOTClassLinking'), @('again', '-Decho.x=1'))) {
  $d = "$root\$($v[0])"
  robocopy "$root\new" $d /E /COPY:DAT /NFL /NDL /NJH /NJS | Out-Null
  Remove-Item "$d\app\app.aot" -Force
  $cfg = "$d\app\Echo Desktop.cfg"; $plain = Get-Content $cfg
  Set-Content $cfg (@($plain | Where-Object { $_ -notmatch 'AOTCache=' }) + 'java-options=-XX:AOTCacheOutput=$APPDIR\app.aot' + 'java-options=-Dcompose.aot.training-run=true' + @($v[1] -split ' ' | ForEach-Object { "java-options=$_" }))
  $p = Start-Process "$d\Echo Desktop.exe" -PassThru
  for ($i = 0; $i -lt 90 -and -not (Test-Path "$d\app\app.aot"); $i++) { Start-Sleep 1 }
  $null = $p.WaitForExit(20000); Start-Sleep 2
  Write-Host "$($v[0]): $((Get-Item "$d\app\app.aot").Length / 1MB) MB"
  # -XX:-AOTClassLinking belongs to the making of the cache only.
  Set-Content $cfg $plain
}
exit 0
