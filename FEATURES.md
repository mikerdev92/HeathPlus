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
| shop-service | 8084 | Shops, admin moderation (being split up: [docs/service-split.md](docs/service-split.md)) |
| finance-service | 8085 | Shop wallets, bills, deposits |
| staff-service | 8086 | Employees, deliverers, roles and permissions; decides which shop a call acts on |
| products-service | 8087 | Listings, drafts, options, stock and price history, product extras |
| order-service | 8088 | Orders, processing, deliveries, shipping costs, My orders, returns, reviews |
| store-service | 8089 | Store pages, cart, favourites, addresses, checkout, listing preview |
| statistics-service | 8090 | Analyze, Home charts, Sales report download, admin dashboard |
| admin-service | 8091 | Platform settings, FAQ, audit trail |

### 1.1 Platform-wide

- **Common response envelope** `{success, data, error}` with stable error codes (`VALIDATION_FAILED`, `NOT_FOUND`, `MAINTENANCE`, …).
- **Paged lists** (`page`, `size`, `total`); tabbed lists also return per-tab counts.
- **Search** (`q`, matched literally), sorting, and date filters in the caller's time zone (`tz`).
- **Date ranges**: Today, Yesterday, Last 7 days, This week, This month, Last 30/90 days, or Custom (up to 731 days); charts by hour, day or month.
- **Bean Validation** on every request body.
- **Optimistic locking** where two people may edit the same row.
- **Audit log** of every write, written asynchronously after commit, with the actor's name.
- **Request tracing**: `X-Request-Id` on every request, logged by every service and returned in the response.
- **Maintenance mode**: shop changes are refused (503) while reads keep working.
- **Resilience**: OpenFeign + Resilience4j circuit breakers, with gateway fallbacks.
- **Async events** via Azure Service Bus (`shop-events` topic) for notifications and audit entries.
- **Shop access checked once in the gateway**: it asks staff-service which shop each `/api/shop` call acts on and what the caller's role allows, and passes the answer to every service as trusted headers.
- **Transactional outbox** between services (finance-service, staff-service, products-service, order-service and store-service → shop-service; order-, products-, store- and shop-service → statistics-service, each destination in its own lane): events are saved with the change and sent until accepted; each is safe to apply twice.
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

### 1.4 user-service

- `GET/PATCH /api/users/me`: view and edit your own profile.
- **Admin user management**: list and search (email, name, CID, Net ID, mobile, shop), view, edit, enable or disable.
- **Issued CIDs**: issue CIDs in bulk, list them, and revoke or re-enable them (status).
- Seed CIDs `DEV0000001`–`DEV0000020` in dev.

### 1.5 notice-service

- Public list of published notices for signed-in users (newest first, Redis-cached).
- Admin CRUD for notices: **draft**, **scheduled** (future publish time) or **published**, plus an *important* flag.

### 1.6 shop-service

#### Shop (owner side, `/api/shop`)
- **Shop config and profile** (`me`, the Home header; its visitors come from statistics-service). The Home charts are statistics-service's (1.12).
- **Shop operations**: shops with overdue orders are stopped automatically (every 5 min), and the shop can **return to operations** once no order is overdue.
- **Product Q&A**: answer questions and set their status (Accepted / Discussing / Resolved). The buyer is notified.
- **Approved listings**: edit, price, inventory, trash/restore, delete, inventory and price history, featured flag, customer hints (≤5), reset to the version before the last edit, preview.
- **Submissions (under review)**: create, edit, submit, withdraw, trash, restore, with filters (scheduled, out of stock, no inventory, no price).
- **Duplicate products** from the catalogue.
- **Trash classifications** (waste classes).
- **Photography requests**.
- **Lowest-price management** and minimum-price requests.
- **Pictures/media upload** (JPEG/PNG ≤ 2 MB). Public image URLs are cached for 7 days.
- **Files**: 200 MB per shop, images and PDFs, rename, delete idle files, see which products use a picture, set a listing's picture.

#### Orders and delivery
- Order list, details, previous/next, deliveries, accept, await service, arrive, cancel, edit order, delivery info, products and delivery time, delivery fee.
- **Deliverer assignment** and changes.
- **Order processing**: summary, print queue (printed / not printed, print counts), packing (pack/unpack; packing can be made required), ship together (consolidated shipments), returns with partial refunds, and refund list.
- **Buyer return requests**: approve or reject with a note.
- **CSV exports** of orders, listings, inventory, sales report and statistics.
- **Shipping costs**: enter the real cost per order, with totals by delivery method.
- **Delivery settings** (currency, regions, paid/free delivery, fees, times) and **region services**.

