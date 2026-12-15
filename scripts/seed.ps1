# Migrates, wipes and seeds the local database with linked sample data (dev/staging only).
#   .\scripts\seed.ps1            seed 20260101
#   .\scripts\seed.ps1 -Seed 7    another repeatable data set
#   .\scripts\seed.ps1 -WipeOnly  empty the tables
param([long]$Seed = 20260101, [switch]$WipeOnly)
$ErrorActionPreference = 'Stop'
$root = Split-Path $PSScriptRoot -Parent
. (Join-Path $PSScriptRoot 'local-env.ps1')
$argsLine = "--yes --seed $Seed" + $(if ($WipeOnly) { ' --wipe' } else { '' })
Push-Location (Join-Path $root 'backend')
# Gradle and Flyway log to stderr; Windows PowerShell would turn each line into an error under 'Stop'.
$ErrorActionPreference = 'Continue'
try {
    & .\gradlew.bat :tools:seeder:run "--args=$argsLine" --console=plain -q 2>&1 | ForEach-Object { "$_" }
    if ($LASTEXITCODE -ne 0) { throw "Seeder failed (exit $LASTEXITCODE)" }
} finally { Pop-Location }
