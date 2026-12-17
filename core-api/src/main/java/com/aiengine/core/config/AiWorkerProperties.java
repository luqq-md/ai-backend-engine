package com.aiengine.core.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "ai.worker")
public record AiWorkerProperties(
        String baseUrl,
        int connectTimeoutMs,
        int readTimeoutMs
) {
}
