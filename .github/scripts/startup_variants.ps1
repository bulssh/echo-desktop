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
# Where the time goes.
$d = "$temp\profile"; robocopy "$root\new" $d /E /COPY:DAT /NFL /NDL /NJH /NJS | Out-Null
Add-Content "$d\app\Echo Desktop.cfg" "java-options=-Decho.startupProfile=$temp\profile.txt"
1..3 | ForEach-Object { Start-Process "$d\Echo Desktop.exe"; Start-Sleep 8; Get-Process 'Echo Desktop' | Stop-Process -Force; Start-Sleep 1 }
$in = [IO.File]::ReadAllBytes("$temp\profile.txt"); $ms = New-Object IO.MemoryStream
$gz = New-Object IO.Compression.GZipStream($ms, [IO.Compression.CompressionLevel]::SmallestSize); $gz.Write($in, 0, $in.Length); $gz.Close()
$b = [Convert]::ToBase64String($ms.ToArray()); for ($i = 0; $i -lt $b.Length; $i += 4000) { Write-Host "PROF:$($b.Substring($i, [math]::Min(4000, $b.Length - $i)))" }
exit 0
