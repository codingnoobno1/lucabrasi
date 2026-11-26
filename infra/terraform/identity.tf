# Least-privilege RBAC for the production VM SystemAssigned Managed Identity.
# Eliminates static storage account keys and long-lived SAS tokens on the VM.

resource "azurerm_role_assignment" "vm_blob_contributor" {
  count = var.enable_blob_storage && var.enable_managed_identity ? 1 : 0

  scope                = azurerm_storage_account.media[0].id
  role_definition_name = "Storage Blob Data Contributor"
  principal_id         = azurerm_linux_virtual_machine.app.identity[0].principal_id
}
