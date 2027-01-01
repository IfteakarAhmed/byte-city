# Golden Hour

Golden Hour is one backend and web portal for five Byte City banks (`BCB`, `DOEL`, `NEON`, `OHB`, `SKY`). It reads customer messages and PDF attachments in Bangla, Banglish, or English, follows stolen money across banks last-in-first-out, and places, confirms, or lifts freezes under each bank's active rule. Every decision is made by deterministic code from facts saved in PostgreSQL, so the service can restart mid-run without freezing anything twice and show its full reasoning in the portal.

Architecture diagrams: [docs/architecture.md](docs/architecture.md). Portal API contract: [docs/portal-api.md](docs/portal-api.md). Full deployment guide: [docs/runbook.md](docs/runbook.md).

---

## How to run locally

1. Copy `.env.example` to `.env` and fill in `CITY_KEY`, `CITY_URL` / `APP_CITY_URL`, `POSTGRES_PASSWORD`, any LLM keys/models, and the `PORTAL_*` sign-in variables (never commit `.env`).
2. Start PostgreSQL 17 and the backend:
   ```bash
   docker compose up -d --build
   ```
   The backend listens on `http://localhost:8080` (`GET /health`, `POST /events`, `/api/**`) and PostgreSQL on `127.0.0.1:5433`.
3. For local UI development with Vite hot reload (proxies `/api` to `http://localhost:8080`):
   ```bash
   cd frontend && npm ci && npm run dev
   ```
   To run the root single-container production image (React UI built into Spring Boot static assets on port `8080`):
   ```bash
   docker build -t golden-hour .
   ```
4. Start a practice run against a local Test Runner:
   ```bash
   ./scripts/run-problem.sh <problem> [seconds_per_minute]
   ```
5. Run backend tests:
   ```bash
   mvn -f backend/pom.xml test
   ```
   (`ReliabilityTest` and `UnderstandingTest` connect to `localhost:5433`; `PortalApiTest` and `RuleChangeTest` default to port `5444` via `-Dportal.test.db.port=...`.)

---

## Deploy, stop, and restart (Railway)

