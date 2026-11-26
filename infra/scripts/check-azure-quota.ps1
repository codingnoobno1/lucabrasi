<#
.SYNOPSIS
  Read-only Azure subscription authentication, Indian region, and vCPU quota check for Luca Brasi.
#>
param(
    [string[]]$Regions = @("centralindia", "southindia", "westindia")
)

$ErrorActionPreference = "Stop"
$env:AZURE_CORE_ENABLE_BROKER_ON_WINDOWS = "false"
$env:AZURE_CORE_LOGIN_EXPERIENCE_V2 = "off"

Write-Host "=== 1. Active Azure Account ===" -ForegroundColor Cyan
az account show --output table

Write-Host "`n=== 2. All Accessible Subscriptions ===" -ForegroundColor Cyan
az account list --output table

Write-Host "`n=== 3. Available Indian Regions ===" -ForegroundColor Cyan
az account list-locations --query "[?contains(name,'india')].{Name:name, DisplayName:displayName, RegionalDisplayName:regionalDisplayName}" --output table

foreach ($r in $Regions) {
    Write-Host "`n=== 4. Compute vCPU Quotas in $r ===" -ForegroundColor Cyan
    az vm list-usage --location $r --query "[?currentValue > 0 || name.value=='cores' || contains(name.value,'BS') || contains(name.value,'BASv2') || contains(name.value,'BSv2') || contains(name.value,'Bpsv2') || contains(name.value,'FSv2') || contains(name.value,'DADSv5') || contains(name.value,'DSv5')].{Quota:name.localizedValue, Used:currentValue, Limit:limit}" --output table
}
