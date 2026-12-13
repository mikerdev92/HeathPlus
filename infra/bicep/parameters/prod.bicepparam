using '../main.bicep'

param env = 'prod'
param location = 'eastasia'
param oracleHost = readEnvironmentVariable('ORACLE_HOST')