Railway builds the root `Dockerfile` from `main` (multi-stage build: Vite compiles `frontend/` into Spring Boot `static/`, and `JAVA_TOOL_OPTIONS` caps JVM memory for Railway's 512 MB limit).

### Deploy

1. In the Railway dashboard, add a **PostgreSQL** service and a **GitHub Repo** service pointing to `main`.
2. On the app service **Variables** tab, configure:
   - Runtime & DB: `PORT=8080`, `SERVER_PORT=${{PORT}}`, `DB_URL`, `DB_USER`, `DB_PASSWORD` (referencing the Railway Postgres service), `SERVER_TOMCAT_THREADS_MAX=32`.
   - City API: `CITY_URL`, `CITY_KEY`.
   - LLM chain: `GEMINI_API_KEY`, `GEMINI_MODEL`, optional `GEMINI_FALLBACK_MODEL`, `GEMINI_PDF_MODEL`, `BACKUP_LLM_API_KEY`, `BACKUP_LLM_MODEL`.
   - Portal seed users: `PORTAL_ADMIN_EMAIL`, `PORTAL_ADMIN_PASSWORD`, `PORTAL_BCB_EMAIL`, `PORTAL_BCB_PASSWORD`, `PORTAL_NEON_EMAIL`, `PORTAL_NEON_PASSWORD` (optional `*_NAME`).
3. On the app service **Settings** tab:
   - Set **Healthcheck Path** to `/health` (timeout `120` s).
   - Set **Restart Policy** to `On Failure` (or `Always`).
   - Under **Networking → Public Networking**, generate a public domain targeting port `8080`.
4. Check `https://<your-app-domain>/health` returns `200`, then register `https://<your-app-domain>/events` (always `https://`) as the Event API URL.
5. Before code freeze, disable **Auto-Deploy** under **Settings → Source** so pushes do not restart the running service.

### Stop and restart on Railway

- **Restart in place:** open the app service → **Deployments** → open the three-dot menu (`⋯`) on the active deployment → click **Restart**.
- **Stop and start separately:** open the three-dot menu (`⋯`) on the active deployment → click **Remove** (stops the container while keeping the PostgreSQL service and its data intact) → click **Redeploy** on the latest deployment to bring the app back up.
- **View logs:** app service → **Deployments** → active deployment → **View Logs** (or **Observability → Logs**).
- On startup, the engine marks any in-flight `SENT` actions without an `action_id` as `UNKNOWN`, increments the `restarts` counter, catches up missed events via `GET /inbox`, recovers uncertain actions before resending with the same `Idempotency-Key`, and re-evaluates all open cases.

*(A Docker Compose + Caddy VM fallback is also documented in [docs/runbook.md](docs/runbook.md): `docker compose -f docker-compose.prod.yml stop app` and `start app`.)*

---

## Main design choices

| Choice we made | Option we rejected | Why |
|---|---|---|
| **LLM reads, code decides** (`understand/` extracts claims; pure `trace/`, `decide/`, `rules/` decide) | LLM tool-calling agent | Faster, cheaper, repeatable and explainable. It also limits what an order hidden in a message or a file can do: the model can only fill in a fixed JSON form, and no model is called in `trace`, `decide` or `rules`. A freeze still needs a transfer in the bank records, the score of the holder and a rule in force; a release still needs the identity check and matching records. Hidden orders can still cause a wrong reading, see Known limits. |
| **Medium accounts: freeze on a sign in the holder's own records, otherwise watch** (`Outcome.mayHold`, used for the first freeze and every renewal) | Always wait until money leaves, or freeze every Medium account | A freeze takes about 6 city minutes, so waiting loses against a holder who takes everything out at once, and City Notice 2 part 3 says a freeze can be undone. Freezing every Medium account would hit honest sellers, so we need a confirmed owner, a story that fits a trick, nothing that speaks for the holder, and at least one sign in its own records. Details: [PLAN.md](PLAN.md) section 5. |
| **A second model before we turn a caller away** (`MessageReading.stopsUs`) | Trust one reading, or read everything twice | Readings vary. When the first reading would stop us from acting and the fallback model disagrees, we ask the caller. A clear theft is read once. |
| **Re-evaluate from saved facts** (`CaseWork.evaluate` reads Postgres on every event, timer, and restart; no case state in memory) | In-memory per-case state machine | A crash or restart is just another evaluation pass; duplicate events change nothing. |
| **PostgreSQL for storage, queue, and locks** (`inbox_events` with `SKIP LOCKED`, `pg_advisory_lock` per case, DB-backed sessions) | Kafka, Redis, or a vector database | One stateful dependency to operate, simple transactions, and fits inside a 512 MB Railway container. |
| **LIFO money stack tracing + point scoring** (`Tracer`, `Scorer`, `decision.yml`) | Freezing whole balances, FIFO tracing, or an ML classifier | Freezing whole balances locks innocent funds and breaks bank rules; thieves move new money out first (LIFO); fixed rules and points are auditable without labelled training data. |
| **Save-before-send with unique `intent_key` and reused `Idempotency-Key`** (`ActionLog`, `Sender`, `Recovery`) | Sending bank requests directly from `/events` | `/events` returns `200` well under 5 seconds; `503` retries safely and `504`/crashes check the city before resending so nothing is frozen twice. A request that the bank has but did not answer is looked up again every city minute. |
| **Static rule library + validated `RULE_CHANGE` reader** (`library/` + `RuleCardReader`) | Unchecked LLM rule summaries or vector RAG | Code verifies issuer authority (`BCB`, `DOEL`, `NEON`, `OHB`, `SKY`, `CITY`), verbatim quotes, and every number (including Bangla digits) before saving `run_rules.card`. |

---

## Where the LLM is used — and where it is not

### Used (through `LlmClient` with strict JSON schemas and `llm_cache`)

| Purpose (`llm_calls.purpose`) | Component | What it does | Fallback if no model answers |
|---|---|---|---|
| `READ_MESSAGE` | `MessageReader` | Extracts intent, language, payment claims, the name of the person a relative writes about, and relevant document IDs from Bangla, Banglish, or English messages | `KeywordReader` (regex + `transfer_ref`) |
| `SECOND_READING` | `MessageReader` | One call to the fallback model, only when the first reading would stop us from acting (mistaken transfer, dispute, spam, unclear, or a question that names money) | The first reading stands |
| `READ_PDF` | `DocumentReader` | Extracts document type, transaction IDs, amounts, accounts, and prompt-injection flag once per attachment | File marked unread; recorded as a doubt |
| `READ_SOURCE`, `READ_ACTIVITY` | `AnswerReader` | Parses caller answers to `SOURCE_OF_MONEY` and `RECENT_ACTIVITY` during release checks | Regex extraction of account IDs and amounts |
| `READ_RULE` | `RuleCardReader` | Extracts `FREEZE`/`CONFIRM`/`RELEASE` cards from a `RULE_CHANGE` text or PDF document; code validates issuer, verbatim quote, and numbers before saving | Keeps previous rule limits under the new ID + `"Nobody has read ... yet"` doubt |
| `ANSWER_QUESTION` | `Answerer` | Writes a short (≤ 4 sentences) reply to general banking questions using only selected documents and live `notices` | Generic unable-to-answer reply in the caller's language |

Every call is cached by content hash in `llm_cache` (reused across runs) and logged with model, tokens, and USD cost in `llm_calls`.

### Not used

- **Event intake, deduplication, run tracking, and inbox catch-up** (`intake/`, `engine/`).
- **Money tracing** (`trace/` — pure LIFO stack function).
- **Rule precedence and selection** (`rules/` — pure function).
- **Gates, holder fraud scoring, freeze/confirm/renew/release decisions, and closing** (`decide/`, `casework/FreezeCare`, `casework/Closer`).
- **Standard caller progress/closing replies and bank reports** (`explain/CallerWords`, `explain/Words`, `casework/Report`).
- **Portal authentication, session/bank isolation, masking, and linked cases** (`portal/`).

---

## Cost per case

Every model call is priced in `LlmStore` from actual input/output token counts using the paid-rate table in `backend/src/main/resources/application.yml` (so costs are still measured when running on a free tier):

| Model | Input (USD / 1M tokens) | Output (USD / 1M tokens) |
|---|---:|---:|
| `gemini-3.5-flash-lite` | 0.30 | 2.50 |
| `gemini-3.1-flash-lite` | 0.25 | 1.50 |
| `gemini-helium` | 1.50 | 7.50 |
| `claude-haiku-5-5` | 0.10 | 0.50 |

- A standard theft case with no PDF makes **1 to 2 LLM calls** (`READ_MESSAGE` for the message and for the answer to "how did it happen?"); a first reading that would turn the caller away adds **1 `SECOND_READING` call**; an attached PDF adds **1 cached `READ_PDF` call**; a release check adds up to **1–2 `AnswerReader` calls**; a `RULE_CHANGE` adds **1 `READ_RULE` call** per new document (shared across all cases). Repeated identical prompts hit `llm_cache` at 0 USD.
- No practice-run database figures are committed in this repository. Live measured totals (`total`, `calls`, `perCase`, `byPurpose`, and per-case cost) are computed directly from `llm_calls` and shown in the portal under **Admin → Cost** (`GET /api/admin/costs`) and in each case sidebar (`llm.cost`, `llm.calls`).

---

## Optional tasks

Only optional tasks implemented and working in the codebase are listed below.

### 1. Private logs
- Application code logs IDs only (never customer message text, phone numbers, one-time codes, or keys).
- `MaskingConverter` (configured in `backend/src/main/resources/logback-spring.xml`) runs on every log line and masks `Bearer` headers, `token`/`key`/`password`/`code`/`otp`/`pin` fields, Bangladeshi phone numbers (including `+88`, masked forms like `01XXX-110234`, and Bangla digits `০১...`), bare 6-digit codes, and the `CITY_KEY` value.
- **How to check:** Open Railway → app service → **Deployments** → active deployment → **View Logs** (or `docker compose logs app`). Search the logs for any caller phone number, one-time code, or message text from a run; none appear (any accidental match is replaced with `***phone***` or `***`).

### 2. Money map
- `CaseQueries.buildMap` builds the directed theft graph (`VICTIM`, `SUSPECT`, `BYSTANDER`, `CASH` nodes with `received`, `held`, `frozen`, and fraud score `level`, plus edges with `amount`, city time, and transfer `ref`), rendered by `MoneyMap.tsx`.
- For bank users, accounts belonging to other banks mask `owner` to `null` and show only the last four characters (`NB-…4471`).
- **How to check:** Sign in to the portal as an approved bank officer (or admin) → go to **Cases** (`/cases`) → open any theft case (`/cases/{id}`) → inspect the **Money map** panel above the timeline. Confirm nodes, transfer edges, and frozen vs. held amounts match the trail, and (when signed in as a bank officer) confirm other banks' account owners are hidden while your own bank's owner name is shown.

### 3. Linked cases
- `CaseQueries.linkedCases` lists other cases in the same run that share a `SUSPECT` account. Accounts with `account_type` `BUSINESS` (shops) or `AGENT` never link, and cases from different runs never link.
- **How to check:** Sign in to the portal → pick a run where two victims sent money to the same personal suspect account → open either case (`/cases/{id}`) → check **Linked cases** in the right sidebar. It shows the other case ID with `"Same receiving account ..."` and links directly to it. Open a case involving a shop (`BUSINESS`) or agent (`AGENT`) and confirm it does not link to other cases.

---

## Known limits

- **A Medium freeze can hit an honest person:** someone who sells a thing far above their usual month to a stranger, and is then accused by a lying buyer, can be frozen until the facts clear them. Only the disputed amount is held, and we release it at once when the holder scores Low or the report is rejected. Steady shops and real agents are left out of this rule.
- **A Medium holder without a sign is still only watched:** for example when a theft is split over several accounts and each part is less than 3 times that account's best earlier month. If such a holder takes everything out in one step, the freeze comes too late.
- **Hidden orders can still mislead a reading:** text in a message or a file cannot call an action, change a rule or skip a check, but it can make the model read a message wrongly, or colour the wording of an answer to a general question. An order we notice is written down as a doubt and not followed.
- **Names are compared by sound:** a relative's report joins an open case only when at least two words of the name fit exactly one holder. Otherwise it gets its own case.
- **LIFO under later clean inflows:** if clean money arrives after stolen money and then leaves, LIFO spends the newer clean layer first, which can under-count stolen money that moved on. We freeze only the traced stolen amount still held and record doubts.
- **Unconnected banks:** return no live balance, owner name, or `customer_id`; `Tracer` puts an endless clean layer beneath them and caps freezes at the traced stolen amount minus our own active freezes.
- **PDF-only `RULE_CHANGE` documents:** when a new rule document has `body: null` and only a PDF attachment, the backend fetches the PDF through the city API and sends it to the model, but without a PDF text parser it cannot verify verbatim quotes or numbers against compressed PDF text (unlike text rule documents, where both are strictly checked).
- **Officer corrections are audit-only:** `POST /api/cases/{id}/correction` saves a bank officer's note on a step and displays it on the case page, but `Scorer` does not yet adjust future cases' scores based on saved corrections.
- **Same-minute transfers:** city transfer timestamps have whole-minute precision; `Timeline` reverses the bank's newest-first list and stable-sorts by minute, assuming the bank returns same-minute entries in reverse chronological order.
- **Model outage fallback:** if all configured LLM providers fail or hit daily/minute limits, `KeywordReader` and regex readers keep theft and release cases progressing, but general banking questions receive a fallback message and unread rule changes keep previous limits with an unread-rule doubt.
