# Kasi Hub Backend — Production Deployment Guide (Google Cloud Run & Cloud SQL)

This document describes how to build, configure, verify, and prepare the **Kasi Hub** Spring Boot backend for production deployment on **Google Cloud Run** with **Google Cloud SQL for PostgreSQL** in **`africa-south1` (Johannesburg)**.

> **Scope note:** This guide covers production readiness and configuration. Do not commit real credentials, `.env` files, or service-account keys to Git. All examples below use placeholder values only.

---

## 1. Runtime & Build Requirements

| Component | Declared / Supported Version | Notes |
| --- | --- | --- |
| **Java** | **Java 25 (LTS)** (`eclipse-temurin:25`) | Declared via `<java.version>25</java.version>` in `pom.xml`. |
| **Spring Boot** | **4.1.1** | Spring Framework 7.0.9, Spring Security 7.1.1, Tomcat 11.0.24. |
| **Build Tool** | **Maven Wrapper (`./mvnw`)** (Apache Maven 3.9.16) | Included in repository; no global Maven install required. |
| **PostgreSQL Driver** | `org.postgresql:postgresql:42.7.13` + `com.google.cloud.sql:postgres-socket-factory:1.31.2` | Standard JDBC driver + Google Cloud SQL Socket Factory for Cloud Run Unix socket connectivity. |
| **Database Engine** | PostgreSQL 16–18 with **PostGIS** extension | PostGIS (`ST_DWithin`, `ST_Distance`, `GEOMETRY(Point, 4326)`) is required by `V1` and `ListingRepository`. |
| **Flyway** | `12.4.0` (`flyway-core` + `flyway-database-postgresql`) | Schema migrations `V1`–`V7`. |
| **Hibernate ORM / Spatial** | `7.4.5.Final` | Production uses `ddl-auto=validate` only. |

---

## 2. Build and Run Commands

### Build executable JAR (Maven)

```bash
./mvnw clean package
```

To build without running tests (for container builds where CI runs tests in an earlier stage):

```bash
./mvnw -B clean package -DskipTests
```

The packaged executable JAR is created at `target/kasiHub-0.0.1-SNAPSHOT.jar`.

### Build production container image

The multi-stage `Dockerfile` builds with `eclipse-temurin:25-jdk-alpine` and runs as a non-root user (`appuser`) on `eclipse-temurin:25-jre-alpine`:

```bash
docker build -t kasihub-backend:prod .
```

### Run locally with production profile (verification against a test PostgreSQL instance)

```bash
docker run --rm -p 8080:8080 \
  -e PORT=8080 \
  -e SPRING_PROFILES_ACTIVE=prod \
  -e DB_URL='jdbc:postgresql://<DB_HOST>:5432/<DB_NAME>?sslmode=require' \
  -e DB_USERNAME='<DB_USER>' \
  -e DB_PASSWORD='<DB_PASSWORD>' \
  -e CORS_ALLOWED_ORIGINS='https://<YOUR_VERCEL_APP>.vercel.app' \
  -e USER_SESSION_COOKIE_SAME_SITE='None' \
  -e ADMIN_SESSION_COOKIE_SAME_SITE='None' \
  -e MAIL_HOST='smtp.<PROVIDER>.com' \
  -e MAIL_PORT='587' \
  -e MAIL_USERNAME='<SMTP_USER>' \
  -e MAIL_PASSWORD='<SMTP_PASSWORD>' \
  -e MAIL_FROM='noreply@<YOUR_DOMAIN>' \
  kasihub-backend:prod
```

---

## 3. Development vs. Production Configuration

