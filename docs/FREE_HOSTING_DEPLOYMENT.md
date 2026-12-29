# Kasi Hub — Free Portfolio Demo Deployment Guide

**Purpose:** Host Kasi Hub as a **zero-monthly-cost portfolio demo (no payment card, no Cloud Run, no custom domain)** using **Cloudflare Pages (`*.pages.dev`) + Render Free + Neon Free**, while keeping the existing **Google Cloud Run + Cloud SQL (`SPRING_PROFILES_ACTIVE=prod`)** deployment configuration intact in the repository.

> **Availability & Free-Tier Disclaimer:** This stack is strictly for a **portfolio demo**, not production availability. Render Free has `0.1 CPU / 512 MB RAM`, sleeps after 15 minutes without inbound traffic, takes **1–3 minutes** to cold-start a Java 25 + Spring Boot + Hibernate Spatial container, and clears in-memory sessions/WebSockets/rate-limit buckets on restart. **Do not add keep-alive pings** to circumvent sleep limits.

---

## 1. Portfolio Demo Architecture (`*.pages.dev` + Render Free + Neon Free)

```text
Browser (Chrome / Safari iOS & macOS / Firefox)
   │
   ├── Static React/Vite SPA (unlimited free CDN; _routes.json excludes static files from Functions)
   │   └──► Cloudflare Pages (https://<project>.pages.dev)
   │        - public/_redirects: /* /index.html 200
   │        - public/_headers: security headers + immutable /assets/* cache
   │        - ServerWakeBanner: appears automatically if a real request waits >3.5s or hits 502/503/504
   │
   └── Same-Origin REST (/api/*) & WebSocket (wss://<project>.pages.dev/ws)
       └──► Cloudflare Pages Functions (functions/api/[[path]].js, functions/ws.js)
            - Keeps JSESSIONID, XSRF-TOKEN, KASIHUB_ADMIN_SESSION 100% first-party & host-only
            - Strips client-spoofable X-Forwarded-For / Forwarded / True-Client-IP headers
            - Injects X-KasiHub-Proxy-Secret + X-KasiHub-Client-IP (from Cloudflare CF-Connecting-IP)
            - Native WebSocket Upgrade passthrough (101 Switching Protocols)
                 │
                 ▼ HTTPS / WSS (Origin: https://<project>.pages.dev)
       Render Free Docker Web Service (https://<service>.onrender.com)
       - Java 25 / Spring Boot 4.2.1 (SPRING_PROFILES_ACTIVE=render)
       - Extracted JAR + -XX:TieredStopAtLevel=1 + AppCDS (/app/app.jsa)
       - Measured under 0.1 CPU / 512 MB: 238.9 MiB peak RSS (46.7%), ~176–189s cold boot
       - Render periodic health check: GET /actuator/health/liveness (0 DB queries -> lets Neon suspend)
       - Render-only Demo Mode: EMAIL_PROVIDER=disabled (no codes logged/shown), 2 non-admin demo accounts
                 │
                 ├── Runtime JPA (DB_URL: Neon -pooler + sslmode=require&prepareThreshold=0)
                 └── Flyway DDL  (FLYWAY_DB_URL: Neon direct endpoint + sslmode=require)
                 ▼
       Neon Free PostgreSQL 18 + PostGIS 3.6.x (Fresh empty DB: 'kasihub')
       - Bootstrapped via Flyway beforeMigrate.sql + V1..V7 + Hibernate ddl-auto=validate
       - HikariCP max=3, min-idle=0, keepalive=0 -> Neon auto-suspends cleanly after 5 min idle
```

---

## 2. Accounts Required (No Payment Card)

