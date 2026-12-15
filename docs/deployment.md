# HealthPLUS – Deployment

There are two supported ways to run the platform. Both run the same artifacts: six Spring Boot JARs (gateway, auth, user, translation, notice and shop services) and the admin panel's Next.js standalone build. Neither uses Docker.

| | Self-hosted server | Azure App Service |
|---|---|---|
| Fits | one strong machine, or a few, on your own network | managed hosting with autoscale |
| Provisioning | install Java 17, Oracle, Redis and Node by hand | `infra/bicep` (Oracle provided separately) |
| Deploy | `scripts/start-backend.ps1` / a service manager | `.github/workflows/deploy.yml` |

Configuration is the same in both: environment variables ([environment.md](environment.md)).

## Before any deployment

1. **Database.** Create the schemas once (`infra/oracle/create-schemas.sql`). Flyway migrates each schema when its service starts, so deploying a new version upgrades the database. Back up the database before a release that adds migrations (`backend/services/*/src/main/resources/db/migration`).
2. **Secrets.** `JWT_SECRET` (the same value in gateway and auth-service), `DB_PASSWORD`, `REDIS_PASSWORD`, `AZURE_TRANSLATOR_KEY`. Store them in Key Vault (Azure) or as machine-level environment variables readable only by the service account (self-hosted). Never in the repository.
3. **Checks.** CI (`.github/workflows/ci.yml`) must be green: backend tests, admin lint/typecheck/build, Android lint/unit tests/assemble.
4. **Production profile.** `SPRING_PROFILES_ACTIVE=prod` turns Swagger UI off and lowers log levels.
5. **Seed data** is for dev and staging only. Never run `scripts/seed.ps1` against production (it wipes every table before loading test data).

## Self-hosted server (Windows)

Suggested layout for the 20,000-user target is in [performance.md](performance.md#estimate-for-20000-concurrent-users-not-yet-measured); for a single strong server:

1. Install JDK 17, Oracle Database (or point `DB_HOST` at an existing one), Memurai/Redis and Node.js 22.
2. Set the variables from [environment.md](environment.md) at machine level, including capacity tuning (`TOMCAT_MAX_THREADS`, `DB_POOL_MAX`, `GATEWAY_POOL_MAX`) sized for the machine. Keep *instances × `DB_POOL_MAX`* below Oracle's `PROCESSES`.
3. Build and start the backend:
   ```powershell
   .\scripts\start-backend.ps1 -HeapMb 2048
   ```
   Logs go to `.run/logs/<service>.log`; `.\scripts\stop-backend.ps1` stops exactly the processes it started. For unattended operation, register each JAR as a Windows service (for example with WinSW or NSSM) using the same `java -Xms… -Xmx… -XX:+UseG1GC -jar <service>.jar` command line, so they restart after a reboot or crash.
4. Admin panel: `cd admin; npm ci; npm run build`, then run the standalone server (`node .next/standalone/server.js`, `PORT=3000`) behind the same reverse proxy as the gateway.
5. Put a reverse proxy / load balancer with TLS in front (IIS ARR, nginx or a hardware balancer): `https://api.<domain>` → gateway `:8080`, `https://admin.<domain>` → admin `:3000`. Expose nothing else. Set `CORS_ALLOWED_ORIGINS` to the admin origin.
6. Health: `GET /actuator/health` on each service (the gateway's `/actuator/health/readiness` is what a balancer should probe).
7. Before going live, run the load-test procedure in [performance.md](performance.md#validating-on-the-server) against the server, from separate load-generator machines, and record the results there.

Scaling out on more machines: run more instances of the busiest services (gateway, shop-service, auth-service for sign-in bursts) on other hosts and list them behind the balancer, or point the gateway's `*_SERVICE_URL` at an internal balancer per service. All instances share Redis and Oracle; nothing is kept in memory between requests.

## Azure App Service

1. **Infrastructure** (once per environment):
   ```powershell
   az group create -n rg-healthplus-dev -l <region>
   az deployment group create -g rg-healthplus-dev -f infra/bicep/main.bicep -p infra/bicep/parameters/dev.bicepparam
   ```
   This creates the App Service plan with CPU autoscale, one app per service plus the admin app, Redis, Key Vault, Application Insights, the VNet (internal services reachable only from it) and every app setting. The Oracle database is not created by Bicep: pass `oracleHost` / `oracleService` (Oracle Database@Azure or an Oracle VM) and create the schemas with `infra/oracle/create-schemas.sql`. Bicep stores the Redis and Translator keys in the environment's Key Vault itself; add `JWT-SECRET` and `DB-PASSWORD` by hand (`az keyvault secret set`).
2. **Deploy**: run the *Deploy* workflow (Actions → Deploy → environment `dev` / `staging` / `prod`). It builds the JARs and the admin bundle, deploys each with `az webapp deploy`, and fails if the gateway does not become healthy. Staging and prod should have required reviewers on their GitHub environments.
3. **Rollback**: re-run the workflow on the previous commit. Flyway migrations are forward-only, so a release with a migration should keep the old code working against the new schema (add columns before using them; drop them a release later).

## Android app

Install the **prod** build on phones; **dev** is for development only (it talks to `10.0.2.2`, and its notices fall back to built-in samples when no backend answers). Staging and prod call the API only.

1. Point the build at your gateway in `android/local.properties` (per machine, not committed):
   ```properties
   healthplus.prodApiUrl=https://api.your-domain.com/
   # or, for a server on your own network without HTTPS (plain HTTP is then allowed to that host only):
   # healthplus.prodApiUrl=http://192.168.1.50:8080/
   ```
   (`healthplus.stagingApiUrl` does the same for staging; `-Phealthplus.prodApiUrl=…` on the command line wins over the file.)
2. Create the release keystore once and keep it safe (losing it means users must uninstall to update):
   ```powershell
   keytool -genkeypair -v -keystore C:\keys\healthplus-release.jks -alias healthplus -keyalg RSA -keysize 2048 -validity 10000
   ```
   and add `healthplus.keystore=C:/keys/healthplus-release.jks`, `healthplus.keystorePassword=…`, `healthplus.keyAlias=healthplus` and `healthplus.keyPassword=…` to `local.properties`.
3. Build: `cd android; .\gradlew.bat assembleProdRelease` → `app\build\outputs\apk\prod\release\app-prod-release.apk`. Without a keystore, `assembleProdDebug` gives an installable prod build (`app-prod-debug.apk`) for testing.

The app works offline from its Room cache, so users on an older version keep reading their data during a backend deployment.

## After a deployment

- `GET https://api.<domain>/actuator/health/readiness` is `UP`.
- Sign in on the admin panel; the System page shows every service up.
- Open the app's Home page and one list; check the gateway log for 5xx.
- Watch error rate and p95 latency (Application Insights, or the gateway logs) for the first hour.
