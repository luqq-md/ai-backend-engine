CREATE TABLE IF NOT EXISTS ai_requests (
                                           id                BIGSERIAL PRIMARY KEY,
                                           request_id        VARCHAR(64) NOT NULL UNIQUE,
    endpoint          VARCHAR(64) NOT NULL,
    provider          VARCHAR(32),
    model             VARCHAR(100),
    status            VARCHAR(20) NOT NULL,
    latency_ms        INTEGER,
    prompt_tokens     INTEGER DEFAULT 0,
    completion_tokens INTEGER DEFAULT 0,
    error_message     TEXT,
    created_at        TIMESTAMPTZ NOT NULL DEFAULT NOW()
    );

CREATE INDEX IF NOT EXISTS idx_ai_requests_created_at ON ai_requests (created_at DESC);
CREATE INDEX IF NOT EXISTS idx_ai_requests_status ON ai_requests (status);