| Provider | Role | Cost |
| --- | --- | --- |
| **Neon** (`neon.com`) | Managed PostgreSQL 18 + PostGIS 3.6.x (fresh `kasihub` DB) | $0 / month (no card) |
| **Render** (`render.com`) | Docker Web Service (`512 MB RAM`, `0.1 CPU`, `750 hrs/mo`) | $0 / month (no card) |
| **Cloudflare** (`cloudflare.com`) | Cloudflare Pages (`*.pages.dev`) + Pages Functions proxy | $0 / month (no card) |
| **OpenRouteService** *(optional)* | Driving routes proxy (`ROUTING_API_KEY`) | Free tier |

---

## 3. Verified Free-Tier Limits & Built-In Mitigations

| Provider | Limits | Kasi Hub Mitigation |
| --- | --- | --- |
| **Render Free** | • `512 MB RAM`, `0.1 CPU`, `750 instance hrs/mo`<br>• `15-min` idle spin-down<br>• Ephemeral disk; restarts anytime<br>• Outbound SMTP ports `25/465/587` blocked | • Extracted JAR + `-XX:TieredStopAtLevel=1` + AppCDS (`/app/app.jsa`) + `UseSerialGC` → measured **`238.9 MiB` peak RSS (46.7%)**<br>• `healthCheckPath: /actuator/health/liveness` (0 DB queries)<br>• `EMAIL_PROVIDER=disabled` (no blocked SMTP, no custom domain needed)<br>• Frontend `ServerWakeBanner` informs visitors during 1–3 min cold wake (zero keep-alive pings)<br>• Bounded WebSocket exponential backoff (`2s → 30s`) |
| **Neon Free** | • `100 CU-hours/mo` per project<br>• `1 GB` storage, `5 GB/mo` egress<br>• Auto-suspend after `5 min` idle<br>• `6-hour` instant restore history | • Configure compute `0.25 CU min / 0.25 CU max` (up to **400 active hrs/mo**)<br>• HikariCP `max=3`, `min-idle=0`, `keepalive-time=0`, `idle-timeout=120s`, `connection-timeout=20s`<br>• Render health check uses `/actuator/health/liveness` so health probes do **not** wake Neon |
| **Cloudflare Pages Free** | • Unlimited static requests & bandwidth<br>• `500` builds/month<br>• `100,000` Pages Function requests/day (`10 ms` CPU; WebSocket upgrade = 1 request, messages inside socket = 0) | • `public/_routes.json` limits Pages Functions strictly to `/api/*` and `/ws` (0 invocations for static assets/HTML) |

---

## 4. Environment Variable Reference

### 4.1 Backend — Render Free (`SPRING_PROFILES_ACTIVE=render`)

| Variable | Required | Secret? | Value / Example | Notes |
| --- | :---: | :---: | --- | --- |
| `SPRING_PROFILES_ACTIVE` | **Yes** | No | `render` | Activates `application-render.properties`, `RenderConfigValidator`, `DemoDataSeeder`, and render-mode `ClientIpResolver`. |
| `JAVA_OPTS` | **Yes** | No | `-XX:MaxRAMPercentage=45.0 -XX:InitialRAMPercentage=15.0 -XX:MaxMetaspaceSize=160m -XX:ReservedCodeCacheSize=48m -Xss256k -XX:+UseSerialGC -XX:TieredStopAtLevel=1 -XX:SharedArchiveFile=/app/app.jsa` | Fits 512 MB RAM (~239 MiB peak) and uses AppCDS + C1 JIT for 0.1 CPU. |
| `DB_URL` | **Yes** | No | `jdbc:postgresql://<ep>-pooler.<region>.aws.neon.tech/kasihub?sslmode=require&prepareThreshold=0` | Must enforce TLS; `prepareThreshold=0` mandatory for Neon `-pooler`. |
| `FLYWAY_DB_URL` | **Yes** | No | `jdbc:postgresql://<ep>.<region>.aws.neon.tech/kasihub?sslmode=require` | Neon **direct (non-`-pooler`)** host for Flyway advisory locks & `V1`–`V7`. |
| `DB_USERNAME` | **Yes** | No | `<neon-role>` | Runtime DB username. |
| `DB_PASSWORD` | **Yes** | **Yes** | *(Render Secret)* | Runtime DB password. |
| `CORS_ALLOWED_ORIGINS` | **Yes** | No | `https://<project>.pages.dev` | Exact HTTPS origin, no trailing slash, no `*`. |
| `PROXY_SHARED_SECRET` | **Recommended** | **Yes** | *(32+ byte random hex)* | Must match Cloudflare Pages runtime secret `PROXY_SHARED_SECRET` for spoof-proof client IP forwarding. |
| `DEMO_MODE_ENABLED` | Optional | No | `true` | Render-only! Seeds 2 non-admin demo accounts + sample Soweto listings/chat. |
| `EMAIL_PROVIDER` | Optional | No | `disabled` | Cleanly disables outbound email (HTTP 503, zero codes logged/shown). *(If upgrading later with a custom domain with SPF/DKIM/DMARC, `brevo` or `resend` are also supported.)* |
| `DEMO_CUSTOMER_PASSWORD` / `DEMO_PROVIDER_PASSWORD` | Optional | **Yes** | *(override defaults if desired)* | Passwords for the 2 seeded non-admin demo accounts (`thabo.demo@kasihub.demo` / `naledi.demo@kasihub.demo`). |
| `ROUTING_API_KEY` | Optional | **Yes** | *(OpenRouteService key)* | Enables driving directions overlay. |

