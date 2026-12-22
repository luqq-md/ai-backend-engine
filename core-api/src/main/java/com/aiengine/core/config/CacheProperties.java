package com.aiengine.core.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "ai.cache")
public record CacheProperties(
        boolean enabled,
        long ttlSeconds
) {
}
