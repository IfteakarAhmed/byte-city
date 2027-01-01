# Portal API

Between our backend and our front end. JSON, camelCase. Money is whole Taka (integer). Times are ISO 8601; `at` is city time. LLM cost is in US dollars (number).

Session cookie, `HttpOnly`, `SameSite=Lax`. Every `POST`, `PUT` and `DELETE` needs the header `X-Requested-With: portal`. Errors: `{"error":"CODE","message":"..."}`.

| Status | Meaning |
|---|---|
| 401 `NOT_SIGNED_IN` | Go to sign in |
| 403 `PENDING`, `SUSPENDED` | Show that page |
| 403 `NOT_ALLOWED`, 404 `NOT_FOUND` | Not this bank's data |

The bank is always taken from the session. `run` is optional everywhere: the default is the latest run.

## Session
| Call | Body or answer |
|---|---|
| `POST /api/auth/signup` | `{bank, name, email, password}` → 201, `Me` with status `PENDING` |
| `POST /api/auth/login` | `{email, password}` → `Me` |
| `POST /api/auth/logout` | 204 |
| `GET /api/auth/me` | `Me` |

`Me`: `{"role":"BANK","name":"Nadia Islam","bank":"NEON","bankName":"Neon Bank","status":"APPROVED"}`. Role is `ADMIN` or `BANK`; an admin has `bank: null`. Status is `PENDING`, `APPROVED` or `SUSPENDED`.

Banks: `BCB` Byte City Bank, `DOEL` Doel Wallet, `NEON` Neon Bank, `OHB` Old Harbour Bank, `SKY` Skyline Bank.

## Runs
`GET /api/runs` → `[{"runKey":"r-7f2a-R-1-1","runId":"R-1","status":"RUNNING","startedAt":"...","endsAt":"...","cityNow":"...","secondsPerMinute":9,"caseCount":12}]`, newest first. Status is `JOINING`, `RUNNING` or `ENDED`.

## Cases
`GET /api/cases?run=&view=` with view `all`, `urgent`, `unsure`, `open`, `closed`. Bank users get only cases that involve their bank. Admins get all.

```json
{"summary":{"reported":310000,"frozen":204000,"moving":45000,"cashedOut":61000,"protectedCount":3,"openCount":4,"urgentCount":1,"unsureCount":2},
 "cases":[{"id":"K-4","runKey":"...","type":"THEFT","title":"85,000 Tk taken from BC-…1029","openedAt":"...","closedAt":null,
  "status":"ACTING","outcome":null,"urgent":true,"unsure":false,"reported":85000,"frozen":65000,"moving":0,"cashedOut":20000,
  "banks":["BCB","NEON","DOEL"],"lastStep":"Neon Bank froze 2,000 Tk","lastStepAt":"...","llmCost":0.0142}]}
```

- `type`: `THEFT`, `RELEASE`, `OTHER`.
- `status`: `CHECKING`, `ACTING`, `WAITING`, `CLOSED`.
- `outcome`: `RECOVERED`, `PARTIAL`, `LOST`, `REJECTED`, `DUPLICATE`, `RELEASED`, `RELEASE_REFUSED`.
- `urgent`: stolen money is still moving, or a temporary freeze ends within 10 city minutes.
- `unsure`: a decision scored Medium, or facts disagreed.

`GET /api/cases/{id}?run=` → the list fields, plus:

