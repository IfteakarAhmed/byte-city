-- Reported transfers that exist in bank records. A transfer never changes, so it is read once.
CREATE TABLE case_thefts (
    run_key      text NOT NULL,
    case_id      bigint NOT NULL REFERENCES cases (id),
    ref          text NOT NULL,
    at           timestamptz NOT NULL,
    amount       bigint NOT NULL,
    from_account text NOT NULL,
    from_bank    text NOT NULL,
    to_account   text NOT NULL,
    to_bank      text NOT NULL,
    victim_id    text NOT NULL,
    PRIMARY KEY (run_key, case_id, ref)
);

-- renewed_at: when the bank last accepted it. ends_at: only for a temporary freeze.
-- refs: the transfers the request was based on.
ALTER TABLE freezes ADD COLUMN renewed_at timestamptz;
ALTER TABLE freezes ADD COLUMN ends_at timestamptz;
ALTER TABLE freezes ADD COLUMN ended_at timestamptz;
ALTER TABLE freezes ADD COLUMN refs jsonb NOT NULL DEFAULT '[]';

ALTER TABLE case_accounts ADD COLUMN bank text;

-- One step per thing that happened. Its result and state are filled in when the answer comes.
ALTER TABLE case_steps ADD COLUMN step_key text;
CREATE UNIQUE INDEX case_steps_key ON case_steps (run_key, case_id, step_key);

ALTER TABLE cases ADD COLUMN message_to_caller text;
ALTER TABLE cases ADD COLUMN report_to_bank text;
ALTER TABLE cases ADD COLUMN evaluated_at timestamptz;

-- Progress notes to the caller, saved before they are sent.
CREATE TABLE replies (
    id         bigserial PRIMARY KEY,
    run_key    text NOT NULL,
    case_id    bigint NOT NULL REFERENCES cases (id),
    intent_key text NOT NULL,
    message_id text NOT NULL,
    text       text NOT NULL,
    state      text NOT NULL DEFAULT 'PLANNED' CHECK (state IN ('PLANNED', 'DONE', 'REJECTED')),
    at         timestamptz,
    UNIQUE (run_key, case_id, intent_key)
);
