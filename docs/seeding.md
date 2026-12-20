# Seeding the database

`backend/tools/seeder` fills the local or staging Oracle database with linked, realistic data for every
service schema, so the Android app, the admin website and the load tests all work on the same records.

## What it creates (default seed `20260101`)

Measured on 2026-12-15 against Oracle Database Free 26ai:

| Table | Rows | Table | Rows |
|---|---:|---|---:|
| credentials | 2,006 | orders | 14,312 |
| user_profiles | 2,006 | order_items | 23,617 |
| issued_cids | 3,000 | order_events | 65,712 |
| notices | 150 | feedback | 10,659 |
| shops | 60 | product_questions | 1,535 |
| shop_daily_visits | 7,260 | shop_roles | 407 |
| products | 6,127 | staff | 909 |
| product_variants | 8,308 | threads | 1,220 |
| inventory_changes | 13,381 | thread_messages | 8,387 |
| price_changes | 7,358 | audit_log | 4,930 |
| **Total** | **181,344** | | |

The data hangs together:

- Every row's foreign keys point at real rows, and Oracle enforces the constraints.
- Users: 1 admin, 5 operators, and 2,000 app users. About 2% of app users are disabled; shop owners never are.
- Each app user's CID is REGISTERED in `issued_cids`, and 1,000 more CIDs are AVAILABLE for new registrations.
- Shop 1 (owned by app user 1) is the busiest shop.
- Order statuses follow the order's age, and order items only reference products that were approved before the order was placed.
- Reviews are written from delivered orders.
- Thread states match their last message.
- Moderation actions are written to `audit_log`.
- Product sales, shop ratings and balances are computed from the orders.

## Real products and pictures

Listings use real pharmacy products from `backend/tools/seeder/src/main/resources/catalog/catalog.json`
(64 products: brand, name, description, usual price in RMB; shops price them within ±12%).

22 of them (vitamins and medicines) have a photo of the real package in `catalog/images/` (800 × 800 JPEG on
white, from Open Food Facts / Open Products Facts, CC BY-SA 3.0; see `catalog/CREDITS.md`). The seeder uploads
these into shops-service's `media_files` table, and those products' `image_url` is `/api/shop/media/<file>`.
Products without a photo show their kind's icon in the app. To add a photo, put the JPEG in `catalog/images/`,
set the product's `image` in `catalog.json` and seed again.

## Run it

Prerequisites:

- Oracle is running.
- The schemas exist (`infra/oracle/create-schemas.sql`).
- `.env` has `DB_PASSWORD`.

The seeder runs the Flyway migrations itself, so the services don't need to have started first.

```powershell
.\scripts\seed.ps1                 # wipe the seeded tables and seed again with 20260101 (repeatable)
.\scripts\seed.ps1 -Seed 7         # a different, equally repeatable data set
.\scripts\seed.ps1 -WipeOnly       # empty the tables (reset)
```

The seeder:

- refuses to run when `SPRING_PROFILES_ACTIVE` contains `prod`;
- refuses to replace existing data without `--yes`, which `seed.ps1` passes;
- keeps the `DEV%` CIDs used by the app's development build and sets them back to AVAILABLE;
- resets the identity columns so ids start at 1 again;
- gathers optimizer statistics at the end.

Cached reads have a 60 s TTL in Redis. To see new data at once, restart shops-service or run `memurai-cli FLUSHALL`.

## Sign-in accounts

The seeded accounts and their test passwords are in `backend/tools/seeder/seed-accounts.properties`:

- staff sign in to the admin website by email (admin, operator1..5);
- app users sign in with CID `HP0000001`.. and Net ID `user00001`..;
- shop staff have their own logins.

These are local test values only. Never use them on a production database.
