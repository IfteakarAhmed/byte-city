# Golden Hour

**Follow stolen money across five banks, and freeze only what was stolen.**

Golden Hour is one backend and web portal for the Byte City banks `BCB`, `DOEL`, `NEON`, `OHB` and `SKY`.

| Live app | Event API | Health |
|---|---|---|
| [byte-city-production.up.railway.app](https://byte-city-production.up.railway.app) | `POST /events` (Bearer key) | [`/health`](https://byte-city-production.up.railway.app/health) |

**Stack:** Java 21 · Spring Boot 3.5 · PostgreSQL 17 · React + TypeScript · Docker · Railway

**Contents:** [The problem](#the-problem) · [How it works](#how-it-works) · [Architecture](#architecture) · [Design choices](#main-design-choices) · [AI usage and cost](#where-the-llm-is-used) · [Security](#security) · [Optional tasks](#optional-tasks) · [Known limits](#known-limits) · [Run](#run-locally) · [Deploy](#deploy-stop-and-restart-railway)

---

## The problem

When someone is scammed, the money jumps between accounts and banks within minutes and then leaves as cash. A bank that only sees its own side is too slow, and freezing whole accounts hurts innocent people.

Golden Hour reads the customer's message in Bangla, Banglish or English, follows the money, decides under each bank's current rule, and tells the customer what happened.

## How it works

```mermaid
flowchart LR
    A["Message or PDF"] --> B["Read<br/>(AI)"]
    B --> C["Trace the money<br/>(code)"]
    C --> D["Score each holder<br/>(code)"]
    D --> E["Freeze, watch or release<br/>(code + bank rule)"]
    E --> F["Reply and report"]
```

- **AI reads, code decides.** The model turns text into fixed fields. It cannot freeze or release anything.
- **Only the stolen amount.** Money is traced last-in-first-out.
- **Every freeze has a reason.** It carries the rule document and the evidence behind it.
- **Safe to retry.** Requests are saved before they are sent and reuse an `Idempotency-Key`.
- **No case state in memory.** A restart re-evaluates every open case from PostgreSQL.

---

## Architecture

### System overview

```mermaid
flowchart LR
    City["Byte City API"]
    UI["Bank and Admin Portal<br/>(React)"]
    LLM["LLM providers<br/>(Gemini chain + optional Claude)"]
    DB[("PostgreSQL 17<br/>state, queue, locks, cache")]

    subgraph App["Spring Boot backend (one service)"]
        Intake["Intake<br/>key check, dedupe"]
        Engine["Engine<br/>workers, timers, catch-up"]
        Cases["Casework<br/>triage, theft, release"]
        Core["Pure core<br/>trace, decide, rules"]
        AI["understand<br/>message, PDF, rule readers"]
        Out["Sender and Recovery"]
        Portal["Portal API<br/>auth, cases, freezes"]
    end

    City -- "POST /events" --> Intake
    Intake --> DB
    DB --> Engine
    Engine --> Cases
    Cases --> Core
    Cases --> AI
    AI -- "strict JSON" --> LLM
    Cases --> Out
    Out -- "save before send" --> DB
    Out -- "REST + Idempotency-Key" --> City
    UI -- "cookie session" --> Portal
    Portal -- "scoped and masked queries" --> DB
```

### One case, from message to close

```mermaid
sequenceDiagram
    participant City as Byte City
    participant App as Intake
    participant DB as PostgreSQL
    participant W as Worker
    participant AI as LLM

    City->>App: POST /events
    App->>DB: Save event once
    App-->>City: 200 OK (no slow work here)
    W->>DB: Claim event (SKIP LOCKED)
    W->>AI: What does this message say?
    AI-->>W: Fixed JSON fields
    W->>DB: Open or join case, take case lock
    W->>City: Read transfers and accounts
    W->>W: Trace, score, apply bank rule
    W->>DB: Save decisions and planned actions
    W->>City: Freeze request, replies, close with report
```

### When a bank request fails or goes unanswered

```mermaid
flowchart TD
    P["Save the action (PLANNED) with its Idempotency-Key"] --> S["Mark SENT and commit, then call the city"]
    S -- "accepted" --> OK["DONE or REJECTED"]
    S -- "503 unavailable" --> R["Back off and retry"]
    R --> S
    S -- "504, dropped, or crash" --> U["UNKNOWN"]
    U --> C{"Did the bank get it?<br/>check the run, the account,<br/>then the bank's request list"}
    C -- "yes" --> OK
    C -- "no" --> K["Resend with the SAME key"]
    K --> S
```

Full diagrams: [docs/architecture.md](docs/architecture.md)

### Code map

All packages are under `backend/src/main/java/com/goldenhour/`.

| Package | Responsibility |
|---|---|
| `intake`, `engine` | Receive events, drop duplicates, queue, workers, timers, catch-up |
| `understand` | The only place that talks to a model |
| `trace`, `decide`, `rules` | Money tracing, holder scoring, bank rules (no model calls) |
| `casework` | Runs theft and release cases, looks after freezes, closes cases |
| `city` | Byte City client and safe retry |
| `explain` | Customer replies and bank reports |
| `portal` | Sign-in, bank isolation, case pages, money map |

---

## Main design choices

| We chose | Instead of | Why |
|---|---|---|
| **LLM reads, code decides** | An LLM agent that calls tools | Repeatable, cheaper, explainable. Text hidden in a message or file cannot call a freeze. |
| **LIFO tracing and point scoring** | Freezing whole balances, FIFO, or an ML model | Whole-balance freezes lock innocent money. New money usually leaves first. Points can be audited without training data. |
| **Early freeze for a Medium account only with a sign in its own records** | Always waiting, or freezing every Medium account | A freeze takes about 6 city minutes. We also require a confirmed owner, a story that fits a trick and nothing that speaks for the holder. Details: [PLAN.md](PLAN.md) section 5. |
| **Save before send, reuse the `Idempotency-Key`** | Calling the bank directly from `/events` | `/events` answers fast, and a timeout or crash does not freeze twice. |
| **Re-evaluate from saved facts** | A state machine in memory | A restart is just another evaluation. Duplicate events change nothing. |
| **PostgreSQL for data, queue and locks** | Kafka, Redis, or a vector database | One system to run, simple transactions, fits a 512 MB container. |
| **Rule cards, and a checked reader for rule changes** | Unchecked summaries or vector RAG | For text rules, code checks the issuer, the quotes and every number before saving. |
| **A second model before turning a caller away** | Trusting one reading, or reading everything twice | Readings vary. If the two disagree, we ask the caller. A clear theft is read once. |

---

## Where the LLM is used

Every call goes through `LlmClient` with a strict JSON schema, is cached by content hash in `llm_cache`, and is logged with model, tokens and cost in `llm_calls`.

| Purpose | What it does | If no model answers |
|---|---|---|
| `READ_MESSAGE` | Intent, language, payment claims, names, relevant documents | Keyword reader |
| `SECOND_READING` | Fallback model checks a reading that would stop us from acting | First reading stands |
| `READ_PDF` | Transaction IDs, amounts, accounts, hidden-instruction flag | File marked unread, noted as a doubt |
| `READ_SOURCE`, `READ_ACTIVITY` | Reads the holder's answers during a release check | Regex extraction |
| `READ_RULE` | Turns a rule change into a rule card | Previous limits kept, noted as a doubt |
| `ANSWER_QUESTION` | Short answer to a banking question from selected documents | A "cannot answer" reply |

**Not used for:** event intake, money tracing, rule selection, holder scoring, freeze, confirm and release decisions, closing, standard replies, bank reports, or portal access.

### Cost per case

A standard theft case with no PDF makes **1 to 2 model calls**. A PDF, a second reading, a release check or a new rule document adds calls. Repeated identical prompts are served from the cache at no cost.

Cost is computed from real token counts at paid rates, even on a free tier:

| Model | Input (USD / 1M tokens) | Output (USD / 1M tokens) |
|---|---:|---:|
| `gemini-3.5-flash-lite` | 0.30 | 2.50 |
| `gemini-3.1-flash-lite` | 0.25 | 1.50 |
| `gemini-helium` | 1.50 | 7.50 |
| `claude-haiku-5-5` | 0.10 | 0.50 |

Live totals and per-case cost are shown under **Admin → Cost** and on each case page.

---

## Security

- `/events` requires the city key, compared in constant time.
- Passwords are stored as PBKDF2 hashes. Sessions live in the database, with `HttpOnly`, `SameSite=Lax` cookies (`Secure` over HTTPS).
- A CSRF header check and a login rate limit protect the portal. New accounts need admin approval.
- The officer's bank comes from the session, never from the request. Other banks' account numbers are masked.
- Logs are masked for keys, passwords, codes and phone numbers.
- Secrets come from environment variables. `.env` is never committed.

---

## Optional tasks

| Task | What you get | How to check |
|---|---|---|
| **Private logs** | `MaskingConverter` masks keys, Bearer headers, passwords, codes and Bangladeshi phone numbers (Bangla digits too). Application code logs IDs, not message text. | Railway → Deployments → View Logs (or `docker compose logs app`), then search for a caller's phone number or code. |
| **Money map** | A graph of victim, suspects, bystanders and cash-outs with received, held and frozen amounts. | Sign in → **Cases** → open a theft case → **Money map**. A bank officer sees other banks' owners hidden. |
| **Linked cases** | Cases in the same run that share a suspect account. Shops and agents never link. | Open a case whose receiving account also appears in another case → **Linked cases** in the sidebar. |

---

## Known limits

- **A Medium freeze can hit an honest person.** For example, an honest seller of something far above their usual month, accused by a lying buyer. Only the disputed amount is held, and it is released when the holder scores Low or the report is rejected.
- **A Medium holder with no sign is only watched.** If a theft is split into small parts and a holder withdraws everything at once, the freeze comes too late.
- **Temporary freezes can end early.** In practice runs a bank ended one before the rule's time. We ask again at once, but there is a short gap.
- **Hidden instructions can still mislead a reading.** They cannot call an action or change a rule, but they can make the model read wrongly.
- **Names are matched by sound.** A relative's report joins a case only if two words fit exactly one holder.
- **LIFO can under-count** stolen money that moved on if clean money arrived on top of it.
- **Unconnected banks** give no live balance or owner, so freezes are capped at the traced stolen amount.
- **PDF-only rule changes** cannot have their quotes and numbers verified by code.
- **Officer corrections** are stored and shown, but do not yet change scoring.
- **Same-minute transfers** are ordered on the assumption that the bank lists them newest first.
- **If every model is down,** theft and release cases continue on keyword readers, but general questions get a fallback reply.
- **Privacy and sign-in:** customer message text is sent to the external model unmasked, and there is no two-factor sign-in yet.

---

## Run locally

1. Copy `.env.example` to `.env` and fill in `CITY_KEY`, `CITY_URL` / `APP_CITY_URL`, `POSTGRES_PASSWORD`, any LLM keys and models, and the `PORTAL_*` sign-in variables. Never commit `.env`.
2. Start PostgreSQL 17 and the backend:
   ```bash
   docker compose up -d --build
   ```
   The backend listens on `http://localhost:8080` and PostgreSQL on `127.0.0.1:5433`.
3. For UI development with hot reload:
   ```bash
   cd frontend && npm ci && npm run dev
   ```
   Or build the single production image:
   ```bash
   docker build -t golden-hour .
   ```
4. Start a practice run against a local Test Runner:
   ```bash
   ./scripts/run-problem.sh <problem> [seconds_per_minute]
   ```
5. Run the tests:
   ```bash
   mvn -f backend/pom.xml test
   ```
   `ReliabilityTest` and `UnderstandingTest` connect to `localhost:5433`. `PortalApiTest` and `RuleChangeTest` default to port `5444` (change with `-Dportal.test.db.port=...`).

---

## Deploy, stop, and restart (Railway)

Railway builds the root `Dockerfile` from `main`. Vite compiles the UI into Spring Boot's static files, and `JAVA_TOOL_OPTIONS` keeps the JVM inside 512 MB.

### Deploy

1. Add a **PostgreSQL** service and a **GitHub Repo** service pointing to `main`.
2. Set the app service variables:
   - Runtime and database: `PORT=8080`, `SERVER_PORT=${{PORT}}`, `DB_URL`, `DB_USER`, `DB_PASSWORD`, `SERVER_TOMCAT_THREADS_MAX=32`
   - City API: `CITY_URL`, `CITY_KEY`
   - Models: `GEMINI_API_KEY`, `GEMINI_MODEL`, and optionally `GEMINI_FALLBACK_MODEL`, `GEMINI_PDF_MODEL`, `BACKUP_LLM_API_KEY`, `BACKUP_LLM_MODEL`
   - Portal users: `PORTAL_ADMIN_EMAIL`, `PORTAL_ADMIN_PASSWORD`, `PORTAL_BCB_EMAIL`, `PORTAL_BCB_PASSWORD`, `PORTAL_NEON_EMAIL`, `PORTAL_NEON_PASSWORD` (optional `*_NAME`)
3. In **Settings**, set the healthcheck path to `/health` (timeout 120 s), the restart policy to `On Failure`, and generate a public domain on port `8080`.
4. Check that `/health` returns `200`, then register `https://<your-app-domain>/events` as the Event API URL.
5. Before code freeze, turn off **Auto-Deploy** under **Settings → Source**.

### Stop and restart

- **Restart:** Deployments → `⋯` on the active deployment → **Restart**.
- **Stop:** `⋯` → **Remove**. PostgreSQL and its data stay. **Start** again with **Redeploy**.
- **Logs:** Deployments → active deployment → **View Logs**.

After a restart the service marks unanswered requests as `UNKNOWN`, catches up missed events from `GET /inbox`, checks uncertain actions before resending with the same key, and re-evaluates all open cases.

A Docker Compose + Caddy fallback and more detail are in [docs/runbook.md](docs/runbook.md). The portal API is described in [docs/portal-api.md](docs/portal-api.md).
