ALTER TABLE ai_requests
    ADD COLUMN IF NOT EXISTS cache_hit     BOOLEAN NOT NULL DEFAULT FALSE,
    ADD COLUMN IF NOT EXISTS fallback_used BOOLEAN NOT NULL DEFAULT FALSE;

CREATE INDEX IF NOT EXISTS idx_ai_requests_cache_hit ON ai_requests (cache_hit);