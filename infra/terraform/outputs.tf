output "resource_group_name" {
  value       = azurerm_resource_group.main.name
  description = "Azure Resource Group containing Luca Brasi production infrastructure."
}

output "location" {
  value       = azurerm_resource_group.main.location
  description = "Azure region where infrastructure is deployed."
}

output "vm_name" {
  value       = azurerm_linux_virtual_machine.app.name
  description = "Production Linux VM name."
}

output "vm_size" {
  value       = azurerm_linux_virtual_machine.app.size
  description = "Production Linux VM SKU."
}

output "vm_architecture" {
  value       = var.vm_architecture
  description = "CPU architecture (x64 or Arm64)."
}

output "vm_principal_id" {
  value       = var.enable_managed_identity ? azurerm_linux_virtual_machine.app.identity[0].principal_id : null
  description = "SystemAssigned Managed Identity Principal ID for least-privilege Azure RBAC."
}

output "public_ip_address" {
  value       = azurerm_public_ip.vm.ip_address
  description = "Static Standard IPv4 Public IP address to point Cloudflare DNS A records to."
}

output "public_fqdn" {
  value       = azurerm_public_ip.vm.fqdn
  description = "Azure-assigned FQDN for the static public IP."
}

output "data_disk_id" {
  value       = azurerm_managed_disk.data.id
  description = "Persistent Managed Data Disk ID mounted at /var/lib/lucabrasi."
}

output "storage_account_name" {
  value       = var.enable_blob_storage ? azurerm_storage_account.media[0].name : null
  description = "Azure Storage Account name hosting product media and private PostgreSQL backups."
}

output "storage_blob_endpoint" {
  value       = var.enable_blob_storage ? azurerm_storage_account.media[0].primary_blob_endpoint : null
  description = "Primary Azure Blob Storage HTTPS endpoint."
}

output "storage_containers" {
  value = var.enable_blob_storage ? {
    product_images      = azurerm_storage_container.product_images[0].name
    product_videos      = azurerm_storage_container.product_videos[0].name
    promotional_banners = azurerm_storage_container.promotional_banners[0].name
    database_backups    = azurerm_storage_container.database_backups[0].name
  } : null
  description = "Provisioned Blob Storage containers (database-backups is strictly private)."
}

output "monthly_budget_name" {
  value       = var.enable_cost_alerts ? azurerm_consumption_budget_resource_group.monthly[0].name : null
  description = "Azure Consumption Budget name enforcing cost alerts."
}
