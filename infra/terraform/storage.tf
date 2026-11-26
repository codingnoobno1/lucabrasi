resource "random_string" "storage_suffix" {
  count   = var.enable_blob_storage ? 1 : 0
  length  = 6
  upper   = false
  special = false
  numeric = true
}

resource "azurerm_storage_account" "media" {
  count = var.enable_blob_storage ? 1 : 0

  # Globally unique, 3-24 lowercase alphanumeric chars
  name                            = substr("st${var.project_name}${var.environment}${random_string.storage_suffix[0].result}", 0, 24)
  resource_group_name             = azurerm_resource_group.main.name
  location                        = azurerm_resource_group.main.location
  account_tier                    = "Standard"
  account_kind                    = "StorageV2"
  access_tier                     = "Hot"
  account_replication_type        = var.storage_replication_type
  https_traffic_only_enabled      = true
  min_tls_version                 = "TLS1_2"
  allow_nested_items_to_be_public = true
  shared_access_key_enabled       = true
  tags                            = local.tags

  blob_properties {
    delete_retention_policy {
      days = 14
    }
    container_delete_retention_policy {
      days = 7
    }
    cors_rule {
      allowed_headers    = ["*"]
      allowed_methods    = ["GET", "HEAD"]
      allowed_origins    = ["https://${var.domain_name}", "https://www.${var.domain_name}"]
      exposed_headers    = ["Content-Length", "Content-Type", "ETag"]
      max_age_in_seconds = 3600
    }
  }

  lifecycle {
    prevent_destroy = true
  }
}

# Public read-only blob access for storefront product imagery (or proxy via /media/** if locked down later)
resource "azurerm_storage_container" "product_images" {
  count                 = var.enable_blob_storage ? 1 : 0
  name                  = "product-images"
  storage_account_id    = azurerm_storage_account.media[0].id
  container_access_type = "blob"
}

resource "azurerm_storage_container" "product_videos" {
  count                 = var.enable_blob_storage ? 1 : 0
  name                  = "product-videos"
  storage_account_id    = azurerm_storage_account.media[0].id
  container_access_type = "blob"
}

resource "azurerm_storage_container" "promotional_banners" {
  count                 = var.enable_blob_storage ? 1 : 0
  name                  = "promotional-banners"
  storage_account_id    = azurerm_storage_account.media[0].id
  container_access_type = "blob"
}

# Strictly PRIVATE container for encrypted/checksummed PostgreSQL dumps — never publicly readable!
resource "azurerm_storage_container" "database_backups" {
  count                 = var.enable_blob_storage ? 1 : 0
  name                  = "database-backups"
  storage_account_id    = azurerm_storage_account.media[0].id
  container_access_type = "private"
}

# Automated lifecycle hygiene: keep daily dumps 14 days, weekly 35 days, monthly 100 days
resource "azurerm_storage_management_policy" "backup_lifecycle" {
  count              = var.enable_blob_storage ? 1 : 0
  storage_account_id = azurerm_storage_account.media[0].id

  rule {
    name    = "expire-daily-db-backups"
    enabled = true
    filters {
      prefix_match = ["database-backups/daily/"]
      blob_types   = ["blockBlob"]
    }
    actions {
      base_blob {
        delete_after_days_since_modification_greater_than = 14
      }
    }
  }

  rule {
    name    = "expire-weekly-db-backups"
    enabled = true
    filters {
      prefix_match = ["database-backups/weekly/"]
      blob_types   = ["blockBlob"]
    }
    actions {
      base_blob {
        delete_after_days_since_modification_greater_than = 35
      }
    }
  }

  rule {
    name    = "expire-monthly-db-backups"
    enabled = true
    filters {
      prefix_match = ["database-backups/monthly/"]
      blob_types   = ["blockBlob"]
    }
    actions {
      base_blob {
        delete_after_days_since_modification_greater_than = 100
      }
    }
  }
}
