# Performance, capacity and load testing

HealthPlus has to serve **20,000 concurrent users** on a production server. This document covers four things:

- how the system is built to scale;
- what has been **measured** so far, on a development laptop;
- what is only **estimated**;
- how to **prove** the 20,000-user target on the real server.

Nothing here claims the target is met until the server test in [Validating on the server](#validating-on-the-server) passes.

## How the system scales

| Concern | Design |
|---|---|
| Stateless services | Each service is authenticated by a JWT validated at the gateway, with no HTTP session. Any number of instances can run behind a load balancer. |
| Shared state | Redis holds the cache (`shopOverview`, `platformDashboard`, `platformSettings`, the shop context) and the gateway rate-limit buckets. All instances share it. |
| Database | Each service has its own Oracle schema and a Hikari pool (`DB_POOL_MAX`). Lists are paginated in SQL and indexed on their filter and sort columns. There are no unbounded queries, and every page size is capped at 100. |
| Hot reads | The dashboard and overview are cached for 60 s and evicted on writes. Chart buckets are computed in one grouped query each. |
| Writes | Each write is a short transaction. Audit entries are written asynchronously after commit, so they never slow the request. |
| Overload protection | The gateway rate-limits each user (or each IP when anonymous) through Redis, and has circuit breakers and a 5 s time limit per route. Connection pools are fixed, so a spike queues instead of exhausting sockets or DB sessions. |
| Sign-in | BCrypt cost 12, about 250 ms of CPU per sign-in. This is deliberate: it is the most CPU-hungry request. Access tokens last 15 min and refresh tokens 30 days, so users sign in rarely, and a refresh needs no BCrypt. |
| Android | Lists are paged. Reads are cached in Room, so screens open instantly and work offline. No network or database work runs on the main thread. |

### Server tuning (environment variables, no rebuild)

| Variable | Default | What it sizes |
|---|---|---|
| `TOMCAT_MAX_THREADS` | 200 | Request threads per service instance |
| `TOMCAT_MAX_CONNECTIONS` / `TOMCAT_ACCEPT_COUNT` | 8192 / 200 | Open connections and the backlog per instance |
| `DB_POOL_MAX` / `DB_POOL_MIN_IDLE` | 20–30 / 5–10 | Oracle sessions per instance |
| `GATEWAY_POOL_MAX` | 1000 | Gateway-to-service connections |
| `GATEWAY_RESPONSE_TIMEOUT` | 10s | Longest a service may take |
| `RATE_LIMIT_PER_SECOND` / `RATE_LIMIT_BURST` | 50 / 100 | Per-user limit at the gateway |
| `JWT_ACCESS_TTL` | 15m | How often clients refresh |
| JVM heap | `start-backend.ps1 -HeapMb` | Per service |

Rule: keep the sum of (instances × `DB_POOL_MAX`) over all services below Oracle's `PROCESSES` / `SESSIONS` limit, with room to spare for admin sessions.

## Measured on the development laptop (2026-12-15)

The laptop has an Intel i5-1135G7 (4 cores / 8 threads) and 15.7 GB of RAM. All of these ran on it at once:

- Oracle Database Free 26ai, which limits itself to 2 CPU threads and 2 GB of RAM;
- Memurai (Redis);
- five Spring services, each with a 512 MB heap;
- the k6 load generator.

The database held the seeded data set of 181,344 rows (see [seeding.md](seeding.md)).

**This is not the production server.** These numbers show the code works under concurrency and give a per-request cost. They are not a capacity figure.

| Test | Load | Requests | Errors | Median | p95 | p99 |
|---|---|---:|---:|---:|---:|---:|
| `app-mixed` (Android traffic) | 200 concurrent users (971 distinct accounts), 1–5 s think time, 3 min | 27,708 (71 req/s) | **0.00%** | 4.8 ms | 17 ms | 22 ms |
| `admin` (admin website) | 50 concurrent operators, 2–8 s think time, 2 min | 1,526 | **0.00%** | 9.7 ms | 29 ms | 43 ms |
| `login` (BCrypt 12) | 5 sign-ins/s for 1 min | 300 | **0.00%** | 551 ms | 895 ms | 1.06 s |
| `login` (BCrypt 12) | 10 sign-ins/s for 1 min | 600 | **0.00%** | 3.33 s | 4.12 s | 4.39 s |

The raw results, including k6's `summary.json` and before/after `/api/admin/system/health` snapshots, are in `load/results/`.

What the numbers show:

- **Reads are cheap.** Under load, shops-service answered in 7.1 ms on average; the time is in the database and serialization.
- **Sign-in is CPU-bound.** At 10/s on this laptop, sign-ins queued behind BCrypt and the p95 reached 4.1 s, close to the gateway's 5 s limit. That is expected for cost-12 hashing on a shared 4-core machine. On a server, add auth-service instances or CPU cores for sign-in peaks.
- **Higher concurrency could not be measured on this machine.** A third-party VPN driver installed here (`ASProxy64.dll`, a Winsock LSP) makes any program crash once it holds about 250–300 sockets at once, including k6 and the Oracle listener. That is a limit of this laptop, not of HealthPlus. Run load tests from machines without that software.

## Estimate for 20,000 concurrent users (not yet measured)

These figures come from the measured request mix. They size the server; they are **not** results.

- **Request rate.** In `app-mixed`, an active user sends about 1.84 requests per screen. With a realistic 10 s per screen, 20,000 users send about **3,700 req/s**. With the test's aggressive 3 s per screen, it is about **12,000 req/s**.
- **Sign-in peak.** If all 20,000 users sign in within 10 minutes (a morning rush), that is about 33 sign-ins/s. At about 250 ms of CPU each, that needs roughly **8–9 CPU cores for hashing alone**: for example, three auth-service instances on 4 vCPU each.
- **Token refresh.** About 20,000 / 15 min ≈ 22/s, which is cheap.
- **Database.** Most requests hit Redis-cached or indexed paginated queries. Plan Oracle with enough CPU, real Oracle (not Free: Free is capped at 2 threads and 2 GB of RAM), and `SESSIONS` above the sum of all pool sizes.
- **Starting layout to test:**
  - 2 gateway instances
  - 3 auth-service instances
  - 3 shops-service instances
  - 2 user-service instances
  - 1–2 notice-service instances
  - Redis with 2+ GB of memory
  - Oracle on its own host

  Then adjust from the measurements.

## Validating on the server

1. **Prepare the database.** Deploy the services and seed a staging copy with `.\scripts\seed.ps1`. Never seed production: the seeder refuses when `SPRING_PROFILES_ACTIVE` contains `prod`.
2. **Use separate load machines.** Generate load from machines that are not the server and have no VPN or LSP software. 20,000 virtual users need several k6 machines; split the test across them with `-Segment`:

   ```powershell
   # on each of 4 load machines, same test, different segment
   .\scripts\load-test.ps1 -Script app-mixed -Vus 20000 -Ramp 10m -Hold 20m -Users 2000 -ThinkMin 5 -ThinkMax 15 -Segment 0:1/4 -BaseUrl https://<server>
   .\scripts\load-test.ps1 ... -Segment 1/4:2/4
   .\scripts\load-test.ps1 ... -Segment 2/4:3/4
   .\scripts\load-test.ps1 ... -Segment 3/4:1
   ```

3. **Step the load up**, checking each step before the next: 1,000 → 5,000 → 10,000 → 20,000 users. Also run `-Script login -Rate 35` for the sign-in rush, and `-Script admin -Vus 200` for the admin website.
4. **Pass criteria** for each step:
   - errors below 1%;
   - p95 below 800 ms and p99 below 2 s, measured on the test scenario;
   - no rate-limit (429) responses at normal think times;
   - CPU below about 75% and DB pools not exhausted, in `/api/admin/system/health` or the admin website's System page.
5. **Find the bottleneck when a step fails.** Look at the System page for CPU, heap, DB pool and slowest service. Add instances of that service, or raise its pool, threads or heap, then repeat the step. Record each run's `load/results/` folder in this document.
