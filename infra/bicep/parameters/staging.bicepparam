using '../main.bicep'

param env = 'staging'
param location = 'eastasia'
param sqlAdminLogin = 'hpadmin'
// Supplied at deploy time from a pipeline secret: never commit the value.
param sqlAdminPassword = readEnvironmentVariable('SQL_ADMIN_PASSWORD')
param sqlEntraAdminObjectId = '00000000-0000-0000-0000-000000000000' // TODO: Entra ID group object id
param sqlEntraAdminName = 'healthplus-sql-admins'
