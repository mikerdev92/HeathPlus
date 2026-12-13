using '../main.bicep'

param env = 'dev'
param location = 'eastasia'
param oracleHost = readEnvironmentVariable('ORACLE_HOST')
