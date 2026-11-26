<#
.SYNOPSIS
  Luca Brasi International — Live Production HTTPS & Security Verification Script.
.DESCRIPTION
  Verifies all public storefront, API, admin auth, security headers, and blocked private routes
  against the deployed production domain and writes reports/deployment-validation.json.
#>
param(
    [Parameter(Mandatory = $true)]
    [string]$BaseUrl,
    [string]$ReportPath = "reports\deployment-validation.json"
)

$ErrorActionPreference = "Stop"
$Base = $BaseUrl.TrimEnd("/")
$Checks = @()

function Invoke-Check {
    param(
        [string]$Name,
        [string]$Url,
        [int[]]$ExpectedStatus,
        [string]$MustContain = "",
        [string]$RequiredHeader = ""
    )
    $sw = [System.Diagnostics.Stopwatch]::StartNew()
    $status = 0
    $body = ""
    $headers = @{}
    $err = $null
    try {
        $resp = Invoke-WebRequest -Uri $Url -Method Get -MaximumRedirection 0 -UseBasicParsing -TimeoutSec 20
        $status = [int]$resp.StatusCode
        $body = $resp.Content
        foreach ($k in $resp.Headers.Keys) { $headers[$k.ToLower()] = [string]$resp.Headers[$k] }
    } catch {
        if ($_.Exception.Response) {
            $status = [int]$_.Exception.Response.StatusCode
            foreach ($k in $_.Exception.Response.Headers.AllKeys) {
                $headers[$k.ToLower()] = [string]$_.Exception.Response.Headers[$k]
            }
        } else {
            $err = $_.Exception.Message
        }
    }
    $sw.Stop()

    $passed = ($ExpectedStatus -contains $status)
    if ($passed -and $MustContain -and ($body -notmatch $MustContain)) {
        $passed = $false
        $err = "Response body did not match '$MustContain'"
    }
    if ($passed -and $RequiredHeader -and (-not $headers.ContainsKey($RequiredHeader.ToLower()))) {
        $passed = $false
        $err = "Missing required header '$RequiredHeader'"
    }

    $script:Checks += [PSCustomObject]@{
        name        = $Name
        url         = $Url
        status_code = $status
        latency_ms  = $sw.ElapsedMilliseconds
        status      = if ($passed) { "Verified" } else { "Failed" }
        error       = $err
    }
}

Invoke-Check -Name "Storefront Homepage" -Url "$Base/" -ExpectedStatus @(200) -MustContain "Luca Brasi" -RequiredHeader "strict-transport-security"
Invoke-Check -Name "Storefront Health" -Url "$Base/api/health" -ExpectedStatus @(200) -MustContain '"UP"'
Invoke-Check -Name "Backend Health" -Url "$Base/api/v1/health" -ExpectedStatus @(200) -MustContain '"UP"'
Invoke-Check -Name "Actuator Readiness" -Url "$Base/actuator/health" -ExpectedStatus @(200) -MustContain '"UP"'
Invoke-Check -Name "Public Catalog API" -Url "$Base/api/v1/products" -ExpectedStatus @(200) -MustContain "bravura-oxford-oxblood"
Invoke-Check -Name "Public Categories API" -Url "$Base/api/v1/categories" -ExpectedStatus @(200)
Invoke-Check -Name "Admin Auth Redirect" -Url "$Base/admin" -ExpectedStatus @(302, 303)
Invoke-Check -Name "Admin Login Page" -Url "$Base/admin/login" -ExpectedStatus @(200) -RequiredHeader "cache-control"
Invoke-Check -Name "Block Swagger UI in Prod" -Url "$Base/swagger-ui/index.html" -ExpectedStatus @(404)
Invoke-Check -Name "Block Backup Container Publicly" -Url "$Base/media/database-backups/latest.dump" -ExpectedStatus @(404)

$failedCount = ($Checks | Where-Object { $_.status -eq "Failed" }).Count
$report = [PSCustomObject]@{
    generated_at_utc = (Get-Date).ToUniversalTime().ToString("o")
    target_base_url  = $Base
    overall_status   = if ($failedCount -eq 0) { "Verified" } else { "Failed" }
    passed_checks    = ($Checks.Count - $failedCount)
    failed_checks    = $failedCount
    checks           = $Checks
}

$outDir = Split-Path -Parent $ReportPath
if ($outDir -and -not (Test-Path $outDir)) { New-Item -ItemType Directory -Path $outDir | Out-Null }
$report | ConvertTo-Json -Depth 6 | Set-Content -Encoding UTF8 $ReportPath
$Checks | Format-Table name, status_code, latency_ms, status, error -AutoSize

if ($failedCount -gt 0) { exit 1 }
