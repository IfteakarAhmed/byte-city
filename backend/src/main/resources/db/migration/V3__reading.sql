-- What was read out of a message or an answer. Read once, then it is a saved fact.
CREATE TABLE readings (
    run_key text NOT NULL,
    ref     text NOT NULL,
    result  jsonb NOT NULL,
    at      timestamptz NOT NULL DEFAULT now(),
    PRIMARY KEY (run_key, ref)
);

-- Model answers by content hash. They belong to no run, so a rerun costs no new call.
CREATE TABLE llm_cache (
    run_key  text NOT NULL DEFAULT '',
    hash     text NOT NULL,
    provider text NOT NULL,
    model    text NOT NULL,
    result   jsonb NOT NULL,
    at       timestamptz NOT NULL DEFAULT now(),
    PRIMARY KEY (run_key, hash)
);

-- Requests per model and day, so a restart does not forget a used-up free tier.
CREATE TABLE llm_quota (
    run_key   text NOT NULL DEFAULT '',
    model     text NOT NULL,
    day       date NOT NULL,
    used      int NOT NULL DEFAULT 0,
    exhausted boolean NOT NULL DEFAULT false,
    PRIMARY KEY (run_key, model, day)
);

ALTER TABLE llm_calls ADD COLUMN provider text NOT NULL DEFAULT '';
ALTER TABLE llm_calls ADD COLUMN ok boolean NOT NULL DEFAULT true;

-- A question or a court order gets one reply and no case.
ALTER TABLE replies ALTER COLUMN case_id DROP NOT NULL;
CREATE UNIQUE INDEX replies_without_case ON replies (run_key, message_id, intent_key) WHERE case_id IS NULL;
