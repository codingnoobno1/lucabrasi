variable "project_name" {
  type        = string
  default     = "lucabrasi"
  description = "Resource naming prefix"
}

variable "environment" {
  type        = string
  default     = "prod"
  description = "Deployment environment (dev, staging, prod)"
}

variable "location" {
  type        = string
  default     = "centralindia"
  description = "Azure region closest to India shoppers (centralindia or southindia)"
}

variable "vm_size" {
  type        = string
  default     = "Standard_B1ms"
  description = "Cheapest Azure VM SKUs: Standard_B1s (1vCPU/1GiB, Free-Tier eligible ~$7.6/mo) or Standard_B1ms (1vCPU/2GiB ~$15/mo, recommended for Spring Boot + Postgres)"
}

variable "os_disk_type" {
  type        = string
  default     = "StandardSSD_LRS"
  description = "Managed disk tier (Standard_LRS cheapest or StandardSSD_LRS balanced)"
}

variable "admin_username" {
  type    = string
  default = "lucabrasiops"
}

variable "ssh_public_key" {
  type        = string
  description = "Operator SSH public key (e.g. contents of ~/.ssh/id_ed25519.pub)"
}

variable "admin_ssh_cidr" {
  type        = string
  description = "Restrict SSH port 22 strictly to your IP CIDR (e.g. 203.0.113.10/32)"
}
