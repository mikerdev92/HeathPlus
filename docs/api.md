# HealthPLUS – API

All clients (Android app, admin panel, load tests) call the **gateway** (`http://localhost:8080` locally). It routes by path to the services below. The full, always-current contract of each service is its OpenAPI document:

| Service | Port | Swagger UI (dev profile) | OpenAPI JSON | Exported copy |
|---|---|---|---|---|
| auth-service | 8081 | `http://localhost:8081/swagger-ui.html` | `/v3/api-docs` | [openapi/auth-service.json](openapi/auth-service.json) |
| user-service | 8082 | `http://localhost:8082/swagger-ui.html` | `/v3/api-docs` | [openapi/user-service.json](openapi/user-service.json) |
| notice-service | 8083 | `http://localhost:8083/swagger-ui.html` | `/v3/api-docs` | [openapi/notice-service.json](openapi/notice-service.json) |
| shops-service | 8084 | `http://localhost:8084/swagger-ui.html` | `/v3/api-docs` | [openapi/shops-service.json](openapi/shops-service.json) |
| finance-service | 8085 | `http://localhost:8085/swagger-ui.html` | `/v3/api-docs` | [openapi/finance-service.json](openapi/finance-service.json) |
| staff-service | 8086 | `http://localhost:8086/swagger-ui.html` | `/v3/api-docs` | [openapi/staff-service.json](openapi/staff-service.json) |
| products-service | 8087 | `http://localhost:8087/swagger-ui.html` | `/v3/api-docs` | [openapi/products-service.json](openapi/products-service.json) |
| order-service | 8088 | `http://localhost:8088/swagger-ui.html` | `/v3/api-docs` | [openapi/order-service.json](openapi/order-service.json) |
| store-service | 8089 | `http://localhost:8089/swagger-ui.html` | `/v3/api-docs` | [openapi/store-service.json](openapi/store-service.json) |
| statistics-service | 8090 | `http://localhost:8090/swagger-ui.html` | `/v3/api-docs` | [openapi/statistics-service.json](openapi/statistics-service.json) |
| admin-service | 8091 | `http://localhost:8091/swagger-ui.html` | `/v3/api-docs` | [openapi/admin-service.json](openapi/admin-service.json) |
| media-service | 8092 | `http://localhost:8092/swagger-ui.html` | `/v3/api-docs` | [openapi/media-service.json](openapi/media-service.json) |
| promotion-service | 8093 | `http://localhost:8093/swagger-ui.html` | `/v3/api-docs` | [openapi/promotion-service.json](openapi/promotion-service.json) |
| warehouse-service | 8094 | `http://localhost:8094/swagger-ui.html` | `/v3/api-docs` | [openapi/warehouse-service.json](openapi/warehouse-service.json) |
| notification-service | 8095 | `http://localhost:8095/swagger-ui.html` | `/v3/api-docs` | [openapi/notification-service.json](openapi/notification-service.json) |

Swagger UI is on in `dev` and off in `prod` (`application-prod.yml`). Refresh the exported copies with `.\scripts\export-openapi.ps1` while the backend is running.


> **API style.** Every endpoint here follows [api-conventions.md](api-conventions.md): `PUT …/{part}` sets one part,
> `PUT …/status` sets a status, `PUT …/decision` `{decision: APPROVED | REJECTED, reason}` decides (bulk:
> `PUT …/decisions` with `ids`), and `POST …/actions/{name}` runs an action. Internal answers use the same
> `{success, data, error}` envelope.

## Routing (gateway)

The gateway checks routes top to bottom and takes the first match, so the narrow routes come before the broad ones
(a listing's preview and the store's checkout and product questions before products, orders and the store;
`/api/shop/**` last). This table follows `services/gateway/src/main/resources/application.yml`.

