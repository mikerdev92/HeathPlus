# HealthPLUS – Feature List

Every feature in the project, grouped by part: **Backend** (Spring Boot microservices), **Admin panel** (Next.js website) and **Android app**. For endpoint details see [docs/api.md](docs/api.md); for design see [docs/architecture.md](docs/architecture.md).

**Contents**

1. [Backend](#1-backend)
2. [Admin panel](#2-admin-panel)
3. [Android app](#3-android-app)
4. [Infrastructure, tooling and quality](#4-infrastructure-tooling-and-quality)
5. [Languages and translation](#5-languages-and-translation)

---

## 1. Backend

Spring Boot 2.6.7 (Java 17 + Kotlin), Oracle, Redis, Azure Blob Storage, Azure Service Bus. Every client goes through the gateway.

| Service | Port | Purpose |
|---|---|---|
| gateway | 8080 | Routing, JWT check, rate limiting, system health |
| auth-service | 8081 | Sign-in, registration, tokens, passwords, website access |
| user-service | 8082 | Profiles, admin user management, issued CIDs |
| notice-service | 8083 | App notices |
| shops-service | 8084 | Shop profile and operations, delivery settings, site pages, History, admin Shops, the change-request queue, notification rules |
| finance-service | 8085 | Shop wallets, bills, deposits |
| staff-service | 8086 | Employees, deliverers, roles and permissions; decides which shop a call acts on |
| products-service | 8087 | Listings, drafts, options, stock and price history, product extras |
| order-service | 8088 | Orders, processing, deliveries, shipping costs, My orders, returns, reviews |
| store-service | 8089 | Store pages, cart, favourites, addresses, checkout, listing preview |
| statistics-service | 8090 | Analyze, Home charts, Sales report download, admin dashboard |
| admin-service | 8091 | Platform settings, FAQ, audit trail |
| media-service | 8092 | Files and pictures, and their approval |
| promotion-service | 8093 | Ads, classification services, Lowest service, bundles, preferentials, price reductions |
| warehouse-service | 8094 | Stock receipts, managed returns, consignors and their requests |
| notification-service | 8095 | Notifications, Suggestion Box, product questions |

Each service has its own Oracle schema; how the old shop-service was split is in [docs/service-split.md](docs/service-split.md).

### 1.1 Platform-wide

- **Common response envelope** `{success, data, error}` with stable error codes (`VALIDATION_FAILED`, `NOT_FOUND`, `MAINTENANCE`, …), on internal (service-to-service) answers too; the Feign clients unwrap it in one place.
- **One API style** ([docs/api-conventions.md](docs/api-conventions.md)) for every service, the Android app and the admin website (each section below lists its service's main paths): `GET` reads a list, one thing or a part of it; `PUT /things/{id}/{part}` sets one part; `PUT /things/{id}/status` sets a status; workflow decisions are `PUT /things/{id}/decision` with `{decision: APPROVED | REJECTED, reason}` (bulk: `PUT /things/decisions` with `ids`); actions that are not a field are `POST /things/{id}/actions/{action}`. Staff permissions follow the same paths.
- **Paged lists** (`page`, `size`, `total`); tabbed lists also return per-tab counts.
- **Search** (`q`, matched literally), sorting, and date filters in the caller's time zone (`tz`).
- **Date ranges**: Today, Yesterday, Last 7 days, This week, This month, Last 30/90 days, or Custom (up to 731 days); charts by hour, day or month.
- **Bean Validation** on every request body.
- **Optimistic locking** where two people may edit the same row.
- **Audit log** of every write, written asynchronously after commit, with the actor's name.
- **Request tracing**: `X-Request-Id` on every request, logged by every service and returned in the response.
- **Maintenance mode**: shop changes are refused (503) while reads keep working.
- **Resilience**: OpenFeign + Resilience4j circuit breakers, with gateway fallbacks.
- **Async events** via Azure Service Bus (`shop-events` topic) for audit entries; notifications go to notification-service through the outbox.
- **Shop access checked once in the gateway**: it asks staff-service which shop each `/api/shop` call acts on and what the caller's role allows, and passes the answer to every service as trusted headers.
- **Transactional outbox** between services (finance-service, staff-service, products-service, order-service and store-service → shops-service; order-, products-, store- and shops-service → statistics-service, each destination in its own lane): events are saved with the change and sent until accepted; each is safe to apply twice.
- **Idempotent internal calls**: a request id or ref per call, so a retry never charges or pays twice; a call made inside a failed change is undone.
- **OpenAPI / Swagger UI** per service (dev profile only), exported to [docs/openapi](docs/openapi).
- **Three environments**: dev, staging, prod (Spring profiles).
- **Security**: BCrypt (cost 12), no string-built SQL, CORS limited to admin origins, header-only tokens (no CSRF surface).

### 1.2 Gateway

- Path-based routing to every service.
- JWT validation; passes `X-User-Id` / `X-User-Roles` to services and strips client-sent copies.
- Role check on `/api/admin/**` (OPERATOR or ADMIN).
- **Rate limiting** per user, or per IP when anonymous (Redis).
- Fallback responses when a service circuit is open.
- `GET /api/admin/system/health`: live health, CPU, heap, threads, DB connections, request counts, latency, 5xx and uptime of every service.

### 1.3 auth-service

- **Registration** with CID, mobile (11 digits, starting with 199 or 197), name, gender, birthday, job, Net ID and password. The CID must be pre-issued, and each CID registers one account.
- **Sign-in**: app users use CID + Net ID + password; staff use email + password.
- **Tokens**: JWT access token, refresh token in Redis, refresh and logout.
- **Change own password**. All other sign-ins end, and this device gets a new token pair.
- **Admin password reset** for any account (ADMIN only). All of the account's sign-ins end.
- **Website access levels** (NONE / OPERATOR / ADMIN): read, change (ADMIN), list staff. Guarded against changing your own access (`OWN_ACCESS`) and against removing the last admin (`LAST_ADMIN`).
- **Create email staff accounts** (ADMIN).
- Session invalidation through a per-account generation counter in Redis.
- Internal endpoints for user creation, Net ID changes and audit forwarding.
- **API style** (follows the API conventions): sign up `POST /api/auth/accounts`; sign in `POST /api/auth/sessions`; refresh `POST /api/auth/sessions/actions/refresh`; sign out `POST /api/auth/sessions/actions/logout`; change your own password `PUT /api/auth/password`.


### 1.4 user-service

- `GET/PATCH /api/users/me`: view and edit your own profile.
- **Admin user management**: list and search (email, name, CID, Net ID, mobile, shop), view, edit, enable or disable.
- **Issued CIDs**: issue CIDs in bulk, list them, and revoke or re-enable them (status).
- Seed CIDs `DEV0000001`–`DEV0000020` in dev.
- **API style** (follows the API conventions): admin sets a user's or an issued CID's status with `PUT /api/admin/users/{id}/status`, `PUT /api/admin/cids/{cid}/status`; profile edits stay `PATCH` (only the fields sent change).


### 1.5 notice-service

- Public list of published notices for signed-in users (newest first, Redis-cached).
- Admin CRUD for notices: **draft**, **scheduled** (future publish time) or **published**, plus an *important* flag.
- **API style**: already followed the API conventions; its internal answers now come in the envelope too.


### 1.6 shops-service

What is left of the old shop-service once the other services took their parts (see [docs/service-split.md](docs/service-split.md)).

- **API style** (follows the API conventions): Return to Operations `POST /api/shop/operations/actions/resume`; admin shop status `PUT /api/admin/shops/{id}/status`; change request decisions `PUT /api/admin/changes/{id}/decision` and `PUT /api/admin/changes/decisions`; an approved change runs in the owning service through `POST /internal/changes/actions/apply`.

#### Shop (owner side, `/api/shop`)
- **Shop profile** (`me`, the Home header with the wallet balance copy from finance-service; visitors and the Home charts are statistics-service's, 1.12).
- **Shop operations**: shops with overdue orders are stopped automatically (every 5 min), and the shop can **return to operations** once no order is overdue.
- **Delivery settings** (currency, regions, paid/free delivery, fees, times) and **region services**; order-service reads them.
- **Management information** (e.g. manage returns, packing required), **About** page and **Team** members (ordered, ≤30).
- **Score history**.
- **History** in 15 types: account, company, product, inventory, order item, shipping, deliverer, review, comment, file, consignor, classification, financial, discount, waste. Built from copies of orders, products, addresses, bills and deposits the owning services send.

#### Change requests
- Shop add/change/delete requests that need the Administration Department's approval wait here; an approved change runs in the service that owns it (`POST /internal/changes/actions/apply` in products, order, staff and warehouse).

#### Notifications
- The **notification rules** stay here: every audit entry (this service's and the ones other services send) decides who hears what (orders, decisions, requests, returns, consignment…). Each notification is written to the outbox with the change and delivered by notification-service (1.17).

#### Other services ask it
- Shop names, states and owners, a shop's notices (for ads) and its order settings.
- What waits for review, for the admin dashboard (statistics-service).
- Every shop change goes to statistics-service through the outbox.

#### Admin API (`/api/admin`)
- Shops: list, details, people, user links, locations, edit, suspend/close/reactivate with a reason (ADMIN only), see stopped shops.
- Change request queue with single and bulk decisions.

#### Moved to other services
- Listings, submissions, moderation, min-price and photography requests: products-service (1.9). Orders, processing, returns, reviews: order-service (1.10). Store, cart, checkout: store-service (1.11). Analyze and the dashboard: statistics-service (1.12). Settings, FAQ, audit log: admin-service (1.13). Files and pictures: media-service (1.14). Ads and promotions: promotion-service (1.15). Warehouse and consignment: warehouse-service (1.16). Inbox, Suggestion Box, product questions: notification-service (1.17). Wallets and bills: finance-service (1.7). Staff, roles and the shop access check: staff-service (1.8).

### 1.7 finance-service

Own Oracle schema (`healthplus_finance`); the first service split out of shops-service.

- Shop **wallet** (RMB and USD), **bills** (pay from wallet or by Alipay, WeChat Pay or bank transfer), **deposits**: the app's Financial pages (`/api/shop/wallet`, `/bills`, `/deposits`), owner or staff by role.
- Admin: bills (confirm outside payments), deposits (complete or fail, ADMIN decides).
- Internal API for shops-service: issue a paid service's bill (once per service), find it, pay from the wallet, withdraw an unpaid bill, debit or credit the wallet with an idempotency ref.
- Tells shops-service when a bill is settled (the ad it paid for goes live) and when a balance changes, and sends it every bill and deposit change for its History -> Financial copy (newest version wins); audit entries go to the shared audit log.
- **API style** (follows the API conventions): pay a bill `POST /api/shop/bills/{number}/actions/pay`; admin confirms an outside payment `POST /api/admin/bills/{number}/actions/confirm`; deposit decision `PUT /api/admin/deposits/{id}/decision`; internal wallet moves `POST /internal/wallets/{shopId}/actions/debit|credit`, wallet payment `POST /internal/bills/{number}/actions/pay-wallet`, counts `GET /internal/bills/counts?shopId=`.

---

### 1.8 staff-service

Own Oracle schema (`healthplus_staff`); split out of shops-service after finance.

- **Employee management**: employees and deliverers (add, edit role and phones, reset password, ban), roles with permissions (six built-in roles per shop plus the shop's own, from number 100).
- **My role page**: the shops an account works for (its Net ID is the staff username), and the join when the role page opens.
- **Shop access check** for the gateway: owner or staff member, the role's permissions for that page, the shop's status and maintenance.
- Internal look-ups for the other services: deliverers for orders, staff names for History and statistics, the admin Users page's shop links, Net ID renames from user-service, and approved staff changes from the change queue.
- **API style** (follows the API conventions): set a staff member's password `PUT /api/shop/staff/{id}/password` and status `PUT /api/shop/staff/{id}/status`; take up a role `POST /api/shop/me/roles/{shopId}/actions/join`.

### 1.9 products-service

Own Oracle schema (`healthplus_products`); split out of shops-service after staff.

- **Listings and drafts**: create, edit (options with their own price, inventory and inventory id), submit for review, withdraw, trash, restore, delete from Trash; price and inventory changes with their history; featured, hints, reset to the last approved values, pictures (approved pictures of the shop only).
- **Product extras**: trash classes, minimum price requests (Lowest service), photography requests, duplicating another shop's product, the product menu counts, CSV exports.
- Admin: approve, reject, ban, unban (also in bulk), minimum price decisions, photography requests.
- **Stock moves** for order-service and warehouse-service (orders, cancellations, returns, receipts, consignment): applied once per reference, never below zero, undone if shops-service's transaction fails.
- Keeps **shops-service's read copy** of products current through the outbox, so orders, the store and statistics keep reading products locally.
- **API style** (follows the API conventions): set price and inventory `PUT /api/shop/listings|submissions/{id}/price|inventory`; listing steps `POST /api/shop/listings/{id}/actions/trash|restore|unban|reset`; submission steps `POST /api/shop/submissions/{id}/actions/submit|withdraw|trash|restore`; admin decisions `PUT /api/admin/products/{id}/decision`, `PUT /api/admin/products/decisions`, `PUT /api/admin/min-price-requests/{id}/decision`; ban and unban `POST /api/admin/products/{id}/actions/ban|unban` (many: `POST /api/admin/products/actions/ban|unban`); shoot request status `PUT /api/admin/photo-requests/{id}/status`; internal price `PUT /internal/products/{id}/price`, undo a stock move `POST /internal/stock/moves/actions/undo?ref=`.

### 1.10 order-service

Own Oracle schema (`healthplus_orders`); split out of shops-service after products.

- **Shop orders**: tabs with counts, search and filters, details with history, accept, cancel (with reason), deliverer, delivery time and info, delivery fee, items, start delivery, complete; bulk actions; CSV export.
- **Order processing**: print and print status, packing, consolidated shipments, returns and refunds; shipping costs per company and region.
- **My orders** (buyer): list and counts, details, pay, cancel, confirm receipt, review, return requests (and withdrawing them).
- **Reviews**: the shop's feedback page; admin moderation (approve, reject, in bulk).
- Order changes wait in the change queue when the shop's gate is on; approved ones are applied here.
- Keeps **shops-service's read copy** of orders current through the outbox, and sends it each change's effects (score, notifications), applied once; consignment sales and refunds and held returns go to warehouse-service in a lane of their own.
- **API style** (follows the API conventions): order steps are actions, `POST /api/shop/orders/{id}/actions/accept|await-service|arrive|cancel|pack|unpack|leave-shipment` and for the buyer `POST /api/shop/store/orders/{id}/actions/pay|cancel|receive`; print `POST /api/shop/orders/actions/print`; bulk setters `PUT /api/shop/orders/print-status`, `PUT /api/shop/orders/delivery-fee`; take products back `POST /api/shop/orders/{id}/returns`; turn down a return request `PUT /api/shop/orders/{id}/return-request/decision` (REJECTED with a reason); review decisions `PUT /api/admin/reviews/{id}/decision` and `PUT /api/admin/reviews/decisions`; internal checkout `POST /internal/orders`, a buyer's tab counts `GET /internal/orders/counts?buyerId=`.

### 1.11 store-service

Own Oracle schema (`healthplus_store`); split out of shops-service after orders.

- **Store pages** for every app user: products on sale in open shops (search, kind, shop, sort), product page with options, pictures, hints, rating and the latest reviews; the shop's preview of its own listing.
- **Cart** (options, stock, own-shop and minimum-count checks), **favourites**, **delivery addresses** (one default, location picker).
- **Checkout**: quote per shop with delivery fees, then the orders are handed to order-service, which takes the stock all or nothing.
- **Me**: whether the user owns a shop, cart / favourite / address counts, My orders counts, staff and consignor roles.
- Keeps **shops-service's read copy** of addresses current (admin statistics by city).
- **API style** (follows the API conventions): select or clear the whole cart `PUT /api/shop/store/cart/selection`; one cart line keeps `PATCH /api/shop/store/cart/{id}` (only the fields sent change: quantity, selected).

### 1.12 statistics-service

Own Oracle schema (`healthplus_statistics`); split out of shops-service after the store.

- **Analyze** (`/api/shop/stats/**`): sale status, credit, visitors (wired/mobile), earnings, earning days, orders, clients, deliveries, employees, search words, products (with per-product history/orders), monthly, inventory levels (OUT/LOW/SLOW/OK, days of cover), price comparison with other shops, and their CSV downloads; the **Sales report** download. Cached per shop and arguments (60 s).
- **Home charts**: order status (submitted / completed / canceled, delivery fees, unpaid and free deliveries) and sales by range.
- **Admin dashboard** (whole platform or one shop, with place, product, kind, order, delivery and user-type filters; KPIs, period comparison, charts) and **per-shop statistics** with totals.
- Keeps **its own copies** of orders, products, shops, reviews, return requests and addresses, fed by the owners' outboxes; owns visitors, search words and employees' daily work.
- Reads every time as UTC, so "today" is right in any zone on any server.
- **API style**: already followed the API conventions; its internal answers now come in the envelope too.

### 1.13 admin-service

Own Oracle schema (`healthplus_admin`); split out of shops-service after statistics.

- **Platform settings**: default language, maintenance mode and message, low-stock threshold, products allowed to a new shop, order processing hours (1–720). Staff read them, only ADMIN changes them; every service reads them (shops-service keeps them 30 s and uses the last answer while admin-service is down).
- **App start-up configuration** (`/api/shop/config`) and the **help centre FAQ** (`/api/shop/faq`); staff add and edit questions, only ADMIN deletes.
- **Audit trail** of every service, searchable by actor, action, entity, shop and time; shops-service forwards each entry through its outbox and it is written once.
- **API style**: already followed the API conventions; its internal answers now come in the envelope too.

### 1.14 media-service

Own Oracle schema (`healthplus_media`); split out of shops-service after admin.

- **Pictures** (JPEG/PNG ≤ 2 MB): public URLs `/api/shop/media/<key>` cached for 7 days, with smaller copies (`size=s` 320 px, `size=m` 960 px).
- **Files** (app sidebar): 200 MB per shop, search, pictures/PDFs, rename, delete idle files (no product or ad shows them), see which products use a picture, submit a picture for approval. Staff need the Files permission.
- **Picture approval** (admin panel): drafts stay with the shop until submitted; approved pictures can go on products and ads, and an approval cannot be taken back while one shows the picture.
- Which pictures are in use is asked from products-service (galleries and options) and promotion-service (image ads); products-service and promotion-service ask it before they show a picture. Its changes reach History and notifications as audit entries sent through its outbox.
- **API style** (follows the API conventions): rename a file `PUT /api/shop/files/{key}/name`; send it for review `POST /api/shop/files/{key}/actions/submit`; admin decision `PUT /api/admin/media/{key}/decision`.

### 1.15 promotion-service

Own Oracle schema (`healthplus_promotion`); split out of shops-service after media.

- **Ads**: Notice news and image ads showing one of the shop's notices (an approved picture for image ads), charged once per request as a finance-service bill; pay from the wallet; publication censorship requests (no payment); delete unless displaying. finance-service tells it when a bill is paid (`BILL_SETTLED`, its own outbox lane), and the ad then waits for its display period.
- **Classification services**: platform themes and classifications, the shop's products in a classification (each reviewed).
- **Promotions**: the Lowest service (price per day × days, charged once), bundles, preferentials (at most 15 days, reviewed, 15 days' wait after a period) and price reductions (below the price, no overlap).
- **Admin review**: ads, classification products and preferentials.
- Products are read live from products-service (a product deleted there drops out of the lists); its changes reach History (Classification, Discount) and notifications as audit entries sent through its outbox to shops-service. media-service asks it which pictures image ads show.
- **API style** (follows the API conventions): pay an ad from the wallet `POST /api/shop/ads/{id}/actions/pay-wallet`; take products out of a classification `POST /api/shop/classification/services/{id}/products/actions/remove`; bundle in use `PUT /api/shop/bundles/{id}/in-use`; reduced price `PUT /api/shop/reductions/{id}/reduced-price`; admin moves an ad `PUT /api/admin/ads/{id}/status`; decisions `PUT /api/admin/classification-products/{id}/decision`, `PUT /api/admin/preferentials/{id}/decision`.

### 1.16 warehouse-service

Own Oracle schema (`healthplus_warehouse`); split out of shops-service after promotion.

- **Warehouse**: stock summary and low/out-of-stock lists (read live from products-service), **goods received** (batch, expiry, supplier) verified into stock or rejected with a reason, and **managed returns** (canceled orders' products, when the shop manages returns) restocked or discarded.
- **Consignment**: consignors (app accounts by Net ID, commission rate) and which listings are theirs (the mark is kept on products-service's products), their inventory / price / payment requests approved or rejected (payouts are taken from the shop wallet in finance-service), consignment finance (sales, commission, refunds, paid out, owed) and the **consignor's own page** (shops, products, requests, entries, new request, cancel).
- order-service sends consignment sales and refunds and the returns to hold, each applied once. Stock changes are products-service's stock moves, put back if a change rolls back.
- Shop live writes wait in shops-service's change queue and run here when approved. Audit entries (History → Consignor) and notifications (requests to the shop, decisions to the consignor) go to shops-service through the outbox.
- `GET /api/admin/shops/{id}/warehouse`: the admin panel's read-only view; store-service asks it which shops a user consigns to.
- **API style** (follows the API conventions): verify or reject goods received `PUT /api/shop/receipts/{id}/decision`; held returns `POST /api/shop/returns/{id}/actions/restock|discard`; consignor status `PUT /api/shop/consignors/{id}/status`; consignor requests `PUT /api/shop/consignment/{kind}-requests/{id}/decision`; a consignor withdraws a request `POST /api/shop/consignor/{consignorId}/requests/{id}/actions/cancel`.

### 1.17 notification-service

Own Oracle schema (`healthplus_notification`); split out of shops-service after warehouse.

- **Inbox** (the bell in the app and the admin website): audiences USER / SHOP (app) and STAFF (admin); unread count, mark read (single, list, all up to an id); deleted after 90 days. An app user reads their own and the shop they own (asked of shops-service, kept for a minute). Notifications arrive from shops-service's notification rules through its outbox, each written once by event id.
- **Suggestion Box**: conversations by channel (Users, Administration Department, Petition box), messages with before/after paging, the products a customer ordered (asked of order-service), and the Administration Department's approval queue, replies and statuses.
- **Product questions**: shoppers ask on a product's page (masked names, 20 a day; the product read from products-service, the asker's name and age from user-service); the platform approves or rejects (single and bulk); the shop answers from Home → Products ask and sets a status (Accepted / Discussing / Resolved); answered questions show to every shopper.
- Its changes go to shops-service as audit entries through the outbox: History (Comment reads the questions here), staff notifications about new questions and conversations, and admin-service's trail.
- Answers shops-service's admin dashboard count of messages waiting for review (statistics-service reads it there).
- **API style** (follows the API conventions): mark one read `PUT …/notifications/{id}/read`, several `POST …/notifications/actions/read`, everything `POST …/notifications/actions/read-all`; answer a question `PUT /api/shop/questions/{id}/answer`; question and conversation status `PUT …/questions/{id}/status`, `PUT /api/admin/threads/{id}/status`; Administration Department decisions `PUT /api/admin/messages/{id}/decision`, `PUT /api/admin/questions/{id}/decision`, and in bulk `PUT /api/admin/messages/decisions`, `PUT /api/admin/questions/decisions`.

## 2. Admin panel

Next.js (App Router), TypeScript, Ant Design 5. URL: `http://localhost:3000` locally.

### 2.1 General

- **Sign-in page**: email + password (staff), or CID + Net ID + password (app users with website access).
- **Role-based access** (`lib/rbac.ts`): menu items and routes are filtered by role (OPERATOR / ADMIN); the backend enforces it again.
- **Languages**: English / 简体中文 from `src/i18n/messages.ts`, switching the Ant Design locale too.
- **Theme**: Light / Dark / System (header and sign-in page).
- **Notification bell** with an unread count (polls every 30 s and when the tab becomes visible) and an **inbox** shortcut listing waiting reviews, products and messages.
- **Change my password** (header menu).
- Loading, empty and error states on every page. Mobile-friendly layout.

### 2.2 Pages

| Group | Page | Features |
|---|---|---|
| **Analytics** | Dashboard (`/`) | Platform KPIs and charts by period or custom range; narrow to one shop |
| | Shop statistics (`/stats`) | Every shop's submitted, items, completed, canceled, cancel rate, turnover, average order, delivery fees; search, status filter, sort, CSV export, totals |
| **Shops & trade** | Shops (`/shops`) | Search, running/stopped filter, edit, suspend / close / reactivate with a reason |
| | Shop detail (`/shops/[id]`) | Tabs: Listings, Orders, Reviews, Conversations, Statistics, Warehouse & consignment |
| | Listings (`/listings`) | Browse every shop's products, product drawer |
| | Orders (`/orders`) | Search, timeline, flags (printed, packed, refunded), items and amounts |
| **Moderation** | Product review (`/review`) | Approve/reject submissions, single and bulk |
| | Reviews (`/reviews`) | Approve/reject customer reviews (bulk), ratings, photos |
| | Messages (`/messages`) | Message approval queue: approve or reject |
| | Threads (`/threads`) | Read conversations, set status, reply as the Administration Department |
| **Shop services** | Bills & deposits (`/finance`) | Confirm outside payments; complete or fail deposits (ADMIN decides) |
| | Ads review (`/ads`) | Paid and censorship ads: check, approve, reject with a reason |
| | Classification products (`/classification`) | Approve/reject products in classification services |
| | Preferential review (`/preferentials`) | Approve/reject discount-rate and bonus-points entries |
| | Minimum price requests (`/min-prices`) | Approve (writes price history) or reject |
| | Photography requests (`/photography`) | Accept with a shoot date, start the shoot |
| | Shop FAQ (`/faq`) | Add/edit FAQ (type, linked app page, position); delete is ADMIN only |
| **Users** | Users (`/users`) | Search, filter by shop (owner + staff), edit profile, enable/disable, website access level, create staff account, reset password (ADMIN) |
| | CIDs (`/cids`) | Issue CIDs, see registered user and dates, revoke |
| **System** | Notices (`/notices`) | Create/edit/delete notices, important flag, schedule publish time, drafts |
| | Notifications (`/notifications`) | Staff inbox with read/unread |
| | Audit log (`/audit`) | Action, actor, entity, shop, detail, request ID |
| | Roles (`/roles`) | Who has website access, admin roles, shop permission catalogue |
| | System (`/system`) | Live health of every service (CPU, heap, threads, DB, requests, latency, 5xx, uptime), auto-refresh every 10 s |
| | Settings (`/settings`) | Default app language, maintenance mode and message, low-stock threshold, products permitted for new shops, order processing time (ADMIN edits) |

---

## 3. Android app

Kotlin, Android Views built in code (no Compose), AppCompat/Material, Hilt, Room, Retrofit + OkHttp 3.12, Glide. **minSdk 19**, Poppins font only. Flavors `dev`, `staging`, `prod`.

### 3.1 General

- **Branding**: HealthPlus store icon on white, with a splash screen.
- **Works offline**: every screen keeps its last response in Room (`api_cache`) and shows it under an "offline" strip with the time it was saved; Retry; reloads when the connection returns. Notices are cached in Room. Notification read marks made offline sync later.
- **Two sides**: every user is a **Normal user** (store side). Shop owners also get the **shop side** (My page ↔ To my Shop). Staff get **To my role page**. Consignors get a consignor page.
- **Role-aware UI** (`RoleAccess.kt`): menus, tabs and Home sections show only what the role can open.
- **Theme**: Light / Dark / System. **Languages**: English / Chinese from string resources (`values/` and `values-zh/`).
- **Notifications bell**: unread count polled every minute, inbox with read / read all.
- TLS 1.2 on old devices, token refresh (`TokenAuthenticator`), CSV download.

### 3.2 Registration and sign-in

- **Register**: CID (issued), mobile 199/197, name, gender, birthday, job, Net ID, password + confirm; validated on the phone and the server. Registering signs the user in.
- **Sign in** with CID + Net ID + password.
- **Settings**: change password, app language, theme (System / Light / Dark), app version; sign out from the sidebar.

### 3.3 Notices and page frame

- **Notice list**: blue header, search, important first, read/unread by text colour, corner badges (red `!` / blue `N`), pull to refresh, load more.
- **Notice detail**: previous / next; opening marks it read.
- **Red notice panel** on every page (first unread, All notices, X until a new notice is posted).
- **White strip** with "Don't show for a day".
- **Bottom nav** (Home, Orders, Suggestions, Products, Feedback) hides while scrolling.

### 3.4 Store side (Normal user)

- Bottom tabs: Home, Categories, Cart (badge), Orders, Me. The sidebar lists everything with counts.
- **Home**: search, category chips, sort (Latest, Best selling, Price ↑/↓), 2-column paged grid.
- **Categories**.
- **Product page**: picture, price per option, stock, sales, rating, shop, quantity with minimum, description, reviews, **questions & answers**, favourite, Add to cart, Buy now (blocked for your own shop or out of stock).
- **Cart**: grouped by shop, select/all, quantity, remove, unavailable lines greyed, Checkout (n).
- **Checkout**: address, delivery (Express, Same day, Pick up), payment (WeChat Pay, Alipay, Bank card, Cash on delivery; simulated), note, one order per shop, Pay now / Pay later.
- **My orders**: All, To pay, To ship, To receive, To review, Completed, Canceled; Pay, Cancel, Confirm receipt, Review (stars + text), **Return request** / withdraw.
- **Order details** with history.
- **Favorites**, **Addresses** (≤20, default), **My page** (profile card, counts, orders by state, services, ad banner, popular products), **Profile**.

### 3.5 Shop side (owner / staff)

- **White header + sidebar** (two-thirds width): user info, My page, logout, and all menu items.
- **Home dashboard**: shop name and balance; order status chart (Submit/Complete/Cancel), delivery fees, unpaid/free delivery; sales chart and turnover; shop info (products vs permitted, stock status, visitors wired/mobile); **product questions** with status, answer and full-screen modal.
- **Products**: bottom sheet with Duplicate products, Approved listings, Under review, Photography, Lowest-price management, Trash management; product edit, drafts, history.
- **Orders**: list, details, edit, order rules, accept / await service / arrive / cancel, deliverer, delivery time and info.
- **Order processing**: print delivery notes and packing lists (phone print service), packing, ship together, returns and refunds, CSV download, return requests.
- **Delivery**: delivery method, order service, region services and region edit.
- **Ad manage / Publication censorship**: notice news, image ads, classification services, sale help.
- **Reduce service**: normal reduce, add reduction, bundles, preferential, lowest service.
- **Analytical statistics**: summary, earnings, products and product history, search counts, deliverers, employees, shipping costs, monthly, inventory, price comparison, CSV export.
- **Financial**: shop wallet, bills, deposit history, sales report, sales by product.
- **Feedback** (product and company reviews, view only).
- **Employee management**: employees and deliverers, add role with permissions, Ban / Allow again.
- **Suggestion Box**: threads and chat (Users, Administration Department, Petition box).
- **Warehouse**: stock, goods received (verify/reject), returns (restock/discard).
- **Consignment**: consignors, products, inventory/price/payment requests, finance, refunds; **consignor page** for consignors.
- **History**: the 15 history types, searchable by date range.
- **Files**: shop files (images/PDF), storage use, rename, delete idle, where used.
- **Management Information Settings**: shop info, manage returns, packing required, About and Team pages.
- **Score history**, **FAQ**, **Notices**, **Settings**.

---

## 4. Infrastructure, tooling and quality

- **Azure infrastructure as code** ([infra/bicep](infra/bicep)): App Service per environment (dev / staging / prod), Key Vault, Redis, Service Bus, Blob Storage; Oracle schema scripts.
- **CI** (GitHub Actions): backend tests, Android lint + unit tests + assemble, admin lint + typecheck + build.
- **CD**: builds service JARs and the admin standalone build, deploys with `az webapp deploy`, checks gateway readiness.
- **Seeder** ([backend/tools/seeder](backend/tools/seeder)): about 180,000 linked test rows with a real product catalogue and images (`scripts/seed.ps1`).
- **Scripts**: start/stop backend (all six services), seed (fills the finance schema too), load test, OpenAPI export (PowerShell).
- **Load tests** with k6 ([load/](load)); capacity notes in [docs/performance.md](docs/performance.md).
- **Database migrations**: Flyway per service (shops-service V1–V29, finance-service V1, staff-service V1, products-service V1, order-service V1, store-service V1, statistics-service V1, admin-service V1–V2); `infra/oracle/move-finance-data.sql`, `move-staff-data.sql`, `move-products-data.sql`, `move-orders-data.sql` and `move-store-data.sql` copy existing data to the new services once.
- **Tests**: auth-service, user-service, shops-service, finance-service, staff-service, products-service, order-service, store-service, statistics-service and admin-service unit/integration tests (incl. the StaffRules coverage check).

---

## 5. Languages and translation

Supported languages: **English** and **简体中文 (Chinese)**. There are two kinds of text, handled differently.

### 5.1 Fixed UI text: string files (in use)

All menus, buttons, labels, hints and error messages come from files in the code, **not from the database**.

| Part | Source | Switched by |
|---|---|---|
| Android | `res/values/strings.xml` (English) and `res/values-zh/strings.xml` (Chinese), 2,597 strings each | Settings → Language |
| Admin panel | `admin/src/i18n/messages.ts` (both languages in one file) | Language switch in the header and on the sign-in page |
| Notifications | Built on the client from `type` + `params` using the files above; an unknown type shows a generic "update the app" line | Same as above |
| Server errors | The server sends a stable code (`OUT_OF_STOCK`, `CID_NOT_ISSUED`, …). The app turns codes into translated text (`messageRes()`); the admin panel translates some codes (e.g. `OWN_ACCESS`, `LAST_ADMIN`) and otherwise shows the server's English message | Same as above |

The platform's **default app language** is set in admin Settings.

### 5.2 User-written content

Content people type (product names and descriptions, notices, reviews, questions, messages) is stored and shown **in the language it was written in**.
