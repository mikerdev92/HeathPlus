# HealthPLUS

Monorepo for the HealthPLUS ecosystem: an Android app, a web admin panel and a set of Spring Boot microservices on Microsoft Azure. Requirements are in [Details/requirement.docx](Details/requirement.docx).

| Folder | What | Stack |
|---|---|---|
| [`android/`](android) | Mobile app | Kotlin, Android Views (built in code), AppCompat/Material Components, Hilt, Room, Retrofit + OkHttp 3.12, Glide; minSdk 19, works offline |
| [`admin/`](admin) | Web administration panel | Next.js (App Router), TypeScript, Ant Design |
| [`backend/`](backend) | Microservices | Spring Boot 2.6.7 (Java 17 + Kotlin), Oracle, Spring Cloud Gateway, OpenFeign, Resilience4j |
| [`infra/`](infra) | Cloud infrastructure and database setup | Bicep (Azure App Service), Oracle SQL scripts |
| [`.github/workflows/`](.github/workflows) | CI/CD | GitHub Actions |
| [`load/`](load) | Load tests | k6 |
| [`scripts/`](scripts) | Local tooling (seed, start/stop, load test, OpenAPI export) | PowerShell |
| [`docs/`](docs) | Architecture & decisions | Markdown |

## Prerequisites

| Tool | Version | Needed for |
|---|---|---|
| JDK | 17 | backend, android |
| Android SDK | platform 36, build-tools 36 | android |
| Node.js | 20+ | admin |
| Oracle Database Free | 23ai, Windows installer | local database (pluggable database `FREEPDB1`) |
| Memurai Developer (or Redis on WSL) | Redis 7 compatible | local cache, rate limiting, refresh tokens |
| Azurite | `npm install -g azurite` | local Blob Storage |
| Azure CLI | latest | deploying `infra/bicep` |
| k6 | 2.x (tested with 2.4) | load tests (`scripts/load-test.ps1`) |

Gradle is not needed: both Gradle projects ship a wrapper (`gradlew`).

## Quick start (local development)

```powershell
# 1. Copy env templates and fill in secrets
Copy-Item .env.example .env

# 2. Local infrastructure, installed directly (this project does not use Docker):
#    - Oracle Database Free: create the per-service schemas once (password = DB_PASSWORD in .env);
#      see docs/environment.md (sqlplus / as sysdba, ALTER SESSION SET CONTAINER = FREEPDB1, then the script)
#    - Memurai (Redis) runs as a Windows service on port 6379 after installing it
#    - Azurite (Blob Storage), in its own terminal
azurite --silent --location .azurite

# 3. Test data (wipes and reloads ~180,000 linked rows) and the backend (all six services, gateway on :8080)
.\scripts\seed.ps1
.\scripts\start-backend.ps1        # .\scripts\stop-backend.ps1 to stop

# 4. Admin panel (http://localhost:3000)
cd admin; npm install; npm run dev

# 5. Android: open android/ in Android Studio, or
cd android; .\gradlew.bat assembleDevDebug
```

## Environments

Three environments, as the spec requires: **dev**, **staging**, **prod**.

| Layer | How the environment is selected |
|---|---|
| Backend | Spring profile `SPRING_PROFILES_ACTIVE=dev|staging|prod` (`application-<env>.yml`) |
| Admin | `.env.development`, `.env.staging`, `.env.production` (`NEXT_PUBLIC_API_BASE_URL`) |
| Android | Product flavors `dev`, `staging`, `prod` (each sets its own `API_BASE_URL`) |
| Infra | `infra/bicep/parameters/<env>.bicepparam` (one resource group and App Service plan per environment) |

## Documentation

| Topic | Where |
|---|---|
| Architecture, data sources, Android offline design | [docs/architecture.md](docs/architecture.md) |
| API (routes, auth, conventions, OpenAPI documents) | [docs/api.md](docs/api.md) |
| Environment variables and local setup | [docs/environment.md](docs/environment.md) |
| Deployment (self-hosted server, Azure) | [docs/deployment.md](docs/deployment.md) |
| Seed data | [docs/seeding.md](docs/seeding.md) |
| Capacity, measurements, server load-test procedure | [docs/performance.md](docs/performance.md) |

See also [docs/requirements/auth.md](docs/requirements/auth.md) for app registration and sign-in, [docs/requirements/notice.md](docs/requirements/notice.md) for the Notice pages, and [docs/requirements/home.md](docs/requirements/home.md) for Home, the header and the sidebar.
