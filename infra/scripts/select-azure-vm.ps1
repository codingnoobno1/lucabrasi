<#
.SYNOPSIS
  PowerShell wrapper for the Luca Brasi Dynamic Azure VM Availability & Cost-Selection Engine (read-only).
#>
param(
    [double]$BudgetInr = 3500,
    [string[]]$Regions = @("centralindia", "southindia", "westindia")
)

$ErrorActionPreference = "Stop"
$repoRoot = Resolve-Path (Join-Path $PSScriptRoot "..\..")
Push-Location $repoRoot
try {
    python "infra/scripts/select-azure-vm.py" --budget-inr $BudgetInr --regions @Regions --reports-dir "reports"
    Write-Host "`n=== Detailed Cost Comparison ===" -ForegroundColor Cyan
    python "infra/scripts/estimate-azure-cost.py"
} finally {
    Pop-Location
}
