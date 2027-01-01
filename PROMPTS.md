# Prompts

Two tracks at the same time. **A** is Claude Code (backend), **B** is Antigravity (front end). `CLAUDE.md`, the portal API and the design guide are already written, so both can start now. In Claude Code run `/clear` between prompts. Commit after each one.

If Claude Code reaches its limit: open the same folder in Antigravity, new chat, and paste the same A prompt there. It reads `AGENTS.md`.

---

# Track A: backend

## A1. Foundation
**Claude Code. Model: Sonnet. Effort: medium.**

```
Read CLAUDE.md, then PLAN.md sections 2 and 3, and docs/city-api.json for exact fields. Build backend/ and docker-compose.yml (Postgres 17 on host port 5433):

- POST /events: check the bearer key, find the run_key (section 3 rule 8), save, dedupe, answer 200 before any work. GET /health.
- Typed city client: all endpoints, error codes as an enum, nulls left out, 8 requests a second per run, 503 retry, 504 becomes UNKNOWN.
- Action log with intent keys and states, sending, and the recovery steps in section 3 rules 5 and 6.
- Worker on Postgres (FOR UPDATE SKIP LOCKED, advisory lock per case), timers in city time, inbox catch-up at start-up, on a gap and every 30 seconds.
- Bank connect at once. Flyway schema for the tables in section 3. Counters. Log masking.
- An empty evaluate(case) hook that later prompts fill.
- scripts/run-problem.sh <problem> [seconds]: starts a run through POST /v1/runs, reads CITY_URL and CITY_KEY from .env.

Listen on 0.0.0.0:8080. Tests against a fake city server: duplicate event, restart with an action in flight, 504 then a result with an unknown action id, five BANK_JOINED in one run, a new R-1 after a container restart, two runs at once.
Then tell me how to start it and run test-1, and what you did not test.
```

**Check:** the dashboard's "Check connection" is green and `test-1` shows all banks connected.

## A2. The brain
**Claude Code. Model: Opus. Effort: high.**

```
Read PLAN.md sections 5 and 6 and library/rule-cards.json. Build backend trace, decide and rules as pure functions:

- trace: last in, first out, all branches, stable order within a minute, endless clean floor when there is no balance.
- rules: issuer filter, effective date, later date wins, circular beats manual, per-run changes. Returns the card, its limits, and what evidence is missing.
- decide: gates, points from decision.yml, level, and a Decision record with amount, points per signal, rule and quote, evidence ids, what we are unsure about.
- release decision, as written in section 5.

Tests with invented data: the 85,000 example; random transfers where held + cashed out equals the loss; honest shop; agent; liar and honest seller; old account with fast exit; dealt_before on hop 1 and hop 2; two victims; unknown issuer; rule not yet in force; Neon at 25,000 and 25,001; BCB at 100,000 and 100,001; Doel split; night channel before and after 23:30.
No I/O in these packages. Tell me any rule in the plan that you think is wrong before you code it.
```

## A3. The case loop
**Claude Code. Model: Opus. Effort: medium.**

```
Fill evaluate(case) from PLAN.md sections 3 to 5. Until A4 exists, take THEFT with transfer_ref as the input. It must: load facts, trace, decide, and return the missing actions. Cover the first-second parallel asks, watches, freeze, split, approval, night channel, renew and confirm at Neon, every rejection reason, TRANSFER_SEEN, FREEZE_LAPSED, RULE_CHANGE, progress notes, and closing (section 3 "When to close").
Write every step and decision to case_steps and decisions in plain sentences that a bank officer understands.
Then run test-1 with scripts/run-problem.sh at 3 seconds per minute, read our own records, and fix until every case ends as the plan says. Report the two VERIFY points: does each bank answer PERMANENT or TEMPORARY, and does GET /transfers/{ref} show to_account at a bank that is not connected?
```

**Check at 12:00:** `test-1` passes from message to close.

## A4. Messages, files and answers
**Claude Code. Model: Sonnet. Effort: medium.**