| Setting | Local Development (`default` profile) | Production (`SPRING_PROFILES_ACTIVE=prod`) |
| --- | --- | --- |
| Properties file | `src/main/resources/application.properties` | `application.properties` + `src/main/resources/application-prod.properties` |
| Server port | `server.port=${PORT:8080}` | `server.port=${PORT:8080}` |
| Database URL | Defaults to `jdbc:postgresql://localhost:5432/kasi_hub` | **Required `DB_URL`** (no default; `localhost`/`127.0.0.1` rejected by `ProductionConfigValidator`) |
| Hibernate DDL | `JPA_DDL_AUTO` defaults to `update` | Locked to `validate` (rejected if set to `update`/`create`/`create-drop`) |
| Flyway baseline | `baseline-on-migrate=true` | `baseline-on-migrate=${FLYWAY_BASELINE_ON_MIGRATE:false}` |
| HikariCP pool | `max=10`, `minIdle=2` | `max=5`, `minIdle=1` (overridable via `DB_POOL_MAX_SIZE` / `DB_POOL_MIN_IDLE`) |
| CORS origins | `http://localhost:5173,http://127.0.0.1:5173` | **Required `CORS_ALLOWED_ORIGINS`** (HTTPS only, no `*`, no `localhost`) |
| Session cookies | `Secure=false`, User `SameSite=Lax`, Admin `SameSite=Strict` | `Secure=true`, configurable `SameSite` (`Lax`/`Strict` for same-site domain, `None` for cross-site Vercel -> Cloud Run) |
| Email (SMTP) | Mailpit (`localhost:1025`, auth/TLS off, `noreply@kasihub.local`) | **Required `MAIL_HOST`, `MAIL_USERNAME`, `MAIL_PASSWORD`, `MAIL_FROM`** (`STARTTLS` required, `.local` and `localhost` rejected) |
| Logging | Human-readable console with `X-Request-Id` MDC | Structured JSON (`logstash` format) to stdout/stderr for Google Cloud Logging |
| Actuator endpoints | `health,info` on port `8080` | `health` only on `$PORT` (`prometheus` denied on public port) |
| Error responses | Standard Spring + `GlobalExceptionHandler` | Stack traces, messages, binding errors, and whitelabel disabled at framework level |

### Fail-fast validation in production

Under `SPRING_PROFILES_ACTIVE=prod`:
1. Unset placeholders (`DB_URL`, `DB_USERNAME`, `DB_PASSWORD`, `CORS_ALLOWED_ORIGINS`, `MAIL_HOST`, `MAIL_USERNAME`, `MAIL_PASSWORD`, `MAIL_FROM`) cause immediate startup failure.
2. `ProductionConfigValidator` additionally fails startup with a consolidated error report if any required variable is blank, if `DB_URL` or `MAIL_HOST` targets `localhost`/`127.0.0.1`, if `CORS_ALLOWED_ORIGINS` is non-HTTPS or `*`, if `MAIL_FROM` ends in `.local`, or if `ddl-auto` is unsafe.

---

## 4. Environment Variables & Secrets Classification

### A. Secrets — Store in Google Cloud Secret Manager

Mount these into Cloud Run using `--set-secrets` (never store plaintext values in Git, Docker images, or unencrypted CI logs):

| Variable | Required in `prod` | Placeholder Example | Purpose |
| --- | --- | --- | --- |
| `DB_PASSWORD` | **Yes** | `<cloud-sql-app-user-password>` | Runtime PostgreSQL user password. |
| `FLYWAY_DB_PASSWORD` | Optional | `<cloud-sql-migration-role-password>` | Optional separate DDL role password for Flyway (falls back to `DB_PASSWORD`). |
| `MAIL_PASSWORD` | **Yes** (when `MAIL_SMTP_AUTH=true`) | `<smtp-provider-api-key-or-password>` | Production SMTP credential. |
| `ROUTING_API_KEY` | Recommended | `<openrouteservice-api-key>` | OpenRouteService API key for `/api/v1/locations/route` (returns `503 UNCONFIGURED` if omitted). |
| `KASIHUB_ADMIN_PASSWORD` | One-time bootstrap only | `<strong-12+-char-admin-password>` | Only supplied during one-time initial admin provisioning; remove after provisioning. |

