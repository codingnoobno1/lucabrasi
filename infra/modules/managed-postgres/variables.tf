variable "server_name" {
  type        = string
  description = "Globally unique PostgreSQL Flexible Server name."
}

variable "resource_group_name" {
  type        = string
  description = "Existing resource group; no production environment is selected by this module."
}

variable "location" {
  type        = string
  description = "Azure region selected for the future deployment."
}

variable "delegated_subnet_id" {
  type        = string
  description = "Existing subnet delegated to Microsoft.DBforPostgreSQL/flexibleServers."
}

variable "private_dns_zone_id" {
  type        = string
  description = "Existing PostgreSQL private DNS zone linked to the application network."
}

variable "administrator_login" {
  type        = string
  description = "Bootstrap administrator; applications must use a separate least-privilege account."
}

variable "administrator_password" {
  type        = string
  sensitive   = true
  description = "Bootstrap password supplied securely; Terraform state contains this value."
}

variable "sku_name" {
  type        = string
  description = "Azure PostgreSQL SKU selected after checking availability and cost."
}

variable "storage_mb" {
  type        = number
  default     = 32768
  description = "Allocated storage in MiB; Azure service limits and regional SKU support apply."
}

variable "backup_retention_days" {
  type        = number
  default     = 7
  description = "Managed service backup retention; review recovery requirements and cost."
}
