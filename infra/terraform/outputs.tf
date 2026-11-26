output "resource_group_name" {
  value = azurerm_resource_group.main.name
}

output "vm_name" {
  value = azurerm_linux_virtual_machine.app.name
}

output "vm_public_ip" {
  value = azurerm_public_ip.vm.ip_address
}

output "vm_fqdn" {
  value = azurerm_public_ip.vm.fqdn
}

output "admin_console_url" {
  value = "https://${azurerm_public_ip.vm.fqdn}/admin"
}
