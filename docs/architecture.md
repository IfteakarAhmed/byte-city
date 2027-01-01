# Golden Hour Architecture

Three views of how the running system is structured, how one case moves from incoming event to close, and how failed or unanswered bank requests recover without double-freezing.

---

## 1. System Overview

```mermaid
flowchart LR
    City["Byte City API / Test Runner"]
    UI["Bank & Admin Portal (React SPA)"]
    LLM["LLM Providers (Gemini chain + optional Claude)"]
    DB[("PostgreSQL 17 (State, Queue, Locks, Cache)")]

    subgraph App["Spring Boot Backend (Java 21)"]
        Intake["EventController & Intake (Bearer check, dedupe)"]
        Engine["Engine (6 workers, ticker, CatchUp)"]
        Processor["Processor & CaseRunner (per-case advisory lock)"]
        Casework["Triage, CaseWork, ReleaseWork, RuleBooks"]
        Pure["Pure Core: trace, decide, rules, explain"]
        Understand["understand: LlmClient, MessageReader, DocumentReader, RuleCardReader, AnswerReader, Answerer"]
        Outbound["ActionLog, Sender, Recovery, CityClient (8 req/s)"]
        Portal["portal: Auth, Sessions, Cases, Freezes, Notices, Documents, Admin, SpaController"]
    end

    City -- "POST /events" --> Intake
    Intake -- "INSERT inbox_events" --> DB
    DB -- "FOR UPDATE SKIP LOCKED" --> Engine
    Engine --> Processor
    Processor --> Casework
    Casework --> Pure
    Casework --> Understand
    Understand -- "Strict JSON schemas" --> LLM
    Understand -- "llm_cache, llm_calls, llm_quota" --> DB
    Processor --> Outbound
    Outbound -- "Save before send" --> DB
    Outbound -- "REST + Idempotency-Key" --> City
    Engine -- "GET /inbox on gaps & startup" --> City
    UI -- "Cookie session + X-Requested-With" --> Portal
    Portal -- "Scoped & masked queries" --> DB
```

---

## 2. One Case: From Message to Close

```mermaid
sequenceDiagram
    participant City as Byte City API
    participant Intake as EventController / Intake
    participant DB as PostgreSQL
    participant Worker as Engine / Triage / CaseRunner
    participant Work as CaseWork / Pure Core
    participant LLM as LlmClient
    participant Out as ActionLog / Sender

    City->>Intake: POST /events (MESSAGE)
    Intake->>DB: Lock run, dedupe (run_key, n), save inbox_events
    Intake-->>City: 200 OK (no slow work inline)

    Worker->>DB: Claim inbox_events row (SKIP LOCKED)
    Worker->>LLM: MessageReader (READ_MESSAGE, cached; fallback KeywordReader; SECOND_READING if it would turn the caller away)
    LLM-->>Worker: Intent, language, claims, document IDs
    alt Question, spam, or court order
        Worker->>Out: DirectReplies.send (reply without case)
        Out->>City: POST /messages/{id}/reply
    else Theft or release request
        Worker->>DB: Open or join case (never join on suspect account)
        Worker->>DB: Acquire pg_advisory_lock(run_key, case_id)
        Worker->>Work: evaluate(case) from saved facts
        Work->>City: Look up transfers & accounts (AccountReader)
        Work->>LLM: Read PDF attachments once (READ_PDF, if any)
        Work->>Work: Tracer (LIFO) -> TheftDecider / ReleaseDecider + RuleBook + FreezeCare
        Work->>DB: Save decisions, case_accounts, case_flows, timers, case_steps
        Work-->>Out: Missing intents, progress notes, or closing
        Out->>DB: Save actions (PLANNED, unique intent_key, Idempotency-Key)
        Out->>City: Open city case, POST actions, POST progress replies
        City-->>Intake: Async ACTION_RESULT / CALLER_UPDATE / TRANSFER_SEEN / RULE_CHANGE
        Note over Worker,DB: On RULE_CHANGE: RuleCardReader validates and saves run_rules.card first, then marks freezes UNDER_REVIEW and re-runs open cases
        Worker->>Work: Re-run evaluate(case) after every event, timer, or restart
        Note over Work,Out: Close immediately when settled with no freeze, or from ends_at - 4 city minutes
        Out->>City: POST /cases/{id}/close (outcome, caller message, bank report, evidence)
        Out->>DB: Mark case CLOSED and record final timeline step
    end
```

---

## 3. Recovery of a Failed or Unanswered Request

```mermaid
flowchart TD
    Plan["ActionLog.plan: INSERT actions (PLANNED, unique intent_key, Idempotency-Key)"]
    MarkSent["Sender: UPDATE state = SENT, attempts++ and commit BEFORE HTTP call"]
    Post["CityClient: POST /cases/{id}/actions with Idempotency-Key"]

    Plan --> MarkSent --> Post

    Post -- "2xx Accepted" --> Accepted["Save action_id & ready_at (SENT), settle any early ACTION_RESULT"]
    Accepted --> Final["DONE or REJECTED"]

    Post -- "503 BANK_UNAVAILABLE / SLOW_DOWN / RUN_NOT_STARTED" --> Retry["ActionLog.notDone: back to PLANNED with exponential backoff (up to 15s); increment bank_down_retries"]
    Retry --> MarkSent

    Post -- "4xx deterministic error (e.g. BASIS_INVALID, INSUFFICIENT_BALANCE)" --> Rejected["Mark REJECTED; next evaluate refreshes rules or re-traces"]

    Post -- "504 / connection drop / crash before action_id saved" --> Unknown["Mark UNKNOWN (uncertain = true); on restart markAllAbandoned + restarts++"]
    Unknown --> Step1["Recovery step 1: GET /runs/{run} + GET /actions/{id} for unknown case action IDs"]

    Step1 -- "Single match on type and start time (±3 city min)" --> Adopted["Adopt action_id (unknown_resolved++), apply result"]
    Step1 -- "Not found & REQUEST_FREEZE" --> Step2["Recovery step 2: GET /accounts/{id} visible freezes by amount + basis"]
    Step1 -- "Not found & other action" --> Resend["ActionLog.resend: set PLANNED, resend with SAME Idempotency-Key"]

    Step2 -- "Unclaimed matching freeze found" --> FreezeFound["Save freeze, mark DONE (unknown_resolved++)"]
    Step2 -- "Not found" --> Step3["Recovery step 3: plan LIST_REQUESTS (checks_action)"]

    Step3 -- "ACCEPTED in bank list" --> FreezeFound
    Step3 -- "REJECTED in bank list" --> BankRejected["Mark REJECTED (unknown_resolved++)"]
    Step3 -- "PENDING in bank list" --> WaitResult["Mark received_by_bank = true (unknown_resolved++), look at the account again every city minute; list again when the answer is late"]
    WaitResult -- "Freeze appears" --> FreezeFound
    WaitResult -- "REJECTED in a later list" --> BankRejected
    Step3 -- "Not in bank list" --> Resend

    Resend --> MarkSent

    Early["ACTION_RESULT arrives for unknown action_id"] --> AskCity["Processor.findByAsking: GET /actions/{id}"]
    AskCity --> AdoptEarly["CaseRunner.adopt matches open row, applies result (never dropped)"]
```
