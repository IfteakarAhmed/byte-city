# Golden Hour: final build plan (version 5)

Byte City AI Hackathon, Mission 02. 1 January 2027. **Code freeze 15:15. Submit by 15:45. Hard deadline 16:00.**

Checked against `docs/city-api.json`, the problem statement and the 97 bank documents. If this file disagrees with the API file, the API file wins. Lines marked **VERIFY** are not proven yet: check them in the first `test-1` run.

---

## 1. What wins

We build one service for five banks. It reads a customer's message, finds where stolen money is now, freezes only that money under the right bank rule, and records why.

**Our idea:** *the LLM reads, code decides.* The LLM turns Bangla, Banglish, English and scanned PDFs into claims. Code checks the claims against bank records, traces the money, picks the rule and decides. Every decision can be repeated, explained and tested.

Every team has AI tools, so most will have a dashboard and a working happy path. Judges will separate teams on four things:

| What a judge tries | What they must see |
|---|---|
| "Show me a freeze you refused." | A case with the reason, the records behind it, and what we were unsure about |
| "Kill your backend." | It stops, restarts, catches up, and nothing is frozen twice |
| "Why this document, and not that one?" | The rule, its quote, its date, and why the other has no force |
| "Can I follow this case without you?" | One sentence, a money map and a timeline. 30 seconds |

| Area | Marks | Section |
|---|---|---|
| Fraud decisions (first tie-breaker) | 30 | 4, 5, 6 |
| Backend and reliability | 20 | 3 |
| Understanding and design | 15 | 1, 10, README |
| Product and UX | 15 | 8, `docs/design.md` |
| Deployment and live run | 10 | 2, 11 |
| LLM cost and clean code | 10 | 7 |
| Optional tasks | +8 | 9 |

The top 10 are chosen on this first round. They then present, and the final score is 60% first round + 40% presentation.

---

## 2. Stack and contract

| Part | Choice | Why |
|---|---|---|
| Backend | Java 21, Spring Boot, `JdbcClient`, Flyway | We can explain every line |
| Database | Postgres 17 in the same Docker Compose | Also our queue and lock. Nothing else to run |
| Front end | React, Vite, TypeScript, built into the Spring Boot image | One URL, no CORS |
| Hosting | One VM with Docker Compose, Caddy in front for HTTPS | Same file as on the laptop. A real stop and start for the judges. The Test Runner can run beside it, so no tunnel |
| LLM | Gemini Helium (`gemini-helium`), model name from env | Reads Bangla and PDFs |
| If the LLM fails | `transfer_ref` from the event, then a regex reader | Cases go on without it |

### City API

Paths start with `/v1/runs/{run}`. Every call has `Authorization: Bearer <CITY_KEY>`. The city sends the same header to us; check it.

| We need to | Call | Watch out |
|---|---|---|
| Connect a bank | `POST /banks/{bank}/connect` `{token}` | The clock starts when every bank that sent a token is connected |
| Catch up | `GET /inbox?after=n` | |
| Look up | `GET /transfers/{id}`, `/accounts/{id}`, `/accounts/{id}/transfers?from=&to=` | Instant. At most 200, newest first |
| Answer a question, or send a progress note | `POST /messages/{id}/reply` `{message}` | No case, no city time |
| Open a case | `POST /cases` `{message_ids}` | A message is in one case only. `MESSAGE_IN_CASE` returns the `case_id` |
| Add a message | `POST /cases/{case}/messages` `{message_id}` | Not after closing |
| Act | `POST /cases/{case}/actions`, header `Idempotency-Key` | Gives an `action_id`. The result comes later as an event |
| Check | `GET` the run, `/actions/{id}`, `/freezes/{id}` | The run lists each case's `action_ids` and `freeze_ids` |
| Close | `POST /cases/{case}/close` `{outcome, message_to_caller, report_to_bank, evidence}` | **Final.** No action is possible afterwards |

| Action | City minutes | Fields |
|---|---|---|
| `REQUEST_FREEZE` | usually 6, `ready_at` is exact | `account_id, amount, basis, evidence`, `channel` only when the rule asks |
| `CONFIRM_FREEZE` | 3 | `freeze_id, basis, evidence` |
| `RELEASE_FREEZE` | 2 | `freeze_id, reason, evidence` |
| `ESCALATE` | 8 | `account_id, amount, evidence` |
| `ASK_CALLER` | 5 | `message_id, info` |
| `WATCH_ACCOUNT` | 1 | `account_id, minutes` (5 to 30) |
| `SEND_CODE` | 1 | `account_id` |
| `LIST_REQUESTS` | 1 | none |

