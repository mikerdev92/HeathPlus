# Saves each running service's OpenAPI document to docs/openapi/<service>.json (pretty-printed).
# Start the backend first (.\scripts\start-backend.ps1, dev profile).
#   .\scripts\export-openapi.ps1
$ErrorActionPreference = 'Stop'
$root = Split-Path $PSScriptRoot -Parent
$out = Join-Path $root 'docs/openapi'
New-Item -ItemType Directory -Force $out | Out-Null
$services = [ordered]@{
    'auth-service' = 8081; 'user-service' = 8082; 'notice-service' = 8083; 'shops-service' = 8084; 'finance-service' = 8085; 'staff-service' = 8086; 'products-service' = 8087; 'order-service' = 8088; 'store-service' = 8089; 'statistics-service' = 8090; 'admin-service' = 8091; 'media-service' = 8092; 'promotion-service' = 8093; 'warehouse-service' = 8094; 'notification-service' = 8095
}
$failed = 0
foreach ($name in $services.Keys) {
    $url = "http://127.0.0.1:$($services[$name])/v3/api-docs"
    try {
        $raw = (Invoke-WebRequest -Uri $url -UseBasicParsing -TimeoutSec 20).Content
        # Re-serialise so diffs between exports stay readable.
        $json = $raw | ConvertFrom-Json | ConvertTo-Json -Depth 100
        [IO.File]::WriteAllText((Join-Path $out "$name.json"), $json + "`n", (New-Object Text.UTF8Encoding $false))
        "$name -> docs/openapi/$name.json"
    } catch {
        Write-Warning "$name ($url): $($_.Exception.Message)"
        $failed++
    }
}
if ($failed) { exit 1 }
