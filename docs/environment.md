# HealthPLUS – Environment

Three environments: **dev** (local machine or `rg-healthplus-dev`), **staging** and **prod**. The backend picks its profile from `SPRING_PROFILES_ACTIVE`; everything else is configured through environment variables, so the same JAR runs everywhere.

## Local setup

1. `Copy-Item .env.example .env` and fill in the values (`.env` is git-ignored; never commit it).
2. Install Oracle Database Free, Memurai (Redis) and Azurite (see the README). Create the schemas once:
   ```powershell
   sqlplus / as sysdba
   -- inside sqlplus:
   ALTER SESSION SET CONTAINER = FREEPDB1;
   @infra/oracle/create-schemas.sql "<DB_PASSWORD>"
   ```
   Connecting with `sqlplus / as sysdba` (OS authentication) avoids ORA-12637 on machines where a VPN's Winsock layer interferes with the listener.
3. `.\scripts\seed.ps1` – builds the schemas (Flyway) and loads the test data ([seeding.md](seeding.md)).
4. `.\scripts\start-backend.ps1` – builds and starts all six services (`.run/logs/<service>.log`); `.\scripts\stop-backend.ps1` stops them.
5. Admin: `cd admin; npm install; npm run dev` (http://localhost:3000). Android: `cd android; .\gradlew.bat assembleDevDebug`.

`scripts/local-env.ps1` loads `.env` into the current PowerShell session; the other scripts call it for you.

## Variables

| Variable | Used by | Default (local) | Notes |
|---|---|---|---|
| `SPRING_PROFILES_ACTIVE` | all services | `dev` | `dev` / `staging` / `prod`; `dev` turns on Swagger UI and debug logging |
| `DB_HOST`, `DB_PORT`, `DB_SERVICE` | auth, user, notice, shop | `localhost`, `1521`, `FREEPDB1` | Oracle connect string `//DB_HOST:DB_PORT/DB_SERVICE` |
| `DB_PASSWORD` | auth, user, notice, shop | – | password of the per-service schemas (`healthplus_auth/users/notices/shop`) |
| `DB_USER` | each DB service | its schema name | override only if the schema is named differently |
| `ORACLE_PASSWORD` | local setup only | – | SYS/SYSTEM password of the local database |
| `DB_POOL_MAX`, `DB_POOL_MIN_IDLE` | DB services | service-specific / `10` | Hikari pool per instance; keep *instances × DB_POOL_MAX* below Oracle's `PROCESSES` |
| `JPA_DDL_AUTO` | DB services | `none` | Flyway owns the schema; never `update` in shared environments |
| `REDIS_HOST`, `REDIS_PORT`, `REDIS_PASSWORD`, `REDIS_SSL` | all | `localhost`, `6379`, –, `false` | Azure Cache for Redis: port 6380 with SSL |
| `JWT_SECRET` | gateway, auth | – | at least 32 random bytes; the same value in gateway and auth-service |
| `JWT_ACCESS_TTL`, `JWT_REFRESH_TTL` | auth | `15m`, `30d` | Spring durations (`15m`, `30d`) |
| `RATE_LIMIT_PER_SECOND`, `RATE_LIMIT_BURST` | gateway | see `.env.example` | per user, or per IP when anonymous |
| `CORS_ALLOWED_ORIGINS` | gateway | `http://localhost:3000` | admin panel origin(s), comma-separated patterns |
| `AUTH_SERVICE_URL`, `USER_SERVICE_URL`, `TRANSLATION_SERVICE_URL`, `NOTICE_SERVICE_URL`, `SHOP_SERVICE_URL` | gateway (and callers) | `http://localhost:808x` | set by Bicep on Azure |
| `TOMCAT_MAX_THREADS`, `TOMCAT_MIN_SPARE_THREADS`, `TOMCAT_MAX_CONNECTIONS`, `TOMCAT_ACCEPT_COUNT` | servlet services | `200`, `20`, `8192`, `200` | capacity tuning – [performance.md](performance.md) |
| `GATEWAY_POOL_MAX`, `GATEWAY_POOL_ACQUIRE_TIMEOUT_MS`, `GATEWAY_CONNECT_TIMEOUT_MS`, `GATEWAY_RESPONSE_TIMEOUT` | gateway | `1000`, `5000`, `2000`, `10s` | connection pool from the gateway to the services |
| `AZURE_STORAGE_CONNECTION_STRING` | media | Azurite | |
| `AZURE_TRANSLATOR_KEY`, `AZURE_TRANSLATOR_REGION`, `AZURE_TRANSLATOR_ENDPOINT` | translation | empty | empty = local stub translator |
| `SERVICE_BUS_NAMESPACE` | shop | empty | `sb-….servicebus.windows.net`, set by Bicep; the app signs in with its managed identity. Empty (and no connection string) = notifications and audit entries are written straight to the database |
| `SERVICE_BUS_CONNECTION_STRING` | shop | empty | instead of the namespace, outside Azure (a developer's own Service Bus) |
| `SERVICE_BUS_TOPIC`, `SERVICE_BUS_SUBSCRIPTION` | shop | `shop-events`, `shop-service` | |
| `APPLICATIONINSIGHTS_CONNECTION_STRING` | all | empty | telemetry on Azure |

Platform settings that operators change at run time (default language, maintenance mode and message, low-stock threshold, default product allowance for new shops) are **not** environment variables: they live in the `platform_settings` table and are edited on the admin panel's Settings page (ADMIN only, audited, cached in Redis).

## Per environment

| | dev | staging | prod |
|---|---|---|---|
| Profile | `dev` | `staging` | `prod` |
| Swagger UI | on | off | off |
| Secrets | `.env` | Key Vault references | Key Vault references |
| Admin build | `.env.development` | `.env.staging` | `.env.production` (`NEXT_PUBLIC_API_BASE_URL`) |
| Android flavor | `dev` (`http://10.0.2.2:8080/` on the emulator; `healthplus.devApiUrl`) | `staging` (`healthplus.stagingApiUrl`) | `prod` (`healthplus.prodApiUrl`), the build to install |
| Seed data | `scripts/seed.ps1` | optional, test data only | never |

## Test accounts

The seeder writes the accounts it creates (admin, operators, app users) to `backend/tools/seeder/seed-accounts.properties`, which is git-ignored. Read them from that file; they are test values for local and staging use only.