```
PLAN.md sections 4 and 7. Build: Gemini client (8 second timeout, one retry, cost saved per call), message reading with a strict JSON schema, number and Bangla digit normalising, regex fallback, PDF reading cached by hash and compared with records, grouping rules, who may ask for what, one-time code and recent activity checks, case or reply, release requests, court order replies, answers from library/documents.json plus the bank's current notices, reply templates in Bangla, Banglish and English.
Tests: 10 invented messages in three styles, an order hidden in a message and in a PDF, a family member reporting, a fresh SIM change, LLM down.
Then run test-2, test-3 and the single cases D1 to D12 and list what looks wrong. Do not fix by naming a case.
```

## A5. Portal API and deployment
**Claude Code. Model: Sonnet. Effort: medium.**

```
Implement docs/portal-api.md exactly. Passwords hashed, login attempts limited. Bank id only from the session. Seed the admin and approved BCB and NEON users from environment variables. Tests: pending and suspended get 403, a bank cannot open a case that does not involve it, other banks' details are masked.
Then: one multi-stage Dockerfile that builds the front end into the app; docker-compose.prod.yml with app, Postgres (volume, no public port) and Caddy for HTTPS on the domain from env; an optional profile "test" that runs the Test Runner on the same network, bound to 127.0.0.1 only; scripts/deploy.sh that copies the repo to the VM with rsync (without .env, .git, bank-docs) and runs docker compose up -d --build. restart: unless-stopped.
Write docs/runbook.md: deploy, logs, stop, start, switch to the Evaluator, clear test data.
```

## A6. Fix a failure (repeat)
**Claude Code. Model: Sonnet, medium. If the same bug survives two tries: Opus, high.**

```
Failed: <problem, case id, what happened, what should have happened and why>.
Read that case's steps and decisions in the database. Find the general cause. Add a failing test with invented data, fix it, run all tests. Explain the cause in two sentences.
```

If time allows, then: `Implement PLAN.md section 9 tasks 3 and 4 with a test each.`

## A7. Final review
**Claude Code. Model: Opus. Effort: high.**

```
Review the repo as a strict judge with PLAN.md sections 1 and 12. List only real problems, worst first: wrong freezes, lost events, double actions, data leaks between banks, secrets in git history, phone numbers in logs, values copied from test problems. Do not change anything until I choose.
Then write README.md: Mermaid diagram, how we decide, what we rejected, limits, measured cost per case, stop and start, optional tasks and how to check each.
```

---

# Track B: front end

## B1. Design and the main pages
**Antigravity. Model: Gemini 4 Neon. Effort: High.**

```
You own frontend/ only. Read docs/design.md and docs/portal-api.md fully, and PLAN.md section 8. React, Vite, TypeScript, React Router, plain CSS with the tokens from the guide. No UI kit, no chart library.

Mock data: one file that follows docs/portal-api.md exactly, with varied cases: recovered, partly recovered, a protected shop, a refused release, one unsure, one still moving. Use it when VITE_MOCK=1. Otherwise call /api, with a Vite proxy to localhost:8080.

Build in this order: tokens and layout, sign in, sign up and waiting page, cases, case page with the money map. Spend the most care on the case page.

Open it in the browser at 1440, 1024 and 390 pixels wide, look at it, and fix what is ugly, cramped or cut off. Check Bangla text. The build must pass. Commit with: git commit -m "..." -- frontend
```

## B2. The other pages
**Antigravity. Model: Gemini 4 Neon. Effort: Medium.**

```
Same rules. Build freezes, notices, documents, admin banks, admin activity, admin failures and admin cost from docs/design.md. Add loading, empty and error states everywhere, and the run selector in the URL. Look at every page in the browser and fix it.
```

## B3. Real data
**Antigravity. Model: Gemini 4 Neon. Effort: Medium.**

```
The backend runs on localhost:8080. Turn mock data off and go through every page as admin, as BCB and as NEON. List every difference from docs/portal-api.md: fix the front end if it is wrong, and write backend problems to docs/api-issues.md for me. Test long names, no cases, 60 cases, and a backend that stops and comes back.
```

## B4. Judge's eye
**Antigravity. Model: Gemini 4 Neon. Effort: High.**

```
Act as a judge who sees this product for the first time. Open a case and answer without help: what was stolen, where is it now, why did the system freeze it, who was protected, what was it unsure about? Anything that takes more than 30 seconds to find is a problem. List the 5 worst problems with a fix for each, wait for my choice, then fix them. No new features.
```
