// HealthPLUS Azure infrastructure (one resource group per environment).
//   az deployment group create -g rg-healthplus-dev -f infra/bicep/main.bicep -p infra/bicep/parameters/dev.bicepparam

targetScope = 'resourceGroup'

@allowed(['dev', 'staging', 'prod'])
param env string
param location string = resourceGroup().location
@description('Short globally-unique prefix, lowercase letters/digits.')
param prefix string = 'hplus'
param sqlAdminLogin string
@secure()
param sqlAdminPassword string
@description('Entra ID group object id that administers Azure SQL.')
param sqlEntraAdminObjectId string
param sqlEntraAdminName string

var isProd = env == 'prod'
var name = '${prefix}-${env}'
var compactName = toLower(replace('${prefix}${env}', '-', ''))
var tags = { project: 'healthplus', env: env }

// ---------- Observability ----------
resource logs 'Microsoft.OperationalInsights/workspaces@2023-09-01' = {
  name: 'log-${name}'
  location: location
  tags: tags
  properties: { sku: { name: 'PerGB2018' }, retentionInDays: isProd ? 90 : 30 }
}

resource appInsights 'Microsoft.Insights/components@2020-02-02' = {
  name: 'appi-${name}'
  location: location
  kind: 'web'
  tags: tags
  properties: { Application_Type: 'web', WorkspaceResourceId: logs.id }
}

// ---------- Containers ----------
resource acr 'Microsoft.ContainerRegistry/registries@2023-07-01' = {
  name: 'acr${compactName}'
  location: location
  tags: tags
  sku: { name: isProd ? 'Premium' : 'Standard' }
  properties: { adminUserEnabled: false }
}

resource aks 'Microsoft.ContainerService/managedClusters@2024-05-01' = {
  name: 'aks-${name}'
  location: location
  tags: tags
  identity: { type: 'SystemAssigned' }
  sku: { name: 'Base', tier: isProd ? 'Standard' : 'Free' }
  properties: {
    dnsPrefix: 'aks-${name}'
    enableRBAC: true
    aadProfile: { managed: true, enableAzureRBAC: true }
    agentPoolProfiles: [
      {
        name: 'system'
        mode: 'System'
        vmSize: isProd ? 'Standard_D4ds_v5' : 'Standard_D2ds_v5'
        count: isProd ? 3 : 1
        enableAutoScaling: true
        minCount: isProd ? 3 : 1
        maxCount: isProd ? 20 : 3
        availabilityZones: isProd ? ['1', '2', '3'] : []
        osType: 'Linux'
      }
    ]
    networkProfile: { networkPlugin: 'azure', networkPolicy: 'azure', loadBalancerSku: 'standard' }
    addonProfiles: {
      azureKeyvaultSecretsProvider: { enabled: true, config: { enableSecretRotation: 'true' } }
      omsagent: { enabled: true, config: { logAnalyticsWorkspaceResourceID: logs.id } }
    }
    oidcIssuerProfile: { enabled: true }
    securityProfile: { workloadIdentity: { enabled: true } }
  }
}

// AKS kubelet can pull from ACR
resource acrPull 'Microsoft.Authorization/roleAssignments@2022-04-01' = {
  name: guid(acr.id, aks.id, 'acrpull')
  scope: acr
  properties: {
    principalId: aks.properties.identityProfile.kubeletidentity.objectId
    principalType: 'ServicePrincipal'
    roleDefinitionId: subscriptionResourceId('Microsoft.Authorization/roleDefinitions', '7f951dda-4ed3-4680-a7ca-43fe172d538d')
  }
}

// ---------- Secrets ----------
resource kv 'Microsoft.KeyVault/vaults@2023-07-01' = {
  name: 'kv-${name}'
  location: location
  tags: tags
  properties: {
    tenantId: subscription().tenantId
    sku: { family: 'A', name: 'standard' }
    enableRbacAuthorization: true
    enableSoftDelete: true
    enablePurgeProtection: isProd ? true : null
  }
}