| Path | Service |
|---|---|
| `/api/auth/**`, `/api/admin/access/**` | auth-service |
| `/api/users/**`, `/api/admin/users/**`, `/api/admin/cids/**` | user-service |
| `/api/notices/**`, `/api/admin/notices/**` | notice-service |
| `/api/shop/wallet`, `/api/shop/bills`, `/api/shop/bills/**`, `/api/shop/deposits`, `/api/shop/deposits/**`, `/api/admin/bills/**`, `/api/admin/deposits/**` | finance-service |
| `/api/shop/employees`, `/api/shop/deliverers`, `/api/shop/staff`, `/api/shop/staff/**`, `/api/shop/roles`, `/api/shop/roles/**`, `/api/shop/permissions`, `/api/shop/me/roles`, `/api/shop/me/roles/**`, `/api/admin/permissions/**` | staff-service |
| `/api/shop/listings/*/preview` | store-service |
| `/api/shop/listings`, `/api/shop/listings/**`, `/api/shop/submissions`, `/api/shop/submissions/**`, `/api/shop/trash-classes`, `/api/shop/trash-classes/**`, `/api/shop/photo-requests`, `/api/shop/photo-requests/**`, `/api/shop/lowest-price`, `/api/shop/lowest-price/**`, `/api/shop/catalogue`, `/api/shop/catalogue/**`, `/api/shop/duplicates`, `/api/shop/product-menu`, `/api/admin/listings`, `/api/admin/listings/**`, `/api/admin/submissions`, `/api/admin/submissions/**`, `/api/admin/products/**`, `/api/admin/min-price-requests`, `/api/admin/min-price-requests/**`, `/api/admin/photo-requests`, `/api/admin/photo-requests/**` | products-service |
| `/api/shop/store/orders` (POST only) | store-service |
| `/api/shop/orders`, `/api/shop/orders/**`, `/api/shop/deliveries`, `/api/shop/feedback`, `/api/shop/order-processing/**`, `/api/shop/shipping-costs`, `/api/shop/shipping-costs/**`, `/api/shop/store/orders`, `/api/shop/store/orders/**`, `/api/admin/orders`, `/api/admin/orders/**`, `/api/admin/reviews`, `/api/admin/reviews/**` | order-service |
| `/api/shop/store/products/*/questions` | notification-service |
| `/api/shop/store`, `/api/shop/store/**` | store-service |
| `/api/shop/stats`, `/api/shop/stats/**`, `/api/shop/sales-report/**`, `/api/shop/dashboard/orders`, `/api/shop/dashboard/sales`, `/api/admin/dashboard`, `/api/admin/dashboard/**`, `/api/admin/stats/**` | statistics-service |
| `/api/shop/config`, `/api/shop/faq`, `/api/admin/settings`, `/api/admin/settings/**`, `/api/admin/faq`, `/api/admin/faq/**`, `/api/admin/audit`, `/api/admin/audit/**` | admin-service |
| `/api/shop/media`, `/api/shop/media/**`, `/api/shop/files`, `/api/shop/files/**`, `/api/admin/media`, `/api/admin/media/**` | media-service |
| `/api/shop/ads`, `/api/shop/ads/**`, `/api/shop/classification/**`, `/api/shop/promo/**`, `/api/shop/lowest-service`, `/api/shop/lowest-service/**`, `/api/shop/bundles`, `/api/shop/bundles/**`, `/api/shop/preferentials`, `/api/shop/preferentials/**`, `/api/shop/reductions`, `/api/shop/reductions/**`, `/api/admin/ads`, `/api/admin/ads/**`, `/api/admin/classification-products`, `/api/admin/classification-products/**`, `/api/admin/preferentials`, `/api/admin/preferentials/**` | promotion-service |
| `/api/shop/storage/**`, `/api/shop/receipts`, `/api/shop/receipts/**`, `/api/shop/returns`, `/api/shop/returns/**`, `/api/shop/consignment/**`, `/api/shop/consignors`, `/api/shop/consignors/**`, `/api/shop/consignor/**`, `/api/admin/shops/*/warehouse` | warehouse-service |
| `/api/shop/notifications`, `/api/shop/notifications/**`, `/api/shop/threads`, `/api/shop/threads/**`, `/api/shop/questions`, `/api/shop/questions/**`, `/api/admin/notifications`, `/api/admin/notifications/**`, `/api/admin/messages`, `/api/admin/messages/**`, `/api/admin/questions`, `/api/admin/questions/**`, `/api/admin/threads`, `/api/admin/threads/**` | notification-service |
| `/api/shop/**`, `/api/admin/locations/**`, `/api/admin/shops/**`, `/api/admin/changes/**` | shops-service |

## Authentication and roles

