# HealthPLUS – API

All clients (Android app, admin panel, load tests) call the **gateway** (`http://localhost:8080` locally). It routes by path to the services below. The full, always-current contract of each service is its OpenAPI document:

| Service | Port | Swagger UI (dev profile) | OpenAPI JSON | Exported copy |
|---|---|---|---|---|
| auth-service | 8081 | `http://localhost:8081/swagger-ui.html` | `/v3/api-docs` | [openapi/auth-service.json](openapi/auth-service.json) |
| user-service | 8082 | `http://localhost:8082/swagger-ui.html` | `/v3/api-docs` | [openapi/user-service.json](openapi/user-service.json) |
| translation-service | 8083 | `http://localhost:8083/swagger-ui.html` | `/v3/api-docs` | [openapi/translation-service.json](openapi/translation-service.json) |
| notice-service | 8084 | `http://localhost:8084/swagger-ui.html` | `/v3/api-docs` | [openapi/notice-service.json](openapi/notice-service.json) |
| shop-service | 8085 | `http://localhost:8085/swagger-ui.html` | `/v3/api-docs` | [openapi/shop-service.json](openapi/shop-service.json) |

Swagger UI is on in `dev` and off in `prod` (`application-prod.yml`). Refresh the exported copies with `.\scripts\export-openapi.ps1` while the backend is running.

## Routing (gateway)

| Path | Service |
|---|---|
| `/api/auth/**` | auth-service – login (CID + NetID), register, refresh, logout |
| `/api/users/**`, `/api/admin/users/**`, `/api/admin/cids/**` | user-service – profile, admin user management, issued CIDs |
| `/api/translate/**` | translation-service |
| `/api/notices/**`, `/api/admin/notices/**` | notice-service |
| `/api/shop/**` and `/api/admin/{dashboard,shops,listings,submissions,products,orders,reviews,messages,threads,audit,permissions,settings,bills,deposits,ads,classification-products,preferentials,min-price-requests,photo-requests,faq}/**` | shop-service |

## Authentication and roles