### B. Non-Sensitive Configuration — Cloud Run Environment Variables

Supply these via Cloud Run `--set-env-vars` (or Terraform/Cloud Run YAML):

| Variable | Required in `prod` | Default in `prod` | Placeholder Example | Purpose |
| --- | --- | --- | --- | --- |
| `SPRING_PROFILES_ACTIVE` | **Yes** | *(none)* | `prod` | Activates production profile and `ProductionConfigValidator`. |
| `PORT` | Injected by Cloud Run | `8080` | `8080` | HTTP port bound by Spring Boot (`server.port=${PORT:8080}`). |
| `DB_URL` | **Yes** | *(none)* | `jdbc:postgresql://<PRIVATE_IP>:5432/kasi_hub?sslmode=require` | Full PostgreSQL JDBC URL (see Section 5 for Cloud SQL options). |
| `DB_USERNAME` | **Yes** | *(none)* | `kasihub_app` | PostgreSQL runtime username. |
| `FLYWAY_DB_USERNAME` | Optional | `${DB_USERNAME}` | `kasihub_migrator` | Optional dedicated DDL role for Flyway migrations. |
| `FLYWAY_ENABLED` | Optional | `true` | `true` | Enables/disables Flyway on startup. |
| `FLYWAY_BASELINE_ON_MIGRATE` | Optional | `false` | `false` | Keep `false` in production; only enable deliberately if baselining a legacy DB. |
| `DB_POOL_MAX_SIZE` | Optional | `5` | `5` | HikariCP max connections per Cloud Run instance. |
| `DB_POOL_MIN_IDLE` | Optional | `1` | `1` | HikariCP minimum idle connections per instance. |
| `CORS_ALLOWED_ORIGINS` | **Yes** | *(none)* | `https://<app-name>.vercel.app` | Comma-separated HTTPS frontend origin(s) for REST & WebSocket CORS. |
| `USER_SESSION_COOKIE_SAME_SITE` | Conditional | `Lax` | `None` (cross-site) or `Lax` (custom domain) | `SameSite` attribute on `JSESSIONID` and `XSRF-TOKEN` cookies. |
| `ADMIN_SESSION_COOKIE_SAME_SITE` | Conditional | `Strict` | `None` (cross-site) or `Strict` (custom domain) | `SameSite` attribute on `KASIHUB_ADMIN_SESSION` cookie. |
| `MAIL_HOST` | **Yes** | *(none)* | `smtp.resend.com` | Production SMTP host (never `localhost`). |
| `MAIL_PORT` | Optional | `587` | `587` | Production SMTP port. |
| `MAIL_USERNAME` | **Yes** (when auth=true) | *(none)* | `resend` | Production SMTP username. |
| `MAIL_FROM` | **Yes** | *(none)* | `noreply@<your-verified-domain>` | Verified sender address (never `.local`). |
| `MAIL_FROM_NAME` | Optional | `Kasi Hub` | `Kasi Hub` | Sender display name. |
| `GEOCODING_USER_AGENT` | Recommended | `KasiHub/1.0 (co.za.kasihub)` | `KasiHub/1.0 (ops@<your-domain>)` | Nominatim-compliant User-Agent identifying your contact email. |
| `ADMIN_SESSION_TTL_MINUTES` | Optional | `480` | `480` | Admin session lifetime in minutes. |
| `KASIHUB_ADMIN_BOOTSTRAP_ENABLED` | Optional | `false` | `false` | Keep `false` at all times except during a one-time initial Super Admin bootstrap. |
| `KASIHUB_ADMIN_EMAIL` | Bootstrap only | *(empty)* | `admin@<your-domain>` | One-time Super Admin email. |
| `KASIHUB_ADMIN_FULL_NAME` | Bootstrap only | *(empty)* | `Platform Administrator` | One-time Super Admin display name. |
| `KASIHUB_ADMIN_LEVEL` | Bootstrap only | `SUPER_ADMIN` | `SUPER_ADMIN` | One-time admin role level. |