- Sign in with `POST /api/auth/sessions`; the response holds an access token (JWT, `JWT_ACCESS_TTL`) and a refresh token (Redis, `JWT_REFRESH_TTL`). Send `Authorization: Bearer <access token>`; renew with `POST /api/auth/sessions/actions/refresh`.
- The gateway validates the JWT and passes `X-User-Id` and `X-User-Roles` to the services, which trust only the gateway (internal services are reachable only from the gateway's subnet in Azure). Any client-sent copies of those headers are removed.
- Roles: `USER` (shop owners and staff using the app), `OPERATOR` (Administration Department staff), `ADMIN`. `/api/admin/**` needs `OPERATOR` or `ADMIN` at the gateway *and* in the service; destructive actions and platform settings need `ADMIN`. The admin panel hides what a role cannot do (`admin/src/lib/rbac.ts`), but the backend is the authority.
- **Granting website access** (auth-service, where roles are stored): `GET /api/admin/access?userIds=…` and `GET /api/admin/access/staff` (ADMIN, OPERATOR) read access levels `NONE` / `OPERATOR` / `ADMIN`; `PUT /api/admin/access/{userId}` `{level}` changes one (ADMIN only); `POST /api/admin/access/accounts` `{email, displayName, password, level, locale}` creates an email staff account (ADMIN only). Nobody changes their own access (409 `OWN_ACCESS`) and the last enabled admin keeps it (409 `LAST_ADMIN`). App users keep `USER` and sign in to the website with CID + Net ID. A change reaches a signed-in person at their next token refresh (at most `JWT_ACCESS_TTL`). Changes go to the audit log (`entityType=Account`) through shops-service's internal `POST /internal/audit`.
- Every request gets an `X-Request-Id` (kept from the client if well-formed), logged by every service and returned in the response.

## Conventions

**Envelope** – every response, success or error:

```json
{ "success": true,  "data": { ... }, "error": null }
{ "success": false, "data": null,    "error": { "code": "VALIDATION_FAILED", "message": "name: must not be blank" } }
```

**Status codes** – 400 validation (`VALIDATION_FAILED`, …), 401 not signed in, 403 role or ownership (`FORBIDDEN`, `SHOP_CLOSED`), 404 `NOT_FOUND`, 409 state conflicts (`USERNAME_TAKEN`, `ROLE_NAME_TAKEN`, `ROLE_IN_USE`, `THREAD_COMPLETED`, …), 429 rate limit, 503 `MAINTENANCE` (shop changes while the admin has maintenance mode on; reads still work) or a service circuit open.

**Lists** – `page` (from 1) and `size` (capped per endpoint, usually 100); the result is

```json
{ "items": [...], "total": 1234, "page": 1, "size": 20 }
```

Tabbed lists (listings, submissions, feedback, threads) return `{ "page": <PageResult>, "counts": { "ALL": n, "<STATUS>": n, ... } }` so the tabs' counts need no extra call. Search is `q` (matched literally – `%` and `_` are escaped); sorting is `sort` + `asc` where offered; date filters are `from` / `to` (`yyyy-MM-dd`) read in the caller's `tz` (IANA zone, default `Asia/Shanghai`). Timestamps in responses are ISO-8601 UTC.

**Writes** are validated (Bean Validation on every request body), audited (`/api/admin/audit`, written asynchronously after commit) and protected by optimistic locking where two people may edit the same row.

## Security notes

- SQL injection: all queries are JPA criteria or bound JDBC parameters; no string-built SQL.
- XSS: the API returns JSON only; the admin panel renders through React (escaped) and never uses raw HTML.
- CSRF: no cookie authentication – tokens travel in the `Authorization` header, so browsers cannot attach them to cross-site requests. CORS allows only the configured admin origins.
- Rate limiting per user (or per IP when anonymous) at the gateway: `RATE_LIMIT_PER_SECOND`, `RATE_LIMIT_BURST`.
- Passwords: BCrypt (cost 12). Staff passwords set by shops are hashed the same way.

## Shop API in brief (`/api/shop`, app users)

| Area | Endpoints |
|---|---|
| Shop | `GET config`, `GET me`, `GET dashboard/orders`, `GET dashboard/sales` (range; `CUSTOM` takes `from`/`to`, see *Date ranges*), `GET questions` (`open=true`: not yet answered) |
| Product Q&A (shop) | `PUT questions/{id}/answer` (or change it; becomes RESOLVED, the asker is notified `QUESTION_ANSWERED`), `PUT questions/{id}/status` (ACCEPTED / DISCUSSING; `ANSWER_FIRST`, `ALREADY_ANSWERED`). Staff: `PRODUCT_QA` or `SERVICE_RESPOND` |
| Return requests | Shopper: `POST store/orders/{id}/return-request` `{lines:[{itemId,quantity}], reason}` within 7 days of delivery (`RETURN_NOT_ALLOWED`, `RETURN_PENDING`, `TOO_MANY_RETURNED`; the shop is notified `RETURN_REQUESTED`), `DELETE store/orders/{id}/return-request` (withdraw); the order detail has `canRequestReturn` and `returnRequest`. Shop: `GET orders/returnable?requested=true` (each order carries its waiting `returnRequest`), approve = `POST orders/{id}/returns` (marks the request APPROVED, buyer notified `ORDER_RETURNED`), `PUT orders/{id}/return-request/decision` (REJECTED with a reason) `{note}` (buyer notified `RETURN_REJECTED`). Staff: `ORDER_RETURNS` |
| Product Q&A (shopper, `store/`) | `GET store/products/{id}/questions` (answered ones with masked names, plus the caller's own waiting), `POST store/products/{id}/questions` `{content}` (the shop is notified `PRODUCT_QUESTION`; `OWN_SHOP`, 429 `TOO_MANY_QUESTIONS` after 20 a day) |
| Approved listings | `GET listings`, `GET/PUT listings/{id}`, `PUT listings/{id}/price`, `PUT listings/{id}/inventory`, `POST listings/{id}/actions/trash|restore`, `DELETE listings/{id}`, `GET listings/{id}/inventory-history|price-history` |
| Under review | `GET submissions` (status, kind, q, scheduledOnly, sort, asc, outOfStock, noInventory, noPrice), `GET/PUT/DELETE submissions/{id}`, `POST submissions`, `POST submissions/{id}/actions/submit|withdraw|trash|restore` |
| Orders | `GET orders`, `GET orders/{id}`, `GET orders/{id}/neighbours`, `GET deliveries`, `POST orders/{id}/actions/accept|await-service|arrive|cancel`, `PUT orders/{id}`, `PUT orders/{id}/delivery-info|products|delivery-time`, `PUT orders/delivery-fee`; `GET operations` (running or stopped, overdue and soon-overdue orders), `POST operations/actions/resume` (Return to Operations; `ORDERS_OVERDUE` while overdue orders are left, `SHOP_SUSPENDED` for a suspended shop) |
| Feedback (view only) | `GET feedback` (source PRODUCT/COMPANY, status, q, stars, kind, reviewer, from, to) |
| Staff | `GET employees`, `GET deliverers`, `POST staff`, `PUT/DELETE staff/{id}`, `PUT staff/{id}/password`, `PUT staff/{id}/status`, `GET/POST roles`, `PUT/DELETE roles/{roleId}`, `GET permissions` |
| Suggestion Box | `GET threads` (channel required), `GET threads/{id}`, `GET threads/{id}/messages` (`before` / `after` message id, `limit`), `POST threads` (purpose, content, optional channel), `POST threads/{id}/messages` |
| Products menu extras | `GET product-menu` (counts); `GET/POST trash-classes`, `PUT/DELETE trash-classes/{id}` (409 `TRASH_CLASS_NAME_TAKEN`; deleting moves listings to "Other", id 0), `PUT listings/{id}/trash-class`; `GET/POST photo-requests`, `PUT/DELETE photo-requests/{id}` (only while Submitted: `PHOTO_REQUEST_ACCEPTED`); `GET lowest-price` (requestsOnly, kind, requestStatus, q, sort, asc), `GET lowest-price/{productId}`, `POST lowest-price/requests`, `PUT lowest-price/requests/reason`; minimum-price history is `GET listings/{id}/price-history?kind=MIN_PRICE`; `GET catalogue` (q), `GET catalogue/by-ids`, `POST duplicates` (`NOT_DUPLICABLE`, `UNKNOWN_VARIANTS`, `PRICE_ABOVE_ORIGINAL`; unset stock becomes 1) |
| Pictures | `GET media/{key}` (public: no token needed, so image loaders can fetch it; cached 7 days), `POST media` (multipart `file`, JPEG or PNG under 2 MB, signed-in user; returns `key` and `url` for `imageUrl`). Product `imageUrl` values are these paths (`/api/shop/media/…`); the app prefixes its API base URL |
| Finance | `GET wallet`; `GET bills` (status), `GET bills/{number}`, `POST bills/{number}/actions/pay` (`INSUFFICIENT_BALANCE`); `GET/POST deposits` |
| Ads | `GET ads` (kind required, status, q, sort), `GET/DELETE ads/{id}` (`AD_DISPLAYING`), `GET ads/notices`, `POST ads/requests` (charged once, as a bill), `POST ads/censor-news`, `POST ads/censor-images` |
| Classification services | `GET classification/themes`, `GET classification/themes/{id}/services`, `GET classification/services/{id}`, `GET/POST classification/services/{id}/products`, `POST classification/services/{id}/products/actions/remove` |
| Store (Normal user, `store/…`; never creates a shop) | `GET store/me` (hasShop, counts), `GET store/products` (q, kind, sort LATEST/SALES/PRICE_ASC/PRICE_DESC), `GET store/products/{id}`; `GET/POST store/cart`, `PATCH store/cart/{id}`, `PUT store/cart/selection`, `DELETE store/cart/{id}`; `GET/POST store/addresses`, `PUT/DELETE store/addresses/{id}`; `GET store/favorites`, `PUT/DELETE store/favorites/{productId}`; `POST store/quote`, `POST store/orders` (one order per shop); `GET store/orders` (tab ALL/TO_PAY/TO_SHIP/TO_RECEIVE/TO_REVIEW/COMPLETED/CANCELED, with counts), `GET store/orders/{id}`, `POST store/orders/{id}/actions/pay|cancel|receive`, `POST store/orders/{id}/review`. Errors: `OUT_OF_STOCK`, `CHOOSE_OPTION`, `OWN_SHOP`, `NOT_AVAILABLE`, `NO_ADDRESS`, `NOTHING_TO_ORDER`, `BELOW_MIN_COUNT`, `CART_FULL`, `TOO_MANY_ADDRESSES`, `INVALID_ORDER_STATE` |
| Promotions | `GET promo/candidates`; `GET/POST lowest-service` (charged once, as a bill; `UNKNOWN_PRODUCTS`); `GET/POST bundles` (`DUPLICATE_PRODUCTS`), `PUT/DELETE bundles/{id}`, `PUT bundles/{id}/in-use`; `GET/POST/PUT preferentials` (`PAST_START`, `END_BEFORE_START`, `TOO_LONG`, `PREFERENTIAL_BUSY`, `COOLDOWN`; the page carries each product's `waitUntil`); `GET/POST reductions`, `PUT reductions/{id}/reduced-price` (`OVERLAP`, `PRICE`) |
| Settings | `GET/PUT delivery-settings`; `GET/POST region-services`, `PUT/DELETE region-services/{id}` (`UNKNOWN_REGIONS`); `GET/PUT management-info`; `GET faq`; `GET score` (from, to, q, tz) |
| Analyze statistics | `GET stats/sale-status`, `stats/credit`, `stats/visitors` (range, unit, network), `stats/earnings`, `stats/earning-days`, `stats/orders`, `stats/clients`, `stats/deliveries`, `stats/employees`, `stats/search-words`, `stats/products` (range, kind, q), `stats/products/{id}`, `stats/products/{id}/history`, `stats/products/{id}/orders`; each takes `tz` (the phone's time zone) and is cached per shop and arguments |

Lists are paged (`page`, `size` at most 100). Writes are audited and need a writable shop (`SHOP_SUSPENDED` otherwise; `MAINTENANCE` while the platform is in maintenance mode).

**Shop operations.** An order still Not processed or Paid (not accepted) longer than the platform's order processing time (admin Settings, `orderProcessHours`, default 24 h) is overdue. Every 5 minutes (`healthplus.operations.check-every`) the shops-service stops each running, active shop that has overdue orders (one conditional update per shop, so several instances can run it; audited as `SHOP_AUTO_STOP`). A stopped shop keeps working on its orders; once none is overdue, `POST operations/actions/resume` runs it again (`SHOP_RESUME`). Admins see stopped shops on the Shops page (`GET /api/admin/shops?stopped=true`).

**Date ranges.** Dashboard endpoints take `range`: `TODAY`, `YESTERDAY`, `LAST_7_DAYS`, `THIS_WEEK`, `THIS_MONTH`, `LAST_30_DAYS`, `LAST_90_DAYS` or `CUSTOM` with `from` and `to` (`yyyy-MM-dd`, inclusive, in `tz`). A custom end after today is cut to today; at most 731 days (`RANGE_TOO_LONG`); a missing date, a start after the end or a start in the future is `INVALID_RANGE`. Chart points are hours for a single day, days for up to 92 days and months beyond; the admin dashboard says which in `granularity` (`HOUR`, `DAY`, `MONTH`).

**Per-shop statistics (admin).** `GET /api/admin/dashboard` also takes `shopId`: every count and chart is then that shop's (`shop` names it; no top-shops list). `GET /api/admin/stats/shops` (range, from, to, tz, q, status, sort `TURNOVER`/`SUBMITTED`/`COMPLETED`/`CANCELED`/`CANCEL_RATE`/`AVG_ORDER`/`ITEMS`/`DELIVERY_FEES`/`NAME`, asc, page, size ≤ 500) returns one row per shop (shops without orders included) for orders created in the period: submitted, items, completed, canceled, cancel rate, turnover and average order (orders not canceled), delivery fees, plus `totals` over all the filtered shops. Both are staff-only and cached for a minute.

The admin side (`/api/admin/...`) covers the dashboard, shops (edit, suspend/close with a reason), listings and submissions moderation (single and bulk), products, orders, reviews, the message approval queue and threads, the audit log, the permission catalogue and platform settings, and the queues of the features above: `bills` (+ `confirm`, ADMIN), `deposits` (+ `decide`, ADMIN), `ads` (+ `decide`), `classification-products` (+ `decide`), `preferentials` (+ `decide`), `min-price-requests` (+ `decide`), `photo-requests` (+ `move`) and `faq` (CRUD; delete is ADMIN). The admin website's **Shop services** pages (Bills & deposits, Ads review, Classification products, Preferential review, Minimum price requests, Photography requests, Shop FAQ) use these queues; see [architecture.md](architecture.md#admin-panel). See the shops-service OpenAPI document for parameters and bodies.

## Notifications (in-app inbox)

Notifications are created by the shops-service itself when something happens (an order is placed, accepted or canceled; the platform approves or rejects a request; a shop asks for a review). There is no push service: the app polls the unread count every minute while it is open, and the admin panel every 30 seconds and whenever its tab becomes visible.

| Who | Base path | Sees |
|---|---|---|
| App users | `/api/shop/notifications` | their own buyer notifications (`USER`) and, if they own a shop, the shop's (`SHOP`) |
| Platform staff | `/api/admin/notifications` | requests waiting for the platform (`STAFF`) |

Endpoints (same under both paths):

- `GET ?audience=USER|SHOP&unread=true&page=1&size=20` — newest first; `NotificationPage{items, total, page, size, unread}`. Each item: `id, audience, type, params` (a JSON object such as `orderNo`, `shopName`, `reason`), `linkId, createdAt, read`.
- `GET /unread` — `{count, latestId}`.
- `PUT /{id}/read`, `POST /actions/read {ids:[…]}` — mark some read. Reading one twice is fine; an id the caller cannot see is `NOT_FOUND`.
- `POST /actions/read-all?upTo=<id>` — mark everything read, or only up to `upTo` (the newest id the user saw, used when "Read all" was tapped offline so newer ones stay unread).

The client turns `type` + `params` into text in its own language; an unknown `type` shows a generic "update the app" line. Read state is kept per reader (`U:<userId>` or `S:<staffId>`); notifications older than 90 days are deleted every 6 hours. Marks made offline in the app are kept on the phone and sent on the next poll.

## Shop staff (employees and deliverers in the app)

Every app account is a Normal user. A shop adds an employee or deliverer in Employee management with a **username equal to that person's Net ID** (Net IDs are unique). When that person signs in to the app with their own CID + Net ID, the store's sidebar shows **To my role page** (role · shop); it opens that shop's pages, limited to the role's permissions. The shop can switch a staff member off (Disabled) at any time; the role disappears at once.

- `GET /api/shop/me/roles` — the shops the caller works for: `shopId, shopName, shopStatus, staffId, kind, roleId, roleName, builtIn, permissions`. Also returned as `roles` in `GET /api/shop/store/me` (null there when it could not be checked).
- `POST /api/shop/me/roles/{shopId}/actions/join` — the app calls it when the role page opens: records the last sign-in and device, and an Inactive (never signed in) member becomes Active.
- Any `/api/shop/**` call (except `store`, `notifications`, `me/roles`) with **`X-Shop-Id: <shopId>`** acts on that shop. The owner passes unchecked; an active member must hold one of the permissions the endpoint needs (`StaffRules` in `staff/StaffAccess.kt`), else `403 PERMISSION_DENIED`; someone who does not work there gets `403 NOT_STAFF`. Endpoints not listed in `StaffRules` are refused to staff, and a test checks that every shop endpoint is listed.

The app mirrors the rules in `RoleAccess.kt` so its menus, tabs and Home sections only show what the role can open; the server's check is the one that counts.

## Warehouse and consignment

Shop side (owner, or staff with the permissions in brackets; `X-Shop-Id` for staff):

- **Stock** [`STORAGE_*`, `PRODUCT_INVENTORY`]: `GET /api/shop/storage/summary?low=10` (listings, units, low / out counts, receipts and returns waiting, whether returns are managed); `GET /storage/items?filter=ALL|LOW|OUT&low&q&page&size` (fewest in stock first). Stock is set with the existing `PUT /listings/{id}/inventory`.
- **Goods received** [`STORAGE_MANAGEMENT` / `STORAGE_VERIFICATION`]: `GET|POST /receipts` `{productId, quantity, batchNo?, expiryDate?, supplier?, note?}` (a past expiry is `EXPIRED`); `PUT /receipts/{id}/decision {decision: APPROVED}` adds the quantity to stock (inventory history: product add, "Receipt #id"); `PUT /receipts/{id}/decision {decision: REJECTED, reason}`. Only `STORAGE_VERIFICATION` decides.
- **Returns** [`STORAGE_RETURNS`]: with Manage returns on (Management Information), canceling an order puts its products here instead of straight back into stock. `GET /returns`, `POST /returns/{id}/actions/restock|discard {reason?}`.
- **Consignors** [`CONSIGN_CONSIGNORS`]: a consignor is an app account, added by Net ID (`CONSIGNOR_EXISTS` if already one), with a commission rate 0–100 %. `GET|POST /consignors`, `PUT /consignors/{id}` (Net ID cannot change: `USERNAME_FIXED`), `PUT /consignors/{id}/status {active}`.
- **Products** [`CONSIGN_PRODUCTS`]: `GET /consignment/products?consignorId=` (0 = the shop's own), `PUT /consignment/products/{id} {consignorId|null}`.
- **Requests** [`CONSIGN_INVENTORY_REQUESTS` / `CONSIGN_PRICE_REQUESTS` / `CONSIGN_PAYMENT_REQUESTS`]: `GET /consignment/{inventory|price|payment}-requests?status`, `PUT …/{id}/decision {decision: APPROVED}`, `PUT …/{id}/decision {decision: REJECTED, reason}`. Approving applies it: stock ± quantity (`NOT_ENOUGH_STOCK`), the new price (`HAS_OPTIONS` for products with variants), or a payout **from the shop wallet** (`MORE_THAN_OWED`, `INSUFFICIENT_BALANCE`).
- **Finance** [`CONSIGN_FINANCE`]: `GET /consignment/finance?from&to&tz` per consignor: sales, commission, refunds, paid out, owed now; `GET /consignment/entries`. **Refunds** [`CONSIGN_REFUNDS`]: `GET /consignment/refunds`.

Money: when an order with consigned products arrives, each line is a SALE entry (commission = amount × rate; the rest is owed to the consignor). Canceled orders are REFUND entries (no balance effect: nothing was owed yet). Payouts are PAYOUT entries.

Consignor side (open to any signed-in user; checked by Net ID, else `NOT_CONSIGNOR`): `GET /api/shop/consignor/shops` (also `consignments` in `GET /store/me`), `GET /consignor/{cid}/products|requests|entries`, `POST /consignor/{cid}/requests {kind: INVENTORY|PRICE|PAYMENT, productId?, quantity? (negative withdraws), price?, amount?, note?}` (`CONSIGNOR_DISABLED` when paused, `PAYMENT_PENDING` when one is waiting), `POST /consignor/{cid}/requests/{id}/actions/cancel`. The shop gets a `CONSIGN_REQUEST` notification; the consignor gets `CONSIGN_DECIDED` with `{shop, kind, status, reason}`.

Admin (read only): `GET /api/admin/shops/{id}/warehouse` — stock and consignment summaries and the consignors (shop page → Warehouse & consignment tab).

## Order processing

App sidebar → **Order processing** (owner, or staff with the permissions in brackets). All under `/api/shop`.

- **Summary** [any of the below]: `GET /order-processing/summary` → `toPrint, toPack, toShipTogether, returnable, packingRequired`, and `shopName, shopPhone, shopAddress` for the printed document.
- **Print** [`ORDER_PRINT` / `ORDER_PRINT_STATUS`]: `GET /orders/print-queue?filter=NOT_PRINTED|PRINTED` (accepted and on-the-way orders with their products, earliest delivery first). The app prints through the phone's print service (one delivery note with a packing list per order) and, once the job is sent, calls `POST /orders/actions/print {ids}` [`ORDER_PRINT`] (sets `printedAt`, `printCount`+1, history `PRINTED`). `PUT /orders/print-status {ids, printed}` [`ORDER_PRINT_STATUS`] sets or clears the mark by hand.
- **Packing** [`ORDER_PACKING`]: `GET /orders/packing?filter=TO_PACK|PACKED` (accepted orders); `POST /orders/{id}/actions/pack`, `POST /orders/{id}/actions/unpack` (only before delivery). `packedBy` is the staff member's name (null = the owner). With Management information → `packingRequired`, Awaiting Service refuses an unpacked order: `409 NOT_PACKED`.
- **Ship together** [`ORDER_CONSOLIDATE`]: `GET /orders/shipments` lists open orders (Not processed, Paid, Accepted) to the same phone, address and delivery method (groups of 2+) and the shipments already made; `POST /orders/shipments {ids}` puts them in one shipment (`shipmentNo` = "S" + the oldest order's number; `NOT_SAME_ADDRESS`, `OTHER_SHIPMENT`); `POST /orders/{id}/actions/leave-shipment`. Orders in a shipment go to Progressing together and arrive together; cancelling one, or changing its phone or address, takes it out (a shipment left with one order ends).
- **Returns** [`ORDER_RETURNS`]: `GET /orders/returnable` (delivered orders with something left to take back); `POST /orders/{id}/return {lines: [{itemId, quantity}], refund, reason}`. Each line at most what is left (`TOO_MANY_RETURNED`), the refund at most the lines' price (`REFUND_TOO_HIGH`). The goods go back into stock (inventory history: Cancel, "Return of order …") or, with Manage returns on, wait in Warehouse → Returns; consigned products give back what the sale owed the consignor (a REFUND entry with negative payable); `refundedAmount` and the items' `returnedQuantity` grow; the buyer gets `ORDER_RETURNED {shop, orderNo, amount}`. `GET /orders/refunds` lists the returns made. Payments are not moved by the server (as with cancellation, the refund is recorded).
- **Download** [`ORDER_DOWNLOAD`]: `GET /orders/export?from=YYYY-MM-DD&to=YYYY-MM-DD&tz&status=` → `text/csv` (UTF-8 with BOM, every field quoted, formula-like text prefixed with `'`), orders created in those shop days, at most a year and 10,000 rows.

`OrderView` carries `printedAt, printCount, packedAt, packedBy, shipmentNo, refundedAmount`; its items carry `returnedQuantity`. New history types: `PRINTED, PACKED, SHIPMENT, RETURNED`.

## History

App sidebar → **History** (owner, or staff with the `HISTORY_*` permission of each type; Score history keeps its own page, `GET /score`).

`GET /api/shop/history/{type}?from=YYYY-MM-DD&to=YYYY-MM-DD&tz=&q=&page=&size=` → `PageResult<HistoryEntryView>`, newest first, shop days `from..to` (default the last 30 days; `END_BEFORE_START`), `q` searches subject, ref, detail, actor and kind; pages past 100 are not served.

`HistoryEntryView {id, at, kind, subject, ref, detail, extra, actor, amount}`:

| type | permission | source | kind | subject / ref | extra / amount |
|---|---|---|---|---|---|
| `account` | HISTORY_ACCOUNT | audit: Staff, ShopRole | action (`STAFF_CREATE`…) | staff name | |
| `company` | HISTORY_COMPANY | audit: Shop, Settings, ManagementInfo, DeliverySettings, DeliveryRegion, FaqItem | action | | |
| `product` | HISTORY_PRODUCT | audit: Product (not stock, consignor or waste class changes) | action | product name / No. | |
| `inventory` | HISTORY_INVENTORY | inventory changes | reason | product name / No. | `before>after` |
| `order-item` | HISTORY_ORDER_ITEM | order items | order status | product / order No. | `quantity/returned`, line amount; actor = client |
| `shipping` | HISTORY_SHIPPING | order events (accepted … arrived, canceled, returned) | event type | contact / order No. | shipment No.; actor = deliverer |
| `deliverer` | HISTORY_DELIVERER | orders with a deliverer | `DELIVERED`, `CANCELED`, `DELIVERING` | deliverer / order No. | region, delivery fee |
| `review` | HISTORY_REVIEW | reviews | `PRODUCT`, `COMPANY` | product / order No. | status, rating; actor = customer |
| `comment` | HISTORY_COMMENT | product questions | `QUESTION` | product | status; actor = customer |
| `file` | HISTORY_FILE | uploaded pictures | `UPLOAD` | file name / media key | content type, bytes |
| `consignor` | HISTORY_CONSIGNOR | audit: Consignor, ConsignRequest, consignor assignment | action | | |
| `classification` | HISTORY_CLASSIFICATION | audit: Classification, ClassificationProduct, Ad | action | | |
| `financial` | HISTORY_FINANCIAL | bills, wallet deposits, order refunds | `BILL_<kind>`, `DEPOSIT`, `REFUND` | (refund items) / bill or order No. | status, amount |
| `discount` | HISTORY_DISCOUNT | audit: Preferential, PriceReduction, Bundle | action | | |
| `waste` | HISTORY_WASTE | audit: TrashClass, waste class set on a product | action | product name / No. | |

Audit entries now keep the actor's name (`audit_log.actor_name`: the owner or the staff member at the time); HealthPlus staff show as `actor = "@platform"`. Uploads (`POST /media`) record the shop (X-Shop-Id or the uploader's own shop), the original file name and the uploader's name.

## Files

App sidebar → **Files** (owner, or staff with `FILES_VIEW`). Under `/api/shop`.

- `GET /files/summary` → `files, images, pdfs, idle, bytes, limitBytes` (200 MB per shop).
- `GET /files?kind=IMAGE|PDF&idle=true&q=&page&size` → `ShopFileView {key, name, kind, contentType, size, uploadedAt, uploader, url, usedBy}`, newest first. `usedBy` = products showing the picture; 0 = idle.
- `POST /files` (multipart `file`): JPEG/PNG ≤ 2 MB or PDF ≤ 5 MB (checked to start with `%PDF-`); `BAD_TYPE`, `BAD_SIZE`, `STORAGE_FULL`.
- `GET /files/{key}/content`: the file with the shop's sign-in. PDFs are never served by the public `GET /media/{key}` (pictures only).
- `GET /files/{key}/products`: the products showing a picture.
- `PUT /files/{key}/name {name}`: rename. `DELETE /files/{key}`: idle files only (`FILE_IN_USE`).
- `PUT /listings/{id}/picture {key}` / `DELETE /listings/{id}/picture` [`PRODUCT_EDIT`]: set or take off a listing's picture (pictures only).

Audit actions `FILE_UPLOAD`, `FILE_RENAME`, `FILE_DELETE`, `LISTING_PICTURE`; History → Files lists uploads, renames and deletes.

## Role features

The features behind single permissions (owner, or staff with the permission in brackets). Under `/api/shop`. When a page holds several permissions, the server checks each part of a change against the acting member's permissions (`403 PERMISSION_DENIED`).

- **Deliverer** [`ORDER_ASSIGN` before delivery, `ORDER_CHANGE_DELIVERER` while delivering]: `GET /orders/deliverer-options` → `{id, name, username, phone, delivering}`; `PUT /orders/{id}/deliverer {delivererId|null}` (the shop's active deliverers only: `UNKNOWN_DELIVERER`; delivered or canceled: `409`). Applies to the whole shipment; history `DELIVERER`. `OrderView` gains `delivererId, delivererName, shippingCost`; its `history` is empty without `ORDER_HISTORY`.
- **Products**: `PUT /listings/{id}/featured {featured}` [`PRODUCT_FEATURED`] (also needed to change `recommended` in `PUT /listings/{id}`); `PUT /listings/{id}/hints {hints}` [`PRODUCT_HINTS`] (≤ 5, ≤ 60 characters each, shown to customers); `POST /listings/{id}/actions/reset` [`PRODUCT_RESET`] puts back the details and price from before the last edit (`NOTHING_TO_RESET`; stock is kept); `GET /listings/{id}/preview` [`PRODUCT_PREVIEW`] → the store product page for any listing status (`NO_PRICE`). `ProductView` gains `featured, hints, resettableSince`.
- **Downloads** (CSV as in Order processing): `GET /listings/export` [`PRODUCT_DOWNLOAD`], `GET /listings/inventory-export` [`PRODUCT_INVENTORY_DOWNLOAD`], `GET /sales-report/export?range` [`FINANCE_SALES_DOWNLOAD`], `GET /stats/export/{MONTHLY|INVENTORY|PRICE_COMPARE|PRODUCTS}?year&range&tz` [`ANALYZE_DOWNLOAD`].
- **Analyze**: `GET /stats/monthly?year&tz` [`ANALYZE_MONTHLY`] (12 months: orders, canceled, sales, delivery fees, refunds, net; last year's net); `GET /stats/inventory?lowAt` [`ANALYZE_INVENTORY`] (levels `OUT, LOW, SLOW, OK`, 30-day sales, days of cover); `GET /stats/price-compare` [`ANALYZE_PRICE_COMPARE`] (other shops' selling products with the same name: min, average, max and the shop's position). `GET /stats/products` (and `/stats/products/{id}`) also answers `ANALYZE_PRODUCT_TYPES`, `ANALYZE_VISITORS`, `FINANCE_SALES_VIEW` and `FINANCE_SALES_DOWNLOAD`. The summary (`/stats/sale-status`, `/stats/credit`) and `/stats/search-words` need `ANALYZE_COMPREHENSIVE`.
- **Site** (Management information): `GET /site/about`, `GET /site/team` [any `SITE_*`]; `PUT /site/about {content}` [`SITE_ABOUT`] (≤ 2000); `POST /site/team`, `PUT /site/team/{id}` `{name, position, intro}` (≤ 40 / 40 / 300), `DELETE /site/team/{id}`, `PUT /site/team/order {ids}` [`SITE_TEAM`] (≤ 30 members: `TEAM_FULL`). Audit actions `SITE_ABOUT`, `TEAM_*` (History → Company).
- **Total shipping cost** [`DELIVERY_TOTAL_COST`]: on delivery an order's `shippingCost` is set from the delivery settings' company fee (a region service's own first; store pickup 0). `GET /shipping-costs?from&to&tz&q&page&size` → totals (`orders, charged, cost, balance, averageCost`), per delivery method, and the orders (`estimated` = not entered yet); `PUT /shipping-costs/{orderId} {cost}` enters the real cost (`NOT_DELIVERED`).
- **Delivery method** `PUT /delivery-settings`: currency, regions, paid delivery on/off and delivery times need `DELIVERY_METHOD`; fees `DELIVERY_FEE`; free shipping `DELIVERY_FREE`. **Service of region**: adding, deleting, name, places and "no delivery" need `DELIVERY_REGION`; an existing region's fees and times `DELIVERY_REGION_SHIPPING`.
- **Suggestion Box**: writing to Users needs `SERVICE_RESPOND`, to the Administration Department or the Petition box `SERVICE_WRITE_FEEDBACK`. `GET /threads/{id}/items` [`SERVICE_MORE_ITEMS`]: the products a Users conversation's customer ordered here (by customer name), most recent first, ≤ 30.
- **Ads**: requesting or removing an ad needs `AD_PRIORITY`; paying with points also `AD_WALLET`. `POST /ads/{id}/actions/pay-wallet` [`AD_WALLET`] pays an approved ad's bill (`PAY_CONFIRM`, bill `WAITING_PAYMENT`, else `409 NOTHING_TO_PAY`) from the shop wallet; `GET /wallet` also answers `AD_WALLET`.
- **Staff approval** [`EMPLOYEE_APPROVAL`]: `PUT /staff/{id}/status {status: ACTIVE|DISABLED}` (the app's Ban / Allow again).
- **Lists for action permissions**: any `ORDER_*` permission reads `GET /orders`; an order's details (`GET /orders/{id}`, …) need one of `ORDER_PROGRESS, ORDER_DETAILS, ORDER_HISTORY` or an action on a single order (`ORDER_CANCEL, ORDER_ACCEPT, ORDER_ASSIGN, ORDER_CHANGE_DELIVERER, ORDER_START_DELIVERY, ORDER_COMPLETE, ORDER_DELIVERY_TIME, ORDER_DELIVERY_INFO, ORDER_ITEMS`). Any `PRODUCT_*` permission reads `GET /listings` and `/listings/{id}`; any `EMPLOYEE_*` permission reads `GET /employees`, `/deliverers` and `/roles`.
- **Built-in roles**: Pharmacist includes `ORDER_HISTORY` (migration V14 adds it to existing shops' Pharmacist role).

## Passwords

- `PUT /api/auth/password` — the signed-in account changes its own password: `{ currentPassword, newPassword, newPasswordConfirm }` (8–128 characters). `400 WRONG_PASSWORD` when the current one is wrong, `400 SAME_PASSWORD` when nothing changes. Every other sign-in of the account ends; the answer is a new token pair for this device. Used by the app (Settings → Change password) and the admin panel (header → Change my password).
- `PUT /api/admin/access/{userId}/password` — **ADMIN only**: a new password for any account (`{ password }`); all of its sign-ins end. Admin panel → Users → Reset password.
- Both are written to the audit log (`PASSWORD_CHANGED`, `PASSWORD_RESET`), never with the password. Ending sign-ins works through a per-account counter in Redis (`auth:generation:<userId>`) stored with each refresh token: a change raises it, so older refresh tokens stop working. Access tokens already issued run out within their short lifetime.
