# Builds the backend jars and starts every service in the background (gateway on :8080).
# Logs: .run/logs/<service>.log. Stop them with .\scripts\stop-backend.ps1.
#   .\scripts\start-backend.ps1               build, then start all
#   .\scripts\start-backend.ps1 -NoBuild      start the jars already built
#   .\scripts\start-backend.ps1 -HeapMb 1024  heap per service (default 512)
param([switch]$NoBuild, [int]$HeapMb = 512)
$ErrorActionPreference = 'Stop'
$root = Split-Path $PSScriptRoot -Parent
. (Join-Path $PSScriptRoot 'local-env.ps1')
if (-not $env:SPRING_PROFILES_ACTIVE) { $env:SPRING_PROFILES_ACTIVE = 'dev' }

$services = @(
    @{ Name = 'user-service'; Port = 8082 },
    @{ Name = 'auth-service'; Port = 8081 },
    @{ Name = 'notice-service'; Port = 8083 },
    @{ Name = 'shops-service'; Port = 8084 },
    @{ Name = 'finance-service'; Port = 8085 },
    @{ Name = 'staff-service'; Port = 8086 },
    @{ Name = 'products-service'; Port = 8087 },
    @{ Name = 'order-service'; Port = 8088 },
    @{ Name = 'store-service'; Port = 8089 },
    @{ Name = 'statistics-service'; Port = 8090 },
    @{ Name = 'admin-service'; Port = 8091 },
    @{ Name = 'media-service'; Port = 8092 },
    @{ Name = 'promotion-service'; Port = 8093 },
    @{ Name = 'warehouse-service'; Port = 8094 },
    @{ Name = 'notification-service'; Port = 8095 },
    @{ Name = 'gateway'; Port = 8080 }
)

if (-not $NoBuild) {
    Push-Location (Join-Path $root 'backend')
    try {
        $ErrorActionPreference = 'Continue'  # Gradle writes warnings to stderr
        & .\gradlew.bat ($services | ForEach-Object { ":services:$($_.Name):bootJar" }) --console=plain -q 2>&1 | ForEach-Object { "$_" }
        if ($LASTEXITCODE -ne 0) { throw "Build failed (exit $LASTEXITCODE)" }
        $ErrorActionPreference = 'Stop'
        if ($LASTEXITCODE -ne 0) { throw "Build failed" }
    } finally { Pop-Location }
}

$run = Join-Path $root '.run'
New-Item -ItemType Directory -Force (Join-Path $run 'logs') | Out-Null
$pids = @{}
foreach ($s in $services) {
    $jar = Get-ChildItem (Join-Path $root "backend/services/$($s.Name)/build/libs") -Filter '*.jar' |
        Where-Object { $_.Name -notlike '*-plain.jar' } | Select-Object -First 1
    if (-not $jar) { throw "No jar for $($s.Name); run without -NoBuild" }
    $log = Join-Path $run "logs/$($s.Name).log"
    $p = Start-Process java -ArgumentList @("-Xms$($HeapMb)m", "-Xmx$($HeapMb)m", '-XX:+UseG1GC', '-jar', $jar.FullName) `
        -RedirectStandardOutput $log -RedirectStandardError "$log.err" -WindowStyle Hidden -PassThru
    $pids[$s.Name] = $p.Id
    Write-Host ("{0,-20} pid {1,-6} port {2}  log {3}" -f $s.Name, $p.Id, $s.Port, $log)
}
$pids | ConvertTo-Json | Set-Content (Join-Path $run 'pids.json') -Encoding utf8

Write-Host 'Waiting for health checks...'
$deadline = (Get-Date).AddMinutes(3)
foreach ($s in $services) {
    do {
        try { $ok = (Invoke-WebRequest "http://localhost:$($s.Port)/actuator/health" -UseBasicParsing -TimeoutSec 3).StatusCode -eq 200 } catch { $ok = $false }
        if (-not $ok) { Start-Sleep -Seconds 2 }
    } until ($ok -or (Get-Date) -gt $deadline)
    Write-Host ("{0,-20} {1}" -f $s.Name, $(if ($ok) { 'UP' } else { 'NOT UP - see its log' }))
}
