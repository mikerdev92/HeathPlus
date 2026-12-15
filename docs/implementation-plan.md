# HealthPLUS – Implementation plan (backend, admin, Android integration)

Written 2026-12-15 after a full review of the repository and `Details/requirement.docx`.

## 1. Where the project stands

| Layer | What exists | Gap |
|---|---|---|
| Backend | gateway (JWT, Redis rate limit, circuit breakers, CORS), auth-service, user-service (profiles, issued CIDs), notice-service, translation-service, `libs/common` (envelope, errors, Feign). Flyway (Oracle SQL), H2-Oracle tests, springdoc. | **No shop domain at all.** Products, listings, orders, reviews, product questions, staff/roles, Suggestion Box, finance, ads, delivery, promotions, analytics, score, FAQ and management settings exist only as Android example data. No audit log, no seeding at scale, no load tests. |
| Admin | Next.js 15 + Ant Design 5, login, i18n (en/zh), users table, settings stub, UI-side RBAC matrix. | No dashboard data, no notices screen, no CID issuing, no shop/product/order/review moderation, no Suggestion-Box approval (the "Administration Department" the app refers to), no audit view. |
| Android | 165 Kotlin files / 32k lines, Views on minSdk 19, Hilt, Room, Retrofit/OkHttp 3.12, Fragment navigation. Auth, profile and notices use the API with a Room cache. | ~20 feature areas read **synchronous in-memory example repositories** (`data/*/…Repository.kt`). |

Rules carried over from `Details/requirement.docx` and earlier decisions (see `docs/architecture.md`): Spring Boot 2.6.7 (`javax.*`), Oracle, OpenFeign, Redis, Azure App Service (no Docker), Android minSdk 19 with Views (no Compose), every app feature works offline, all data work off the UI thread, Chinese ↔ English, Poppins only.

## 2. Target architecture additions

```
Android ─┐                         ┌─► auth-service      (8081)  healthplus_auth
         ├─► gateway (8080) ───────┼─► user-service      (8082)  healthplus_users
Admin  ──┘   JWT, rate limit,      ├─► notice-service    (8084)  healthplus_notices
             circuit breaker,      ├─► translation       (8083)
             request id            └─► shop-service  NEW (8085)  healthplus_shop
                                         │  Feign → user-service (owner profile)
                                         └─► audit events (async, @Async executor → audit_log table;
                                             Service Bus binding in Azure)
```

### New `shop-service` (Kotlin, Spring Boot 2.6.7)

One service for the seller-side commerce domain, so that cross-entity transactions (an order changing stock and writing inventory history) stay local and consistent. Split further only when load says so.

Tables (Oracle, Flyway `V1__…`), all with `shop_id` leading the composite indexes used by the app's list pages:

| Table | Notes |
|---|---|
| `shops` | owner user id (user-service), name, phone, address, hours, balance, permitted products, status |
| `products`, `product_variants` | number, name, description, kind, image url; variant spec, swatch, price, stock |
| `listings` | product, inventory id, status SELLING/BANNED/TRASH, price, stock, sales, approved at, ban reason, edit details |
| `inventory_changes`, `price_changes` | history pages |
| `submissions` | Under review: DRAFT/UPDATING/REVIEWING/REJECTED/TRASH + reject reason (admin approves → listing) |
| `orders`, `order_items`, `order_events` | statuses, badges, payment, delivery, history |
| `feedback` | product and company reviews; status APPROVED/UNDER_REVIEW/REJECTED (admin moderates) |
| `product_questions` | Home "Products ask" |
| `shop_roles`, `employees`, `deliverers` | Employee management; role permissions as a set |
| `threads`, `thread_messages` | Suggestion Box; `approved` flag – admin approves USERS/PETITION messages |
| `audit_log` | who, what, entity, before/after summary, request id, time |

APIs (all under the gateway, standard `ApiResponse` envelope, `PageResult` paging, `page/size/sort/q` + filters):

