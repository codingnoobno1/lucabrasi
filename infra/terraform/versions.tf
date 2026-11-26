terraform {
  required_version = ">= 1.7.0"

  required_providers {
    azurerm = {
      source  = "hashicorp/azurerm"
      version = "~> 4.10"
    }
    random = {
      source  = "hashicorp/random"
      version = "~> 3.6"
    }
  }

  # Production Remote State (Recommended before live apply)
  # Create a tiny LRS storage account + container "tfstate" once, then initialize with:
  #   terraform init -backend-config="resource_group_name=rg-lucabrasi-tfstate" \
  #                  -backend-config="storage_account_name=<yourstateacct>" \
  #                  -backend-config="container_name=tfstate" \
  #                  -backend-config="key=prod.terraform.tfstate"
  #
  # backend "azurerm" {}
}
