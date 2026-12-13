# HealthPLUS – Architecture

## Overview

```
 Android app ─┐                        ┌─► auth-service ───────┐
              ├─► Azure Front Door ─► APIM ─► gateway ─┼─► user-service ───────┼─► Azure SQL (per-service schema)
 Admin panel ─┘     (CDN, WAF)        (rate     (routing,   └─► translation-service ─┘   Azure Cache for Redis
                                       limit)    JWT check,         │                     Azure Service Bus (events)
                                                 circuit breaker)   └─► Azure AI Translator  Blob Storage (media)
```

All services run in **AKS** with Horizontal Pod Autoscalers. Identity for staff/admins comes from **Microsoft Entra ID**; end-user accounts are issued by `auth-service` (JWT, refresh tokens in Redis).

## Backend services

| Service | Language | Port | Responsibility |
|---|---|---|---|
| `gateway` | Java | 8080 | Single entry point; routing, JWT validation, Redis rate limiting, CORS, circuit breakers |
| `auth-service` | Kotlin | 8081 | Login, registration, token issue/refresh/revoke, roles & permissions |
| `user-service` | Java | 8082 | User profiles and accounts, admin user management |
| `translation-service` | Kotlin | 8083 | Chinese ↔ English translation (Azure AI Translator) with Redis cache |
| `libs/common` | Java | – | Shared API envelope, error model, exceptions, Feign error decoding |

Service-to-service calls use **OpenFeign** with **Resilience4j** (circuit breaker, retry, timeout). In Kubernetes, services find each other through cluster DNS (`http://user-service:8082`), so no Eureka server is needed. URLs live in config (`healthplus.services.*`) and can change per environment.

Asynchronous work (notifications, audit logs, analytics) goes through **Azure Service Bus** topics. High-volume telemetry can go through **Event Hubs**.

## High concurrency

- Stateless services, so you can scale them out with an HPA on CPU and RPS.
- Redis for caching (Spring Cache), sessions/refresh tokens and gateway rate limiting.
- HikariCP connection pooling. Read replicas in Azure SQL (Business Critical / Hyperscale) for read-heavy queries.
- Async processing over Service Bus. Idempotent consumers.
- Circuit breakers and bulkheads stop failures from spreading between services.
- Front Door CDN for static admin assets and media from Blob Storage.
- Observability: Micrometer → Azure Monitor / Application Insights (OpenTelemetry), with structured JSON logs.

## Android

- **Clean Architecture** in a single module, split into packages: `data` (Room, Retrofit, repositories), `domain` (models, use cases), `ui` (Compose screens + ViewModels), `di` (Hilt modules). It can be split into Gradle modules as it grows.
- **Language switching** with `AppCompatDelegate.setApplicationLocales` (backported per-app language). Strings live in `values/` (English) and `values-zh/` (Simplified Chinese). Dynamic content is translated through `translation-service`.
- Offline-first caching: Room is the single source of truth, refreshed from the network.

### ⚠️ Minimum Android version

The spec asks for **Android 4.0 (API 14)**, but it also requires **Jetpack Compose and Hilt**. Current Compose and AndroidX releases need **API 23 (Android 6.0)**, and API 21 was the oldest Compose ever supported. Both requirements can't be met at once. The project uses **minSdk 23**, which covers about 99% of active devices. Reaching Android 4.x would mean dropping Compose for XML Views and pinning AndroidX libraries years back. That is a business decision to make before development starts.

## Admin panel

Next.js App Router with Ant Design 5, TypeScript and a small built-in i18n layer (English / 简体中文) that also switches Ant Design's locale. RBAC: menu items and routes are filtered by the permissions in the JWT, and every action is enforced again on the backend.

## Environments & delivery

| | dev | staging | prod |
|---|---|---|---|
| Backend profile | `dev` | `staging` | `prod` |
| AKS namespace | `healthplus-dev` | `healthplus-staging` | `healthplus-prod` |
| Replicas (min/max) | 1/2 | 2/4 | 3/20 |
| Secrets | `.env` / user secrets | Key Vault | Key Vault |

The CI pipeline runs on every PR: backend tests, Android lint + unit tests + assemble, admin lint + typecheck + build. The CD workflow builds images, pushes them to ACR and deploys the Kustomize overlay for the target environment.
