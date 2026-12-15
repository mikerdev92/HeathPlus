# Loads the repository's .env into this PowerShell session (dot-source it):  . .\scripts\local-env.ps1
$envFile = Join-Path (Split-Path $PSScriptRoot -Parent) '.env'
if (-not (Test-Path $envFile)) { throw "No .env found. Copy .env.example to .env and fill it in." }
foreach ($line in Get-Content $envFile -Encoding UTF8) {
    if ($line -match '^\s*#' -or $line -notmatch '=') { continue }
    $name, $value = $line -split '=', 2
    [Environment]::SetEnvironmentVariable($name.Trim(), $value.Trim(), 'Process')
}
Write-Host "Loaded $envFile"
