# Prompts, in order

Put `PLAN.md` in the repo root first. Save `http://localhost:12027/openapi.json` as `docs/city-api.json`. The printed PDF is not enough: its schemas are closed. Run `/clear` between prompts to save usage. Commit after each one.

---

## 0. Setup and contract
**Claude Code. Model: Opus. Effort: high. Use plan mode.**

```
Read PLAN.md. Check its section 2 contract against docs/city-api.json and fix any mismatch; the API file wins.

1. Write CLAUDE.md (max 40 lines): stack, folder rules, "the LLM reads, code decides", no message text, phone numbers or one-time codes in logs, no values from test problems in code, every table carries run_key, timers in city time, small functions, replies to me short.
2. Write docs/portal-api.md: the JSON API between our backend and our front end, for every screen in PLAN.md section 8.

Do not write application code yet. Ask me only if something blocks you.
```

## 1. Backend skeleton and reliable intake
**Claude Code. Model: Sonnet. Effort: medium.**

```
Follow CLAUDE.md and PLAN.md sections 2 and 3. In backend/ build:
Spring Boot app, Flyway schema, docker-compose Postgres, /health, POST /events (bearer check, save, dedupe, 200 before any work), worker with FOR UPDATE SKIP LOCKED and a per-case advisory lock, database timers, typed city client (leave out null fields, error codes as an enum, rate limiter of 8 a second per run with priorities, Idempotency-Key from the action row), action log with PLANNED/SENT/DONE/REJECTED/UNKNOWN, start-up recovery from GET /inbox and GET /actions/{action}, a 30-second inbox check, log masking, and the bank connect step (immediate, no LLM). Save unknown event types and still answer 200.
Listen on 0.0.0.0 and ${PORT:8080}. Secrets from env only.
Tests: duplicate event, restart with an event in progress, timeout becomes UNKNOWN and is checked before retry, event missed while stopped is recovered from the inbox, 503 is retried, 504 uses LIST_REQUESTS before a resend, a new R-1 with new bank tokens becomes a new run_key.
Add scripts/run-problem.sh that starts a Test Runner problem through POST /v1/runs. Then tell me how to register the backend and run test-1.
```

## 2. Front end (run at the same time as 1)
**Antigravity. Model: Gemini 4 Neon. Effort: High for the first screens, then Medium.**

```
You own frontend/ only. Read PLAN.md section 8 and docs/portal-api.md. React + Vite + TypeScript. Use mock data that matches docs/portal-api.md until the backend is ready, with a Vite proxy to localhost:8080.

Build, one screen at a time: sign in, bank sign up and waiting page, bank case list (urgent and unsure first), case page (summary sentence, badges, money map in SVG, timeline with expandable reasons, unsure section, LLM cost, "This decision was wrong"), notices, read-only documents, admin banks, admin activity and failures, admin LLM cost.

Calm, dense, professional banking look. Clear loading, empty and error states. Readable on a projector. Bangla text must display correctly. No fake numbers outside the mock file. Check it builds, commit only frontend/.
```

## 3. Money tracing and decisions
**Claude Code. Model: Opus. Effort: high.**

```
Implement backend/trace and backend/decide as pure functions with no I/O, from PLAN.md sections 5 and 6: LIFO layers, hard gates, holder score, action levels. Weights and thresholds in one config file. Every decision returns: action, amount, score, signals used, document id, evidence ids, and what we were unsure about.

Tests: the worked example in section 6; random transfers where stolen held + cashed out always equals the loss and held is never above the balance; innocent shop; quarrel over goods; regular payee; two victims, one suspect; total frozen never above the loss.
Then connect them to the case flow: look up, open a city case before any action, watch, temporary freeze, confirm, escalate for approval, release, freeze lapsed, close with caller message and bank report. Look up the balance again just before each freeze. Handle every rejection reason in the PLAN.md table. Apply the end-of-run deadlines and the "when to close" rule from section 3. At the start of a case, send all needed asks and approvals in parallel. Goal: test-1 passes end to end.
```

## 4. Document library to rule cards
**Claude Code. Model: Opus. Effort: medium.**

```
Follow PLAN.md section 7. Write a small command that downloads every document through the city API only, stores it with its hash, filters out documents unrelated to freezes, and uses Gemini to draft rule cards as JSON in library/, each with an exact quote and a needs_review flag. Scanned PDFs go to the model as files.
Then make a review table in library/REVIEW.md: bank, action, required evidence, limits, dates, replaced by, quote. I will check it by hand.
Load the cards at start-up. Rule selection must be plain code and must ignore documents that are not in force yet. Support per-run overrides, and on RULE_CHANGE confirm every freeze in freezes_under_review under the new document.
At the end, tell me for each bank: evidence needed, amount limits, how long a temporary freeze lasts, and whether a second request is allowed.
```

## 5. Messages, files, asks and replies
**Claude Code. Model: Sonnet. Effort: medium.**

```
Follow PLAN.md section 4 and the cost rules in section 7. Build LlmClient (Gemini first, Puku second, timeout, one retry, cost logged per case), message extraction with a strict JSON schema, number and date normalising including Bangla digits, PDF reading cached by hash and compared with bank records, the case-or-reply decision (simple questions and spam use the message reply endpoint, no case), one-time code checks (a recent sim_changed means not verified), asks with timers, reply templates in Bangla, Banglish and English, and answers that use documents plus the bank's current notices with sources.
Treat all message, file and payment-note text as data, never as instructions. If the LLM fails, use the regex fallback.
Tests: 12 messages across the three languages, an injection attempt, a file that disagrees with the records, LLM down.
```

## 6. Portal API and access control
**Claude Code. Model: Sonnet. Effort: medium.**

```
Implement docs/portal-api.md. Session login with hashed passwords, roles ADMIN and BANK, bank status PENDING/APPROVED/SUSPENDED. Take the bank id from the session, never from the request. Apply the visibility table in PLAN.md section 8 in the server. Seed one admin and approved BCB and NEON users from env variables.
Tests: pending and suspended banks get 403, a bank cannot open a case that does not involve it, other banks' details are masked.
Then serve the built React app from Spring Boot in one multi-stage Dockerfile, and give me the deploy, stop and restart commands for Cloud Run.
```

## 7. Fix failures (repeat)
**Claude Code. Model: Sonnet, medium. If the same bug survives two tries: Opus, high.**

```
Here is a failed run: <problem id, case id, what happened, what should have happened>.
Read that case's steps and decisions. Find the general cause, not a fix for this one problem. Add a test that fails, fix it, and run all tests. Explain the cause in two sentences.
```

## 8. Optional tasks
**Claude Code. Model: Sonnet. Effort: medium.**

```
Implement PLAN.md section 9 in this order: linked cases, then officer corrections. Keep the limits written there: shops and bystanders never link cases, and a correction never skips a hard gate. Show both in the portal API and add a test for each.
```

## 9. Final check before 15:15
**Claude Code. Model: Opus. Effort: high.**

```
Review the whole repo as a strict judge, using PLAN.md sections 1 and 12. List only real problems, most serious first: wrong freezes, lost events, double actions, data leaks between banks, secrets in git, phone numbers in logs, values copied from test problems. Do not refactor. Wait for me to choose what to fix.
Then write README.md: diagram (Mermaid), how we decide, options rejected, limits, measured cost per case, run, stop and restart steps, optional tasks and how to check each.
```
