# Kasi Hub — Operations, Deployment, Rollback & Disaster Recovery Runbook

## 1. Environments & Spring Profiles

| Environment | Spring Profile | Key Properties File | Highlights |
| --- | --- | --- | --- |
| Local Development | `default` | `src/main/resources/application.properties` | Mailpit (`localhost:1025`), HTTP cookies (`secure=false`), human-readable correlated logs |
| Staging | `staging` | `src/main/resources/application-staging.properties` | `ddl-auto=validate`, `secure` cookies, JSON structured logs, strict `CORS_ALLOWED_ORIGINS`, TLS SMTP |
| Production | `prod` | `src/main/resources/application-prod.properties` | `ddl-auto=validate`, `secure` cookies, HSTS/TLS proxy headers, JSON structured logs, explicit `DB_USERNAME`/`DB_PASSWORD` & SMTP secrets |

### Required Environment Variables (Staging & Production)

- **Database**: `DB_HOST`, `DB_PORT`, `DB_NAME`, `DB_USERNAME`, `DB_PASSWORD`
- **CORS & Proxy**: `CORS_ALLOWED_ORIGINS` (comma-separated HTTPS origins), `SERVER_FORWARD_HEADERS_STRATEGY=framework`
- **Session Cookies**: `USER_SESSION_COOKIE_SECURE=true`, `ADMIN_SESSION_COOKIE_SECURE=true`
- **SMTP Mail**: `MAIL_HOST`, `MAIL_PORT`, `MAIL_SMTP_AUTH=true`, `MAIL_SMTP_STARTTLS=true`, `MAIL_USERNAME`, `MAIL_PASSWORD`, `MAIL_FROM`, `MAIL_FROM_NAME`
- **Admin Bootstrap (one-time only, disable after provisioning)**: `KASIHUB_ADMIN_BOOTSTRAP_ENABLED=false`

---

## 2. Container Builds & Health Probes

### Backend Image (`kasiHub/Dockerfile`)

```bash
docker build -t kasihub-backend:release .
docker run --rm -p 8080:8080 \
  -e SPRING_PROFILES_ACTIVE=staging \
  -e DB_HOST=host.docker.internal \
  -e DB_NAME=kasi_hub \
  -e DB_USERNAME=kasihub_app \
  -e DB_PASSWORD='<secret>' \
  -e CORS_ALLOWED_ORIGINS='https://staging.kasihub.co.za' \
  kasihub-backend:release
```

### Frontend Image (`kasi-hub-frontend/Dockerfile`)

```bash
docker build --build-arg VITE_API_BASE_URL=https://api.staging.kasihub.co.za -t kasihub-frontend:release .
docker run --rm -p 8081:80 kasihub-frontend:release
```

### Observability, Prometheus & Uptime Probes

- **Liveness**: `GET /actuator/health/liveness` (used by container `HEALTHCHECK` and orchestrator restarts)
- **Readiness**: `GET /actuator/health/readiness` (gates load-balancer traffic until DB & Flyway are healthy)
- **Prometheus Metrics (Internal Port Only)**: In `staging` and `prod`, `/actuator/prometheus` is exposed **exclusively** on internal `MANAGEMENT_PORT` (`8081`), while public port `8080` explicitly denies `/actuator/prometheus` (`403`).
- **Scrape & Alert Rules**: `ops/monitoring/prometheus.yml` and `ops/monitoring/alert-rules.yml` define SLO alerts for API availability, 5xx error rate (`>2%`), p95 latency (`>500ms`), HikariCP pending threads, and JVM heap (`>85%`).
- **Frontend Error Telemetry**: Set `VITE_TELEMETRY_ENDPOINT` at frontend build time to forward redacted runtime/ErrorBoundary crashes via `navigator.sendBeacon` to your Sentry Relay / OTel ingestion proxy (no-ops cleanly when unset).
- **Synthetic Uptime Probe**: Run `API_BASE_URL=https://api.kasihub.co.za ./ops/scripts/uptime-probe.sh` manually or automatically every 15 minutes via `.github/workflows/uptime-monitor.yml`.
- **Reference Stack (PostGIS + WAL Archiving + Prometheus + Frontend)**:
  ```bash
  docker compose -f ops/compose.observability.yml --env-file .env.staging up -d --build
  ```
