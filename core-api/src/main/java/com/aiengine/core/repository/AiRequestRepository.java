package com.aiengine.core.repository;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.sql.Types;
import java.time.OffsetDateTime;
import java.util.List;

@Repository
public class AiRequestRepository {

    private static final Logger log = LoggerFactory.getLogger(AiRequestRepository.class);

    private final JdbcClient jdbcClient;

    public AiRequestRepository(JdbcClient jdbcClient) {
        this.jdbcClient = jdbcClient;
    }

    public record AiRequestLog(
            long id,
            String requestId,
            String endpoint,
            String provider,
            String model,
            String status,
            Integer latencyMs,
            Integer promptTokens,
            Integer completionTokens,
            boolean cacheHit,
            boolean fallbackUsed,
            String errorMessage,
            OffsetDateTime createdAt
    ) {
    }

    public void saveSuccess(
            String requestId,
            String endpoint,
            String provider,
            String model,
            int latencyMs,
            int promptTokens,
            int completionTokens,
            boolean cacheHit,
            boolean fallbackUsed
    ) {
        jdbcClient.sql("""
                INSERT INTO ai_requests
                    (request_id, endpoint, provider, model, status, latency_ms,
                     prompt_tokens, completion_tokens, cache_hit, fallback_used)
                VALUES
                    (:requestId, :endpoint, :provider, :model, 'SUCCESS', :latencyMs,
                     :promptTokens, :completionTokens, :cacheHit, :fallbackUsed)
                """)
                .param("requestId", requestId, Types.VARCHAR)
                .param("endpoint", endpoint, Types.VARCHAR)
                .param("provider", provider, Types.VARCHAR)
                .param("model", model, Types.VARCHAR)
                .param("latencyMs", latencyMs, Types.INTEGER)
                .param("promptTokens", promptTokens, Types.INTEGER)
                .param("completionTokens", completionTokens, Types.INTEGER)
                .param("cacheHit", cacheHit, Types.BOOLEAN)
                .param("fallbackUsed", fallbackUsed, Types.BOOLEAN)
                .update();
    }

    public void saveFailure(
            String requestId,
            String endpoint,
            String provider,
            int latencyMs,
            String errorMessage
    ) {
        try {
            jdbcClient.sql("""
                    INSERT INTO ai_requests
                        (request_id, endpoint, provider, status, latency_ms, error_message)
                    VALUES
                        (:requestId, :endpoint, :provider, 'FAILED', :latencyMs, :errorMessage)
                    """)
                    .param("requestId", requestId, Types.VARCHAR)
                    .param("endpoint", endpoint, Types.VARCHAR)
                    .param("provider", provider, Types.VARCHAR)
                    .param("latencyMs", latencyMs, Types.INTEGER)
                    .param("errorMessage", errorMessage, Types.VARCHAR)
                    .update();
        } catch (Exception dbEx) {
            // Never let an audit-log DB hiccup hide the real upstream error
            log.warn("[{}] Failed to record failure row in ai_requests: {}", requestId, dbEx.getMessage());
        }
    }
    public List<AiRequestLog> findRecent(int limit) {
        return jdbcClient.sql("""
                SELECT id, request_id, endpoint, provider, model, status,
                       latency_ms, prompt_tokens, completion_tokens,
                       cache_hit, fallback_used, error_message, created_at
                FROM ai_requests
                ORDER BY created_at DESC
                LIMIT :limit
                """)
                .param("limit", limit, Types.INTEGER)
                .query(AiRequestLog.class)
                .list();
    }
}