// ---------- Data ----------
resource sql 'Microsoft.Sql/servers@2023-08-01-preview' = {
  name: 'sql-${name}'
  location: location
  tags: tags
  properties: {
    administratorLogin: sqlAdminLogin
    administratorLoginPassword: sqlAdminPassword
    minimalTlsVersion: '1.2'
    publicNetworkAccess: isProd ? 'Disabled' : 'Enabled'
    administrators: {
      administratorType: 'ActiveDirectory'
      login: sqlEntraAdminName
      sid: sqlEntraAdminObjectId
      tenantId: subscription().tenantId
      azureADOnlyAuthentication: false
    }
  }
}

// One database per service. Prod: Business Critical (zone-redundant, built-in read replica).
var databases = ['healthplus_auth', 'healthplus_users']
resource sqlDbs 'Microsoft.Sql/servers/databases@2023-08-01-preview' = [for db in databases: {
  parent: sql
  name: db
  location: location
  tags: tags
  sku: isProd ? { name: 'BC_Gen5', tier: 'BusinessCritical', capacity: 4 } : { name: 'GP_S_Gen5', tier: 'GeneralPurpose', capacity: 2 }
  properties: {
    zoneRedundant: isProd
    readScale: isProd ? 'Enabled' : 'Disabled'
    autoPauseDelay: isProd ? -1 : 60
  }
}]

resource redis 'Microsoft.Cache/redis@2024-03-01' = {
  name: 'redis-${name}'
  location: location
  tags: tags
  zones: isProd ? ['1', '2', '3'] : []
  properties: {
    sku: isProd ? { name: 'Premium', family: 'P', capacity: 1 } : { name: 'Standard', family: 'C', capacity: 1 }
    enableNonSslPort: false
    minimumTlsVersion: '1.2'
    shardCount: isProd ? 2 : null
    redisConfiguration: { 'maxmemory-policy': 'allkeys-lru' }
  }
}

resource serviceBus 'Microsoft.ServiceBus/namespaces@2022-10-01-preview' = {
  name: 'sb-${name}'
  location: location
  tags: tags
  sku: { name: isProd ? 'Premium' : 'Standard', tier: isProd ? 'Premium' : 'Standard', capacity: isProd ? 1 : null }
  properties: { minimumTlsVersion: '1.2', zoneRedundant: isProd }
}

resource userEvents 'Microsoft.ServiceBus/namespaces/topics@2022-10-01-preview' = {
  parent: serviceBus
  name: 'user-events'
  properties: { defaultMessageTimeToLive: 'P7D', requiresDuplicateDetection: true }
}

resource storage 'Microsoft.Storage/storageAccounts@2023-05-01' = {
  name: 'st${compactName}'
  location: location
  tags: tags
  kind: 'StorageV2'
  sku: { name: isProd ? 'Standard_ZRS' : 'Standard_LRS' }
  properties: { minimumTlsVersion: 'TLS1_2', allowBlobPublicAccess: false, supportsHttpsTrafficOnly: true }
}

resource translator 'Microsoft.CognitiveServices/accounts@2024-10-01' = {
  name: 'tr-${name}'
  location: location
  tags: tags
  kind: 'TextTranslation'
  sku: { name: isProd ? 'S1' : 'F0' }
  properties: { customSubDomainName: 'tr-${name}' }
}

// ---------- Edge ----------
resource apim 'Microsoft.ApiManagement/service@2023-09-01-preview' = {
  name: 'apim-${name}'
  location: location
  tags: tags
  sku: { name: isProd ? 'Standard' : 'Developer', capacity: 1 }
  properties: { publisherEmail: 'platform@healthplus.example.com', publisherName: 'HealthPLUS' }
}

resource frontDoor 'Microsoft.Cdn/profiles@2024-02-01' = {
  name: 'afd-${name}'
  location: 'global'
  tags: tags
  sku: { name: isProd ? 'Premium_AzureFrontDoor' : 'Standard_AzureFrontDoor' }
}

output aksName string = aks.name
output acrLoginServer string = acr.properties.loginServer
output keyVaultUri string = kv.properties.vaultUri
output sqlFqdn string = sql.properties.fullyQualifiedDomainName
output redisHost string = redis.properties.hostName
output appInsightsConnectionString string = appInsights.properties.ConnectionString
