# Splitting shops-service into services

shops-service grew into one service with about 17,000 lines and one schema. It is being split into separate
services, **one at a time**, each with **its own Oracle schema**. After each step the app and the admin website keep
working: the gateway sends the moved paths to the new service and shops-service gets smaller.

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
- **Calls into the new service are idempotent** (an id or ref per request). A call made inside a shops-service
  transaction is undone when that transaction rolls back (`TransactionSynchronization`).
- **Events back go through a transactional outbox:** written with the change, sent afterwards in order, and applied
  at most once on the receiving side (by state or version checks).
- **Audit entries** go to shops-service's `POST /internal/audit` with an `eventId`, so a retry is written once.
- With each step, update the gateway routes, `scripts/start-backend.ps1`, `scripts/export-openapi.ps1`,
  `infra/bicep/main.bicep`, `infra/oracle/create-schemas.sql` (plus an `add-<name>-schema.sql` for existing
  databases), the seeder and docs/architecture.md.

## Order

| # | Service | Port | Takes from shops-service | Status |
|---|---|---|---|---|
| 1 | finance-service | 8085 | Wallets, bills, deposits | **Done** |
| 2 | staff-service | 8086 | Staff, roles, permissions, memberships, the shop access check | **Done** |
| 3 | products-service | 8087 | Listings, drafts and submissions, options, pictures on listings, stock and price history, trash classes, minimum prices, photography, duplicates | **Done** |
| 4 | order-service | 8088 | Orders, processing, deliveries, returns, shipping costs, feedback | **Done** |
| 5 | store-service | 8089 | The buyer side: cart, favourites, addresses, store pages | **Done** |
| 6 | statistics-service | 8090 | Analyze, the Home charts, the Sales report download, the admin dashboard | **Done** |
| 7 | admin-service | 8091 | Platform settings, the FAQ, the audit trail | **Done** |
| 8 | media-service | 8092 | Files and pictures, and their approval | **Done** |
| 9 | promotion-service | 8093 | Ads, classification products, the Lowest service, bundles, preferentials, price reductions, and their review | **Done** |
| 10 | warehouse-service | 8094 | Stock receipts, managed returns, consignors, their requests and account | **Done** |
| 11 | notification-service | 8095 | Notifications, the Suggestion Box and product questions | **Done** |
| 12 | shops-service (renamed from shop-service) | 8084 | What is left: shops, their settings and dashboard | **Done** |

Product and order are the most tied together (placing an order reserves stock; the statistics read both), so they
come after the services that have fewer connections.

## Step 1: finance-service (done)

- **Owns:** `wallets`, `bills`, `wallet_deposits`, `wallet_moves` (idempotent debits and credits), `outbox_events`.
- **Public:** `/api/shop/wallet`, `/api/shop/bills/**`, `/api/shop/deposits/**`, `/api/admin/bills/**`,
  `/api/admin/deposits/**`.
- **Internal, used by shops-service:** issue a paid service's bill (ads, Lowest service), find a bill by its paid service,
  pay from the wallet (an ad's Pay from wallet), withdraw an unpaid bill, debit or credit the wallet (consignment
  payouts), read a wallet.
- **Events to shops-service** (`POST /internal/finance-events`): `BILL_SETTLED` activates the ad it paid for;
  `WALLET_CHANGED` updates shops-service's copy of the balance (`shops.balance`, `wallet_usd`, `wallet_version`).
  shops-service keeps that copy for the admin shop list's balance sort and the Home header.
- **Existing database:** run `infra/oracle/add-finance-schema.sql`, start finance-service once (it creates its
  tables), then run `infra/oracle/move-finance-data.sql` before opening it to traffic. shops-service's old `bills` and
  `wallet_deposits` tables stay: History -> Financial still reads them (see "Cleanup" at the end).
- **Local:** `scripts/seed.ps1` fills the finance schema too.

## Step 2: staff-service (done)

