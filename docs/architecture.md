# HealthPLUS – Architecture

## Overview

```
 Android app ─┐                        ┌─► auth-service ───────┐
              ├─► Azure Front Door ─► APIM ─► gateway ─┼─► user-service ───────┼─► Oracle Database (schema per service)
 Admin panel ─┘     (CDN, WAF)        (rate     (routing,   ├─► notice-service ─────┤   Azure Cache for Redis
                                       limit)    JWT check, ├─► shops-service ───────┤
                                                 circuit    ├─► finance-service ────┤
                                                 breaker)   ├─► staff-service ──────┤
                                                            ├─► products-service ───┤
                                                            ├─► order-service ──────┤
                                                            ├─► store-service ──────┤
                                                            ├─► statistics-service ─┤
                                                            ├─► admin-service ──────┤
                                                            ├─► media-service ──────┤
                                                            ├─► promotion-service ──┤
                                                            ├─► warehouse-service ──┤
                                                            └─► notification-service ┘
                                                                                          Azure Service Bus (events)
                                                                                          Blob Storage (media)
```

All services run on **Azure App Service** (Linux, no containers): each backend service is a JAR on Java SE 17 and the admin panel is the Next.js standalone server on Node 22. The App Service plan scales out on CPU. This project does not use Docker. Identity for staff/admins comes from **Microsoft Entra ID**; end-user accounts are issued by `auth-service` (JWT, refresh tokens in Redis).

## Backend services

| Service | Language | Port | Responsibility |
|---|---|---|---|
| `gateway` | Java | 8080 | Single entry point; routing, JWT validation, Redis rate limiting, CORS, circuit breakers |
| `auth-service` | Kotlin | 8081 | Login, registration, token issue/refresh/revoke, roles & permissions |
| `user-service` | Java | 8082 | User profiles and accounts, admin user management |
| `notice-service` | Kotlin | 8083 | App notices (public list, admin create/update/delete, drafts and scheduling) with Redis cache |
| `shops-service` | Kotlin | 8084 | Shops and everything the app's shop pages show: the Home header, the order read copy, Suggestion Box conversations; the admin side (moderation, approval queue) |
| `finance-service` | Kotlin | 8085 | Shop wallets (RMB and USD), bills and deposits: the app's Financial pages and the admin's bill confirmation and deposit decisions. Being split out of shops-service, see [service-split.md](service-split.md) |
| `staff-service` | Kotlin | 8086 | Employees, deliverers, roles and permissions, the user's own shop roles, and the shop access check the gateway makes for every `/api/shop` call |
| `products-service` | Kotlin | 8087 | Listings and drafts, options, pictures on listings, stock and price history, trash classes, minimum prices, photography and duplicates; keeps shops-service's read copy of products current |
| `order-service` | Kotlin | 8088 | Orders, order processing (print, pack, ship, returns), deliveries and deliverers, shipping costs, the buyer's My orders and return requests, reviews and their moderation; keeps shops-service's read copy of orders current and sends it the order effects (score, consignment, notifications) |
| `store-service` | Kotlin | 8089 | The store for every app user: product list and pages, cart, favourites, delivery addresses, checkout (orders are made by order-service), the shop's listing preview; keeps shops-service's read copy of addresses current |
| `admin-service` | Kotlin | 8091 | Platform settings (maintenance, defaults, order processing hours), the help centre's FAQ, the audit trail of every service (shops-service forwards each entry through its outbox) |
| `media-service` | Kotlin | 8092 | The shops' files and the public picture URLs, picture approval; asks products-service and shops-service which pictures are in use |
| `notification-service` | Kotlin | 8095 | Notifications (both inboxes), the Suggestion Box with its approval queue, and product questions with the shops' answers |
| `warehouse-service` | Kotlin | 8094 | Warehouse (goods received and their verification, managed returns) and consignment (consignors, their requests and account, the consignor page); stock through products-service |
| `promotion-service` | Kotlin | 8093 | Ads (Notice news, image ads, publication censorship), classification services, the Lowest service, bundles, preferentials and price reductions, with their review; reads products from products-service |
| `statistics-service` | Kotlin | 8090 | The shop's Analyze pages and downloads, the Sales report download, the Home order and sales charts, the admin dashboard and per-shop figures; keeps its own copies of orders, products, shops and addresses, fed by their owners' outboxes |
| `libs/service-kit` | Kotlin | – | Shared by the shop-side services: caller and acting-shop headers, the permission catalogue and StaffRules, paged queries, error mapping |
| `libs/common` | Java | – | Shared API envelope, error model, exceptions, Feign error decoding |

