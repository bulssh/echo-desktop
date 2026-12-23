$ErrorActionPreference = 'Stop'
$root = "$env:LOCALAPPDATA\bench"; $temp = $env:RUNNER_TEMP
Set-TimeZone -Id 'Tokyo Standard Time'
$msi = (Get-ChildItem "$temp\msi\*.msi")[0].FullName
$p = Start-Process msiexec -ArgumentList "/i `"$msi`" /qn" -Wait -PassThru
$dir = (Get-ChildItem "$env:LOCALAPPDATA\Echo Desktop", "$env:LOCALAPPDATA\Programs" -Filter 'Echo Desktop.exe' -Recurse -ErrorAction SilentlyContinue)[0].DirectoryName
Start-Process "$dir\Echo Desktop.exe"; Start-Sleep 15; Get-Process 'Echo Desktop' | Stop-Process -Force; Start-Sleep 1
$built = 'D:\a\echo-desktop\echo-desktop\app\build\compose\binaries\main-release\app\Echo Desktop'
$log = "$env:LOCALAPPDATA\EchoDesktop\logs\echo.log"
function Runs($label) {
  $ms = foreach ($i in 1..5) {
    Remove-Item $log -Force -ErrorAction SilentlyContinue
    Start-Process "$dir\Echo Desktop.exe"; Start-Sleep 5; Get-Process 'Echo Desktop' | Stop-Process -Force; Start-Sleep 1
    if ((Get-Content $log -Raw) -match 'main entered (\d+) ms') { $Matches[1] }
  }
  Write-Host "RESULT ${label}: main entered $($ms -join ' ')"
}
Runs 'build folder missing'
New-Item -ItemType Directory (Split-Path $built) -Force | Out-Null; New-Item -ItemType Junction $built -Target $dir | Out-Null
Runs 'build folder present'
cmd /c rmdir "$built"
Runs 'build folder missing again'
# Every file operation of one launch.
Invoke-WebRequest https://download.sysinternals.com/files/ProcessMonitor.zip -OutFile "$temp\pm.zip"; Expand-Archive "$temp\pm.zip" "$temp\pm"
$pm = "$temp\pm\Procmon64.exe"
Start-Process $pm -ArgumentList "/AcceptEula /Quiet /Minimized /BackingFile $temp\trace.pml"; Start-Sleep 5
Start-Process "$dir\Echo Desktop.exe"; Start-Sleep 5; Get-Process 'Echo Desktop' | Stop-Process -Force
Start-Process $pm -ArgumentList '/AcceptEula /Terminate' -Wait; Start-Sleep 3
Start-Process $pm -ArgumentList "/AcceptEula /Quiet /OpenLog $temp\trace.pml /SaveAs $temp\trace.csv" -Wait
$rows = Import-Csv "$temp\trace.csv" | Where-Object { $_.'Process Name' -eq 'Echo Desktop.exe' }
Write-Host "RESULT events: $($rows.Count)"
$rows | Group-Object Operation | Sort-Object Count -Descending | Select-Object -First 15 Count, Name | Format-Table | Out-String | Write-Host
$rows | Group-Object { ($_.Path -replace '[0-9a-f]{20,}', '#') } | Sort-Object Count -Descending | Select-Object -First 40 Count, Name | Format-Table -AutoSize | Out-String -Width 220 | Write-Host
$rows | Where-Object { $_.Path -like 'D:\*' } | Group-Object Operation, Result | Select-Object Count, Name | Format-Table | Out-String | Write-Host
exit 0