#### Staff and roles (moved to staff-service, see 1.8)
- **`X-Shop-Id` + StaffRules**: every shop endpoint is gated by permission, checked by the gateway with staff-service; finer checks inside an endpoint read the forwarded permissions. A test checks that every endpoint is covered.
- Shows deliverers on orders and staff names in History and statistics, asked from staff-service.

#### Warehouse and consignment
- Stock summary, low/out-of-stock lists.
- **Goods received** (batch, expiry, supplier), verify or reject.
- **Managed returns**: restock or discard.
- **Consignors** (app accounts by Net ID, commission rate), product assignment.
- **Consignor requests** (inventory / price / payment): approve or reject; payouts come from the shop wallet.
- **Consignment finance**: sales, commission, refunds, paid out, owed.
- **Consignor side**: shops, products, requests, entries, new request, cancel.

#### Finance (moved to finance-service, see 1.7)
- Ads and the Lowest service ask finance-service for their bill; an ad's **Pay from wallet** and consignment **payouts** are paid there.
- Keeps a copy of each shop's balance (for the Home header and the admin shop list), updated by finance-service.
- `GET /internal/shop-access`: tells other services which shop an `/api/shop` call acts on, with the same owner, staff-role, suspension and maintenance checks.

#### Promotions and ads
- **Ads**: notice/image ads, requests charged once as a bill, censorship requests, pay from wallet, delete.
- **Classification services**: themes, services, add/remove products.
- **Lowest service** (charged once), **bundles**, **preferentials** (15-day limit, cool-down), **price reductions** (no overlap).

