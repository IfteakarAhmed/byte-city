# Golden Hour — Production Runbook

## 1. Railway Deployment (Primary — 0.5 GB RAM / 2 vCPU per service)

Railway automatically detects the root `Dockerfile` on `main`. Because Railway deprecated Config as Code (`railway.toml` / `railway.json`) and ignores those files on new services as of January 1, 2027, service settings (region, healthcheck, restart policy, auto-deploy) are configured in the Railway dashboard.

### Memory budget (512 MB container limit)

`Dockerfile` sets `JAVA_TOOL_OPTIONS`:

```text
-Xms64m -Xmx224m -XX:MaxMetaspaceSize=112m -Xss256k -XX:ReservedCodeCacheSize=48m -XX:MaxDirectMemorySize=32m -XX:+UseSerialGC -XX:+ExitOnOutOfMemoryError
```

Combined with `SERVER_TOMCAT_THREADS_MAX=32`, the app ran at about 220 MB RSS under a hard 512 MB limit (no swap). That was measured with a database pool of 10. The pool is now the 40 from `application.yml`: every running case holds one connection for its lock while its work uses others, so a small pool can block the workers. Do not override it, and watch the memory graph after the first deploy.

### Exact dashboard setup

1. **Create project + Postgres**
   - In Railway dashboard, click **+ New** → **Database** → **Add PostgreSQL**.
   - Click the **Postgres** service → **Settings** → **Scale / Deploy → Regions** → choose **Southeast Asia (Singapore)** if offered, then click **Deploy / Apply**.
2. **Add the app service from GitHub**
   - On the project canvas, click **+ Create** (or **+ New**) → **GitHub Repo** → select `IfteakarAhmed/byte-city` (branch: `main`).
   - Railway auto-detects the root `Dockerfile`.
3. **Configure Variables on the app service**
   - Click the app service → **Variables** tab → add every variable in the table below → click **Deploy / Save**.
4. **Configure Region, Healthcheck, Restart Policy, and Public Domain**
   - Click the app service → **Settings** tab:
     - **Scale / Regions**: select **Southeast Asia (Singapore)** if offered.
     - **Deploy → Healthcheck Path**: `/health` (timeout: `120` seconds).
     - **Deploy → Restart Policy**: `On Failure` (or `Always`).
     - **Networking → Public Networking**: click **Generate Domain**, and set Target Port to `8080`.
5. **Verify**
   - Wait for the deployment to turn green, then check:
     ```bash
     curl -fsS "https://<your-app>.up.railway.app/health"
     ```
   - Register `https://<your-app>.up.railway.app/events` as the Event API URL (always `https://`).

### Railway app service variables

| Variable | Value | Where it comes from |
|---|---|---|
| `PORT` | `8080` | Fixed so Railway proxy and healthcheck probe port `8080` |
| `SERVER_PORT` | `${{PORT}}` | Spring Boot port override (matches Railway `PORT`) |
| `DB_URL` | `jdbc:postgresql://${{Postgres.PGHOST}}:${{Postgres.PGPORT}}/${{Postgres.PGDATABASE}}` | Railway Postgres private network reference variables |
| `DB_USER` | `${{Postgres.PGUSER}}` | Railway Postgres reference variable |
| `DB_PASSWORD` | `${{Postgres.PGPASSWORD}}` | Railway Postgres reference variable |
| `SERVER_TOMCAT_THREADS_MAX` | `32` | Caps Tomcat worker threads (and thread stacks) on 2 vCPU / 0.5 GB |
| `CITY_URL` | `<evaluator-or-city-base-url>` | Evaluator base URL from organizers (no trailing slash) |
| `CITY_KEY` | `<city-bearer-key>` | Evaluator bearer key from organizers |
| `GEMINI_API_KEY` | `<gemini-api-key>` | Google AI Studio key |
| `GEMINI_MODEL` | `<primary-model>` | Same value as local `.env` (e.g. `gemini-3.1-flash-lite` or `gemini-helium`; blank skips) |
| `GEMINI_FALLBACK_MODEL` | `<fallback-model>` | Same value as local `.env` (optional) |
| `GEMINI_PDF_MODEL` | `<pdf-model>` | Same value as local `.env` (optional) |
| `BACKUP_LLM_API_KEY` | `<anthropic-api-key>` | Backup LLM key (optional; omit if unused) |
| `BACKUP_LLM_MODEL` | `<backup-model>` | Backup model name, e.g. `claude-haiku-5-5` (optional) |
| `LLM_THINKING_MESSAGE` | `low` | Optional (default `low`) |
| `LLM_THINKING_PDF` | `medium` | Optional (default `medium`) |
| `PORTAL_ADMIN_EMAIL`, `PORTAL_ADMIN_PASSWORD` | `<choose>` | Admin sign-in. Without these nobody can sign in as admin |
| `PORTAL_BCB_EMAIL`, `PORTAL_BCB_PASSWORD` | `<choose>` | Byte City Bank officer sign-in |
| `PORTAL_NEON_EMAIL`, `PORTAL_NEON_PASSWORD` | `<choose>` | Neon Bank officer sign-in |
| `PORTAL_ADMIN_NAME`, `PORTAL_BCB_NAME`, `PORTAL_NEON_NAME` | `<display name>` | Optional |

