-- Portal sessions, login throttling, and case view metadata for the portal API.

CREATE TABLE portal_sessions (
    token_hash   text PRIMARY KEY,
    run_key      text NOT NULL DEFAULT '',
    user_id      bigint NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    created_at   timestamptz NOT NULL DEFAULT now(),
    expires_at   timestamptz NOT NULL,
    last_seen_at timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX portal_sessions_user ON portal_sessions (user_id);

CREATE TABLE login_attempts (
    id           bigserial PRIMARY KEY,
    run_key      text NOT NULL DEFAULT '',
    bucket       text NOT NULL,
    attempted_at timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX login_attempts_bucket ON login_attempts (bucket, attempted_at);

CREATE TABLE case_flows (
    run_key      text NOT NULL,
    case_id      bigint NOT NULL REFERENCES cases (id),
    ref          text NOT NULL,
    from_account text NOT NULL,
    to_account   text NOT NULL,
    to_bank      text,
    amount       bigint NOT NULL,
    at           timestamptz NOT NULL,
    PRIMARY KEY (run_key, case_id, ref, from_account, to_account)
);

ALTER TABLE case_accounts ADD COLUMN owner text;
ALTER TABLE case_accounts ADD COLUMN account_type text;
ALTER TABLE case_accounts ADD COLUMN received bigint NOT NULL DEFAULT 0;
ALTER TABLE case_accounts ADD COLUMN held bigint NOT NULL DEFAULT 0;
ALTER TABLE case_accounts ADD COLUMN level text;

ALTER TABLE cases ADD COLUMN cashed_out bigint NOT NULL DEFAULT 0;
ALTER TABLE cases ADD COLUMN out_of_sight bigint NOT NULL DEFAULT 0;
ALTER TABLE cases ADD COLUMN caller_relation text;

ALTER TABLE decisions ADD COLUMN reason text;
