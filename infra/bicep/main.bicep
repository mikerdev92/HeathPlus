// HealthPLUS Azure infrastructure (one resource group per environment).
//   az deployment group create -g rg-healthplus-dev -f infra/bicep/main.bicep -p infra/bicep/parameters/dev.bicepparam

targetScope = 'resourceGroup'

@allowed(['dev', 'staging', 'prod'])
param env string
param location string = resourceGroup().location
@description('Short globally-unique prefix, lowercase letters/digits.')
param prefix string = 'hplus'
@description('Oracle host the services connect to. The database is Oracle (Oracle Database@Azure or an Oracle VM), provisioned outside this template.')
param oracleHost string
param oraclePort int = 1521
@description('Oracle service name of the HealthPlus pluggable database.')
param oracleService string = 'HEALTHPLUS'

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

// ---------- Network ----------
// The apps join this subnet (VNet integration). The internal services accept traffic only from it, so only the
// gateway (and auth-service's call to user-service) can reach them; the gateway and the admin panel are public.
resource vnet 'Microsoft.Network/virtualNetworks@2024-01-01' = {
  name: 'vnet-${name}'
  location: location
  tags: tags
  properties: {
    addressSpace: { addressPrefixes: ['10.40.0.0/16'] }
    subnets: [
      {
        name: 'apps'
        properties: {
          addressPrefix: '10.40.1.0/24'
          delegations: [{ name: 'web', properties: { serviceName: 'Microsoft.Web/serverFarms' } }]
          serviceEndpoints: [{ service: 'Microsoft.Web' }]
        }
      }
    ]
  }
}
var appsSubnetId = '${vnet.id}/subnets/apps'

// ---------- App Service (no containers: JARs on Java SE, the admin panel on Node) ----------
resource plan 'Microsoft.Web/serverfarms@2023-12-01' = {
  name: 'asp-${name}'
  location: location
  tags: tags
  kind: 'linux'
  sku: { name: env == 'dev' ? 'P0v3' : 'P1v3', capacity: minInstances }
  properties: { reserved: true, zoneRedundant: isProd }
}

var minInstances = isProd ? 3 : (env == 'staging' ? 2 : 1)
var maxInstances = isProd ? 20 : (env == 'staging' ? 4 : 2)

// Scale the plan out and in on CPU (all apps on the plan scale together).
resource autoscale 'Microsoft.Insights/autoscalesettings@2022-10-01' = {
  name: 'autoscale-${name}'
  location: location
  tags: tags
  properties: {
    enabled: true
    targetResourceUri: plan.id
    profiles: [
      {
        name: 'cpu'
        capacity: { minimum: string(minInstances), maximum: string(maxInstances), default: string(minInstances) }
        rules: [
          {
            metricTrigger: {
              metricName: 'CpuPercentage', metricResourceUri: plan.id, timeGrain: 'PT1M', statistic: 'Average'
              timeWindow: 'PT5M', timeAggregation: 'Average', operator: 'GreaterThan', threshold: 65
            }
            scaleAction: { direction: 'Increase', type: 'ChangeCount', value: '1', cooldown: 'PT5M' }
          }
          {
            metricTrigger: {
              metricName: 'CpuPercentage', metricResourceUri: plan.id, timeGrain: 'PT1M', statistic: 'Average'
              timeWindow: 'PT10M', timeAggregation: 'Average', operator: 'LessThan', threshold: 30
            }
            scaleAction: { direction: 'Decrease', type: 'ChangeCount', value: '1', cooldown: 'PT10M' }
          }
        ]
      }
    ]
  }
}