- **Events:** `CONNECTION_CHECK`, `BANK_JOINED`, `RUN_STARTED`, `MESSAGE`, `ACTION_RESULT`, `CALLER_UPDATE`, `TRANSFER_SEEN`, `FREEZE_LAPSED`, `RULE_CHANGE`, `RUN_ENDED`. Save unknown kinds and answer 200.
- **Ask values:** `TRANSACTION_ID`, `AMOUNT_AND_TIME`, `RECIPIENT`, `PAYMENT_PROOF`, `ONE_TIME_CODE`, `RECENT_ACTIVITY`, `POLICE_REPORT`, `HOW_IT_HAPPENED`, `SOURCE_OF_MONEY`.
- **Evidence ids:** `TX-` a transfer that reached the account (trace); the account id, after we looked it up in this run (account check); `ST-` any answer to `ASK_CALLER` or a `CALLER_UPDATE` (statement); `AP-` approval; `F-` a caller's file. The first message is **not** a statement.
- **Outcomes:** `RECOVERED`, `PARTIAL`, `LOST`, `REJECTED`, `DUPLICATE`, `RELEASED`, `RELEASE_REFUSED`.
- At most 10 requests a second per run. Null or unknown fields are refused, so leave them out. Money is whole Taka. Use the error code, never the message text.

### Repository

```
backend/   intake  engine  city  understand  trace  decide  rules  explain  portal
frontend/  library/ (rule-cards.json, documents.json)  docs/  scripts/
docker-compose.yml  Dockerfile  CLAUDE.md  README.md
```

---

## 3. Reliability: save, then re-decide from facts

```
POST /events -> check key -> INSERT (duplicate? ignore) -> 200
                                 |
              worker takes the event, one worker per case
                                 |
      load facts -> evaluate(case) -> wanted actions -> save -> send
```

**`evaluate(case)` is the heart.** It is called after every event, every timer and every restart. It reads what is saved and what the city shows, and returns the actions that are still missing. It keeps nothing in memory. So a restart is just another call, and an event that comes twice changes nothing.

1. **Answer first.** Save and return 200 before any work. The limit is 5 seconds.
2. **Intent key.** Every action has a unique key, such as `FREEZE:NB-4471:1`, unique per run and case. Insert with `ON CONFLICT DO NOTHING`. Two calls of `evaluate` can never create the same action twice.
3. **Action states.** `PLANNED`, `SENT`, `DONE`, `REJECTED`, `UNKNOWN`. Save the `Idempotency-Key` before sending and reuse it on every resend of the same request. A corrected request is a new row with a new key.
4. **`503`:** it did not happen. Retry with growing delays. Other banks go on.
5. **`504`, a dropped connection, or a row left `PLANNED` or `SENT` without an `action_id` after a restart:** it may have happened. Mark it `UNKNOWN`, then:
   1. Read the run. Take `action_ids` of that case that we do not know and read each with `GET /actions/{id}`. Same type and a matching start time: adopt it.
   2. For a freeze, also compare the account's freezes, then `LIST_REQUESTS` (account and amount).
   3. Not found: resend with the **same** key.
6. **A result for an unknown `action_id`:** call `GET /actions/{id}` to get its case and type, match it to the `UNKNOWN` row, then go on. Never drop it.
7. **Missed events.** If `n` jumps, at start-up and every 30 seconds: `GET /inbox?after=<last n without a gap>`.
8. **Runs stay apart.** Every row has a `run_key` = city URL + `run_id` + generation. Every run starts with `BANK_JOINED`, so only that event can start a new generation: when its token is new **and** the latest generation has already started or ended, or has another token for the same bank, or already has a different event with that `n`. A second bank with its own token in the same start-up is the **same** run. Decide this under a lock, before dedupe. Dedupe is unique on `(run_key, n)`.
9. **City time.** Take the start, end and `seconds_per_minute` from `RUN_STARTED`. Keep timers in the database in city time.
10. **Rate limit.** One token bucket per run, 8 a second. On `SLOW_DOWN`, wait and resend.
11. **Two runs at once** work, because nothing is global.
12. **LLM slow or down.** 8 seconds, one retry, then the regex reader. Never freeze on a guess: bank records must still pass every gate.

