# Splitting shop-service into services

shop-service grew into one service with about 17,000 lines and one schema. It is being split into separate
services, **one at a time**, each with **its own Oracle schema**. After each step the app and the admin website keep
working: the gateway sends the moved paths to the new service and shop-service gets smaller.

## Rules every extraction follows

- **Own schema.** The new service's Flyway migrations create its tables in `healthplus_<name>`. No foreign keys across
  schemas: a shop is a plain `shop_id`.
- **Same public URLs.** The gateway routes the moved `/api/shop/...` and `/api/admin/...` paths to the new service
  (that route goes above the `shop` route). The Android app and the admin website do not change.
- **Shop access is decided once, in the gateway.** For every `/api/shop/...` call (except the user's own pages:
  `/store`, `/notifications`, `/me/roles`, `/consignor`, `/media`) the gateway asks staff-service
  `GET /internal/shop-access` and forwards the answer as trusted headers: `X-Acting-Shop-Id`, `X-Acting-Shop-Status`,
  `X-Acting-Permissions` (absent for the owner) and `X-Maintenance`. Services read them with
  `com.healthplus.kit.ActingShop` (libs/service-kit) and refuse changes with `requireWritable()`. The permission
  catalogue and `StaffRules` live in libs/service-kit too.
- **Calls into the new service are idempotent** (an id or ref per request). A call made inside a shop-service
  transaction is undone when that transaction rolls back (`TransactionSynchronization`).
- **Events back go through a transactional outbox:** written with the change, sent afterwards in order, and applied
  at most once on the receiving side (by state or version checks).
- **Audit entries** go to shop-service's `POST /internal/audit` with an `eventId`, so a retry is written once.
- With each step, update the gateway routes, `scripts/start-backend.ps1`, `scripts/export-openapi.ps1`,
  `infra/bicep/main.bicep`, `infra/oracle/create-schemas.sql` (plus an `add-<name>-schema.sql` for existing
  databases), the seeder and docs/architecture.md.

## Order

| # | Service | Port | Takes from shop-service | Status |
|---|---|---|---|---|
| 1 | finance-service | 8085 | Wallets, bills, deposits | **Done** |
| 2 | staff-service | 8086 | Staff, roles, permissions, memberships, the shop access check | **Done** |
| 3 | products-service | 8087 | Listings, drafts and submissions, options, pictures on listings, stock and price history, trash classes, minimum prices, photography, duplicates | **Done** |
| 4 | order-service | 8088 | Orders, processing, deliveries, returns, shipping costs, feedback | **Done** |
| 5 | store-service | 8089 | The buyer side: cart, favourites, addresses, store pages | **Done** |
| 6 | statistics-service | 8090 | Analyze, the Home charts, the Sales report download, the admin dashboard | **Done** |
| 7 | admin-service | 8091 | Platform settings, the FAQ, the audit trail | **Done** |
| 8 | media, promotion, warehouse/consignment, notification services | 8092–8095 | Files and pictures (and their moderation); ads, classification products and preferentials (and their moderation); stock receipts, consignment and the change requests; notifications, the Suggestion Box and product questions | Next |
| 9 | shops-service (renamed from shop-service) | 8084 | What is left: shops, their settings and dashboard | |

Product and order are the most tied together (placing an order reserves stock; the statistics read both), so they
come after the services that have fewer connections.

## Step 1: finance-service (done)

- **Owns:** `wallets`, `bills`, `wallet_deposits`, `wallet_moves` (idempotent debits and credits), `outbox_events`.
- **Public:** `/api/shop/wallet`, `/api/shop/bills/**`, `/api/shop/deposits/**`, `/api/admin/bills/**`,
  `/api/admin/deposits/**`.
- **Internal, used by shop-service:** issue a paid service's bill (ads, Lowest service), find a bill by its paid service,
  pay from the wallet (an ad's Pay from wallet), withdraw an unpaid bill, debit or credit the wallet (consignment
  payouts), read a wallet.
