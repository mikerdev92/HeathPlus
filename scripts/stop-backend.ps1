# Stops the services started by start-backend.ps1 (only those processes, by their recorded ids).
$pidFile = Join-Path (Split-Path $PSScriptRoot -Parent) '.run/pids.json'
if (-not (Test-Path $pidFile)) { Write-Host 'Nothing to stop.'; return }
$pids = Get-Content $pidFile -Raw | ConvertFrom-Json
foreach ($p in $pids.PSObject.Properties) {
    try { Stop-Process -Id $p.Value -ErrorAction Stop; Write-Host "Stopped $($p.Name) ($($p.Value))" }
    catch { Write-Host "$($p.Name) ($($p.Value)) was not running" }
}
Remove-Item $pidFile