// Each backend service: its app name suffix, Oracle schema ('' = no database) and whether only the VNet may call it.
var services = [
  { name: 'gateway', dbUser: '', internal: false }
  { name: 'auth-service', dbUser: 'healthplus_auth', internal: true }
  { name: 'user-service', dbUser: 'healthplus_users', internal: true }
  { name: 'notice-service', dbUser: 'healthplus_notices', internal: true }
  { name: 'shops-service', dbUser: 'healthplus_shop', internal: true }
  { name: 'finance-service', dbUser: 'healthplus_finance', internal: true }
  { name: 'staff-service', dbUser: 'healthplus_staff', internal: true }
  { name: 'products-service', dbUser: 'healthplus_products', internal: true }
  { name: 'order-service', dbUser: 'healthplus_orders', internal: true }
  { name: 'store-service', dbUser: 'healthplus_store', internal: true }
  { name: 'statistics-service', dbUser: 'healthplus_statistics', internal: true }
  { name: 'admin-service', dbUser: 'healthplus_admin', internal: true }
  { name: 'media-service', dbUser: 'healthplus_media', internal: true }
  { name: 'promotion-service', dbUser: 'healthplus_promotion', internal: true }
  { name: 'warehouse-service', dbUser: 'healthplus_warehouse', internal: true }
  { name: 'notification-service', dbUser: 'healthplus_notification', internal: true }
]
var appHost = {
  gateway: 'app-${name}-gateway.azurewebsites.net'
  auth: 'app-${name}-auth-service.azurewebsites.net'
  user: 'app-${name}-user-service.azurewebsites.net'
  notice: 'app-${name}-notice-service.azurewebsites.net'
  shop: 'app-${name}-shops-service.azurewebsites.net'
  finance: 'app-${name}-finance-service.azurewebsites.net'
  staff: 'app-${name}-staff-service.azurewebsites.net'
  products: 'app-${name}-products-service.azurewebsites.net'
  orders: 'app-${name}-order-service.azurewebsites.net'
  store: 'app-${name}-store-service.azurewebsites.net'
  statistics: 'app-${name}-statistics-service.azurewebsites.net'
  admin: 'app-${name}-admin-service.azurewebsites.net'
  media: 'app-${name}-media-service.azurewebsites.net'
  promotion: 'app-${name}-promotion-service.azurewebsites.net'
  warehouse: 'app-${name}-warehouse-service.azurewebsites.net'
  notification: 'app-${name}-notification-service.azurewebsites.net'
}
var kvRef = '@Microsoft.KeyVault(VaultName=kv-${name};SecretName='

// Settings every backend service gets; per-service ones are added below.
var commonSettings = [
  { name: 'SPRING_PROFILES_ACTIVE', value: env }
  // App Service sends traffic to port 80 of a Java SE app.
  { name: 'SERVER_PORT', value: '80' }
  { name: 'JAVA_OPTS', value: '-XX:MaxRAMPercentage=75 -XX:+UseG1GC -XX:+ExitOnOutOfMemoryError' }
  { name: 'APPLICATIONINSIGHTS_CONNECTION_STRING', value: appInsights.properties.ConnectionString }
  { name: 'REDIS_HOST', value: redis.properties.hostName }
  { name: 'REDIS_PORT', value: '6380' }
  { name: 'REDIS_SSL', value: 'true' }
  { name: 'REDIS_PASSWORD', value: '${kvRef}REDIS-PASSWORD)' }
  { name: 'JWT_SECRET', value: '${kvRef}JWT-SECRET)' }
  { name: 'AUTH_SERVICE_URL', value: 'https://${appHost.auth}' }
  { name: 'USER_SERVICE_URL', value: 'https://${appHost.user}' }
  { name: 'NOTICE_SERVICE_URL', value: 'https://${appHost.notice}' }
  { name: 'SHOPS_SERVICE_URL', value: 'https://${appHost.shop}' }
  { name: 'FINANCE_SERVICE_URL', value: 'https://${appHost.finance}' }
  { name: 'STAFF_SERVICE_URL', value: 'https://${appHost.staff}' }
  { name: 'PRODUCTS_SERVICE_URL', value: 'https://${appHost.products}' }
  { name: 'ORDER_SERVICE_URL', value: 'https://${appHost.orders}' }
  { name: 'STORE_SERVICE_URL', value: 'https://${appHost.store}' }
  { name: 'STATISTICS_SERVICE_URL', value: 'https://${appHost.statistics}' }
  { name: 'ADMIN_SERVICE_URL', value: 'https://${appHost.admin}' }
  { name: 'MEDIA_SERVICE_URL', value: 'https://${appHost.media}' }
  { name: 'PROMOTION_SERVICE_URL', value: 'https://${appHost.promotion}' }
  { name: 'WAREHOUSE_SERVICE_URL', value: 'https://${appHost.warehouse}' }
  { name: 'NOTIFICATION_SERVICE_URL', value: 'https://${appHost.notification}' }
]
var dbSettings = [
  { name: 'DB_HOST', value: oracleHost }
  { name: 'DB_PORT', value: string(oraclePort) }
  { name: 'DB_SERVICE', value: oracleService }
  { name: 'DB_PASSWORD', value: '${kvRef}DB-PASSWORD)' }
]

