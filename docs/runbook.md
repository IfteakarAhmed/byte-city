# Golden Hour — Production Runbook

All VM commands assume you are in the project directory on the VM (default: `~/golden-hour`) using `docker-compose.prod.yml`.

## Environment (`.env` on the VM)

Required variables:

```env
DOMAIN=34-1-2-3.sslip.io
APP_CITY_URL=http://test-runner:12027
CITY_KEY=<city-or-evaluator-key>
POSTGRES_PASSWORD=<strong-password>
GEMINI_API_KEY=<gemini-key>
```

Optional LLM variables (passed through if set): `GEMINI_MODEL`, `GEMINI_FALLBACK_MODEL`, `GEMINI_PDF_MODEL`, `BACKUP_LLM_API_KEY`, `BACKUP_LLM_MODEL`, `LLM_THINKING_MESSAGE`, `LLM_THINKING_PDF`.

Never commit `.env` or print secret values in logs.

---

## Deploy

From your laptop (repo root):

```bash
# First deploy (copies .env once, mode 0600 on the VM)
./scripts/deploy.sh --with-env <ssh-host>

# Code-only deploy (leaves .env on the VM untouched)
./scripts/deploy.sh <ssh-host>

# Deploy with the optional Test Runner enabled (127.0.0.1:12027 on the VM)
./scripts/deploy.sh --with-test <ssh-host>
```

Verify the deployment:

```bash
curl -fsS "https://<DOMAIN>/health"
```

To open the VM's Test Runner dashboard safely from your laptop (never exposed publicly):

```bash
ssh -L 12028:localhost:12027 <ssh-host>
# Open http://localhost:12028
```

When starting a run from the VM's Test Runner, set the team webhook URL to `https://<DOMAIN>/events` (or `http://app:8080/events` on the internal Docker network).

---

## Logs

On the VM:

```bash
# Container status
docker compose -f docker-compose.prod.yml ps

# App logs
docker compose -f docker-compose.prod.yml logs -f --tail=200 app

# Caddy (HTTPS / TLS certificates)
docker compose -f docker-compose.prod.yml logs -f --tail=200 caddy

# Postgres
docker compose -f docker-compose.prod.yml logs -f --tail=200 db
```

---

## Stop and Start

### App only (live kill/restart demo — leaves Postgres and Caddy running)

```bash
# Graceful stop
docker compose -f docker-compose.prod.yml stop app

# Or simulate a hard crash
docker compose -f docker-compose.prod.yml kill app

# Start again (catches up from saved state)
docker compose -f docker-compose.prod.yml start app
```

### Whole stack

```bash
# Stop all containers (keeps pgdata and Caddy TLS certs)
docker compose -f docker-compose.prod.yml --profile test down

# Start without the Test Runner
docker compose -f docker-compose.prod.yml up -d

# Start with the Test Runner
docker compose -f docker-compose.prod.yml --profile test up -d
```

---

## Switch to the Evaluator

1. Stop and remove the optional Test Runner if it is running:

```bash
docker compose -f docker-compose.prod.yml --profile test stop test-runner
docker compose -f docker-compose.prod.yml --profile test rm -f test-runner
```

2. Update `.env` on the VM with the Evaluator's URL and key:

```env
APP_CITY_URL=<evaluator-base-url>
CITY_KEY=<evaluator-bearer-key>
```

3. Clear test data (see below).
4. Recreate `app` so it loads the new `.env` values:

```bash
docker compose -f docker-compose.prod.yml up -d --force-recreate app
```

5. Check `curl -fsS "https://<DOMAIN>/health"`, then register `https://<DOMAIN>/events` (use `https://`, because `http://` redirects).

---

## Clear Test Data

### Option A: Clear run data only (keeps `users`, `notices`, `llm_cache`, `llm_quota`)

```bash
docker compose -f docker-compose.prod.yml stop app
docker compose -f docker-compose.prod.yml exec -T db \
  psql -U goldenhour -d goldenhour -v ON_ERROR_STOP=1 -c "
    TRUNCATE TABLE
      runs, inbox_events, banks, cases, case_messages, case_accounts,
      case_steps, decisions, actions, freezes, timers, run_rules,
      files_read, corrections, llm_calls, counters, case_thefts,
      replies, readings
    RESTART IDENTITY CASCADE;
  "
docker compose -f docker-compose.prod.yml start app
```

### Option B: Full database reset (keeps Caddy TLS certificates)

```bash
docker compose -f docker-compose.prod.yml stop app
docker compose -f docker-compose.prod.yml exec -T db \
  psql -U goldenhour -d goldenhour -v ON_ERROR_STOP=1 -c "
    DROP SCHEMA public CASCADE;
    CREATE SCHEMA public;
  "
docker compose -f docker-compose.prod.yml start app
```

Flyway recreates all tables automatically when `app` starts. Avoid `docker compose down -v`, which also deletes the `caddy_data` volume and forces Caddy to re-request TLS certificates.