(`LIBRARY_DIR=/library` and `JAVA_TOOL_OPTIONS` are already baked into `Dockerfile`.)

### Logs, Stop, Start, and Restart on Railway

- **Logs**: click the app service → **Deployments** → active deployment → **View Logs** (or **Observability → Logs**).
- **Restart (judge demo)**: click the app service → **Deployments** → three-dot menu (`⋯`) on the active deployment → **Restart** (or **Remove / Stop** then **Redeploy**).

### Switch to the Evaluator on Railway

1. Click the app service → **Variables** → update `CITY_URL` and `CITY_KEY` to the Evaluator's URL and key.
2. Clear test data in Railway Postgres (see below).
3. Click **Apply Changes / Deploy** so the app restarts with the Evaluator credentials.
4. Verify `https://<your-app>.up.railway.app/health` and submit `https://<your-app>.up.railway.app/events`.

### Clear test data on Railway Postgres

1. Open the **Postgres** service → **Database → Data / Query** (or connect via `railway connect postgres` from the Railway CLI).
2. Stop/pause the app or run right before redeploying:
   - **Keep `users`, `notices`, `llm_cache`, `llm_quota` (clear run data only):**
     ```sql
     TRUNCATE TABLE
       runs, inbox_events, banks, cases, case_messages, case_accounts,
       case_steps, decisions, actions, freezes, timers, run_rules,
       files_read, corrections, llm_calls, counters, case_thefts,
       replies, readings
     RESTART IDENTITY CASCADE;
     ```
   - **Full database reset (Flyway recreates tables on next app start):**
     ```sql
     DROP SCHEMA public CASCADE;
     CREATE SCHEMA public;
     ```
3. Restart/redeploy the app service so Flyway and startup catch-up run cleanly.

### Turn off Auto-Deploy at code freeze

1. Open your Railway project and click the **app** service.
2. Open the **Settings** tab → **Source** (GitHub Integration / Deployment Triggers).
3. Click **Disable** (toggle off) for **Auto-Deploy** on `main` (alternatively, disconnect the branch trigger if your UI shows **Disconnect** — disabling auto-deploy keeps the repo linked).
4. After code freeze, pushes to `main` will no longer trigger builds or restarts. If you ever need a manual deploy before the deadline, press `Cmd+K` (`Ctrl+K`) → **Deploy Latest Commit**.

---

## 2. VM / Docker Compose Deployment (Fallback)

All VM commands assume you are in `~/golden-hour` on the VM using `docker-compose.prod.yml`.

### `.env` on the VM

```env
DOMAIN=34-1-2-3.sslip.io
APP_CITY_URL=http://test-runner:12027
CITY_KEY=<city-or-evaluator-key>
POSTGRES_PASSWORD=<strong-password>
GEMINI_API_KEY=<gemini-key>
```

Optional LLM variables: `GEMINI_MODEL`, `GEMINI_FALLBACK_MODEL`, `GEMINI_PDF_MODEL`, `BACKUP_LLM_API_KEY`, `BACKUP_LLM_MODEL`, `LLM_THINKING_MESSAGE`, `LLM_THINKING_PDF`.

### Deploy, Logs, Stop/Start

```bash
# First deploy (copies .env once, mode 0600 on the VM)
./scripts/deploy.sh --with-env <ssh-host>

# Code-only deploy (leaves .env on the VM untouched)
./scripts/deploy.sh <ssh-host>

# Optional Test Runner on 127.0.0.1:12027 (tunnel with: ssh -L 12028:localhost:12027 <ssh-host>)
./scripts/deploy.sh --with-test <ssh-host>

# Logs / status on the VM
docker compose -f docker-compose.prod.yml ps
docker compose -f docker-compose.prod.yml logs -f --tail=200 app
docker compose -f docker-compose.prod.yml logs -f --tail=200 caddy

# Stop / kill / start app only (leaves Postgres and Caddy up)
docker compose -f docker-compose.prod.yml stop app
docker compose -f docker-compose.prod.yml kill app
docker compose -f docker-compose.prod.yml start app
```

### Switch to Evaluator & Clear Test Data on VM

```bash
docker compose -f docker-compose.prod.yml --profile test stop test-runner
docker compose -f docker-compose.prod.yml --profile test rm -f test-runner
# Update APP_CITY_URL and CITY_KEY in .env on the VM, then clear DB:
docker compose -f docker-compose.prod.yml stop app
docker compose -f docker-compose.prod.yml exec -T db \
  psql -U goldenhour -d goldenhour -v ON_ERROR_STOP=1 -c "
    DROP SCHEMA public CASCADE;
    CREATE SCHEMA public;
  "
docker compose -f docker-compose.prod.yml up -d --force-recreate app
```

Avoid `docker compose down -v`, which also removes `caddy_data` and forces Caddy to re-request TLS certificates.