---

## 5. Google Cloud SQL for PostgreSQL Connectivity (`africa-south1`)

### Supported Connectivity Approaches

Because `application-prod.properties` reads the full `DB_URL`, Kasi Hub supports both recommended Cloud Run → Cloud SQL connectivity patterns:

1. **Option A — Private IP via Direct VPC Egress (works immediately with existing `pom.xml`, no extra JAR required)**
   - Provision Cloud SQL for PostgreSQL in `africa-south1` with Private IP on a VPC network and attach Cloud Run with Direct VPC Egress (`--network`, `--subnet`, `--vpc-egress=private-ranges-only`).
   - Enforce TLS on the Cloud SQL instance (`sslmode=require` or `sslmode=verify-full`).
   - Set:
     ```text
     DB_URL=jdbc:postgresql://<CLOUD_SQL_PRIVATE_IP>:5432/kasi_hub?sslmode=require
     ```
2. **Option B — Cloud Run Built-in Cloud SQL Auth Proxy Unix Socket (recommended if avoiding VPC setup; ready out of the box)**
   - Attach Cloud SQL to Cloud Run via `--add-cloudsql-instances=<PROJECT_ID>:africa-south1:<INSTANCE_NAME>` (which mounts `/cloudsql/<INSTANCE_CONNECTION_NAME>` and encrypts traffic automatically via IAM-authenticated Cloud SQL Auth Proxy).
   - `com.google.cloud.sql:postgres-socket-factory:1.31.2` is included in `pom.xml`, so Cloud Run Unix socket connectivity works immediately with no extra dependencies.
   - Set:
     ```text
     DB_URL=jdbc:postgresql:///kasi_hub?cloudSqlInstance=<PROJECT_ID>:africa-south1:<INSTANCE_NAME>&socketFactory=com.google.cloud.sql.postgres.SocketFactory
     ```

### PostGIS Extension Prerequisite

`V1__create_listings_table.sql` executes `CREATE EXTENSION IF NOT EXISTS postgis;` and uses `GEOMETRY(Point, 4326)` and `location::geography` GiST indexes.
- Cloud SQL for PostgreSQL natively supports PostGIS.
- Before running least-privilege runtime or Flyway roles, connect once as the `postgres` (`cloudsqlsuperuser`) admin user on the target database and run:
  ```sql
  CREATE EXTENSION IF NOT EXISTS postgis;
  ```

### Connection-Pool Sizing

- `application-prod.properties` sets conservative defaults (`DB_POOL_MAX_SIZE=5`, `DB_POOL_MIN_IDLE=1`, `connection-timeout=10s`, `idle-timeout=3m`, `max-lifetime=10m`, `keepalive-time=2m`).
- Verify `max_instances × DB_POOL_MAX_SIZE < cloud_sql_max_connections - 10` (reserve connections for superuser/admin/backups). For example, on a `db-f1-micro` (25 max connections), keep `max-instances <= 2` with `DB_POOL_MAX_SIZE=5`.

---

## 6. Flyway Migration Behavior & Database Migration Procedure

### Existing Migration History (`src/main/resources/db/migration/`)

| Version | File | Summary |
| --- | --- | --- |
| *(callback)* | `beforeMigrate.sql` | Idempotent `to_regclass('public.users')` guard that creates the baseline `users` table on fresh/empty databases before `V1` runs (no-op on existing DBs; zero DDL when `users` exists). |
| `V1` | `V1__create_listings_table.sql` | Enables `postgis`, creates `listings` (FK -> `users.user_id`) and GiST/B-tree indexes. |
| `V2` | `V2__create_password_reset_requests_table.sql` | Creates `password_reset_requests` (FK -> `users.user_id`) and indexes. |
| `V3` | `V3__create_admin_portal_tables.sql` | Creates `admin_accounts` and `admin_sessions` tables and indexes. |
| `V4` | `V4__add_users_indexes.sql` | Adds `idx_users_email_lower` and `idx_users_user_role` on `users`. |
| `V5` | `V5__add_user_avatar_name.sql` | Adds `avatar_name VARCHAR(30)` column to `users`. |
| `V6` | `V6__create_saved_listings_table.sql` | Creates `saved_listings` (FKs -> `users`, `listings`) and unique/composite indexes. |
| `V7` | `V7__create_messaging_tables.sql` | Creates `conversations`, `messages`, `message_receipts` and indexes/constraints. |

