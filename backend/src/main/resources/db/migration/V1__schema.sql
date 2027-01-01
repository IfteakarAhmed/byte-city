CREATE TABLE runs (
    run_key            text PRIMARY KEY,
    city_url           text NOT NULL,
    run_id             text NOT NULL,
    generation         int  NOT NULL,
    status             text NOT NULL DEFAULT 'JOINING',
    starts_at          timestamptz,
    ends_at            timestamptz,
    seconds_per_minute int,
    city_anchor        timestamptz,
    real_anchor        timestamptz,
    created_at         timestamptz NOT NULL DEFAULT now(),
    UNIQUE (city_url, run_id, generation)
);

-- Also the work queue: a row with processed_at null is waiting for a worker.
CREATE TABLE inbox_events (
    id           bigserial PRIMARY KEY,
    run_key      text NOT NULL,
    n            bigint NOT NULL,
    kind         text NOT NULL,
    payload      jsonb NOT NULL,
    received_at  timestamptz NOT NULL DEFAULT now(),
    processed_at timestamptz,
    attempts     int NOT NULL DEFAULT 0,
    next_try_at  timestamptz NOT NULL DEFAULT now(),
    UNIQUE (run_key, n)
);
CREATE INDEX inbox_waiting ON inbox_events (next_try_at) WHERE processed_at IS NULL;

CREATE TABLE banks (
    run_key      text NOT NULL,
    bank         text NOT NULL,
    token        text NOT NULL,
    connected_at timestamptz,
    failed_code  text,
    PRIMARY KEY (run_key, bank)
);

CREATE TABLE cases (
    id           bigserial PRIMARY KEY,
    run_key      text NOT NULL,
    city_case_id text,
    type         text,
    status       text NOT NULL DEFAULT 'CHECKING',
    outcome      text,
    opened_at    timestamptz NOT NULL DEFAULT now(),
    closed_at    timestamptz
);
CREATE INDEX cases_run ON cases (run_key);

CREATE TABLE case_messages (
    run_key    text NOT NULL,
    message_id text NOT NULL,
    case_id    bigint NOT NULL REFERENCES cases (id),
    in_city    boolean NOT NULL DEFAULT false,
    PRIMARY KEY (run_key, message_id)
);

CREATE TABLE case_accounts (
    run_key    text NOT NULL,
    case_id    bigint NOT NULL REFERENCES cases (id),
    account_id text NOT NULL,
    role       text NOT NULL CHECK (role IN ('VICTIM', 'SUSPECT', 'BYSTANDER')),
    PRIMARY KEY (run_key, case_id, account_id)
);

CREATE TABLE case_steps (
    id      bigserial PRIMARY KEY,
    run_key text NOT NULL,
    case_id bigint NOT NULL REFERENCES cases (id),
    at      timestamptz NOT NULL,
    kind    text NOT NULL,
    title   text NOT NULL,
    result  text,
    state   text NOT NULL DEFAULT 'DONE'
);

CREATE TABLE decisions (
    id          bigserial PRIMARY KEY,
    run_key     text NOT NULL,
    case_id     bigint NOT NULL REFERENCES cases (id),
    step_id     bigint REFERENCES case_steps (id),
    action      text NOT NULL,
    account_id  text,
    amount      bigint,
    level       text,
    score       int,
    signals     jsonb NOT NULL DEFAULT '[]',
    document_id text,
    quote       text,
    evidence    jsonb NOT NULL DEFAULT '[]',
    unsure      jsonb NOT NULL DEFAULT '[]',
    decided_at  timestamptz NOT NULL
);

CREATE TABLE actions (
    id               bigserial PRIMARY KEY,
    run_key          text NOT NULL,
    case_id          bigint NOT NULL REFERENCES cases (id),
    intent_key       text NOT NULL,
    type             text NOT NULL,
    request          jsonb NOT NULL,
    idempotency_key  text NOT NULL UNIQUE,
    state            text NOT NULL DEFAULT 'PLANNED'
                     CHECK (state IN ('PLANNED', 'SENT', 'DONE', 'REJECTED', 'UNKNOWN')),
    action_id        text,
    ready_at         timestamptz,
    city_sent_at     timestamptz,
    attempts         int NOT NULL DEFAULT 0,
    next_try_at      timestamptz NOT NULL DEFAULT now(),
    uncertain        boolean NOT NULL DEFAULT false,
    received_by_bank boolean NOT NULL DEFAULT false,
    checks_action    bigint REFERENCES actions (id),
    reason           text,
    result           jsonb,
    created_at       timestamptz NOT NULL DEFAULT now(),
    UNIQUE (run_key, case_id, intent_key)
);
CREATE UNIQUE INDEX actions_city_id ON actions (run_key, action_id);

CREATE TABLE freezes (
    run_key    text NOT NULL,
    freeze_id  text NOT NULL,
    case_id    bigint NOT NULL REFERENCES cases (id),
    account_id text NOT NULL,
    amount     bigint NOT NULL,
    kind       text,
    basis      text,
    status     text NOT NULL,
    frozen_at  timestamptz,
    PRIMARY KEY (run_key, freeze_id)
);

CREATE TABLE timers (
    run_key  text NOT NULL,
    case_id  bigint NOT NULL REFERENCES cases (id),
    name     text NOT NULL,
    due_at   timestamptz NOT NULL,
    fired_at timestamptz,
    PRIMARY KEY (run_key, case_id, name)
);

CREATE TABLE run_rules (
    run_key   text NOT NULL,
    bank      text NOT NULL,
    withdrawn text NOT NULL,
    document  jsonb NOT NULL,
    card      jsonb,
    PRIMARY KEY (run_key, withdrawn)
);

CREATE TABLE files_read (
    run_key text NOT NULL,
    file_id text NOT NULL,
    sha256  text NOT NULL,
    result  jsonb,
    PRIMARY KEY (run_key, file_id)
);

-- Notices and users belong to no run. They keep run_key = '' so every table has it.
CREATE TABLE notices (
    id         bigserial PRIMARY KEY,
    run_key    text NOT NULL DEFAULT '',
    bank       text NOT NULL,
    title      text NOT NULL,
    body       text NOT NULL,
    updated_at timestamptz NOT NULL DEFAULT now()
);

CREATE TABLE users (
    id            bigserial PRIMARY KEY,
    run_key       text NOT NULL DEFAULT '',
    role          text NOT NULL,
    bank          text,
    name          text NOT NULL,
    email         text NOT NULL UNIQUE,
    password_hash text NOT NULL,
    status        text NOT NULL,
    created_at    timestamptz NOT NULL DEFAULT now()
);

CREATE TABLE corrections (
    id         bigserial PRIMARY KEY,
    run_key    text NOT NULL,
    case_id    bigint NOT NULL REFERENCES cases (id),
    step_id    bigint REFERENCES case_steps (id),
    note       text NOT NULL,
    created_at timestamptz NOT NULL DEFAULT now()
);

CREATE TABLE llm_calls (
    id         bigserial PRIMARY KEY,
    run_key    text NOT NULL,
    case_id    bigint REFERENCES cases (id),
    message_id text,
    purpose    text NOT NULL,
    model      text NOT NULL,
    tokens_in  int NOT NULL,
    tokens_out int NOT NULL,
    cost       numeric(12, 6) NOT NULL,
    at         timestamptz NOT NULL DEFAULT now()
);

CREATE TABLE counters (
    run_key text NOT NULL,
    name    text NOT NULL,
    value   bigint NOT NULL DEFAULT 0,
    PRIMARY KEY (run_key, name)
);