- **Owns:** `staff`, `shop_roles` (built-in roles are created the first time a shop's roles are needed),
  `outbox_events` (audit entries for shops-service's audit log).
- **Public:** `/api/shop/employees`, `/deliverers`, `/staff/**`, `/roles/**`, `/permissions`, `/me/roles/**` (the user's
  own shop roles and the role page join), `/api/admin/permissions`.
- **Internal:** `/internal/shop-access` (the gateway), memberships, a staff member or a shop's staff (deliverer pickers,
  statistics, History names), staff by usernames (admin Users page), counts, actor names, the Net ID rename
  (user-service), applying an approved change (shops-service's change queue), and `/internal/shops/{id}/changed`.
- **Calls shops-service** for shop facts (`/internal/shops/{id}`, `/owned`; a new user's shop is still opened there),
  maintenance, and the change queue (`/internal/changes`, `/internal/changes/pending`) while it stays in shops-service.
- **Existing database:** run `infra/oracle/add-staff-schema.sql`, start staff-service once, then
  `infra/oracle/move-staff-data.sql` (ids are kept). shops-service's old `staff` and `shop_roles` tables are no longer
  used; V26 drops the work statistics' foreign key to them.


## Step 3: products-service (done)

- **Owns:** `products`, `product_variants`, `product_images`, `inventory_changes`, `price_changes`, `trash_classes`,
  `trash_settings` (a shop's Other-class period), `min_price_requests`, `photo_requests`, `product_moves` (stock moves
  by reference, so each is applied once and can be undone), `outbox_events`.
- **Public:** `/api/shop/listings/**` (except `/listings/{id}/preview`, which stays with the store pages),
  `/submissions/**`, `/trash-classes/**`, `/photo-requests/**`, `/lowest-price/**`, `/catalogue/**`, `/duplicates`,
  `/product-menu`; admin `/api/admin/listings`, `/submissions`, `/products/**`, `/min-price-requests/**`,
  `/photo-requests/**`.
- **Internal, used by shops-service:** stock moves (`POST /internal/stock/moves`, undo by ref), a consignment price and
  consignor, product snapshots, a shop's product ids, and applying an approved listing change from the change queue.
- **Read copy in shops-service:** orders, the store, statistics, warehouse and consignment still read products in
  shops-service's own tables. products-service keeps that copy current: every change writes a `PRODUCT_SYNC` outbox
  event in the same transaction, sent to `POST /internal/products/sync` with the products' current values and the new
  history rows (an older version never overwrites a newer one). Stock moves also return the new values, which
  shops-service writes at once. shops-service no longer writes product rows itself (they are read-only entities there).
- **Stock moves:** placing an order (`order:{no}:place`), cancelling, returns, receipts and consignment each send one
  move with a reference; a repeat is ignored, and if shops-service's own transaction then fails it undoes the move.
- **Calls shops-service** for the shop's facts, the change queue, audit entries and whether a picture is approved
  (`/internal/media/{shopId}/{key}`).
- **Existing database:** run `infra/oracle/add-products-schema.sql`, start products-service once, then
  `infra/oracle/move-products-data.sql` (ids are kept). shops-service keeps its product tables as the read copy; its
  `trash_classes`, `min_price_requests` and `photo_requests` are no longer used. V27 drops the pictures' foreign key
  to media, since products-service now decides which pictures a product has.

## Step 4: order-service (done)

- **Owns:** `orders`, `order_items`, `order_events`, `order_refunds`, `return_requests`, `feedback` (reviews),
  `outbox_events`.
- **Public:** the shop's `/api/shop/orders/**`, `/deliveries`, `/feedback`, `/order-processing/**`,
  `/shipping-costs/**`; the buyer's My orders `/api/shop/store/orders/**` (list, detail, pay, cancel, confirm receipt,
  review, return requests); admin `/api/admin/orders/**` and `/api/admin/reviews/**`.
- **Checkout stays in shops-service** (`POST /api/shop/store/orders`, routed there before the order-service route): it
  checks the cart, prices, promotions and addresses, then hands the orders to `POST /internal/orders/place`.
- **Internal:** placing orders, a buyer's order counts, and applying an approved order change from the change queue
  (shops-service's ChangeApplier forwards every `ORDER_*` kind to `POST /internal/changes/apply`).
- **Read copy in shops-service:** statistics, Home, History, the store's "me" counts, consignment and returns still read
  orders in shops-service's tables. Every order change writes an `ORDER_SYNC` outbox event in the same transaction
  (orders with items and history, reviews, refunds, return requests), sent to `POST /internal/orders/sync`; an older
  version never overwrites a newer one. Audit entries are written after it, so the notification rules read the order as
  it now is.
- **Order effects:** what an order change means for the rest of the shop is an `ORDER_EFFECT` outbox event sent to
  `POST /internal/order-effects` and applied once per event id (`applied_order_effects`): score entries, consignment
  sales, refunds and returns, products held for return processing, and notifications to the buyer or the shop.
- **Calls** shops-service (shop facts and names, order settings: packing, managed returns, delivery companies and
  regions; the change queue; audit), staff-service (deliverers, staff names) and products-service (stock moves, undone
  if order-service's transaction fails; whether a product is still listed when putting stock back).
- **Existing database:** run `infra/oracle/add-orders-schema.sql`, start order-service once, then
  `infra/oracle/move-orders-data.sql` (ids are kept). shops-service keeps its order tables as the read copy; V28 drops
  their foreign keys to products and adds `applied_order_effects`.
- **Buyer cancel and confirm receipt** go through the same change gate as the shop's own order changes (as before the
  split): when the gate is on for that change they wait for approval.


## Step 5: store-service (done)

- **Owns:** `buyer_addresses`, `buyer_cart_items`, `buyer_favorites` (no foreign keys to products: a cart line whose
  product is gone is left out), `outbox_events`.
- **Public:** `/api/shop/store/**` (me, products and product pages, cart, addresses, locations, favourites, quote,
  checkout `POST /store/orders`) and the shop's listing preview `/api/shop/listings/{id}/preview`. My orders
  (`/store/orders/**` other than placing) are order-service's; questions on a product
  (`/store/products/{id}/questions`) stay with the shop's Q&A in shops-service. Gateway order: preview before products,
  checkout before orders, questions before the store route, store before shop.
- **Reads, no copies:** the catalogue from products-service (`GET /internal/store/products` with the open shops' ids,
  `GET /internal/store/products/details`), shops from shops-service (`/internal/shops/open-ids`, `/states`,
  `/owned-by`), ratings and the latest reviews from order-service (`/internal/reviews/ratings`, `/latest`), the My
  orders counts from order-service, staff roles from staff-service and consignor roles from shops-service
  (`/internal/consignors/memberships`). Ratings, reviews, counts and roles are left out when their service is down;
  products and shops are needed (503).
- **Checkout** checks the lines (sellable, open shop, not the buyer's own shop, stock, minimum count) and hands them to
  order-service's `POST /internal/orders/place`, which takes the stock all or nothing; the ordered lines then leave the
  cart.
- **Read copy in shops-service:** `buyer_addresses`, which the admin statistics count by city. Every address change
  writes an `ADDRESSES` outbox event; the relay sends all of that shopper's addresses to `POST /internal/addresses/sync`.
- **Existing database:** run `infra/oracle/add-store-schema.sql`, start store-service once, then
  `infra/oracle/move-store-data.sql` (ids are kept). shops-service's cart and favourites tables are no longer used.

## Step 6: statistics-service (done)

- **Owns:** visitors (`shop_daily_visits`, `shop_hourly_visits`, `product_daily_visits`, `product_hourly_visits`), search
  words and employees' daily work (`search_words`, `staff_daily_work`), moved from shops-service.
- **Public:** the shop's Analyze pages and downloads (`/api/shop/stats/**`), the Sales report download
  (`/api/shop/sales-report/export`), the Home order and sales charts (`/api/shop/dashboard/orders`, `/dashboard/sales`),
  and the admin dashboard and per-shop figures (`/api/admin/dashboard`, `/api/admin/stats/shops`). The gateway route
  comes before the shop route; the permissions per path are unchanged (StaffRules, checked by the gateway).
- **Copies of its own**, written only by `/internal/{orders,products,shops,addresses}/sync` with the columns the
  statistics read: orders with items, reviews and return requests (order-service), products and price changes
  (products-service), shops (shops-service) and delivery addresses (store-service). A row with a version is skipped when
  the copy has a newer one.
- **Fed by the owners' outboxes:** order-service, products-service and store-service write a second event next to the
  one for shops-service (`STATS_ORDER_SYNC`, `STATS_PRODUCT_SYNC`, `STATS_ADDRESSES`) and send each destination in its
  own lane, so statistics-service being down never holds up shops-service's copies. shops-service got an outbox
  (`outbox_events`, V29): a Hibernate listener records every shop insert, update and delete in the same transaction,
  and the relay sends the shops as they are now (`SHOP_SYNC`).
- **Asks live:** staff-service for deliverers and employees' names and the staff count, user-service for user counts,
  shops-service for what waits for the Administration Department (`GET /internal/admin/pending`). The dashboard does
  without the counts when one of them is down; shops-service's Home header asks statistics-service for today's
  visitors (`GET /internal/visits`), 0 while it is down.
- **Fixed on the way:** the admin dashboard read order times in the JVM's zone, so on a server east of UTC today's
  orders counted as yesterday's for part of each day. statistics-service reads every TIMESTAMP as UTC; a test pins
  the clock at 01:30 UTC to keep it so.
- **Existing database:** run `infra/oracle/add-statistics-schema.sql`, start statistics-service once, then
  `infra/oracle/move-statistics-data.sql` (copies from the owners' schemas, ids kept). shops-service's visit, search-word
  and work tables are no longer read.

## Step 7: admin-service (done)

- **Owns:** `platform_settings`, `faq_items` and the audit trail (`audit_log`).
- **Public:** `/api/admin/settings` (staff read, ADMIN change), `/api/admin/faq` (staff edit, ADMIN delete),
  `/api/admin/audit`, and the app's `/api/shop/config` and `/api/shop/faq`. Gateway route before the shop route.
- **Settings for the others:** `GET /internal/settings` (shops-service: maintenance, low-stock threshold, products
  allowed to a new shop, order processing hours; kept 30 s, the last answer used while admin-service is down) and
  `GET /internal/settings/maintenance` (staff-service, for the `X-Maintenance` header; no maintenance while it is down).
- **Audit trail:** every service still sends its entries to shops-service (`/internal/audit`), whose notification rules
  turn them into notifications and whose History pages read them with its copies of products and orders. shops-service
  writes each entry to its `audit_log` and, in the same transaction, to its outbox (`ADMIN_AUDIT`), in a lane of its
  own; admin-service writes it once per event id. Its own changes (settings, FAQ) go straight into its trail.
- **Kept in shops-service on purpose:** the Suggestion Box threads and the product questions call each other both ways
  and read the order copy, so they move together, with notifications. Change requests change warehouse, consignment
  and staff data when approved, so they move with warehouse/consignment. Ads, classification products, preferentials
  and pictures are moderated where they live (promotion and media services).
- **Existing database:** run `infra/oracle/add-admin-schema.sql`, start admin-service once, then
  `infra/oracle/move-admin-data.sql` (settings, FAQ with ids, and the audit trail; entries already forwarded are not
  copied twice). shops-service's `platform_settings` and `faq_items` are no longer read.

## Step 8: media-service (done)

- **Owns:** `media_files` (pictures and PDFs with their review state) and an outbox.
- **Public:** `/api/shop/media/**` (GET without a token, with `size=s|m`; upload), `/api/shop/files/**` (the acting
  shop, Files permission) and `/api/admin/media/**` (picture approval). Gateway route before the shop route; the keys
  and URLs are unchanged, so products and ads keep their picture URLs.
- **For the others:** `GET /internal/media/{shopId}/{key}` (kind and review state): products-service asks it before a
  picture goes on a product, shops-service before one goes on an image ad.
- **Asks the others:** which pictures are in use, `POST /internal/media/usage` on products-service (galleries and
  options) and shops-service (image ads), and the products showing one (`GET /internal/media/products` on
  products-service). When either cannot answer, a delete or taking back an approval fails with 503 instead of guessing.
  Shop names and uploader names come from shops-service and staff-service.
- **Audit:** `FILE_ADD` (upload, detail "bytes type name"), `FILE_UPLOAD` (submitted), `FILE_RENAME`, `FILE_DELETE`,
  `FILE_APPROVE`, `FILE_REJECT` go through its outbox to shops-service's `/internal/audit`, so notifications and
  History keep working; History → Files now reads the trail instead of `media_files` (shop V31 wrote a `FILE_ADD`
  for every existing file).
- **Existing database:** run `infra/oracle/add-media-schema.sql`, start media-service once, then
  `infra/oracle/move-media-data.sql` (every file, keys kept). shops-service's `media_files` is no longer read.

## Step 9: promotion-service (done)

- **Owns:** `ads`, the classification catalogue (`class_themes`, `classifications`, `class_theme_items`),
  `shop_classifications`, `classification_products`, `lowest_requests`, `bundles`, `bundle_items`, `preferentials`,
  `price_reductions`, and an outbox.
- **Public:** `/api/shop/ads/**`, `/classification/**`, `/promo/**`, `/lowest-service`, `/bundles/**`,
  `/preferentials/**`, `/reductions/**`, and the admin's `/api/admin/ads/**`, `/classification-products/**`,
  `/preferentials/**`. Gateway route before the shop route; StaffRules unchanged.
- **Reads live:** products from products-service (`/internal/promo/products`, `/promo/candidates`,
  `/promo/selling-numbers`; 503 when it is down, a deleted product drops out of the lists), the shop's notices from
  shops-service (`/internal/shops/{id}/notices`), pictures from media-service.
- **Bills:** issued in finance-service directly (withdrawn if the request rolls back). finance-service sends
  `BILL_SETTLED` for the `AD` and `LOWEST` sources to promotion-service's `/internal/finance-events`, in an outbox
  lane of its own (`PROMOTION_BILL_SETTLED`), so one service being down never holds back the other's events.
- **Audit:** every change goes through its outbox to shops-service's `/internal/audit`, so History (Classification,
  Discount) and the notification rules keep working. media-service asks it which pictures image ads show.
- **Existing database:** run `infra/oracle/add-promotion-schema.sql`, start promotion-service once, then
  `infra/oracle/move-promotion-data.sql` (everything with its ids, the catalogue replaced by shops-service's so the
  ids match). shops-service's copies are no longer read.

## Step 10: warehouse-service (done)

- **Owns:** `stock_receipts`, `order_returns`, `consignors`, `consign_requests`, `consign_entries`, plus
  `applied_order_effects` and an outbox.
- **Public:** `/api/shop/storage/**`, `/receipts/**`, `/returns/**`, `/consignment/**`, `/consignors/**`, the
  consignor's own `/consignor/**`, and the admin's `/api/admin/shops/{id}/warehouse`. Gateway route before the shop
  route; StaffRules unchanged.
- **Reads live:** listings, stock and each listing's consignor from products-service (`/internal/warehouse/*`; 503
  when it is down), shop states and "Manage returns" from shops-service, Net IDs from user-service.
- **Writes elsewhere:** stock through products-service's stock moves (undone if the change rolls back), the
  consignor mark and consignor prices through products-service, payouts through finance-service's wallet debit
  (credited back on rollback).
- **Order effects:** order-service sends `CONSIGN_SALES`, `CONSIGN_REFUNDS`, `CONSIGN_RETURN` and `HOLD_RETURNS` to
  warehouse-service's `/internal/order-effects` in an outbox lane of its own (`WAREHOUSE_EFFECT`); the score and
  notifications still go to shops-service.
- **Change queue:** stays in shops-service; approved warehouse and consignment changes are sent to
  `/internal/changes/apply` here (like staff-service).
- **Audit and notifications:** through its outbox to shops-service (`/internal/audit`, `/internal/order-effects`
  NOTIFY_*), so History → Consignor and the shop's and consignor's notifications keep working.
- store-service asks it (not shops-service) which shops a user consigns to.
- **Existing database:** run `infra/oracle/add-warehouse-schema.sql`, start warehouse-service once, then
  `infra/oracle/move-warehouse-data.sql` (everything with its ids). shops-service's copies are no longer read.

## Step 11: notification-service (done)

- **Owns:** `notifications`, `notification_reads`, `notification_marks`, `threads`, `thread_messages`,
  `product_questions`, plus an outbox.
- **Public:** `/api/shop/notifications/**`, `/api/admin/notifications/**`, `/api/shop/threads/**`,
  `/api/shop/questions/**`, `/api/shop/store/products/*/questions`, `/api/admin/messages/**`,
  `/api/admin/questions/**`, `/api/admin/threads/**`. Gateway routes before the store and shop routes.
- **Notification rules stay in shops-service:** they run on every audit entry and read shops-service's read copies
  (orders, products, reviews). Each notification goes into shops-service's outbox (`NOTIFICATION`) with the change and
  is sent to `/internal/notifications`, written once by event id. Service Bus now carries audit entries only; a
  notification still on the queue is passed on the same way.
- **Reads live:** the shop a user owns and shop names from shops-service, products from products-service, the
  asker's name and age from user-service, a customer's ordered products from order-service
  (`/internal/orders/customer-items`).
- **Audit:** its changes go to shops-service's `/internal/audit` through its outbox (History, the staff notification
  rules, admin-service's trail).
- shops-service asks it for History → Comment (`/internal/questions/history`) and for the admin dashboard's
  waiting-message count (`/internal/threads/pending`).
- **Existing database:** run `infra/oracle/add-notification-schema.sql`, start notification-service once, then
  `infra/oracle/move-notification-data.sql` (everything with its ids), then restart shops-service and the gateway.

## Step 12: shops-service (done)

- shop-service is now **shops-service**: folder `backend/services/shops-service`, Gradle project
  `:services:shops-service`, package `com.healthplus.shops`, application name and metrics tag `shops-service`, port
  8084 unchanged.
- Every service's setting is `healthplus.services.shops-service`, from `SHOPS_SERVICE_URL` (was `SHOP_SERVICE_URL`);
  Bicep names the App Service `app-<name>-shops-service`.
- **Unchanged on purpose:** the Oracle schema stays `healthplus_shop` (an Oracle user cannot be renamed; moving it
  would copy every table for no gain), and error codes such as `SHOP_SERVICE_UNAVAILABLE` stay as the apps know them
  (the API conventions step decides them).

## Cleanup: the old tables (2026-12-20)

shops-service migration `V32__drop_moved_tables.sql` drops the 37 tables of `healthplus_shop` that moved to other
services (promotion, store, warehouse, admin, media, notification, statistics, staff and products). 28 tables are
left: shops-service's own, the read copies History and statistics use, `bills` and `wallet_deposits`.

- **Checked first (local database):** every row of every dropped table was found, by primary key, in the table of the
  service that owns it now.
- **Backup:** the 37 tables were copied to `HEALTHPLUS_SHOP_OLD` (85,767 rows) and kept until the split was checked
  live; that schema was dropped on 2026-12-21. Oracle's recycle bin in `HEALTHPLUS_SHOP` still holds the dropped
  tables until it is purged.
- **Any other database (Azure):** the data must be moved before V32 runs; the move scripts read the old tables, so
  they cannot run after it. shops-service guards this itself (`MovedTablesGuard`, a Flyway callback): while V32 is
  still to come and any of its tables holds rows, it refuses to start with a message naming them. On such a database:
  1. Deploy as usual. shops-service stops at startup; every other service starts and creates its own tables.
  2. As the database admin, run each `infra/oracle/add-*-schema.sql` that was not run yet, then every
     `infra/oracle/move-*-data.sql`.
  3. Set the App Service setting `SHOP_OLD_TABLES_MOVED=true` on shops-service and restart it: V32 runs.
  A new, empty database needs none of this (the tables are empty, V32 just runs).
- **Tests:** `FakeStaff` (the tests' staff-service) keeps its data in test-only copies of `staff` and `shop_roles`
  (`src/test/resources/db/testonly`).
- **Not dropped:** `bills` and `wallet_deposits`, which History -> Financial reads. Since 2026-12-21 finance-service
  keeps them up to date: every bill issued, paid, confirmed or withdrawn and every deposit requested or decided goes
  to shops-service as an outbox event (`BILL_CHANGED`, `BILL_DELETED`, `DEPOSIT_CHANGED` on `/internal/finance-events`)
  with the whole row and its version; shops-service upserts it by id and ignores an older version. The copies matched
  finance-service row for row when this started, so nothing needed copying again. Deploy shops-service before
  finance-service: until it knows these events, finance-service's lane to it waits.
