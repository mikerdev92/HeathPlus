# Runs a k6 load test against the local stack (scripts/start-backend.ps1) and saves the results.
#   .\scripts\load-test.ps1 -Script app-mixed -Vus 500 -Hold 3m
#   .\scripts\load-test.ps1 -Script login -Rate 20
#   .\scripts\load-test.ps1 -Script admin -Vus 50
# Split one test over several load machines (each runs its share of -Vus; add up their results):
#   machine 1: .\scripts\load-test.ps1 -Vus 20000 -Segment 0:1/4 -BaseUrl https://api.example.com
#   machine 2: .\scripts\load-test.ps1 -Vus 20000 -Segment 1/4:2/4 -BaseUrl https://api.example.com   (and so on)
# Results: load/results/<time>-<script>-<vus>/ with k6's summary.json, the console summary and
# /api/admin/system/health snapshots (CPU, heap, DB pool, request counts per service) before and after.
param(
    [ValidateSet('app-mixed', 'admin', 'login')] [string]$Script = 'app-mixed',
    [int]$Vus = 100,
    [string]$Ramp = '1m',
    [string]$Hold = '3m',
    [int]$Users = 1000,
    [int]$Rate = 20,
    [double]$ThinkMin = 1,
    [double]$ThinkMax = 5,
    [string]$BaseUrl = 'http://localhost:8080',
    # k6 execution segment for distributed runs, e.g. 0:1/4. Empty = the whole test on this machine.
    [string]$Segment = ''
)
$ErrorActionPreference = 'Stop'
$root = Split-Path $PSScriptRoot -Parent

# Test accounts created by the seeder (local test values, not real credentials).
$props = @{}
Get-Content (Join-Path $root 'backend\tools\seeder\seed-accounts.properties') | Where-Object { $_ -match '^\s*([^#=]+?)\s*=\s*(.*)$' } |
    ForEach-Object { if ($_ -match '^\s*([^#=]+?)\s*=\s*(.*)$') { $props[$Matches[1]] = $Matches[2] } }

$k6 = (Get-Command k6 -ErrorAction SilentlyContinue).Source
if (-not $k6) { $k6 = 'C:\Program Files\k6\k6.exe' }
if (-not (Test-Path $k6)) { throw 'k6 not found: install it (winget install k6.k6)' }

$stamp = Get-Date -Format 'yyyyMMdd-HHmmss'
$tag = if ($Script -eq 'login') { "rate$Rate" } else { "vus$Vus" }
$out = Join-Path $root "load\results\$stamp-$Script-$tag"
New-Item -ItemType Directory -Force $out | Out-Null

function Save-Health([string]$name) {
    try {
        $login = Invoke-RestMethod -Method Post -Uri "$BaseUrl/api/auth/login" -ContentType 'application/json' `
            -Body (@{ email = $props['admin.email']; password = $props['admin.password'] } | ConvertTo-Json)
        $h = Invoke-RestMethod -Uri "$BaseUrl/api/admin/system/health" -Headers @{ Authorization = "Bearer $($login.data.accessToken)" }
        $h.data | ConvertTo-Json -Depth 5 | Set-Content -Encoding utf8 (Join-Path $out "health-$name.json")
    } catch { Write-Warning "health snapshot '$name' failed: $_" }
}

Save-Health 'before'
$env:BASE_URL = $BaseUrl
$env:APP_PASSWORD = $props['app.password']
$env:ADMIN_EMAIL = $props['admin.email']
$env:ADMIN_PASSWORD = $props['admin.password']
$k6Args = @('run', '--quiet', '--no-color', '--summary-export', (Join-Path $out 'summary.json'))
if ($Segment) { $k6Args += @('--execution-segment', $Segment) }
$k6Args += @(
    '-e', "VUS=$Vus", '-e', "RAMP=$Ramp", '-e', "HOLD=$Hold", '-e', "USERS=$Users", '-e', "RATE=$Rate", '-e', "DURATION=$Hold",
    '-e', "THINK_MIN=$ThinkMin", '-e', "THINK_MAX=$ThinkMax", (Join-Path $root "load\$Script.js"))
$ErrorActionPreference = 'Continue'
& $k6 @k6Args 2>&1 | ForEach-Object { "$_" } | Tee-Object -FilePath (Join-Path $out 'console.txt')
$code = $LASTEXITCODE
$ErrorActionPreference = 'Stop'
Save-Health 'after'
Remove-Item Env:APP_PASSWORD, Env:ADMIN_PASSWORD -ErrorAction SilentlyContinue
"k6 exit code $code (99 = a threshold failed). Results: $out"
