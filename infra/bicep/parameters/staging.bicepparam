using '../main.bicep'

param env = 'staging'
param location = 'eastasia'
param oracleHost = readEnvironmentVariable('ORACLE_HOST')