Service-to-service calls use **OpenFeign** with **Resilience4j** (circuit breaker, retry, timeout). On App Service, each service has its own address (`https://app-hplus-<env>-user-service.azurewebsites.net`), set as app settings by Bicep, so no Eureka server is needed. The apps share a VNet subnet; the internal services accept traffic only from that subnet, so only the gateway (and auth-service's call to user-service) can reach them. URLs live in config (`healthplus.services.*`) and can change per environment.

Asynchronous work goes through **Azure Service Bus**. shops-service sends each audit entry to the `shop-events` topic after the change commits, off the request thread (notifications go to notification-service through its outbox); a listener in every shops-service instance (one shared subscription, so each message is handled once) writes it to the database.

- **Nothing is lost:** if sending fails, the entry is written directly. A message that keeps failing goes to the subscription's dead-letter queue after 10 tries.
- **No duplicates:** every event has an id. Service Bus drops a repeat sent within 10 minutes, and the listener skips an id it already wrote (unique `event_id` column).
- **A rolled-back change notifies nobody:** sending waits for the commit.
- **Without Service Bus** (local, offline, tests: `SERVICE_BUS_NAMESPACE` empty) notifications are written in the change's transaction and audit entries after it, as before.

**Shop access** is decided once per call, in the gateway: for `/api/shop/...` it asks staff-service which shop the caller acts on (their own, or the shop of the app's `X-Shop-Id` when they are its staff) and whether their role allows that page, then forwards `X-Acting-Shop-Id`, `X-Acting-Shop-Status`, `X-Acting-Permissions` and `X-Maintenance`. It removes any such headers a client sends.

finance-service tells shops-service what changed through a **transactional outbox**: settled bills, wallet changes (shops-service keeps a copy of each balance for its lists and the dashboard) and audit entries are written in the same transaction as the change and sent to shops-service's internal API afterwards, in order, until it accepts them. Each event is safe to apply twice.

The other services' audit entries reach the same trail through shops-service (`POST /internal/audit`). High-volume telemetry can go through **Event Hubs**.

## High concurrency

- Stateless services, so the App Service plan can scale them out (autoscale on CPU).
- Redis for caching (Spring Cache), sessions/refresh tokens and gateway rate limiting.
- HikariCP connection pooling. Oracle Database (Oracle Database@Azure, or an Oracle VM) with one schema per service; Active Data Guard standbys can serve read-heavy queries.
- Async processing over Service Bus. Idempotent consumers.
- Circuit breakers and bulkheads stop failures from spreading between services.
- Front Door CDN for static admin assets and media from Blob Storage.
- Observability: Micrometer → Azure Monitor / Application Insights (OpenTelemetry), with structured JSON logs.

## Android

- **Clean Architecture** in a single module, split into packages: `data` (Room, Retrofit, repositories), `domain` (models, use cases), `ui` (Android View fragments + ViewModels), `di` (Hilt modules). It can be split into Gradle modules as it grows.
- **Language switching** with `AppCompatDelegate.setApplicationLocales` (backported per-app language). Strings live in `values/` (English) and `values-zh/` (Simplified Chinese).
- **Offline**: the app opens and works without a network.
  - The session (tokens) and the last profile fetched are kept on the device (DataStore). A token refresh that fails only for lack of network keeps the user signed in; only a refusal from the server signs them out.
  - Notices are cached in Room (shown from Room, refreshed from the network when it is reachable).
  - Shop data comes from shops-service through `CachedCall`: network first, with the last successful response of every screen saved in Room (`api_cache`). Offline, a screen shows its saved copy under an "offline" strip with the time it was saved; with nothing saved it shows why it failed and Retry. Changes need the network and report the server's reason when refused. `NetworkMonitor` reloads Home, Orders and Order service when the connection returns.
  - Every shop page reads shops-service; no repository holds example data. Three read patterns sit on `CachedCall`:
    - **Paged lists** (orders, listings, feedback, Lowest price, duplication search): one cached call per page and filter; `LoadStatus` gives the screen its offline strip / failure box.
    - **`Synced<T>`** (`data/remote/Synced.kt`) for areas a screen filters and sorts on the phone: wallet, bills, deposits, Lowest service, FAQ, delivery settings and region services, bundles, preferential, price reductions, notice/image ads, classification services, trash classifications and photography requests. It holds the server's copy in memory (all pages, saved in Room), exposes `value` / `status` / `version`, and `write(...)` sends a change and reloads the areas it affects. Screens add `syncStatusView(status) { retry }`; writes report with `toastResult` or show the server's code (`messageRes()`) in their form.
    - **`StatsRepository.Session`** for the Analyze pages: each figure (endpoint + range / unit / currency) is fetched once and cached; a page's session combines the status of the figures it read and bumps `changes` when one arrives, so the page redraws.
  - The server enforces every rule the forms check (overlapping reductions, the preferential 15-day limit and cool-down, wallet balance, duplicate names, displaying ads, accepted photo requests…), so a stale offline copy cannot get round them. Paid requests (Lowest service, notice/image ads) are charged once, by the server, as a bill.
  - Fixed lists shipped with the app: the delivery regions (`DeliveryRepository.REGIONS`, checked by the server) and the shoot-address picker (`ShootRegions`).
  - Signing in and registering need the server.

### Minimum Android version: 19 (Android 4.4)

Jetpack Compose needs API 21, so the UI is written with **Android Views**, built in Kotlin code (no XML layouts) through small helpers in `ui/kit`. One `MainActivity` hosts fragments (`ui/**/…Fragment.kt`); `PageFrame` is the shared page shell (header, body, notice panel/strip, bottom navigation, left drawer). ViewModels are unchanged.

Every library is pinned to the last version that still supports API 19 — upgrading any of them can silently raise minSdk, so check the manifest merge (`:app:processDevDebugMainManifest`) after each bump:

| Library | Version | Note |
|---|---|---|
| AppCompat / Material Components | 1.6.1 / 1.11.0 | |
| Core / Activity / Fragment / Lifecycle | 1.12.0 / 1.8.2 / 1.6.2 / 2.7.0 | |
| Room | 2.6.1 | fails under KSP2, so `ksp.useKSP2=false` in `gradle.properties` |
| Retrofit / OkHttp | 2.6.4 / 3.12.13 | OkHttp 3.12 is the API‑19 line; JSON via our own kotlinx-serialization converter |
| Glide | 4.16.0 | |
| DataStore | 1.0.0 | |

- **TLS 1.2 on Android 4.4**: it is supported but not enabled by default; `Tls12.kt` turns it on for API < 21 (servers that only allow TLS 1.3 cannot be reached from those devices).
- **Multidex** is on (API 19 has no native multidex).
- Vector icons are drawn through AppCompat (`vectorDrawables.useSupportLibrary`); path numbers keep their leading zero (`0.5`, not `.5`), which old versions need.

## Backend versions

- **Spring Boot 2.6.7** with Spring Cloud **2021.0.2**, Java 17 toolchain, Kotlin 2.2 (the Spring Boot BOM's Kotlin version is overridden to match), `javax.*` APIs, springdoc 1.6.
- Spring Boot 2.6 has been out of open-source support since November 2022 and its dependencies carry known CVEs; moving to a supported line should be planned.
- **Oracle** via `ojdbc8`: `jdbc:oracle:thin:@//DB_HOST:DB_PORT/DB_SERVICE`, each service connecting as its own schema (`healthplus_auth`, `healthplus_users`, `healthplus_notices`, `healthplus_shop`). Flyway migrations are Oracle SQL; tests run them on H2 in Oracle mode.
- Local: Oracle Database Free installed on Windows; `infra/oracle/create-schemas.sql` creates the schemas. Azure: the database is not created by `infra/bicep`; pass `oracleHost` / `oracleService`.

## Admin panel

Next.js App Router with Ant Design 5, TypeScript and a small built-in i18n layer (English / 简体中文) that also switches Ant Design's locale. RBAC: menu items and routes are filtered by the permissions in the JWT, and every action is enforced again on the backend. Every page reads and writes the real API (`admin/src/lib/api.ts`) and has loading, empty and error states.

The **Analytics** group has the Dashboard and Shop statistics. Both take a preset period (Today, Yesterday, Last 7 days, This week, This month, Last 30 days, Last 90 days) or a custom from–to range of up to two years (charted by hour for one day, by day up to 92 days, by month beyond). The Dashboard can be narrowed to one shop (every count and chart becomes that shop's); Shop statistics lists every shop's orders, items, completed, canceled, cancel rate, turnover, average order and delivery fees for the period, with search, status filter, sorting and CSV export; each shop's page has a Statistics tab with its charts.

**Notifications and theme.** Both the app and the panel have a bell with an unread count and an inbox (see "Notifications" in api.md). Both offer Light / Dark / System: in the panel it is the Theme selector in the header and on the sign-in page (Ant Design's dark algorithm plus the `--hp-*` CSS variables in `globals.css`, stored in localStorage); in the app it is Settings → Theme (AppCompat night mode; every `UiColors` colour has a dark value, fixed colours written in pages go through `tone()`, and text on coloured backgrounds uses `UiColors.OnColor`).

The **Shop services** menu group holds the platform side of the app's shop features, all paged on the server:

| Page | What staff do | Who |
|---|---|---|
| Bills & deposits (`/finance`) | Confirm that an outside payment arrived (Waiting for confirmation → Completed, which also settles the ad or service it paid for); complete a deposit (adds it to the shop's wallet in its currency) or mark it failed | Operators view; ADMIN decides |
| Ads review (`/ads`) | Paid ads: payment checked → waiting to display, or reject. Censorship ads: start review, approve or reject. Only the moves the server allows are offered; rejecting needs a reason the shop sees | OPERATOR, ADMIN |
| Classification products (`/classification`) | Approve products shops put into classification services, or reject with a reason | OPERATOR, ADMIN |
| Preferential review (`/preferentials`) | Approve or reject (with a reason) discount-rate and bonus-points entries; each is decided once | OPERATOR, ADMIN |
| Minimum price requests (`/min-prices`) | Approve (sets the minimum price and records it in the price history) or reject, reason optional | OPERATOR, ADMIN |
| Photography requests (`/photography`) | Accept with the expected shoot date, then start the shoot | OPERATOR, ADMIN |
| Shop FAQ (`/faq`) | Add and edit the app's FAQ questions (type, linked app page, position within the type); search and filter locally | OPERATOR, ADMIN; deleting is ADMIN |

## Further reading

- [api.md](api.md) – routes, auth, conventions, OpenAPI documents
- [environment.md](environment.md) – variables and local setup
- [deployment.md](deployment.md) – self-hosted and Azure
- [seeding.md](seeding.md) – test data
- [performance.md](performance.md) – capacity design, measurements and the server load-test procedure

## Environments & delivery

| | dev | staging | prod |
|---|---|---|---|
| Backend profile | `dev` | `staging` | `prod` |
| Resource group | `rg-healthplus-dev` | `rg-healthplus-staging` | `rg-healthplus-prod` |
| App Service plan | P0v3 | P1v3 | P1v3, zone redundant |
| Instances (min/max) | 1/2 | 2/4 | 3/20 |
| Secrets | `.env` / user secrets | Key Vault | Key Vault |

The CI pipeline runs on every PR: backend tests, Android lint + unit tests + assemble, admin lint + typecheck + build. The CD workflow builds the service JARs and the admin standalone build, deploys them to the environment's App Service apps with `az webapp deploy`, then checks the gateway's readiness endpoint.