- App (`/api/shop/**`, any signed-in user, scoped to the caller's shop by `X-User-Id`): dashboard overview + order/sales stats per date range, listings (tabs, counts, sort, filter, price/inventory/trash/restore/delete, history), submissions, orders (tabs, filters, accept/cancel/edit), feedback (summary + pages), product questions, employees/deliverers/roles CRUD, threads/messages.
- Admin (`/api/admin/shop/**`, ADMIN/OPERATOR, re-checked in the service): platform dashboard, shops, products/listings (ban/unban), submissions (approve/reject), orders (read, status), reviews (approve/reject), Suggestion-Box message approval queue, audit log; bulk status operations.

### Cross-cutting

- **Request id** (`X-Request-Id`) generated at the gateway, logged by every service (MDC), returned to clients.
- **Audit trail**: admin and shop mutations publish an `AuditEvent`; an async listener writes `audit_log` (Service Bus in Azure; in-process executor locally).
- **Caching**: Redis for dashboard aggregates and reference data (short TTL, evicted on writes). Locally the cache falls back to in-memory when no Redis is configured (`local` profile).
- **Validation**: Bean Validation on every request DTO; `GlobalExceptionHandler` already maps to the envelope.
- **Security**: JWT at the gateway, identity headers stripped and re-added, role re-check in services, parameterised JPA queries only (no string-built SQL), CSRF not applicable (bearer tokens, no cookies), admin headers already set (X-Frame-Options, nosniff), React escapes output (no `dangerouslySetInnerHTML`).
- **OpenAPI**: springdoc per service, aggregated in the gateway's Swagger UI.

## 3. Sample data (≥ 40,000 records)

A repeatable, seeded generator (`shop-service` `seed` profile, deterministic `Random(seed)`) that wipes and refills the shop schema, and a matching one in user-service for app users and issued CIDs. Planned volumes: 60 shops · 6,000 products · 9,000 variants · 6,000 listings · 15,000 orders · 35,000 order items · 45,000 order events · 12,000 reviews · 1,500 questions · 600 employees · 300 deliverers · 1,200 threads · 8,000 messages · 30,000 inventory/price changes — well over 40k, with realistic names (Chinese and English), price ranges per product kind, status mixes and dates spread over the last 12 months. One command resets and regenerates it.

## 4. Admin website

Pages (Ant Design, server-paginated tables with sort/filter/search, detail drawers, confirm dialogs for destructive/bulk actions, empty/loading/error states):

Dashboard (platform KPIs and charts) · App users · Issued CIDs · Staff & roles (permission matrix) · Shops · Products & listings (ban/unban, bulk) · Review queue (submissions approve/reject) · Orders · Reviews moderation · Suggestion Box approval queue · Notices (CRUD, schedule) · Audit log · System health (gateway/service actuator status).

## 5. Android

1. Replace the example repositories feature by feature with **API + Room cache** repositories (offline-first: show Room, refresh from network, keep working offline, queue nothing that needs the server while offline – show a clear offline message instead).
2. All repository calls become `suspend` and run on `Dispatchers.IO`; ViewModels expose state; fragments render.
3. Performance review of the heaviest screens (lists → `RecyclerView` with `DiffUtil` where a plain `LinearLayout` is used today, charts drawn once per data change, progress indicators animated from real state, Glide with sized requests).
4. Order of integration: Home dashboard → Approved listings (+history, edit) → Orders → Feedback → Employee management → Suggestion Box → Under review. Finance, ads, delivery, promotions, analytics, score, FAQ and management settings follow in a second phase with the same pattern.

## 6. Testing and load testing

- Backend: unit tests (services), `@SpringBootTest` + MockMvc API tests on H2-Oracle, auth/role tests (401/403 per endpoint group), DB integrity tests (FKs, cascades, history written in the same transaction).
- Admin: typecheck, lint, component tests for the table/filter hooks, and a scripted smoke run against the live backend.
- Android: unit tests for repositories/mappers (fake API), existing ValidationTest, instrumented smoke where an emulator is available.
- **Load tests**: k6 scripts (`loadtest/`) with a realistic user model (sign-in once, then dashboard / lists / detail / occasional writes with think time). **20,000 concurrent users with ~10 s think time ≈ 2,000 requests/s**; the test ramps 500 → 2,000 → 5,000 virtual users on one machine and records RPS, p50/p95/p99, error rate, CPU/memory and DB pool usage per step. The single-machine result gives per-instance capacity; the instance count for 20k users is computed from it and stated as an estimate, not as a measured 20k run, unless a test is run against a scaled-out Azure environment.

## 7. Delivery order

1. Backend: shop-service, schema, seeder, gateway route, request id, audit log, tests.
2. Admin: API layer + all pages above against the real backend.
3. Android: phase-1 repositories integrated, performance fixes.
4. Load tests, measurements, fixes for what they find.
5. Docs: API (OpenAPI), environment examples, seeding, deployment, architecture update.