- Sign in with `POST /api/auth/login`; the response holds an access token (JWT, `JWT_ACCESS_TTL`) and a refresh token (Redis, `JWT_REFRESH_TTL`). Send `Authorization: Bearer <access token>`; renew with `POST /api/auth/refresh`.
- The gateway validates the JWT and passes `X-User-Id` and `X-User-Roles` to the services, which trust only the gateway (internal services are reachable only from the gateway's subnet in Azure). Any client-sent copies of those headers are removed.
- Roles: `USER` (shop owners and staff using the app), `OPERATOR` (Administration Department staff), `ADMIN`. `/api/admin/**` needs `OPERATOR` or `ADMIN` at the gateway *and* in the service; destructive actions and platform settings need `ADMIN`. The admin panel hides what a role cannot do (`admin/src/lib/rbac.ts`), but the backend is the authority.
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
| Shop | `GET config`, `GET me`, `GET dashboard/orders`, `GET dashboard/sales`, `GET questions` |
| Approved listings | `GET listings`, `GET/PUT listings/{id}`, `PATCH listings/{id}/price`, `PATCH listings/{id}/inventory`, `POST listings/{id}/trash|restore`, `DELETE listings/{id}`, `GET listings/{id}/inventory-history|price-history` |
| Under review | `GET submissions` (status, kind, q, scheduledOnly, sort, asc, outOfStock, noInventory, noPrice), `GET/PUT/DELETE submissions/{id}`, `POST submissions`, `POST submissions/{id}/submit|withdraw|trash|restore` |
| Orders | `GET orders`, `GET orders/{id}`, `GET orders/{id}/neighbours`, `GET deliveries`, `POST orders/{id}/accept|await-service|arrive|cancel`, `PUT orders/{id}`, `PUT orders/{id}/delivery-info|products|delivery-time`, `PATCH orders/delivery-fee`; `GET operations` (running or stopped, overdue and soon-overdue orders), `POST operations/resume` (Return to Operations; `ORDERS_OVERDUE` while overdue orders are left, `SHOP_SUSPENDED` for a suspended shop) |
| Feedback (view only) | `GET feedback` (source PRODUCT/COMPANY, status, q, stars, kind, reviewer, from, to) |
| Staff | `GET employees`, `GET deliverers`, `POST staff`, `PUT/DELETE staff/{id}`, `POST staff/{id}/password`, `PATCH staff/{id}/status`, `GET/POST roles`, `PUT/DELETE roles/{roleId}`, `GET permissions` |
| Suggestion Box | `GET threads` (channel required), `GET threads/{id}`, `GET threads/{id}/messages` (`before` / `after` message id, `limit`), `POST threads` (purpose, content, optional channel), `POST threads/{id}/messages` |
| Products menu extras | `GET product-menu` (counts); `GET/POST trash-classes`, `PUT/DELETE trash-classes/{id}` (409 `TRASH_CLASS_NAME_TAKEN`; deleting moves listings to "Other", id 0), `PUT listings/{id}/trash-class`; `GET/POST photo-requests`, `PUT/DELETE photo-requests/{id}` (only while Submitted: `PHOTO_REQUEST_ACCEPTED`); `GET lowest-price` (requestsOnly, kind, requestStatus, q, sort, asc), `GET lowest-price/{productId}`, `POST lowest-price/requests`, `PUT lowest-price/requests/reason`; minimum-price history is `GET listings/{id}/price-history?kind=MIN_PRICE`; `GET catalogue` (q), `GET catalogue/by-ids`, `POST duplicates` (`NOT_DUPLICABLE`, `UNKNOWN_VARIANTS`, `PRICE_ABOVE_ORIGINAL`; unset stock becomes 1) |
| Finance | `GET wallet`; `GET bills` (status), `GET bills/{number}`, `POST bills/{number}/pay` (`INSUFFICIENT_BALANCE`); `GET/POST deposits` |
| Ads | `GET ads` (kind required, status, q, sort), `GET/DELETE ads/{id}` (`AD_DISPLAYING`), `GET ads/notices`, `POST ads/requests` (charged once, as a bill), `POST ads/censor-news`, `POST ads/censor-images` |
| Classification services | `GET classification/themes`, `GET classification/themes/{id}/services`, `GET classification/services/{id}`, `GET/POST classification/services/{id}/products`, `POST classification/services/{id}/products/remove` |
| Store (Normal user, `store/…`; never creates a shop) | `GET store/me` (hasShop, counts), `GET store/products` (q, kind, sort LATEST/SALES/PRICE_ASC/PRICE_DESC), `GET store/products/{id}`; `GET/POST store/cart`, `PATCH store/cart/{id}`, `PATCH store/cart/select`, `DELETE store/cart/{id}`; `GET/POST store/addresses`, `PUT/DELETE store/addresses/{id}`; `GET store/favorites`, `PUT/DELETE store/favorites/{productId}`; `POST store/quote`, `POST store/orders` (one order per shop); `GET store/orders` (tab ALL/TO_PAY/TO_SHIP/TO_RECEIVE/TO_REVIEW/COMPLETED/CANCELED, with counts), `GET store/orders/{id}`, `POST store/orders/{id}/pay|cancel|receive|review`. Errors: `OUT_OF_STOCK`, `CHOOSE_OPTION`, `OWN_SHOP`, `NOT_AVAILABLE`, `NO_ADDRESS`, `NOTHING_TO_ORDER`, `BELOW_MIN_COUNT`, `CART_FULL`, `TOO_MANY_ADDRESSES`, `INVALID_ORDER_STATE` |
| Promotions | `GET promo/candidates`; `GET/POST lowest-service` (charged once, as a bill; `UNKNOWN_PRODUCTS`); `GET/POST bundles` (`DUPLICATE_PRODUCTS`), `PUT/DELETE bundles/{id}`, `PATCH bundles/{id}/in-use`; `GET/POST/PUT preferentials` (`PAST_START`, `END_BEFORE_START`, `TOO_LONG`, `PREFERENTIAL_BUSY`, `COOLDOWN`; the page carries each product's `waitUntil`); `GET/POST reductions`, `PATCH reductions/{id}` (`OVERLAP`, `PRICE`) |
| Settings | `GET/PUT delivery-settings`; `GET/POST region-services`, `PUT/DELETE region-services/{id}` (`UNKNOWN_REGIONS`); `GET/PUT management-info`; `GET faq`; `GET score` (from, to, q, tz) |
| Analyze statistics | `GET stats/sale-status`, `stats/credit`, `stats/visitors` (range, unit, network), `stats/earnings`, `stats/earning-days`, `stats/orders`, `stats/clients`, `stats/deliveries`, `stats/employees`, `stats/search-words`, `stats/products` (range, kind, q), `stats/products/{id}`, `stats/products/{id}/history`, `stats/products/{id}/orders`; each takes `tz` (the phone's time zone) and is cached per shop and arguments |

Lists are paged (`page`, `size` at most 100). Writes are audited and need a writable shop (`SHOP_SUSPENDED` otherwise; `MAINTENANCE` while the platform is in maintenance mode).

**Shop operations.** An order still Not processed or Paid (not accepted) longer than the platform's order processing time (admin Settings, `orderProcessHours`, default 24 h) is overdue. Every 5 minutes (`healthplus.operations.check-every`) the shop-service stops each running, active shop that has overdue orders (one conditional update per shop, so several instances can run it; audited as `SHOP_AUTO_STOP`). A stopped shop keeps working on its orders; once none is overdue, `POST operations/resume` runs it again (`SHOP_RESUME`). Admins see stopped shops on the Shops page (`GET /api/admin/shops?stopped=true`).

The admin side (`/api/admin/...`) covers the dashboard, shops (edit, suspend/close with a reason), listings and submissions moderation (single and bulk), products, orders, reviews, the message approval queue and threads, the audit log, the permission catalogue and platform settings, and the queues of the features above: `bills` (+ `confirm`, ADMIN), `deposits` (+ `decide`, ADMIN), `ads` (+ `decide`), `classification-products` (+ `decide`), `preferentials` (+ `decide`), `min-price-requests` (+ `decide`), `photo-requests` (+ `move`) and `faq` (CRUD; delete is ADMIN). The admin website's **Shop services** pages (Bills & deposits, Ads review, Classification products, Preferential review, Minimum price requests, Photography requests, Shop FAQ) use these queues; see [architecture.md](architecture.md#admin-panel). See the shop-service OpenAPI document for parameters and bodies.