resource apps 'Microsoft.Web/sites@2023-12-01' = [for svc in services: {
  name: 'app-${name}-${svc.name}'
  location: location
  tags: union(tags, { service: svc.name })
  kind: 'app,linux'
  identity: { type: 'SystemAssigned' }
  properties: {
    serverFarmId: plan.id
    httpsOnly: true
    virtualNetworkSubnetId: appsSubnetId
    vnetRouteAllEnabled: true
    siteConfig: {
      linuxFxVersion: 'JAVA|17-java17'
      alwaysOn: true
      http20Enabled: true
      minTlsVersion: '1.2'
      ftpsState: 'Disabled'
      healthCheckPath: '/actuator/health/readiness'
      appSettings: concat(
        commonSettings,
        empty(svc.dbUser) ? [] : concat(dbSettings, [{ name: 'DB_USER', value: svc.dbUser }]),
        // shops-service sends notifications and audit entries through Service Bus (signs in with its managed identity).
        svc.name == 'shops-service' ? [{ name: 'SERVICE_BUS_NAMESPACE', value: '${serviceBus.name}.servicebus.windows.net' }] : []
      )
      ipSecurityRestrictionsDefaultAction: svc.internal ? 'Deny' : 'Allow'
      ipSecurityRestrictions: svc.internal ? [
        { name: 'from-apps-subnet', action: 'Allow', priority: 100, vnetSubnetResourceId: appsSubnetId }
      ] : []
      scmIpSecurityRestrictionsUseMain: false
    }
  }
}]

