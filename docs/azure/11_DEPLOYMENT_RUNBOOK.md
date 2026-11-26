# 11 — Step-by-Step Production Deployment Runbook

> **Approval Gate:** Do NOT run Step 2 (`-ApproveSpend`) until budget & deployment approval is explicitly granted.

## Step 1 — Pre-Provisioning Checklist
1. Confirm Azure CLI is authenticated to `Azure subscription 1` (`69c3129e-7042-4dd1-9603-a2a8070380f9`):
   ```powershell
   az account show --output table
   ```
2. Re-run read-only VM availability & INR cost verification:
   ```powershell
   python infra/scripts/select-azure-vm.py --budget-inr 3500 --regions centralindia southindia westindia --reports-dir reports
   python infra/scripts/estimate-azure-cost.py
   ```
3. Copy `infra/terraform/terraform.tfvars.example` to `infra/terraform/terraform.tfvars` (gitignored) and populate:
   - `admin_ssh_public_key`: your `~/.ssh/id_ed25519.pub`
   - `admin_ssh_allowed_cidrs`: `["<YOUR_STATIC_IP>/32"]`
   - `domain_name`: `lucabrasiinternational.com`
   - `budget_contact_emails`: operations notification emails
4. (Recommended) Configure Azure remote state backend in `infra/terraform/versions.tf`.

## Step 2 — Provision Infrastructure (Approval Required)
```powershell
# Preview Terraform plan first (creates ZERO resources):
.\infra\scripts\deploy-production.ps1

# After reviewing plan & confirming monthly cost (INR 3,151.40 incl. GST), apply:
.\infra\scripts\deploy-production.ps1 -ApproveSpend
```
Record the Terraform outputs from `reports/terraform-outputs.json`:
- `public_ip_address`
- `storage_account_name`
- `storage_blob_endpoint`

## Step 3 — Cloudflare DNS & TLS Setup
1. In Cloudflare DNS for `lucabrasiinternational.com`:
   - `A` record `@` → `<public_ip_address>` (start **DNS-Only / grey cloud** briefly while Caddy obtains its initial Let's Encrypt TLS certificate, then enable **Proxied / orange cloud** with SSL mode **Full (strict)**!)
   - `A` record `www` → `<public_ip_address>`
2. Configure Cloudflare Cache Rules:
   - **Bypass cache** on `/admin*`, `/api/v1/*`, `/checkout*`.
   - **Cache Eligible** on `/_next/static/*`, `/products/*`, `/media/*`.

## Step 4 — Bootstrap Secrets & Deploy Containers on VM
1. SSH into VM (`ssh lucabrasiops@<public_ip_address>`) and verify persistent data disk is mounted:
   ```bash
   df -h /var/lib/lucabrasi
   cloud-init status --wait
   ```
2. Copy `deploy/` directory to `/opt/lucabrasi/deploy` and `chmod +x /opt/lucabrasi/deploy/scripts/*.sh`.
3. Create `/etc/lucabrasi/.env.production` from `deploy/.env.production.example` (`chmod 600`), filling in:
   - Strong random 32-char `DB_PASSWORD`
   - Strong 16+ char `APP_ADMIN_PASSWORD` (and optional `APP_ADMIN_TOTP_SECRET`)
   - `AZURE_STORAGE_ACCOUNT_NAME` & `AZURE_STORAGE_BLOB_ENDPOINT` from Step 2
   - Live `RAZORPAY_KEY_ID`, `RAZORPAY_KEY_SECRET`, `RAZORPAY_WEBHOOK_SECRET`
4. Authenticate Docker to GHCR (read-only PAT if packages are private) and run initial immutable rollout:
   ```bash
   /opt/lucabrasi/deploy/scripts/deploy.sh sha-<backend12> sha-<storefront12>
   ```
5. Register Razorpay Webhook in Razorpay Dashboard:
   - URL: `https://lucabrasiinternational.com/api/v1/payments/webhook`
   - Events: `payment.captured`, `payment.failed`
   - Secret: exact match with `RAZORPAY_WEBHOOK_SECRET`.

## Step 5 — Post-Launch Verification & First Backup
```powershell
.\infra\scripts\verify-deployment.ps1 -BaseUrl "https://lucabrasiinternational.com"
```
On the VM, run an immediate first backup & isolated restore drill:
```bash
/opt/lucabrasi/deploy/scripts/backup-postgres.sh
/opt/lucabrasi/deploy/scripts/restore-postgres.sh --blob daily/<latest>.dump
```
