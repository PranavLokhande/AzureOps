terraform {
  required_version = ">= 1.6"
  required_providers {
    azurerm = {
      source = "hashicorp/azurerm"
      version = "~> 4.0"
    }
  }
}
provider "azurerm" {
  features {}
  subscription_id = var.subscription_id
}
variable "subscription_id" { type = string }
variable "location" {
  type = string
  default = "centralindia"
}
variable "name_prefix" {
  type = string
  default = "azureops-demo"
}
variable "acr_name" {
  type = string
  description = "Globally unique 5-50 alphanumeric characters"
}
variable "node_size" {
  type = string
  default = "Standard_D4s_v5"
}
resource "azurerm_resource_group" "main" {
  name = "${var.name_prefix}-rg"
  location = var.location
}
resource "azurerm_container_registry" "main" {
  name = var.acr_name
  resource_group_name = azurerm_resource_group.main.name
  location = azurerm_resource_group.main.location
  sku = "Basic"
  admin_enabled = false
}
resource "azurerm_log_analytics_workspace" "main" {
  name = "${var.name_prefix}-logs"
  resource_group_name = azurerm_resource_group.main.name
  location = azurerm_resource_group.main.location
  sku = "PerGB2018"
  retention_in_days = 30
}
resource "azurerm_kubernetes_cluster" "main" {
  name = "${var.name_prefix}-aks"
  location = azurerm_resource_group.main.location
  resource_group_name = azurerm_resource_group.main.name
  dns_prefix = var.name_prefix
  sku_tier = "Free"
  default_node_pool {
    name = "system"
    node_count = 2
    vm_size = var.node_size
  }
  identity { type = "SystemAssigned" }
  oms_agent {
    log_analytics_workspace_id = azurerm_log_analytics_workspace.main.id
    msi_auth_for_monitoring_enabled = true
  }
  network_profile {
    network_plugin = "azure"
    network_plugin_mode = "overlay"
  }
  role_based_access_control_enabled = true
}
resource "azurerm_role_assignment" "acrpull" {
  scope = azurerm_container_registry.main.id
  role_definition_name = "AcrPull"
  principal_id = azurerm_kubernetes_cluster.main.kubelet_identity[0].object_id
}
output "resource_group" { value = azurerm_resource_group.main.name }
output "cluster_name" { value = azurerm_kubernetes_cluster.main.name }
output "registry" { value = azurerm_container_registry.main.login_server }
output "registry_name" { value = azurerm_container_registry.main.name }

output "log_analytics_workspace" { value = azurerm_log_analytics_workspace.main.name }