// Admin panel: the Next.js standalone build ("node server.js"), deployed as a zip by the Deploy workflow.
resource admin 'Microsoft.Web/sites@2023-12-01' = {
  name: 'app-${name}-admin'
  location: location
  tags: union(tags, { service: 'admin' })
  kind: 'app,linux'
  properties: {
    serverFarmId: plan.id
    httpsOnly: true
    siteConfig: {
      linuxFxVersion: 'NODE|22-lts'
      appCommandLine: 'node server.js'
      alwaysOn: true
      http20Enabled: true
      minTlsVersion: '1.2'
      ftpsState: 'Disabled'
      appSettings: [
        { name: 'NODE_ENV', value: 'production' }
        { name: 'HOSTNAME', value: '0.0.0.0' }
        // The zip is already built; App Service must not run npm install / build on it.
        { name: 'SCM_DO_BUILD_DURING_DEPLOYMENT', value: 'false' }
        { name: 'APPLICATIONINSIGHTS_CONNECTION_STRING', value: appInsights.properties.ConnectionString }
      ]
    }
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

// Secrets Azure creates itself. DB-PASSWORD and JWT-SECRET are added by hand (az keyvault secret set).
resource redisSecret 'Microsoft.KeyVault/vaults/secrets@2023-07-01' = {
  parent: kv
  name: 'REDIS-PASSWORD'
  properties: { value: redis.listKeys().primaryKey }
}

// Each backend app reads its Key Vault references with its own identity (Key Vault Secrets User).
resource kvRead 'Microsoft.Authorization/roleAssignments@2022-04-01' = [for (svc, i) in services: {
  name: guid(kv.id, svc.name, 'kv-secrets-user')
  scope: kv
  properties: {
    principalId: apps[i].identity.principalId
    principalType: 'ServicePrincipal'
    roleDefinitionId: subscriptionResourceId('Microsoft.Authorization/roleDefinitions', '4633458b-17de-408a-b874-0445c86b69e6')
  }
}]

// ---------- Data ----------
// The database is Oracle (see docs/architecture.md). It is not created here: use Oracle Database@Azure
// (Exadata / Autonomous) or an Oracle VM, then pass its host and service name. Each service connects as its own
// schema: healthplus_auth, healthplus_users, healthplus_notices, healthplus_shop; their password goes in Key Vault as DB-PASSWORD.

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

// Notifications and audit entries of shops-service: sent after each change commits, written by the listener.
// A message sent twice within 10 minutes is dropped; the listener also skips an event id it already wrote.
resource shopEvents 'Microsoft.ServiceBus/namespaces/topics@2022-10-01-preview' = {
  parent: serviceBus
  name: 'shop-events'
  properties: { defaultMessageTimeToLive: 'P7D', requiresDuplicateDetection: true, duplicateDetectionHistoryTimeWindow: 'PT10M' }
}

// Every shops-service instance reads this one subscription, so each message is written once. After 10 failed
// deliveries a message goes to the dead-letter queue (Azure portal → shop-events → shops-service) to be looked at.
resource shopEventsWriter 'Microsoft.ServiceBus/namespaces/topics/subscriptions@2022-10-01-preview' = {
  parent: shopEvents
  name: 'shops-service'
  properties: { lockDuration: 'PT1M', maxDeliveryCount: 10, deadLetteringOnMessageExpiration: true, defaultMessageTimeToLive: 'P7D' }
}

// shops-service may send to and receive from shop-events (Azure Service Bus Data Sender / Data Receiver).
resource shopEventsSend 'Microsoft.Authorization/roleAssignments@2022-04-01' = [for (svc, i) in services: if (svc.name == 'shops-service') {
  name: guid(shopEvents.id, svc.name, 'sb-sender')
  scope: shopEvents
  properties: {
    principalId: apps[i].identity.principalId
    principalType: 'ServicePrincipal'
    roleDefinitionId: subscriptionResourceId('Microsoft.Authorization/roleDefinitions', '69a216fc-b8fb-44d8-bc22-1f3c2cd27a39')
  }
}]
resource shopEventsReceive 'Microsoft.Authorization/roleAssignments@2022-04-01' = [for (svc, i) in services: if (svc.name == 'shops-service') {
  name: guid(shopEvents.id, svc.name, 'sb-receiver')
  scope: shopEvents
  properties: {
    principalId: apps[i].identity.principalId
    principalType: 'ServicePrincipal'
    roleDefinitionId: subscriptionResourceId('Microsoft.Authorization/roleDefinitions', '4f6d3b9b-027b-4f4c-9142-0e5a2a2247e0')
  }
}]

resource storage 'Microsoft.Storage/storageAccounts@2023-05-01' = {
  name: 'st${compactName}'
  location: location
  tags: tags
  kind: 'StorageV2'
  sku: { name: isProd ? 'Standard_ZRS' : 'Standard_LRS' }
  properties: { minimumTlsVersion: 'TLS1_2', allowBlobPublicAccess: false, supportsHttpsTrafficOnly: true }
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

output appNames array = [for (svc, i) in services: apps[i].name]
output gatewayUrl string = 'https://${appHost.gateway}'
output adminUrl string = 'https://${admin.properties.defaultHostName}'
output keyVaultUri string = kv.properties.vaultUri
output oracleJdbcUrl string = 'jdbc:oracle:thin:@//${oracleHost}:${oraclePort}/${oracleService}'
output redisHost string = redis.properties.hostName
output appInsightsConnectionString string = appInsights.properties.ConnectionString