### Migration Safety Notes

1. **Fresh vs. existing database compatibility (`beforeMigrate.sql`):**
   - Historical migrations `V1`–`V7` assumed `users` already existed (originally created by Hibernate `ddl-auto=update`).
   - Rather than modifying `V1`–`V7` (which would break Flyway checksums on existing databases), `beforeMigrate.sql` safely creates `users` only when `to_regclass('public.users') IS NULL`.
   - **Fresh/empty Cloud SQL databases** bootstrap cleanly from `beforeMigrate.sql` → `V1`–`V7` with `FLYWAY_BASELINE_ON_MIGRATE=false`.
   - **Restored `pg_dump` databases** skip `users` creation automatically (no DDL executed, safe for least-privilege roles) and validate `V1`–`V7`.
2. **Production DDL safety:**
   - `spring.jpa.hibernate.ddl-auto=validate` is enforced in `application-prod.properties`. Hibernate will never alter tables automatically in production.
   - `spring.flyway.baseline-on-migrate` defaults to `false` in `prod`.

### Recommended Local-to-Cloud-SQL Migration Procedure (Future Phase)

1. **Inspect local schema and Flyway history (read-only):**
   ```bash
   psql -h localhost -p 5432 -U postgres -d kasi_hub -c "\dt" -c "SELECT version, description, success, installed_on FROM flyway_schema_history ORDER BY installed_rank;"
   ```
2. **Create a verified backup of the local database:**
   ```bash
   pg_dump --format=custom --no-owner --no-privileges \
     --host=localhost --port=5432 --username=postgres --dbname=kasi_hub \
     --file="kasi_hub_pre_cloudsql_$(date -u +%Y%m%dT%H%M%SZ).dump"
   pg_restore --list kasi_hub_pre_cloudsql_*.dump | head -n 40
   ```
   *(Or use `ops/scripts/backup-postgres.sh`, which also writes a `.sha256` checksum.)*
3. **Prepare target Cloud SQL database (`africa-south1`):**
   - Create database `kasi_hub` and dedicated least-privilege runtime role (`kasihub_app`) + optional migration role (`kasihub_migrator`).
   - Connect as `postgres` and run `CREATE EXTENSION IF NOT EXISTS postgis;`.
4. **Restore backup into Cloud SQL (for data migration):**
   ```bash
   pg_restore --no-owner --no-privileges --clean --if-exists \
     --host=<CLOUD_SQL_HOST> --port=5432 --username=postgres --dbname=kasi_hub \
     kasi_hub_pre_cloudsql_<timestamp>.dump
   ```
   Grant table/sequence/schema privileges to `kasihub_app` (and DDL ownership/privileges to `kasihub_migrator` if split).
5. **Verify Flyway & Hibernate validation:**
   - Start a single verification instance with `SPRING_PROFILES_ACTIVE=prod` and confirm Flyway reports schema at `V7` (no checksum mismatch) and Hibernate `ddl-auto=validate` succeeds.

---

## 7. Cloud Run Operational Requirements & Health Endpoints

### Health Endpoints (Single-Port Cloud Run Compatible)

In `prod`, Actuator runs on the same port as the application (`$PORT`, default `8080`) and exposes **only** `health`:

