-- Idempotent schema. Applied by the backend on every start (SchemaInitializer:
-- one transaction under an advisory lock) and by docker-entrypoint-initdb.d on an
-- empty volume. Every statement must stay safe to repeat.
CREATE TABLE IF NOT EXISTS users (
    user_id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    email text NOT NULL UNIQUE,
    password_hash text NOT NULL
);

CREATE TABLE IF NOT EXISTS analyses (
    analysis_id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    user_id bigint NOT NULL REFERENCES users(user_id),
    resume_text text NOT NULL CHECK (length(btrim(resume_text)) > 0),
    vacancy_text text NOT NULL CHECK (length(btrim(vacancy_text)) BETWEEN 1 AND 20000),
    result jsonb NOT NULL,
    score_source text NOT NULL,
    CHECK (score_source = 'random-v1'),
    created_at timestamptz NOT NULL DEFAULT now(),
    CHECK (jsonb_typeof(result) = 'object' AND result ? 'score'),
    CHECK (jsonb_typeof(result->'score') = 'number'),
    CHECK ((result->>'score')::numeric BETWEEN 0 AND 100),
    CHECK ((result->>'score')::numeric = trunc((result->>'score')::numeric))
);

CREATE INDEX IF NOT EXISTS analyses_owner_order
ON analyses(user_id, created_at DESC, analysis_id DESC);

-- Server-side sessions. Only the SHA-256 of the cookie value is stored.
-- Expired rows are kept for a while so that the API can answer token_expired.
CREATE TABLE IF NOT EXISTS sessions (
    token_hash text PRIMARY KEY CHECK (token_hash ~ '^[0-9a-f]{64}$'),
    user_id bigint NOT NULL REFERENCES users(user_id) ON DELETE CASCADE,
    created_at timestamptz NOT NULL,
    expires_at timestamptz NOT NULL,
    CHECK (expires_at > created_at)
);

CREATE INDEX IF NOT EXISTS sessions_expires_at ON sessions(expires_at);