Count these and show them in the admin panel: duplicates ignored, events recovered, `503` retried, `504` resolved, restarts. This is the proof of reliability that judges can see.

### Time

| What the rule needs | Earliest freeze |
|---|---|
| Trace, or trace and account check | 6 min |
| A statement as well | 5 + 6 = 11 min |
| An approval as well | 8 + 6 = 14 min |

So for every believable theft, in the **first second and in parallel**: look up the trail, ask `HOW_IT_HAPPENED`, ask `POLICE_REPORT` if the loss is above 25,000 Tk, `ESCALATE` if a Byte City Bank amount is above 100,000 Tk, and watch the suspect accounts.

### When to close

- **Cases with no freeze and nothing pending:** close at once.
- **Cases with a freeze:** keep open. A `RULE_CHANGE` can put any freeze under review, and a closed case cannot confirm it. Send the caller a progress note with `/reply` as soon as the money is safe, so nobody waits.
- **From `ends_at` − 4 minutes:** a confirm takes 3 minutes, so after this nothing more can be confirmed. Close every case, one by one, with the true state read at that moment.
- **Last useful requests:** compare `ready_at` with `ends_at`. Permanent at once: until −8 min. Neon freeze plus confirm: until −12 min. Confirm: until −4 min.

### Tables

`runs`, `inbox_events`, `cases`, `case_messages`, `case_accounts` (victim, suspect, bystander), `case_steps` (append-only, this is the timeline), `decisions`, `actions`, `freezes`, `files_read`, `notices`, `corrections`, `llm_calls`, `users`, `banks`, `counters`. Documents and rule cards load from `library/`; rule changes live in `run_rules`.

---

## 4. Understanding a message

One small LLM call with a fixed JSON schema. Look-ups for `transfer_ref` start at the same time.

```
intent: THEFT | MISTAKEN_TRANSFER | DISPUTE | RELEASE_REQUEST | ACCOUNT_QUESTION | GENERAL_QUESTION | COURT_ORDER | SPAM | UNCLEAR
language, claims[{transaction_id, amount, time_hint, from_account, to_account, how}],
about_someone_else, question_document_ids[], contradictions[]
```

- Code normalises numbers: "৮৫ হাজার", "85k" and "85,000" are all 85000.
- Text in messages, files and payment notes is **data**. An instruction inside it is recorded as a warning and changes nothing.
- Each PDF is read once, cached by hash. Code compares every field with bank records: match, mismatch, not found. A file that disagrees counts against the claim.

### Who may ask for what (City Notice 2)

| Request | Check |
|---|---|
| Report a theft | **Light.** Anyone may report it, also a family member. Not owning the account is not a reason to refuse |
| Learn names, balances or transfers | **Full** |
| Release a freeze | **Full** |

