# HealthPLUS

Monorepo for the HealthPLUS ecosystem: an Android app, a web admin panel and a set of Spring Boot microservices on Microsoft Azure. Requirements are in [Details/requirement.docx](Details/requirement.docx).

| Folder | What | Stack |
|---|---|---|
| [`android/`](android) | Mobile app | Kotlin, Android Views (built in code), AppCompat/Material Components, Hilt, Room, Retrofit + OkHttp 3.12, Glide; minSdk 19, works offline |
| [`admin/`](admin) | Web administration panel | Next.js (App Router), TypeScript, Ant Design |
| [`backend/`](backend) | Microservices | Spring Boot 2.6.7 (Java 17 + Kotlin), Oracle, Spring Cloud Gateway, OpenFeign, Resilience4j |
| [`infra/`](infra) | Cloud infrastructure and database setup | Bicep (Azure App Service), Oracle SQL scripts |
| [`.github/workflows/`](.github/workflows) | CI/CD | GitHub Actions |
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

Gradle is not needed: both Gradle projects ship a wrapper (`gradlew`).

## Quick start (local development)

```powershell
# 1. Copy env templates and fill in secrets
Copy-Item .env.example .env

# 2. Local infrastructure, installed directly (this project does not use Docker):
#    - Oracle Database Free: create the per-service schemas once (password = DB_PASSWORD in .env)
sqlplus "sys/<SYS password>@//localhost:1521/FREEPDB1 as sysdba" @infra/oracle/create-schemas.sql "<DB_PASSWORD>"
#    - Memurai (Redis) runs as a Windows service on port 6379 after installing it
#    - Azurite (Blob Storage), in its own terminal
azurite --silent --location .azurite

# 3. Backend: run each service (gateway on :8080)
cd backend; .\gradlew.bat :services:gateway:bootRun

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

See [docs/architecture.md](docs/architecture.md) for the full design, [docs/requirements/auth.md](docs/requirements/auth.md) for app registration and sign-in, [docs/requirements/notice.md](docs/requirements/notice.md) for the Notice pages, and [docs/requirements/home.md](docs/requirements/home.md) for Home, the header and the sidebar.