### 4.2 Frontend — Cloudflare Pages (`*.pages.dev`)

| Variable | Scope | Value | Notes |
| --- | --- | --- | --- |
| `NODE_VERSION` | Build Env | `22` | Matches `package.json` `engines`. |
| `VITE_API_BASE_URL` | Build Env (Public) | `/api` | Uses same-origin Pages Functions proxy (`/api/*` & `wss://<site>.pages.dev/ws`). |
| `BACKEND_ORIGIN` | **Pages Functions Runtime Env** | `https://<service>.onrender.com` | Server-side only; must start with `https://`. |
| `PROXY_SHARED_SECRET` | **Pages Functions Runtime Secret** | *(same 32+ byte random hex as Render)* | Authenticates `X-KasiHub-Client-IP` forwarded from Cloudflare's `CF-Connecting-IP`. |

---

## 5. Render-Only Demo Mode & Seeded Non-Admin Accounts

Strictly gated by `@Profile("render")` AND `DEMO_MODE_ENABLED=true` (never active in local dev, staging, or GCP `prod`):
- **First-time visitor demo credentials on the login page:** `GET /api/public/capabilities` (with `Cache-Control: no-store` in demo mode) returns `demoMode: true`, `registrationEnabled: false`, `emailEnabled: false`, and the two non-admin demo accounts' emails and demo passwords ONLY in demo mode. `AuthPage` displays both accounts and passwords visibly on the login page with one-tap auto-fill. Under `dev`/`staging`/`prod`, `demoAccounts` is always `[]` and zero passwords are ever returned.
- **Public registration & account-mutation protections:**
  - `POST /api/users/register` is disabled (`HTTP 403`) in demo mode, and the Register tab explains this cleanly and disables submission.
  - Password changes (`forgot-password`, `verify-reset-code`, `reset-password`) and account deletion (`DELETE /api/users/me`) on demo accounts return `HTTP 403`, and `ProfilePage` disables the Delete Account form for demo accounts. Email changes are already absent from `PATCH /api/users/me/profile` and blocked on `PUT /api/users/{id}`.
  - Outbound email (`EMAIL_PROVIDER=disabled` via `DisabledEmailServiceImpl`) never logs or displays verification codes and rolls back cleanly with zero persisted OTP rows.