#### Settings, site and history
- **Management information** (e.g. manage returns, packing required), **About** page and **Team** members (ordered, ≤30).
- **Score history** (the FAQ is admin-service's, 1.13).
- **History** in 15 types: account, company, product, inventory, order item, shipping, deliverer, review, comment, file, consignor, classification, financial, discount, waste.

#### Statistics (moved to statistics-service, see 1.12)
- Sends every shop change to statistics-service through its outbox (a Hibernate listener records it in the same transaction), and tells it what waits for review.

#### Suggestion Box
- Conversation threads by channel (Users, Administration Department, Petition box), messages with before/after paging, and the products a customer ordered.

#### Store (buyer side, `/api/shop/store`)
- Store profile (`hasShop`, counts, roles, consignments).
- **Product browsing**: search, kind, sort by Latest / Sales / Price ↑↓; product detail with options.
- **Product questions** (masked names, 20 a day per user).
- **Cart** (≤50 lines, select/unselect), **addresses** (≤20, one default), **favorites**.
- **Quote and checkout**: one order per shop, stock reserved.
- **My orders**: tabs All / To pay / To ship / To receive / To review / Completed / Canceled; pay, cancel, confirm receipt, review.
- **Return requests** within 7 days of delivery, withdraw.

#### Notifications (in-app inbox)
- Created by shop-service events (orders, decisions, questions, returns, consignment…).
- Audiences USER / SHOP (app) and STAFF (admin). Unread count, mark read (single, list, all up to an id). Deleted after 90 days.

#### Admin API (`/api/admin`)
- Dashboard and per-shop statistics: statistics-service (1.12).
- Shops: edit, suspend/close/reactivate with a reason, see stopped shops, warehouse view.
- Listings and submissions moderation (single and bulk), products, orders, reviews.
- Message approval queue and threads.
- Permission catalogue. The audit log and platform settings are admin-service's (1.13).
- Queues: ads, classification products, preferentials, min-price requests, photography requests.
- Staff notifications.

### 1.13 admin-service

Own Oracle schema (`healthplus_admin`); split out of shop-service after statistics.

- **Platform settings**: default language, maintenance mode and message, low-stock threshold, products allowed to a new shop, order processing hours (1–720). Staff read them, only ADMIN changes them; every service reads them (shop-service keeps them 30 s and uses the last answer while admin-service is down).
- **App start-up configuration** (`/api/shop/config`) and the **help centre FAQ** (`/api/shop/faq`); staff add and edit questions, only ADMIN deletes.
- **Audit trail** of every service, searchable by actor, action, entity, shop and time; shop-service forwards each entry through its outbox and it is written once.

### 1.12 statistics-service

Own Oracle schema (`healthplus_statistics`); split out of shop-service after the store.

- **Analyze** (`/api/shop/stats/**`): sale status, credit, visitors (wired/mobile), earnings, earning days, orders, clients, deliveries, employees, search words, products (with per-product history/orders), monthly, inventory levels (OUT/LOW/SLOW/OK, days of cover), price comparison with other shops, and their CSV downloads; the **Sales report** download. Cached per shop and arguments (60 s).
- **Home charts**: order status (submitted / completed / canceled, delivery fees, unpaid and free deliveries) and sales by range.
- **Admin dashboard** (whole platform or one shop, with place, product, kind, order, delivery and user-type filters; KPIs, period comparison, charts) and **per-shop statistics** with totals.
- Keeps **its own copies** of orders, products, shops, reviews, return requests and addresses, fed by the owners' outboxes; owns visitors, search words and employees' daily work.
- Reads every time as UTC, so "today" is right in any zone on any server.

### 1.11 store-service

Own Oracle schema (`healthplus_store`); split out of shop-service after orders.

- **Store pages** for every app user: products on sale in open shops (search, kind, shop, sort), product page with options, pictures, hints, rating and the latest reviews; the shop's preview of its own listing.
- **Cart** (options, stock, own-shop and minimum-count checks), **favourites**, **delivery addresses** (one default, location picker).
- **Checkout**: quote per shop with delivery fees, then the orders are handed to order-service, which takes the stock all or nothing.
- **Me**: whether the user owns a shop, cart / favourite / address counts, My orders counts, staff and consignor roles.
- Keeps **shop-service's read copy** of addresses current (admin statistics by city).

### 1.10 order-service

Own Oracle schema (`healthplus_orders`); split out of shop-service after products.

- **Shop orders**: tabs with counts, search and filters, details with history, accept, cancel (with reason), deliverer, delivery time and info, delivery fee, items, start delivery, complete; bulk actions; CSV export.
- **Order processing**: print and print status, packing, consolidated shipments, returns and refunds; shipping costs per company and region.
- **My orders** (buyer): list and counts, details, pay, cancel, confirm receipt, review, return requests (and withdrawing them).
- **Reviews**: the shop's feedback page; admin moderation (approve, reject, in bulk).
- Order changes wait in the change queue when the shop's gate is on; approved ones are applied here.
- Keeps **shop-service's read copy** of orders current through the outbox, and sends it each change's effects (score, consignment, held returns, notifications), applied once.

### 1.9 products-service

Own Oracle schema (`healthplus_products`); split out of shop-service after staff.

- **Listings and drafts**: create, edit (options with their own price, inventory and inventory id), submit for review, withdraw, trash, restore, delete from Trash; price and inventory changes with their history; featured, hints, reset to the last approved values, pictures (approved pictures of the shop only).
- **Product extras**: trash classes, minimum price requests (Lowest service), photography requests, duplicating another shop's product, the product menu counts, CSV exports.
- Admin: approve, reject, ban, unban (also in bulk), minimum price decisions, photography requests.
- **Stock moves** for shop-service (orders, cancellations, returns, receipts, consignment): applied once per reference, never below zero, undone if shop-service's transaction fails.
- Keeps **shop-service's read copy** of products current through the outbox, so orders, the store and statistics keep reading products locally.

### 1.8 staff-service

Own Oracle schema (`healthplus_staff`); split out of shop-service after finance.

- **Employee management**: employees and deliverers (add, edit role and phones, reset password, ban), roles with permissions (six built-in roles per shop plus the shop's own, from number 100).
- **My role page**: the shops an account works for (its Net ID is the staff username), and the join when the role page opens.
- **Shop access check** for the gateway: owner or staff member, the role's permissions for that page, the shop's status and maintenance.
- Internal look-ups for the other services: deliverers for orders, staff names for History and statistics, the admin Users page's shop links, Net ID renames from user-service, and approved staff changes from the change queue.

### 1.7 finance-service

Own Oracle schema (`healthplus_finance`); the first service split out of shop-service.

- Shop **wallet** (RMB and USD), **bills** (pay from wallet or by Alipay, WeChat Pay or bank transfer), **deposits**: the app's Financial pages (`/api/shop/wallet`, `/bills`, `/deposits`), owner or staff by role.
- Admin: bills (confirm outside payments), deposits (complete or fail, ADMIN decides).
- Internal API for shop-service: issue a paid service's bill (once per service), find it, pay from the wallet, withdraw an unpaid bill, debit or credit the wallet with an idempotency ref.
- Tells shop-service when a bill is settled (the ad it paid for goes live) and when a balance changes; audit entries go to the shared audit log.

---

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
- **Database migrations**: Flyway per service (shop-service V1–V29, finance-service V1, staff-service V1, products-service V1, order-service V1, store-service V1, statistics-service V1, admin-service V1–V2); `infra/oracle/move-finance-data.sql`, `move-staff-data.sql`, `move-products-data.sql`, `move-orders-data.sql` and `move-store-data.sql` copy existing data to the new services once.
- **Tests**: auth-service, user-service, shop-service, finance-service, staff-service, products-service, order-service, store-service, statistics-service and admin-service unit/integration tests (incl. the StaffRules coverage check).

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
