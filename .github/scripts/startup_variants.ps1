$ErrorActionPreference = 'Stop'
$root = "$env:LOCALAPPDATA\bench"; $temp = $env:RUNNER_TEMP
Set-TimeZone -Id 'Tokyo Standard Time'
$msi = (Get-ChildItem "$temp\msi\*.msi")[0].FullName
$p = Start-Process msiexec -ArgumentList "/i `"$msi`" /qn" -Wait -PassThru
$dir = (Get-ChildItem "$env:LOCALAPPDATA\Echo Desktop", "$env:LOCALAPPDATA\Programs" -Filter 'Echo Desktop.exe' -Recurse -ErrorAction SilentlyContinue)[0].DirectoryName
function Look($f) {
  $ms = 1..3 | ForEach-Object { $b = $null; [GC]::Collect(); [int](Measure-Command { $s = [IO.File]::Open($f, 'Open', 'Read', 'ReadWrite'); $b = [byte[]]::new(1048576); while ($s.Read($b, 0, $b.Length) -gt 0) { }; $s.Close() }).TotalMilliseconds }
  Write-Host "$f read $($ms -join ' ') ms, attributes $((Get-Item $f -Force).Attributes)"
  Write-Host ((compact.exe /q $f | Select-Object -Last 4) -join ' | ')
  Write-Host ((fsutil file queryextents $f | Measure-Object).Count) extents
}
Look "$dir\app\app.aot"; Look "$dir\runtime\lib\modules"
Get-CimInstance Win32_Volume | ForEach-Object { Write-Host "$($_.DriveLetter) $($_.FileSystem) compressed=$($_.Compressed)" }
Start-Process "$dir\Echo Desktop.exe"; Start-Sleep 15; Get-Process 'Echo Desktop' | Stop-Process -Force; Start-Sleep 1
foreach ($v in 'robocopy', 'rewritten') { robocopy $dir "$root\$v" /E /COPY:DAT /NFL /NDL /NJH /NJS | Out-Null }
# The same bytes, written again by a normal program.
$f = "$root\rewritten\app\app.aot"; $bytes = [IO.File]::ReadAllBytes($f); Remove-Item $f -Force; [IO.File]::WriteAllBytes($f, $bytes)
New-Item -ItemType Junction "$root\installed" -Target $dir | Out-Null
foreach ($v in 'installed', 'robocopy', 'rewritten') { Look "$root\$v\app\app.aot" }
exit 0
