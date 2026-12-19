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
| 4 | order-service | 8088 | Orders, processing, deliveries, returns, shipping costs, feedback | Next |
| 5 | store-service | 8089 | The buyer side: cart, favourites, addresses, store pages | |
| 6 | statistics-service | 8090 | Statistics and analysis, fed by product and order events | |
| 7 | admin-service | 8091 | Moderation, change requests, audit log, platform settings, FAQ and site content, threads | |
| 8 | media, promotion, warehouse/consignment, notification services | 8092–8095 | Files and pictures; ads and paid services; stock receipts and consignment; notifications | |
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
