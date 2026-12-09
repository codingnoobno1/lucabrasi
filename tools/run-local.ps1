param(
    [switch]$CheckConfig,
    [string]$MavenCommand
)

$ErrorActionPreference = 'Stop'
$projectDirectory = (Resolve-Path -LiteralPath (Join-Path $PSScriptRoot '..')).Path
$environmentFile = Join-Path $projectDirectory '.env'

if (Test-Path -LiteralPath $environmentFile) {
    foreach ($line in [System.IO.File]::ReadAllLines($environmentFile)) {
        $entry = $line.Trim()
        if (-not $entry -or $entry.StartsWith('#')) { continue }
        $parts = $entry -split '=', 2
        if ($parts.Length -ne 2 -or $parts[0].Trim() -notmatch '^[A-Za-z_][A-Za-z0-9_]*$') {
            throw 'The .env file contains an invalid assignment. Use NAME=value lines.'
        }
        $name = $parts[0].Trim()
        $value = $parts[1].Trim()
        if ($value.Length -ge 2 -and (($value.StartsWith('"') -and $value.EndsWith('"')) -or
                ($value.StartsWith("'") -and $value.EndsWith("'")))) {
            $value = $value.Substring(1, $value.Length - 2)
        }
        [Environment]::SetEnvironmentVariable($name, $value, 'Process')
    }
}

if ($CheckConfig) {
    $configured = -not [string]::IsNullOrWhiteSpace($env:RAZORPAY_KEY_ID) -and
        -not [string]::IsNullOrWhiteSpace($env:RAZORPAY_KEY_SECRET)
    $mode = if ($env:RAZORPAY_KEY_ID -like 'rzp_live_*') { 'LIVE' } elseif ($env:RAZORPAY_KEY_ID -like 'rzp_test_*') { 'TEST' } else { 'UNKNOWN' }
    $webhookConfigured = -not [string]::IsNullOrWhiteSpace($env:RAZORPAY_WEBHOOK_SECRET)
    Write-Output "Razorpay credentials loaded: $configured; mode: $mode"
    Write-Output "Razorpay webhook secret loaded: $webhookConfigured"
    if (-not $configured) { exit 1 }
    exit 0
}

if (-not $env:JAVA_HOME) {
    $javaDirectory = Join-Path $env:ProgramFiles 'Microsoft'
    if (Test-Path -LiteralPath $javaDirectory) {
        $jdk = Get-ChildItem -LiteralPath $javaDirectory -Directory -Filter 'jdk-21*' | Sort-Object Name -Descending | Select-Object -First 1
        if ($jdk) { $env:JAVA_HOME = $jdk.FullName }
    }
}
if (-not $MavenCommand) {
    $installedMaven = Get-Command -Name 'mvn.cmd', 'mvn' -CommandType Application -ErrorAction SilentlyContinue | Select-Object -First 1
    if ($installedMaven) { $MavenCommand = $installedMaven.Source }
    else {
        $chocolateyDirectory = if ($env:ChocolateyInstall) { $env:ChocolateyInstall } else { Join-Path $env:ProgramData 'chocolatey' }
        $mavenDirectory = Join-Path $chocolateyDirectory 'lib\maven'
        if (Test-Path -LiteralPath $mavenDirectory) {
            $maven = Get-ChildItem -LiteralPath $mavenDirectory -Directory -Filter 'apache-maven-*' | Sort-Object Name -Descending | Select-Object -First 1
            if ($maven) { $MavenCommand = Join-Path $maven.FullName 'bin\mvn.cmd' }
        }
    }
}
if (-not $MavenCommand) { throw 'Install Maven on PATH or pass -MavenCommand with its executable path.' }

Push-Location -LiteralPath $projectDirectory
try {
    & $MavenCommand 'spring-boot:run'
    $applicationExitCode = $LASTEXITCODE
} finally { Pop-Location }
exit $applicationExitCode