- **Correlation IDs**: Every request receives or propagates `X-Request-Id` in response headers and MDC logs (`[req=<id>]` locally, JSON field in `staging`/`prod`).

---

## 3. Release, CD Promotion & Rollback Strategy (Flyway Expand-and-Contract)

- **Gated CD Pipelines**: Both repositories ship `.github/workflows/cd-release.yml` (triggered on `v*.*.*` tags or `workflow_dispatch`):
  1. Verify (full Maven + PostGIS Testcontainers / Vitest + `npm audit` + Vite build).
  2. Build & push immutable `ghcr.io` image tagged by git SHA.
  3. Deploy to GitHub Environment `staging` and run synthetic uptime (`uptime-probe.sh`) / Playwright (`e2e/smoke.spec.js`) gates.
  4. Promote to GitHub Environment `production` (configure **Required Reviewers** in GitHub repo settings for manual approval).

1. **Never edit applied Flyway migrations (`V1`–`V4`).** Modifying an applied migration triggers a Flyway checksum failure at startup.
2. **Use Expand-and-Contract schema changes** so the previous application image remains compatible with the new schema during rolling deploys:
   - *Expand*: Add new nullable columns / new tables / concurrent indexes in release N.
   - *Migrate*: Backfill data and deploy code reading/writing both shapes.
   - *Contract*: Drop legacy columns only in release N+1 after rollback window closes.
3. **Application Rollback Procedure**:
   - Re-deploy the previous immutable container image tag (`kasihub-backend:<prev-sha>` / `kasihub-frontend:<prev-sha>`).
   - Verify `/actuator/health/readiness` returns `200 {"status":"UP"}`.
   - If a migration introduced breaking DDL, **do not** manually delete rows from `flyway_schema_history`; instead ship a forward-fix migration (`V<next>__...sql`) or restore from the pre-release PostgreSQL snapshot (Section 4).

---

## 4. Database Backups & Disaster Recovery (PostgreSQL + PostGIS)

### Target Objectives (adjust per SLA)

- **RPO (Recovery Point Objective)**: <= 15 minutes (continuous WAL archiving / managed PITR) or <= 24 hours (daily automated snapshots).
- **RTO (Recovery Time Objective)**: <= 60 minutes for full database restore + service cutover.

### Automated Backup, Verified Restore & DR Drill Scripts

Executable scripts live in `ops/scripts/`:

```bash
# 1. Automated logical backup + SHA-256 checksum + optional AES-256 S3 upload + retention pruning
DB_HOST="$DB_HOST" DB_NAME="$DB_NAME" DB_USERNAME="$DB_USERNAME" PGPASSWORD="$DB_PASSWORD" \
  BACKUP_S3_URI="s3://kasihub-db-backups/prod" RETENTION_DAYS=14 \
  ./ops/scripts/backup-postgres.sh

# 2. Verified restore into a target database (verifies SHA-256 + Flyway + PostGIS)
DB_HOST="$RESTORE_HOST" DB_USERNAME="$DB_USERNAME" PGPASSWORD="$DB_PASSWORD" \
  TARGET_DB_NAME=kasi_hub_restore ./ops/scripts/restore-postgres.sh ./backups/<file>.dump

# 3. Non-destructive end-to-end DR restore drill (backup -> temp DB restore -> PostGIS ST_DWithin check -> cleanup)
DB_HOST="$DB_HOST" DB_NAME="$DB_NAME" DB_USERNAME="$DB_USERNAME" PGPASSWORD="$DB_PASSWORD" \
  ./ops/scripts/dr-restore-drill.sh
```

---

## 5. Verification Suites

- **Backend unit + MockMvc + PostGIS Testcontainers integration tests**:
  ```bash
  ./mvnw test
  ```
  *(Note: `PostgisFlywaySpatialIntegrationTest` runs real Flyway `V1`–`V4` migrations and PostGIS `ST_DWithin` / `ST_Distance` queries when Docker is available, and skips safely when Docker is unavailable.)*
- **Load test (`k6`)**:
  ```bash
  BASE_URL=http://localhost:8080 k6 run load-tests/k6-nearby-and-auth.js
  ```
- **Frontend unit/component tests & build**:
  ```bash
  npm test && npm run build
  ```
- **Playwright E2E smoke test** (from `kasi-hub-frontend`):
  ```bash
  E2E_BASE_URL=http://localhost:5173 npx playwright test e2e/smoke.spec.js
  ```