- **Cross-visitor lockout prevention:** `ApiRateLimiter` keeps per-IP login rate limiting (`15 / 15 min` per visitor IP) active to prevent BCrypt DoS on `0.1 CPU`, while skipping global cross-visitor per-email lockout (`10 / 15 min`) ONLY for the two shared public demo accounts so failed logins from one visitor cannot lock other visitors out.
- **Two seeded non-admin demo accounts (`DemoDataSeeder`, restored on every restart without touching non-demo rows):**
  1. **Demo Customer (`Role.USER`):** `thabo.demo@kasihub.demo` (default demo password: `DemoCustomer#2026`, overridable via `DEMO_CUSTOMER_PASSWORD`)
  2. **Demo Service Provider (`Role.SERVICE_PROVIDER`):** `naledi.demo@kasihub.demo` (default demo password: `DemoProvider#2026`, overridable via `DEMO_PROVIDER_PASSWORD`)
  - On every restart, `DemoDataSeeder` restores both demo profiles, the 4 canonical active Soweto PostGIS listings (removing extra visitor-created demo listings that have no non-demo references), Thabo's 1 saved listing, and the clean 2-message Thabo↔Naledi sample conversation — **without touching any non-demo users, listings, saved listings, or conversations**. **No admin accounts are ever seeded.**

---

## 6. Spoof-Resistant Client IP & Post-Deployment Header Verification