```json
{"sentence":"85,000 Tk was reported stolen. 65,000 Tk is frozen at three banks. 20,000 Tk was taken out as cash.",
 "caller":{"name":"Rahima Khatun","relation":"OWNER","message":"bhai amar account theke ...","files":[{"id":"F-3","name":"report.pdf","result":"MATCH","notes":["Amount matches"]}]},
 "map":{"nodes":[{"id":"n1","bank":"BCB","label":"BC-…1029","owner":"Rahima Khatun","role":"VICTIM","received":0,"held":0,"frozen":0,"level":null},
                 {"id":"n2","bank":"NEON","label":"NB-…4471","owner":null,"role":"SUSPECT","received":85000,"held":2000,"frozen":2000,"level":"HIGH"},
                 {"id":"n3","bank":"CASH","label":"Cash","owner":null,"role":"CASH","received":20000,"held":20000,"frozen":0,"level":null}],
        "edges":[{"from":"n1","to":"n2","amount":85000,"at":"...","ref":"TX-7043816"}]},
 "steps":[{"id":18,"at":"...","kind":"DECISION","title":"Freeze 2,000 Tk at Neon Bank","result":"Accepted, permanent","state":"DONE",
           "decision":{"level":"HIGH","score":6,"reason":"The money left within four minutes of arriving.",
             "signals":[{"text":"Most of the money left within 30 minutes","points":3}],
             "rule":{"documentId":"NB-M03","title":"Customer Protection Manual, 3rd edition","quote":"Up to and including 25,000 Tk, a trace is enough."},
             "evidence":[{"id":"TX-7043816","kind":"TRACE"}],"unsure":["The caller did not say how it happened"]}}],
 "freezes":[{"id":"FZ-1","bank":"NEON","account":"NB-…4471","amount":2000,"kind":"PERMANENT","status":"ACTIVE","endsAt":null}],
 "unsure":["..."],"linkedCases":[{"id":"K-9","reason":"Same receiving account"}],
 "replies":[{"at":"...","text":"..."}],"reportToBank":"...","llm":{"cost":0.0142,"calls":2},
 "correction":null}
```

- Step `kind`: `MESSAGE`, `LOOKUP`, `ASK`, `ANSWER`, `DECISION`, `ACTION`, `RESULT`, `RULE_CHANGE`, `RECOVERY`, `CLOSE`. `decision` is `null` on other kinds. Step `state`: `DONE`, `WAITING`, `FAILED`.
- Node `role`: `VICTIM`, `SUSPECT`, `BYSTANDER`, `CASH`. `level`: `HIGH`, `MEDIUM`, `LOW` or `null`. `held` is stolen money that is still there; `frozen` is part of it.
- File `result`: `MATCH`, `MISMATCH`, `UNREADABLE`. Caller `relation`: `OWNER`, `REPORTER`, `UNKNOWN`.
- **Masking:** for other banks' accounts `owner` is `null` and `label` shows only the last four characters. `caller` is `null` unless the customer wrote to this bank or owns an account here.

`POST /api/cases/{id}/correction?run=` `{"stepId":18,"note":"..."}` → 200, the correction.

`GET /api/freezes?run=` → `[{freeze fields, "caseId":"K-4","at":"..."}]`, this bank only.

## Notices (bank)
`GET /api/notices` → `[{"id":3,"title":"Thursday hours","body":"...","updatedAt":"..."}]`. `POST /api/notices` `{title, body}`, `PUT /api/notices/{id}`, `DELETE /api/notices/{id}`.

## Documents (read only)
`GET /api/documents` → `[{"id":"NB-C14","title":"...","kind":"CIRCULAR","issued":"2026-11-20","effective":"2026-12-01","state":"IN_FORCE","usedForFreezes":true}]`. `kind`: `MANUAL`, `CIRCULAR`, `NOTICE`. `state`: `IN_FORCE`, `REPLACED`, `NOT_YET`, `NO_FORCE`. A bank sees its own documents and the City Banking Office's. `GET /api/documents/{id}` adds `text` (Markdown).

## Admin
| Call | Answer |
|---|---|
| `GET /api/admin/banks` | `[{"bank":"NEON","name":"Neon Bank","status":"PENDING","officer":"Nadia Islam","email":"...","requestedAt":"...","cases":5}]`. Status can also be `NOT_JOINED` |
| `POST /api/admin/banks/{bank}/approve`, `/suspend` | the bank |
| `GET /api/admin/activity?run=` | `[{"at":"...","caseId":"K-4","bank":"NEON","text":"Froze 2,000 Tk"}]`, newest first, 200 at most |
| `GET /api/admin/health?run=` | `{"duplicatesIgnored":4,"eventsRecovered":11,"bankDownRetries":3,"unknownResolved":2,"restarts":1,"failures":[{"at":"...","caseId":"K-4","bank":"DOEL","what":"Doel Wallet did not answer","state":"RECOVERED","next":"Found the request, no second freeze"}]}`. State: `RECOVERED`, `RETRYING`, `FAILED` |
| `GET /api/admin/costs?run=` | `{"total":0.41,"calls":52,"perCase":0.011,"byPurpose":[{"purpose":"READ_MESSAGE","calls":31,"cost":0.19}],"cases":[{"id":"K-4","calls":2,"cost":0.0142}]}` |