| Endpoint | Publicly Accessible | Purpose |
| --- | --- | --- |
| `GET /actuator/health` | Yes (`200 UP` / `503 DOWN`, details hidden) | Overall health (DB + diskSpace + ping; `mail` excluded so SMTP blips/rate limits do not fail probes). |
| `GET /actuator/health/liveness` | Yes | Cloud Run **liveness probe** (`livenessState` only — avoids restarting containers on transient DB hiccups). |
| `GET /actuator/health/readiness` | Yes | Cloud Run **startup probe** (`readinessState` + `db` — verifies PostgreSQL connectivity before serving traffic). |
| `GET /actuator/prometheus` | **Denied (`403`) & not exposed** | Blocked on the public application port. |

Recommended Cloud Run probe configuration:
- **Startup probe:** HTTP GET `/actuator/health/readiness` on `$PORT`, initial delay `15s`, period `10s`, failure threshold `6`, timeout `5s`.
- **Liveness probe:** HTTP GET `/actuator/health/liveness` on `$PORT`, period `30s`, failure threshold `3`, timeout `5s`.

### Graceful Shutdown, Logging & Filesystem

- **Graceful shutdown:** `server.shutdown=graceful` with `spring.lifecycle.timeout-per-shutdown-phase=8s` (fits cleanly within Cloud Run's 10-second `SIGTERM` grace window).
- **Logging:** Structured JSON (`logging.structured.format.console=logstash`) written to stdout/stderr, including `X-Request-Id` MDC correlation IDs for Google Cloud Logging.
- **Filesystem & uploads:** The backend performs no file uploads or local persistent disk writes (avatars use static `AvatarCatalog` identifiers). Ephemeral container storage is only used by embedded Tomcat temporary work directories.

### CORS & Cross-Site Cookies (Vercel Frontend → Cloud Run Backend)

- Set `CORS_ALLOWED_ORIGINS` to the exact deployed Vercel HTTPS origin(s) (e.g., `https://<project>.vercel.app`), comma-separated if multiple origins are needed. Never include trailing slashes or `*`.
- **Important until a custom domain is configured:**
  - When the frontend runs on `https://<app>.vercel.app` and the backend runs on `https://<service>.run.app`, browsers classify requests as **cross-site**.
  - Cookies with `SameSite=Lax` or `SameSite=Strict` are **not sent** cross-site!
  - Either:
    1. Set `USER_SESSION_COOKIE_SAME_SITE=None` and `ADMIN_SESSION_COOKIE_SAME_SITE=None` (both cookies already enforce `Secure=true` in `prod`, which browsers require for `SameSite=None`), **or**
    2. Proxy `/api/*` and `/ws` through Vercel rewrites or configure a shared custom domain (e.g., `kasihub.co.za` + `api.kasihub.co.za`), after which you can restore `Lax` / `Strict`.

---

## 8. GitHub Actions CI/CD Secrets & Workload Identity Federation

When automating deployments to Google Cloud Run in a future phase:

1. **Store CI/CD secrets and variables in GitHub:**
   - Navigate to **GitHub Repository Settings → Secrets and variables → Actions**.
   - Store non-sensitive identifiers (GCP project ID, region `africa-south1`, Artifact Registry repository, Cloud Run service name) in **Variables**.
   - Store sensitive CI values in **Secrets** (never commit them to `.github/workflows/`).
2. **Authenticate to Google Cloud using Workload Identity Federation (OIDC):**
   - Configure a GCP Workload Identity Pool & OIDC Provider trusted for this GitHub repository and bind it to a least-privilege deployer Service Account (`roles/run.admin`, `roles/artifactregistry.writer`, `roles/iam.serviceAccountUser`).
   - Use `google-github-actions/auth@v2` with `workload_identity_provider` and `service_account` to obtain short-lived OIDC tokens.
   - **Do not** generate or store long-lived JSON service-account keys in GitHub Secrets.
3. **Runtime application secrets stay in Google Cloud Secret Manager:**
   - Grant the Cloud Run runtime Service Account `roles/secretmanager.secretAccessor` only on the specific secrets it needs (`DB_PASSWORD`, `MAIL_PASSWORD`, `ROUTING_API_KEY`, etc.) and reference them in Cloud Run deployment flags (`--set-secrets`).

---

## 9. Deployment Prerequisites & Known Limitations

### Prerequisites Before First Cloud Run Deployment

- [ ] Provision Cloud SQL for PostgreSQL in `africa-south1` and enable `postgis` (`CREATE EXTENSION IF NOT EXISTS postgis;` as `postgres`).
- [ ] Choose Cloud SQL connectivity mode: Cloud Run built-in Cloud SQL Auth Proxy Unix socket (`--add-cloudsql-instances` + `postgres-socket-factory`, ready in `pom.xml`) or Private IP via Direct VPC Egress.
- [ ] Restore a verified `pg_dump` backup of existing data if migrating local records (or let `beforeMigrate.sql` + `V1`–`V7` bootstrap a fresh database).
- [ ] Provision production SMTP credentials (verified sender domain) and OpenRouteService API key in Google Cloud Secret Manager.
- [ ] Configure `CORS_ALLOWED_ORIGINS` with the deployed Vercel frontend URL and set cookie `SameSite` policy appropriately.

### Known Limitations & Cloud Run Architecture Caveats

1. **In-memory user sessions (`HttpSession` / `JSESSIONID`):**
   - Regular user authentication uses Tomcat in-memory `HttpSession` (`HttpSessionSecurityContextRepository`), while admin authentication (`/api/admin/**`) is already PostgreSQL-backed (`admin_sessions`).
   - **Impact on Cloud Run:** Scaling to zero (cold start) or routing across multiple instances drops in-memory user sessions (users must log in again).
   - **Initial deployment recommendation:** Configure Cloud Run with `--session-affinity`, `--max-instances=1` (and optionally `--min-instances=1` if zero cold-start logouts are required) until migrating to externalized sessions (e.g., Spring Session JDBC backed by Cloud SQL or Redis/Memorystore).
2. **WebSockets & STOMP Simple Broker (`/ws`):**
   - Kasi Hub uses Spring's in-memory `SimpleBrokerMessageHandler` (`enableSimpleBroker("/queue", "/topic")`).
   - **Cloud Run timeouts:** Cloud Run supports WebSockets up to a **3600-second (60-minute)** maximum request timeout (`--timeout=3600`; default is 300s). The frontend must automatically reconnect on close and backfill missed messages via `GET /api/v1/messages/conversations/{id}/messages?after=...`.
   - **Multi-instance limitation:** With the in-memory STOMP broker, real-time WebSocket fan-out only reaches users connected to the **same** Cloud Run instance (messages are still durably persisted in PostgreSQL). Keep `--max-instances=1` until replacing the simple broker with an external broker relay (e.g., Redis Pub/Sub or RabbitMQ/STOMP relay) for multi-instance scaling.
3. **In-memory caches & rate limiters:**
   - `CacheConfig` (`ConcurrentMapCacheManager`), `LocationService` caches, `ApiRateLimiter`, and `PasswordResetRateLimiter` are bounded per-instance in-memory structures. They prevent memory leaks and work accurately on a single instance, but become per-instance limits if scaled beyond 1 instance.
4. **Scheduled cleanup (`SecurityCleanupScheduler`):**
   - `@Scheduled` hourly cleanup of expired `admin_sessions` and `password_reset_requests` only runs while an instance is active and CPU is allocated. If Cloud Run scales to zero or throttles idle CPU, cleanup is deferred until traffic resumes (safe and idempotent; can be moved to Cloud Scheduler later if needed).
5. **Nominatim public geocoding rate limits:**
   - Public `nominatim.openstreetmap.org` enforces strict usage limits (1 req/sec) and requires a valid contact `User-Agent` (`GEOCODING_USER_AGENT`). For high production traffic, switch `GEOCODING_BASE_URL` to a dedicated/commercial geocoding provider.
