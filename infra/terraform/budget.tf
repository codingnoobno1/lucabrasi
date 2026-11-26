# Azure Consumption Budget alerts scoped strictly to the Luca Brasi resource group.
# Alerts fire at 50%, 75%, 90% actual spend and 100% forecasted spend against monthly_budget_inr.

resource "azurerm_consumption_budget_resource_group" "monthly" {
  count = var.enable_cost_alerts ? 1 : 0

  name              = "budget-${local.prefix}-monthly"
  resource_group_id = azurerm_resource_group.main.id
  amount            = var.monthly_budget_inr
  time_grain        = "Monthly"

  time_period {
    start_date = "${formatdate("YYYY-MM", timestamp())}-01T00:00:00Z"
  }

  notification {
    enabled        = true
    threshold      = 50.0
    operator       = "GreaterThanOrEqualTo"
    threshold_type = "Actual"
    contact_emails = var.budget_contact_emails
  }

  notification {
    enabled        = true
    threshold      = 75.0
    operator       = "GreaterThanOrEqualTo"
    threshold_type = "Actual"
    contact_emails = var.budget_contact_emails
  }

  notification {
    enabled        = true
    threshold      = 90.0
    operator       = "GreaterThanOrEqualTo"
    threshold_type = "Actual"
    contact_emails = var.budget_contact_emails
  }

  notification {
    enabled        = true
    threshold      = 100.0
    operator       = "GreaterThanOrEqualTo"
    threshold_type = "Forecasted"
    contact_emails = var.budget_contact_emails
  }

  lifecycle {
    ignore_changes = [time_period]
  }
}
