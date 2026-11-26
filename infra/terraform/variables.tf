variable "subscription_id" {
  type        = string
  description = "Target Azure Subscription ID (e.g. 69c3129e-7042-4dd1-9603-a2a8070380f9)."
}

variable "project_name" {
  type        = string
  default     = "lucabrasi"
  description = "Short lowercase project identifier used in Azure resource names."
}

variable "environment" {
  type        = string
  default     = "prod"
  description = "Deployment environment (dev, staging, prod)."

  validation {
    condition     = contains(["dev", "staging", "prod"], var.environment)
    error_message = "environment must be one of: dev, staging, prod."
  }
}

variable "location" {
  type        = string
  default     = "centralindia"
  description = "Azure region closest to Indian shoppers (verified optimal: centralindia)."
}

variable "vm_size" {
  type        = string
  default     = "Standard_B2als_v2"
  description = "Linux PAYG VM SKU (>=2 vCPU, >=4 GiB RAM). Verified eligible in centralindia: Standard_B2als_v2 (x64) or Standard_B2pls_v2 (Arm64)."
}

variable "vm_architecture" {
  type        = string
  default     = "x64"
  description = "CPU architecture matching vm_size: 'x64' (Standard_B2als_v2) or 'Arm64' (Standard_B2pls_v2)."

  validation {
    condition     = contains(["x64", "Arm64"], var.vm_architecture)
    error_message = "vm_architecture must be 'x64' or 'Arm64'."
  }
}

variable "availability_zone" {
  type        = string
  default     = "1"
  description = "Availability zone for the VM and disks (empty string disables explicit zone pinning)."
}

variable "domain_name" {
  type        = string
  default     = "lucabrasiinternational.com"
  description = "Primary public storefront domain served through Cloudflare + Caddy."
}

variable "admin_username" {
  type        = string
  default     = "lucabrasiops"
  description = "Non-root Linux administrator username for key-only SSH access."
}

variable "admin_ssh_public_key" {
  type        = string
  description = "Operator SSH public key (contents of ~/.ssh/id_ed25519.pub). Password auth is strictly disabled."
}

variable "admin_ssh_allowed_cidrs" {
  type        = list(string)
  description = "Explicit admin IP CIDRs allowed on TCP/22 (e.g. [\"203.0.113.10/32\"]). Never use 0.0.0.0/0 in production."

  validation {
    condition     = length(var.admin_ssh_allowed_cidrs) > 0 && !contains(var.admin_ssh_allowed_cidrs, "0.0.0.0/0") && !contains(var.admin_ssh_allowed_cidrs, "*")
    error_message = "admin_ssh_allowed_cidrs must contain at least one explicit CIDR and must never allow 0.0.0.0/0 or *."
  }
}

variable "os_disk_size_gb" {
  type        = number
  default     = 32
  description = "OS managed disk size in GiB (32 GiB Standard SSD E4 = INR 251.40/mo)."

  validation {
    condition     = var.os_disk_size_gb >= 30 && var.os_disk_size_gb <= 128
    error_message = "os_disk_size_gb must be between 30 and 128 GiB."
  }
}

variable "data_disk_size_gb" {
  type        = number
  default     = 32
  description = "Separate persistent Standard SSD data disk size in GiB mounted at /var/lib/lucabrasi for PostgreSQL, backups, and media."

  validation {
    condition     = var.data_disk_size_gb >= 16 && var.data_disk_size_gb <= 256
    error_message = "data_disk_size_gb must be between 16 and 256 GiB."
  }
}

variable "storage_replication_type" {
  type        = string
  default     = "LRS"
  description = "Azure Storage Account replication type (LRS for lowest cost, ZRS/GRS for higher durability)."

  validation {
    condition     = contains(["LRS", "ZRS", "GRS", "RAGRS"], var.storage_replication_type)
    error_message = "storage_replication_type must be one of LRS, ZRS, GRS, RAGRS."
  }
}

variable "monthly_budget_inr" {
  type        = number
  default     = 3500
  description = "Monthly Azure Consumption Budget cap in INR (default INR 3,500 including 18% GST buffer)."
}

variable "budget_contact_emails" {
  type        = list(string)
  default     = ["lucabrasiinternational@gmail.com"]
  description = "Email addresses notified when Azure spend reaches 50%, 75%, 90%, or 100% of monthly_budget_inr."
}

variable "enable_blob_storage" {
  type        = bool
  default     = true
  description = "Provision Azure Blob Storage account and containers for product media and private PostgreSQL backups."
}

variable "enable_managed_identity" {
  type        = bool
  default     = true
  description = "Enable SystemAssigned Managed Identity on the VM and grant least-privilege Blob Storage RBAC."
}

variable "enable_cost_alerts" {
  type        = bool
  default     = true
  description = "Provision Azure Consumption Budget alert rules on the production resource group."
}
