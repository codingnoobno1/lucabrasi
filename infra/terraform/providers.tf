provider "azurerm" {
  subscription_id = var.subscription_id

  features {
    resource_group {
      prevent_deletion_if_contains_resources = true
    }
    virtual_machine {
      delete_os_disk_on_deletion     = false
      graceful_shutdown              = true
      skip_shutdown_and_force_delete = false
    }
  }
}
