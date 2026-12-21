package com.aiengine.core.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "ai.rate-limit")
public record RateLimitProperties(
        boolean enabled,
        int maxRequests,
        int windowSeconds
) {
}
