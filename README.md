# HealthPLUS

Monorepo for the HealthPLUS ecosystem: an Android app, a web admin panel and a set of Spring Boot microservices on Microsoft Azure. Requirements are in [Details/requirement.docx](Details/requirement.docx).

| Folder | What | Stack |
|---|---|---|
| [`android/`](android) | Mobile app | Kotlin, Jetpack Compose, Material 3, Hilt, Navigation, Room, Retrofit, Coil |
| [`admin/`](admin) | Web administration panel | Next.js (App Router), TypeScript, Ant Design |
| [`backend/`](backend) | Microservices | Spring Boot 3 (Java 17 + Kotlin), Spring Cloud Gateway, OpenFeign, Resilience4j |
| [`infra/`](infra) | Local + cloud infrastructure | Docker Compose, Kubernetes (AKS), Bicep |
| [`.github/workflows/`](.github/workflows) | CI/CD | GitHub Actions |
| [`docs/`](docs) | Architecture & decisions | Markdown |

## Prerequisites

| Tool | Version | Needed for |
|---|---|---|
| JDK | 17 | backend, android |
| Android SDK | platform 36, build-tools 36 | android |
| Node.js | 20+ | admin |
| Docker Desktop | latest | local SQL Server / Redis / Azurite |
| Azure CLI | latest | deploying `infra/bicep` |

Gradle is not needed: both Gradle projects ship a wrapper (`gradlew`).

## Quick start (local development)

```powershell
# 1. Copy env templates and fill in secrets
Copy-Item .env.example .env

# 2. Start local infrastructure (SQL Server, Redis, Azurite)
docker compose -f infra/docker/docker-compose.yml --env-file .env up -d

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
| Infra | `infra/bicep/parameters/<env>.bicepparam`, `infra/k8s/overlays/<env>` |

See [docs/architecture.md](docs/architecture.md) for the full design.