Under `SPRING_PROFILES_ACTIVE=render`:
- `application-render.properties` uses `server.forward-headers-strategy=native` with `server.tomcat.remoteip.protocol-header=X-Forwarded-Proto` and `server.tomcat.remoteip.remote-ip-header=x-kasihub-disabled-xff` so spoofed `X-Forwarded-For` headers can never rewrite `request.getRemoteAddr()`.
- `cf-proxy/proxyCore.js` strips all client-supplied `X-Forwarded-For`, `Forwarded`, `True-Client-IP`, `X-Real-IP`, `CF-Connecting-IP`, `X-KasiHub-Client-IP`, and `X-KasiHub-Proxy-Secret` headers and injects `X-KasiHub-Proxy-Secret` + `X-KasiHub-Client-IP` (sourced strictly from Cloudflare's edge `CF-Connecting-IP`).
- `ClientIpResolver` (in `render` mode) resolves client IPs strictly in this order — **never reading leftmost or rightmost `X-Forwarded-For`**:
  1. Constant-time-verified `X-KasiHub-Proxy-Secret` → validated `X-KasiHub-Client-IP` (Cloudflare Pages proxy path).
  2. Render edge-overwritten `True-Client-IP` or `CF-Connecting-IP` (direct Render path).
  3. Raw `request.getRemoteAddr()` fallback.

**Render Header Assumptions to Verify After Deployment (Phase F):**
1. Confirm Render's edge overwrites `True-Client-IP` / `CF-Connecting-IP` on direct requests to `https://<service>.onrender.com` (send a test request with fake `True-Client-IP: 203.0.113.1` and fake `X-Forwarded-For: 203.0.113.2` and verify Render replaces `True-Client-IP` with your real public IP and that rotating `X-Forwarded-For` still triggers `429 Too Many Requests` after `15` login attempts).
2. Confirm requests through `https://<project>.pages.dev/api/*` deliver your real browser IP via `X-KasiHub-Client-IP` (with valid `X-KasiHub-Proxy-Secret`) rather than collapsing onto Cloudflare Worker egress IPs.
3. Confirm Render's `X-Forwarded-Proto: https` header reaches Tomcat so `Secure` cookies and HSTS behave identically on both paths.

---

## 7. Step-by-Step Setup (Phase F — Hold Until Explicitly Approved)

### 7.1 Neon Setup
1. Create Neon Free project (`kasihub-pilot`, **PostgreSQL 18**, **AWS `eu-central-1` Frankfurt**, compute **0.25 CU min / 0.25 CU max**, **5-min auto-suspend**).
2. Create fresh database `kasihub` and run in Neon SQL Editor:
   ```sql
   CREATE EXTENSION IF NOT EXISTS postgis;
   SELECT version(), PostGIS_Version();
   ```
3. Copy both the **pooled (`-pooler`)** URL (`DB_URL`, appending `?sslmode=require&prepareThreshold=0`) and **direct** URL (`FLYWAY_DB_URL`, appending `?sslmode=require`).

### 7.2 Render Setup
1. Connect `SceloKevinNyandeni/Kasi-hub` via `render.yaml` Blueprint (or Docker Web Service: Plan **Free**, Region **Frankfurt**, Health Check Path **`/actuator/health/liveness`**, Auto-Deploy **Off**).
2. Populate secrets/vars from Section 4.1 (`DB_URL`, `FLYWAY_DB_URL`, `DB_USERNAME`, `DB_PASSWORD`, `CORS_ALLOWED_ORIGINS`, `PROXY_SHARED_SECRET`).
3. Deploy and verify Flyway `beforeMigrate.sql` + `V1`–`V7`, Hibernate `validate`, `DemoDataSeeder`, `/actuator/health/liveness` (`200 UP`), and post-deploy `/actuator/health/readiness` (`200 UP`) via:
   ```bash
   API_BASE_URL="https://<service>.onrender.com" MAX_LATENCY_MS=15000 ./ops/scripts/uptime-probe.sh
   ```

### 7.3 Cloudflare Pages Setup
1. Connect `SceloKevinNyandeni/kasi-hub-frontend`: Build command `npm run build`, output directory `dist`, Build env `NODE_VERSION=22` and `VITE_API_BASE_URL=/api`.
2. Add Pages Functions runtime env vars: `BACKEND_ORIGIN=https://<service>.onrender.com` and secret `PROXY_SHARED_SECRET` (matching Render).
3. Update Render `CORS_ALLOWED_ORIGINS=https://<project>.pages.dev` and test auth, CSRF, Explore spatial map, Saved listings, Messaging (`/ws`), Password Recovery demo notice, and cold-start `ServerWakeBanner` across Chrome, Safari/iOS, Safari/macOS, and Firefox.

---

## 8. State Lost on Render Sleep / Restart

- **Lost (JVM in-memory):** Regular-user `JSESSIONID` sessions, active `/ws` STOMP connections/subscriptions, `ApiRateLimiter` & `PasswordResetRateLimiter` sliding-window buckets, `categorySummaries` cache, Nominatim geocoding caches, `@Scheduled` timer.
- **Preserved (Neon PostgreSQL):** Users (including seeded demo accounts), listings, saved listings, conversations, messages, receipts, admin sessions (`admin_sessions`), password reset records (`password_reset_requests`), and stateless browser `XSRF-TOKEN` cookies.

---

## 9. Portable Backup, Rollback & Future GCP Migration Path

- **Backups:** Run `PGSSLMODE=require PGPASSWORD=... DB_HOST=<neon-direct-host> DB_NAME=kasihub DB_USERNAME=<role> ./ops/scripts/backup-postgres.sh` periodically (Neon Free retains only 6h history). Validate with `DRY_RUN=true ./ops/scripts/restore-postgres.sh <dump>`.
- **Rollbacks:** Use Render Dashboard → Deploys → Rollback and Cloudflare Pages → Deployments → Rollback.
- **Future GCP Migration:** All Google Cloud artifacts (`application-prod.properties`, `.github/workflows/cd-release.yml`, `docs/PRODUCTION_DEPLOYMENT.md`, Cloud SQL Socket Factory, `Dockerfile` default `JAVA_OPTS="-XX:MaxRAMPercentage=75.0"`) remain untouched. Switching back to GCP requires only restoring a Neon PG 18 dump to Cloud SQL PG 18 and activating `SPRING_PROFILES_ACTIVE=prod` *(note: address `X-Forwarded-For` spoofing under `server.forward-headers-strategy=framework` in `application-prod.properties` before launching public production traffic on Cloud Run)*.