- **Events to shop-service** (`POST /internal/finance-events`): `BILL_SETTLED` activates the ad it paid for;
  `WALLET_CHANGED` updates shop-service's copy of the balance (`shops.balance`, `wallet_usd`, `wallet_version`).
  shop-service keeps that copy for the admin shop list's balance sort and the Home header.
- **Existing database:** run `infra/oracle/add-finance-schema.sql`, start finance-service once (it creates its
  tables), then run `infra/oracle/move-finance-data.sql` before opening it to traffic. shop-service's old `bills` and
  `wallet_deposits` tables are no longer used; a later migration drops them.
- **Local:** `scripts/seed.ps1` fills the finance schema too.

## Step 2: staff-service (done)

- **Owns:** `staff`, `shop_roles` (built-in roles are created the first time a shop's roles are needed),
  `outbox_events` (audit entries for shop-service's audit log).
- **Public:** `/api/shop/employees`, `/deliverers`, `/staff/**`, `/roles/**`, `/permissions`, `/me/roles/**` (the user's
  own shop roles and the role page join), `/api/admin/permissions`.
- **Internal:** `/internal/shop-access` (the gateway), memberships, a staff member or a shop's staff (deliverer pickers,
  statistics, History names), staff by usernames (admin Users page), counts, actor names, the Net ID rename
  (user-service), applying an approved change (shop-service's change queue), and `/internal/shops/{id}/changed`.
- **Calls shop-service** for shop facts (`/internal/shops/{id}`, `/owned`; a new user's shop is still opened there),
  maintenance, and the change queue (`/internal/changes`, `/internal/changes/pending`) while it stays in shop-service.
- **Existing database:** run `infra/oracle/add-staff-schema.sql`, start staff-service once, then
  `infra/oracle/move-staff-data.sql` (ids are kept). shop-service's old `staff` and `shop_roles` tables are no longer
  used; V26 drops the work statistics' foreign key to them.


## Step 3: products-service (done)

- **Owns:** `products`, `product_variants`, `product_images`, `inventory_changes`, `price_changes`, `trash_classes`,
  `trash_settings` (a shop's Other-class period), `min_price_requests`, `photo_requests`, `product_moves` (stock moves
  by reference, so each is applied once and can be undone), `outbox_events`.
- **Public:** `/api/shop/listings/**` (except `/listings/{id}/preview`, which stays with the store pages),
  `/submissions/**`, `/trash-classes/**`, `/photo-requests/**`, `/lowest-price/**`, `/catalogue/**`, `/duplicates`,
  `/product-menu`; admin `/api/admin/listings`, `/submissions`, `/products/**`, `/min-price-requests/**`,
  `/photo-requests/**`.
- **Internal, used by shop-service:** stock moves (`POST /internal/stock/moves`, undo by ref), a consignment price and
  consignor, product snapshots, a shop's product ids, and applying an approved listing change from the change queue.
- **Read copy in shop-service:** orders, the store, statistics, warehouse and consignment still read products in
  shop-service's own tables. products-service keeps that copy current: every change writes a `PRODUCT_SYNC` outbox
  event in the same transaction, sent to `POST /internal/products/sync` with the products' current values and the new
  history rows (an older version never overwrites a newer one). Stock moves also return the new values, which
  shop-service writes at once. shop-service no longer writes product rows itself (they are read-only entities there).
- **Stock moves:** placing an order (`order:{no}:place`), cancelling, returns, receipts and consignment each send one
  move with a reference; a repeat is ignored, and if shop-service's own transaction then fails it undoes the move.
- **Calls shop-service** for the shop's facts, the change queue, audit entries and whether a picture is approved
  (`/internal/media/{shopId}/{key}`).
- **Existing database:** run `infra/oracle/add-products-schema.sql`, start products-service once, then
  `infra/oracle/move-products-data.sql` (ids are kept). shop-service keeps its product tables as the read copy; its
  `trash_classes`, `min_price_requests` and `photo_requests` are no longer used. V27 drops the pictures' foreign key
  to media, since products-service now decides which pictures a product has.

## Step 4: order-service (done)

- **Owns:** `orders`, `order_items`, `order_events`, `order_refunds`, `return_requests`, `feedback` (reviews),
  `outbox_events`.
- **Public:** the shop's `/api/shop/orders/**`, `/deliveries`, `/feedback`, `/order-processing/**`,
  `/shipping-costs/**`; the buyer's My orders `/api/shop/store/orders/**` (list, detail, pay, cancel, confirm receipt,
  review, return requests); admin `/api/admin/orders/**` and `/api/admin/reviews/**`.
- **Checkout stays in shop-service** (`POST /api/shop/store/orders`, routed there before the order-service route): it
  checks the cart, prices, promotions and addresses, then hands the orders to `POST /internal/orders/place`.
- **Internal:** placing orders, a buyer's order counts, and applying an approved order change from the change queue
  (shop-service's ChangeApplier forwards every `ORDER_*` kind to `POST /internal/changes/apply`).
- **Read copy in shop-service:** statistics, Home, History, the store's "me" counts, consignment and returns still read
  orders in shop-service's tables. Every order change writes an `ORDER_SYNC` outbox event in the same transaction
  (orders with items and history, reviews, refunds, return requests), sent to `POST /internal/orders/sync`; an older
  version never overwrites a newer one. Audit entries are written after it, so the notification rules read the order as
  it now is.
- **Order effects:** what an order change means for the rest of the shop is an `ORDER_EFFECT` outbox event sent to
  `POST /internal/order-effects` and applied once per event id (`applied_order_effects`): score entries, consignment
  sales, refunds and returns, products held for return processing, and notifications to the buyer or the shop.
- **Calls** shop-service (shop facts and names, order settings: packing, managed returns, delivery companies and
  regions; the change queue; audit), staff-service (deliverers, staff names) and products-service (stock moves, undone
  if order-service's transaction fails; whether a product is still listed when putting stock back).
- **Existing database:** run `infra/oracle/add-orders-schema.sql`, start order-service once, then
  `infra/oracle/move-orders-data.sql` (ids are kept). shop-service keeps its order tables as the read copy; V28 drops
  their foreign keys to products and adds `applied_order_effects`.
- **Buyer cancel and confirm receipt** go through the same change gate as the shop's own order changes (as before the
  split): when the gate is on for that change they wait for approval.


## Step 5: store-service (done)

- **Owns:** `buyer_addresses`, `buyer_cart_items`, `buyer_favorites` (no foreign keys to products: a cart line whose
  product is gone is left out), `outbox_events`.
- **Public:** `/api/shop/store/**` (me, products and product pages, cart, addresses, locations, favourites, quote,
  checkout `POST /store/orders`) and the shop's listing preview `/api/shop/listings/{id}/preview`. My orders
  (`/store/orders/**` other than placing) are order-service's; questions on a product
  (`/store/products/{id}/questions`) stay with the shop's Q&A in shop-service. Gateway order: preview before products,
  checkout before orders, questions before the store route, store before shop.
- **Reads, no copies:** the catalogue from products-service (`GET /internal/store/products` with the open shops' ids,
  `GET /internal/store/products/details`), shops from shop-service (`/internal/shops/open-ids`, `/states`,
  `/owned-by`), ratings and the latest reviews from order-service (`/internal/reviews/ratings`, `/latest`), the My
  orders counts from order-service, staff roles from staff-service and consignor roles from shop-service
  (`/internal/consignors/memberships`). Ratings, reviews, counts and roles are left out when their service is down;
  products and shops are needed (503).
- **Checkout** checks the lines (sellable, open shop, not the buyer's own shop, stock, minimum count) and hands them to
  order-service's `POST /internal/orders/place`, which takes the stock all or nothing; the ordered lines then leave the
  cart.
- **Read copy in shop-service:** `buyer_addresses`, which the admin statistics count by city. Every address change
  writes an `ADDRESSES` outbox event; the relay sends all of that shopper's addresses to `POST /internal/addresses/sync`.
- **Existing database:** run `infra/oracle/add-store-schema.sql`, start store-service once, then
  `infra/oracle/move-store-data.sql` (ids are kept). shop-service's cart and favourites tables are no longer used.

## Step 6: statistics-service (done)

- **Owns:** visitors (`shop_daily_visits`, `shop_hourly_visits`, `product_daily_visits`, `product_hourly_visits`), search
  words and employees' daily work (`search_words`, `staff_daily_work`), moved from shop-service.
- **Public:** the shop's Analyze pages and downloads (`/api/shop/stats/**`), the Sales report download
  (`/api/shop/sales-report/export`), the Home order and sales charts (`/api/shop/dashboard/orders`, `/dashboard/sales`),
  and the admin dashboard and per-shop figures (`/api/admin/dashboard`, `/api/admin/stats/shops`). The gateway route
  comes before the shop route; the permissions per path are unchanged (StaffRules, checked by the gateway).
- **Copies of its own**, written only by `/internal/{orders,products,shops,addresses}/sync` with the columns the
  statistics read: orders with items, reviews and return requests (order-service), products and price changes
  (products-service), shops (shop-service) and delivery addresses (store-service). A row with a version is skipped when
  the copy has a newer one.
- **Fed by the owners' outboxes:** order-service, products-service and store-service write a second event next to the
  one for shop-service (`STATS_ORDER_SYNC`, `STATS_PRODUCT_SYNC`, `STATS_ADDRESSES`) and send each destination in its
  own lane, so statistics-service being down never holds up shop-service's copies. shop-service got an outbox
  (`outbox_events`, V29): a Hibernate listener records every shop insert, update and delete in the same transaction,
  and the relay sends the shops as they are now (`SHOP_SYNC`).
- **Asks live:** staff-service for deliverers and employees' names and the staff count, user-service for user counts,
  shop-service for what waits for the Administration Department (`GET /internal/admin/pending`). The dashboard does
  without the counts when one of them is down; shop-service's Home header asks statistics-service for today's
  visitors (`GET /internal/visits`), 0 while it is down.
- **Fixed on the way:** the admin dashboard read order times in the JVM's zone, so on a server east of UTC today's
  orders counted as yesterday's for part of each day. statistics-service reads every TIMESTAMP as UTC; a test pins
  the clock at 01:30 UTC to keep it so.
- **Existing database:** run `infra/oracle/add-statistics-schema.sql`, start statistics-service once, then
  `infra/oracle/move-statistics-data.sql` (copies from the owners' schemas, ids kept). shop-service's visit, search-word
  and work tables are no longer read.

## Step 7: admin-service (done)

- **Owns:** `platform_settings`, `faq_items` and the audit trail (`audit_log`).
- **Public:** `/api/admin/settings` (staff read, ADMIN change), `/api/admin/faq` (staff edit, ADMIN delete),
  `/api/admin/audit`, and the app's `/api/shop/config` and `/api/shop/faq`. Gateway route before the shop route.
- **Settings for the others:** `GET /internal/settings` (shop-service: maintenance, low-stock threshold, products
  allowed to a new shop, order processing hours; kept 30 s, the last answer used while admin-service is down) and
  `GET /internal/settings/maintenance` (staff-service, for the `X-Maintenance` header; no maintenance while it is down).
- **Audit trail:** every service still sends its entries to shop-service (`/internal/audit`), whose notification rules
  turn them into notifications and whose History pages read them with its copies of products and orders. shop-service
  writes each entry to its `audit_log` and, in the same transaction, to its outbox (`ADMIN_AUDIT`), in a lane of its
  own; admin-service writes it once per event id. Its own changes (settings, FAQ) go straight into its trail.
- **Kept in shop-service on purpose:** the Suggestion Box threads and the product questions call each other both ways
  and read the order copy, so they move together, with notifications. Change requests change warehouse, consignment
  and staff data when approved, so they move with warehouse/consignment. Ads, classification products, preferentials
  and pictures are moderated where they live (promotion and media services).
- **Existing database:** run `infra/oracle/add-admin-schema.sql`, start admin-service once, then
  `infra/oracle/move-admin-data.sql` (settings, FAQ with ids, and the audit trail; entries already forwarded are not
  copied twice). shop-service's `platform_settings` and `faq_items` are no longer read.
