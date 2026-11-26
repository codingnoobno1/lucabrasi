<#
.SYNOPSIS
  Luca Brasi International — Production Azure Provisioning Orchestrator (Approval-Gated + SKU Fallback).
.DESCRIPTION
  Runs read-only VM discovery & cost validation, verifies total monthly spend <= INR 3,500 (incl. 18% GST),
  creates a Terraform plan, and ONLY applies if -ApproveSpend is explicitly supplied.
  Handles Azure SkuNotAvailable / AllocationFailed cleanly by trying ranked eligible fallbacks while
  preserving Terraform state, Storage Accounts, and Persistent Data Disks.
#>
param(
    [switch]$ApproveSpend,
    [double]$MaxBudgetInr = 3500,
    [string]$TfVarsPath = "infra\terraform\terraform.tfvars"
)

$ErrorActionPreference = "Stop"
$RepoRoot = Resolve-Path (Join-Path $PSScriptRoot "..\..")
Set-Location $RepoRoot

Write-Host "[1/5] Running read-only Azure VM discovery and INR cost validation..." -ForegroundColor Cyan
python infra\scripts\select-azure-vm.py --budget-inr $MaxBudgetInr --regions centralindia southindia westindia --reports-dir reports
if ($LASTEXITCODE -ne 0) { throw "select-azure-vm.py failed." }

$selected = Get-Content "reports\selected-infrastructure.json" -Raw | ConvertFrom-Json
if (-not $selected.within_approved_budget) {
    throw "BLOCKED: No eligible >=2 vCPU / >=4 GiB non-Spot VM fits within INR $MaxBudgetInr/mo incl. 18% GST. Review reports/azure-cost-estimate.json and obtain explicit budget approval."
}

Write-Host ("Selected Primary: {0} ({1}, {2} vCPU / {3} GiB) in {4} — Est. INR {5}/mo incl. 18% GST" -f `
    $selected.vm_size, $selected.vm_architecture, $selected.vcpus, $selected.memory_gb, $selected.region, $selected.monthly_total_inr_incl_gst) -ForegroundColor Green

if (-not (Test-Path $TfVarsPath)) {
    throw "Missing $TfVarsPath. Copy infra\terraform\terraform.tfvars.example and populate your SSH public key and office IP CIDR."
}

if (-not (Get-Command terraform -ErrorAction SilentlyContinue)) {
    throw "Terraform CLI is not installed on PATH. Install Terraform >= 1.7.0 or run via GitHub Actions."
}

$candidates = @(@{
    region = $selected.region
    vm_size = $selected.vm_size
    vm_architecture = $selected.vm_architecture
})
foreach ($fb in $selected.fallback_candidates) {
    $candidates += @{
        region = $fb.region
        vm_size = $fb.sku
        vm_architecture = $fb.architecture
    }
}

Push-Location "infra\terraform"
try {
    Write-Host "[2/5] Initializing and validating Terraform..." -ForegroundColor Cyan
    terraform init -upgrade
    if ($LASTEXITCODE -ne 0) { throw "terraform init failed." }
    terraform validate
    if ($LASTEXITCODE -ne 0) { throw "terraform validate failed." }

    $primary = $candidates[0]
    Write-Host "[3/5] Generating Terraform plan (NO billable resources created yet)..." -ForegroundColor Cyan
    terraform plan `
        -var-file="terraform.tfvars" `
        -var="location=$($primary.region)" `
        -var="vm_size=$($primary.vm_size)" `
        -var="vm_architecture=$($primary.vm_architecture)" `
        -out="tfplan.out"
    if ($LASTEXITCODE -ne 0) { throw "terraform plan failed." }

    if (-not $ApproveSpend) {
        Write-Host ""
        Write-Host "[STOPPED] Plan generated cleanly without creating billable resources." -ForegroundColor Yellow
        Write-Host "Re-run with -ApproveSpend after reviewing the plan and monthly INR estimate to provision Azure resources." -ForegroundColor Yellow
        exit 0
    }

    Write-Host "[4/5] Applying approved Terraform infrastructure (with automatic SkuNotAvailable fallback)..." -ForegroundColor Cyan
    $applied = $false
    foreach ($cand in $candidates) {
        Write-Host "Attempting provisioning with $($cand.vm_size) ($($cand.vm_architecture)) in $($cand.region)..." -ForegroundColor Cyan
        $output = & terraform apply -auto-approve `
            -var-file="terraform.tfvars" `
            -var="location=$($cand.region)" `
            -var="vm_size=$($cand.vm_size)" `
            -var="vm_architecture=$($cand.vm_architecture)" 2>&1 | Out-String
        Write-Host $output
        if ($LASTEXITCODE -eq 0) {
            $applied = $true
            break
        }
        if ($output -match "SkuNotAvailable|AllocationFailed|ZonalAllocationFailed|OverconstrainedZonalAllocationRequest") {
            Write-Warning "Azure reported capacity/allocation failure for $($cand.vm_size) in $($cand.region). Preserving state/disks and trying next verified fallback candidate..."
            continue
        }
        throw "Terraform apply failed with non-capacity error. State and disks preserved."
    }

    if (-not $applied) {
        throw "All verified eligible VM candidates encountered Azure regional capacity exhaustion. No persistent resources were destroyed."
    }

    Write-Host "[5/5] Exporting Terraform outputs..." -ForegroundColor Green
    terraform output -json | Set-Content -Encoding UTF8 "..\..\reports\terraform-outputs.json"
} finally {
    Pop-Location
}