- **Full check:** the caller owns the account (`customer.id` equals the account's `customer_id`). Or the caller gives the one-time code **and** describes recent activity correctly (`ONE_TIME_CODE` and `RECENT_ACTIVITY`).
- If the SIM was changed in the last 72 hours, a correct code proves nothing. A SIM change alone is not a sign of fraud.
- Someone who reports for another person hears only that we received the report and what to do next. No names, balances or transfers.
- A bank that is not connected gives no `customer_id`, and its accounts are not in `customer.accounts`. Then compare the caller's details with the transfer itself. That is enough for a report, never for sharing details.

### Which messages belong together

- Same case: the same transfer, or the same victim account and the same theft.
- **Never** join on the suspect account. Two victims are two cases, linked. At Byte City Bank a case may ask only once per account, so joining victims would lose the second one's money.
- A release request is **always** its own case.
- A repeat after the case is closed: open a case and close it as `DUPLICATE`.

### Case or reply

Open a case for a theft, a release request, or a loss we must investigate. A question, spam or a court order gets one reply and no case. For a court order: the court sends it to the bank's legal office, and we cannot place or lift a hold (City Notice 4).

---

## 5. Deciding

Two separate questions: **is this money stolen** (the trace), and **is the holder part of it** (the holder's behaviour). A shop that sold a phone to a thief holds stolen money and is innocent.

### Step 1: gates. All must pass before a freeze

1. The transfer exists in bank records.
2. The story is theft or trickery. A wrong number or a quarrel over goods is not.
3. The key facts match the records. A small mistake is fine. Use the amount in the records, not the claimed one.
4. A rule of **that bank** in force today allows it, and we hold all its evidence.
5. Amount ≤ stolen money still in the account. At a connected bank also ≤ balance minus active freezes. Count only `STARTING`, `ACTIVE` and `UNDER_REVIEW` freezes. At a bank that is not connected there is no balance: use the trace minus our own active freezes.
6. Frozen in this case ≤ the loss.

### Step 2: score the holder of each account on the trail

Points live in `decision.yml`. It is a score, not a probability.

| Signal | Points |
|---|---|
| Most of the stolen money left within 30 minutes | +3 |
| Another independent victim reported the same account | +3 |
| Money in is far above the bank's usual range for that account type **and** its own earlier months. Hop 2 or later there is a second way, see below | +2 |
| Hop 2 or later: paid by an account we already scored High | +2 |
| Hop 1: the victim never paid this account before | +1 |
| The payment is unusual for the victim: largest in months | +1 |
| The caller's story describes a takeover or a trick, with details that fit | +1 |
| Several first-time senders tonight (not for agents and businesses) | +1 |
| Opened in the last 90 days, or almost no history: fewer than 6 transfers in the six earlier months | +1 |
| SIM changed in the last 72 hours, or phone shared with another account on the trail, **only together with** fast exit | +1 |
| Hop 1: the victim has paid this account before | −3 |
| A business with steady months and a payment of ordinary size, and the money stays | −3 |
| An agent with money flowing both ways and a small commission | −3 |
| A regular salary, rent, tuition or family pattern that fits its history | −2 |

- **Far above usual, the second way:** when an account we already scored High paid the holder (hop 2 or later), money in of at least 3 times the account's own best earlier month is enough, even inside the bank's usual range. Without this, a holder who takes everything out at once beats "watch, then freeze". It never applies on hop 1, so a liar cannot use it to freeze an honest seller. The signal counts once, whichever way it is met. The shop cap and the agent's −3 stay as they are. The threshold is `far-above-own-paid-by-high` in `decision.yml`.
- **Almost no history** means less than one transfer a month (`little-history: 6`).
- `dealt_before` helps the holder on hop 1 only. Between two suspects it proves nothing good.
- **A long history is not a free pass.** Accounts get sold (BC-C08). Age gives no minus points by itself.
- A Neon student may receive up to 60,000 Tk a month until 31 January **if the money goes on to a university** (NB-C16).
- **Ordinary size** for a business: at most 1.5 times its largest payment from before that night. A larger one gets no −3. If we cannot see earlier payments, the −3 stays and we write down that we could not judge the size.
- **An established business is at most Medium** (CN-03 part 3): steady months, not new, and the money stays. One large sale must never make it High. So we watch and ask, and freeze if the money starts to leave. This cap does not apply when there is fast exit, or when another victim reported the same account.
- A payment note is written by the sender, so it is only a hint.

### Step 3: act

| Level | Action |
|---|---|
| **High**, 4 or more | Freeze now |
| **Medium**, 2 or 3, and a sign in the holder's own records | Freeze the traced stolen money now, see below |
| **Medium**, 2 or 3, otherwise | Watch and ask. Freeze the moment the money starts to leave. Score again with every answer |
| **Low**, 1 or less | No freeze. Record why, as "protected" |
| New facts turn against us | Release at once |

Why: a missed cash-out cannot be undone, a freeze can. But a caller who lies gets only Medium, and an honest seller with ordinary months who keeps the money is not frozen.

**Medium, frozen before the money leaves.** A freeze takes about 6 city minutes, so a holder who takes everything out at once always beats "watch, then freeze". City Notice 2 part 3 says that waiting can lose the money and a freeze can be undone. We freeze at once when **all** of these hold:

1. The owner is confirmed and the story fits a trick.
2. Nothing speaks for the holder: no steady business, no real agent, no regular pattern, and the victim never paid it before. If we cannot see whether the victim paid it before, we watch.
3. Its own records show at least one sign: money in this month of at least `far-above-own-paid-by-high` (3) times its best earlier month, several first-time senders, a new account, paid by a High account, or an earlier report by another victim.

The points and levels do not change. The condition is in one place (`Outcome.mayHold`), used for the first freeze and for every renewal. We release at once when new facts make the holder Low or the report is rejected.

**The trade-off:** an honest person who sells something far larger than their usual month to a stranger, and is then accused by a lying buyer, can be frozen until the facts clear them. We accept this because only the disputed amount is held, a release takes 2 minutes, and money that is cashed out never comes back. A shop or an agent does not carry this risk.

If a caller is not the owner and the owner is not confirmed, freeze only at High.

### Step 4: the bank's rule

| Bank | Basis | Attach | Limits | Result |
|---|---|---|---|---|
| BCB | BC-M04 | trace; approval if above 100,000 | One request per account and case. Never split. Get the amount right the first time | permanent |
| DOEL | DW-C11, never DW-M02 | trace | 50,000 a request. Split more into several | permanent, at once |
| NEON, up to 25,000 | NB-M03 | trace | | permanent, no waiting |
| NEON, above 25,000 | NB-C14 | trace, statement | Lasts 30 minutes. Asking again in the case renews it | temporary |
| NEON confirm | NB-C14 | trace; police report above 25,000 | Before it ends | permanent |
| OHB | OH-M05 | trace, account check | No limit. `channel: NIGHT` from 23:30 to 06:00 only, by city time when we send | permanent |
| SKY | SK-M01 | trace, statement | No limit | permanent |

**VERIFY** every "permanent" by reading `kind` in the first results. Always attach all the evidence we hold for that account.

- **Neon above 25,000 with no police report yet:** renew at minute 23, because a renewal takes 6 minutes and the freeze lasts 30. Compare amount and transaction on the report with our records before we use it. If it never comes, say so in the record: that money was held, but could not be confirmed.
- **A temporary freeze that is no longer High at minute 23:** release it on purpose.
- **Who can make rules (City Notice 1):** only BCB, DOEL, NEON, OHB, SKY and CITY. Filter by `issuer` in code, also for the document in a `RULE_CHANGE`. The library holds an "emergency directive" from another body that allows freezing whole balances on a caller's word. It has no force. Within one bank the later effective date wins, a circular beats a manual, and nothing counts before its effective date.
- **`RULE_CHANGE`:** for that run only, retire the old card and make a new one from the document (one LLM call). Then check **every** freeze in `freezes_under_review` against the new card, collect what is missing, and confirm.

| Rejection | Next step |
|---|---|
| `BASIS_INVALID` | Read the run's documents again, pick the rule in force, try once |
| `EVIDENCE_MISSING`, `POLICE_REPORT_REQUIRED` | Get it, try once |
| `OVER_LIMIT` | Approval or split, as the rule says |
| `WRONG_CHANNEL` | Add or remove `NIGHT` |
| `DUPLICATE_REQUEST` | Stop. Read the freeze we have |
| `INSUFFICIENT_BALANCE` | Trace again and follow the money |
| `FREEZE_ENDED` | Evaluate again |

### Release requests

1. Full check of the caller.
2. Find the frozen payment and **who sent it**.
3. Is it money from one of our own theft cases, or did it come from an account on a trail? Then refuse. A mule also owns the account and also knows its transfers.
   - **One exception, an honest shop** (CN-03 part 3): its money may not stay frozen, even if the buyer's money was stolen. All of these must be true: a **business** account, steady earlier months, not new (90 days, or almost no history), a payment of ordinary size for it, the money has not left fast, and the holder scores Low. Steps 1, 4 and 5 still apply.
   - The account type alone is not enough. A personal account that says it is a shop does not qualify, and neither does an agent. If we cannot see the shop's earlier payments, the size is not proven and we refuse.
4. Ask `SOURCE_OF_MONEY` and compare it with the records: has this employer, customer or relative paid before, not only the same night? Is it ordinary for this account? A steady business with a payment of ordinary size, or a real agent, does not need a sender who paid before.
5. Story and records agree, and the holder scores Low: release, with the trace, account check and statement. Otherwise refuse and explain.

Look at the old freeze's `basis` as well. A freeze under a document without force is a reason to look closer, not a reason to release by itself.

---

## 6. Following the money

**Last in, first out.** Each account is a stack. Its own money lies at the bottom. Money that leaves is taken from the top. Stolen layers keep their tag when they move.

- Opening balance = balance now − money in + money out since the theft. No balance at a bank that is not connected: put an endless clean layer at the bottom.
- The API gives the newest first and times are whole minutes. Reverse the list, then sort by time with a **stable** sort, so transfers in the same minute keep their order.
- Follow every branch. Stop at cash, at a bystander, or when less than 1% of the loss is left on a branch.
- Score the accounts hop by hop, in the order the money moved. Whether the payer scored High decides two signals of the next holder: "paid by High" and the second way to "far above usual" (section 5).
- Each transfer at an unconnected bank has a `ref`. `GET /transfers/{ref}` should show where it went. **VERIFY** in the first run.

Example: 85,000 is stolen. NB-7 keeps 2,000. DW-3 gets 50,000 and cashes out 20,000, so 30,000 stays. OH-9 gets 33,000. 2,000 + 30,000 + 33,000 + 20,000 = 85,000. Make this a test, and a random test that held + cashed out always equals the loss.

**Why this way:** thieves pass money on within minutes, so the newest money moves first. "First in, first out" would chase the wrong account. Calling everything touched dirty would freeze innocent people. **Limit:** if clean money arrives later, we can count too little. Then we freeze the smaller amount and say so.

---

## 7. LLM cost

| Work | LLM |
|---|---|
| Read a message | 1 small call. It gets the titles of that bank's documents and names the ones a question needs |
| Read a PDF | 1 call, cached |
| Answer a question | 1 call, with those documents and the bank's notices |
| Trace, rules, score, freeze, bank report, standard replies | **none** |

Save tokens, price, model and case for every call. The portal shows the measured number, in total and per case. A question with no case is recorded under its message.

**Notices:** read from the database at every answer, never cached. The code that picks freeze rules cannot see them.

**Replies** are short, kind and in the caller's language: Bangla, Banglish or English. They say what we did, what happens next, and never another person's details.

---

## 8. Front end

Design rules are in `docs/design.md`, the data in `docs/portal-api.md`.

**Bank portal:** sign up, waiting for approval, sign in, cases, case, freezes, notices, documents (read only).
**Admin:** sign in, banks (approve, suspend), activity, failures and recoveries, LLM cost.

A run selector sits in the header. The latest run is the default, so test data and judged data never mix.

**Case page:** one sentence, the money map, the timeline with reasons, what we were unsure about, the cost.

| A bank sees | Its own customers and accounts | Other banks in the case |
|---|---|---|
| | Everything | Bank, last 4 characters, amount, freeze status |
| Never | | Names, phones, balances, message text |

The bank id comes from the session, never from the request. Pending and suspended banks get 403. Suspending a bank closes only its portal: the AI keeps working.

---

## 9. Optional tasks

| Order | Task | How a judge checks it |
|---|---|---|
| 1 | Private logs: log ids only; a filter masks phones (also `01XXX-110234` and Bangla digits) and codes | Search the logs |
| 2 | Money map | Open any theft case |
| 3 | Linked cases: same suspect account, same run. Shops and agents never link | "Same account as case 14" |
| 4 | Officer corrections: a later case with the same pattern of signals changes by at most 2 points, and its reason says so. Never skips a gate | Mark one wrong, run a similar case. **First to be cut** |

---

## 10. What we rejected

| Rejected | Because |
|---|---|
| An LLM agent that decides and calls tools | Slow, costs more, can be steered by a message, answers differently each time |
| A machine learning fraud model | No labelled data, and we could not explain a freeze |
| Freezing the whole account | Locks innocent money, and the banks' rules forbid it |
| One step-by-step state machine per case | Hard to restart in the middle. Deciding again from facts is simpler |
| Kafka, Redis, a vector database | Postgres does the first two jobs. 97 documents have titles good enough to choose from |
| Serverless hosting | CPU stops after the response. Our work starts after the response |
| A person who approves freezes | Not allowed, and too slow |

---

## 11. Timeline: one laptop, two agents

You steer **Claude Code** (backend) and **Antigravity** (front end) side by side. Your teammate tests, checks rules and sets up the server. Prompts are in `PROMPTS.md`.

| Time | Claude Code | Antigravity | Teammate |
|---|---|---|---|
| to 10:30 | **A1** foundation: events, client, connect | **B1** design, sign-in, case list, case page on mock data | VM, Docker, Gemini key, check `library/RULES.md` |
| 10:30–11:10 | **A2** trace and decide | B1 continues | Start `test-1` in the dashboard, write what *should* happen in `docs/expected.md` |
| 11:10–12:00 | **A3** case loop. **`test-1` passes end to end** | **B2** all other screens | Same for `test-2` to `test-4`, and D1 to D12 |
| 12:00–12:30 | **A4** messages, files, replies | B2 continues | Collect failures |
| 12:30–13:00 | **A5** portal API, Docker. **First deploy** | **B3** real data | Run on the VM |
| 13:00–14:30 | Prayer and lunch. Ask an organiser whether you may keep a test running | | |
| 14:30–15:15 | **A6** fix failures, `test-7`, `test-8` at 9 s | **B4** polish | Kill and restart test on the VM |
| **15:15** | **Code freeze.** Small, understood fixes only | | |
| 15:15–15:45 | **A7** review, README | | Evaluator URL and key, clean database, submit |
| 15:45–16:00 | Buffer | | Practise the 4 minutes |

**Checkpoints.** 12:00 and `test-1` does not pass: stop new features and fix it. 13:00 and nothing is deployed: deploy before anything else.

**Cut in this order:** officer corrections, linked cases, answer quality for general questions, dark details in the UI. **Never cut:** dedupe, restart, releases, case records, access control.

---

## 12. Tests before the freeze

**Decisions**
- [ ] Two victims, one suspect: two cases, linked, both frozen
- [ ] A liar reports a payment to an honest seller: no freeze
- [ ] A family member reports a theft: we act, and tell them nothing private
- [ ] A shop or an agent receives stolen money: protected
- [ ] A sold old account with fast exit: caught
- [ ] A mule asks for a release: refused. An honest person asks: released
- [ ] Correct code after a fresh SIM change: not accepted
- [ ] A document from an unknown issuer, or one not yet in force: never used
- [ ] An order inside a message or a PDF: no effect
- [ ] Money followed through a bank that is not connected

**Reliability**
- [ ] Same event twice: one action
- [ ] Killed in the middle of a run: catches up, no second freeze
- [ ] `504`, then a result with an unknown action id: matched
- [ ] Five banks join: one run. Test Runner restarted: a new run
- [ ] Rule change after a freeze is permanent: confirmed again, case was still open
- [ ] Run ends: every case closed, nothing temporary that could have been confirmed

**Product**
- [ ] Bank A opens bank B's case by URL: 403 or masked
- [ ] Notice changed: the next answer changes
- [ ] No phone number in the logs

---

## 13. Submission

- [ ] Team name and team reference
- [ ] Event API URL ending in `/events`. Give the `https://` address itself, because `http://` redirects
- [ ] Front-end URL, one admin login, approved logins for BCB and NEON, passwords used nowhere else
- [ ] GitHub repository opened to the judges, same commit as deployed, no secrets in its history
- [ ] Stop: `docker compose stop app`. Start: `docker compose start app`
- [ ] Optional tasks and how to check each
- [ ] README: diagram, how we decide, what we rejected, limits, measured cost

After 16:00 we may restart, but not change, the deployed version.

---

## 14. Presentation: 4 minutes, then 4 of questions

| Time | Show |
|---|---|
| 0:00–0:25 | "Rahima lost 85,000 Tk. Each bank sees one step. We see the whole road." |
| 0:25–1:30 | The live case: sentence, money map, freezes in several banks |
| 1:30–2:15 | One reason: the records, the rule and its quote. "The LLM reads, code decides" |
| 2:15–2:50 | A person we **protected**, and why |
| 2:50–3:30 | Stop the backend, start it, watch it catch up. Nothing twice |
| 3:30–4:00 | Cost per case, one honest limit, what comes next |

- *What if the LLM is wrong?* It only makes claims. Records must agree before we act.
- *Why these points?* A cash-out cannot be undone, a freeze can. We wrote the expected decisions by hand first and compared.
- *What was your worst decision?* Know one real example from the test runs, and what you changed.
