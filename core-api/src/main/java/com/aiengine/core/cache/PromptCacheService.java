package com.aiengine.core.cache;

import com.aiengine.core.config.CacheProperties;
import com.aiengine.core.dto.AnalyzeRequest;
import com.aiengine.core.dto.AnalyzeResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;
import tools.jackson.databind.json.JsonMapper;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.util.HexFormat;
import java.util.Locale;
import java.util.Optional;

@Service
public class PromptCacheService {

    private static final Logger log = LoggerFactory.getLogger(PromptCacheService.class);
    private static final String KEY_PREFIX = "cache:ai:analyze:v1:";

    private final StringRedisTemplate redisTemplate;
    private final JsonMapper jsonMapper;
    private final CacheProperties props;

    public PromptCacheService(
            StringRedisTemplate redisTemplate,
            JsonMapper jsonMapper,
            CacheProperties props
    ) {
        this.redisTemplate = redisTemplate;
        this.jsonMapper = jsonMapper;
        this.props = props;
    }

    public Optional<AnalyzeResponse> get(AnalyzeRequest request) {
        if (!props.enabled()) {
            return Optional.empty();
        }

        String key = buildCacheKey(request);
        try {
            String cachedJson = redisTemplate.opsForValue().get(key);
            if (cachedJson == null || cachedJson.isBlank()) {
                return Optional.empty();
            }
            AnalyzeResponse response = jsonMapper.readValue(cachedJson, AnalyzeResponse.class);
            return Optional.of(response);
        } catch (Exception ex) {
            // Fail-open: if Redis is down or cached JSON can't parse, act like a normal cache miss
            log.warn("Prompt cache GET failed for key={} (continuing without cache): {}", key, ex.getMessage());
            return Optional.empty();
        }
    }

    public void put(AnalyzeRequest request, AnalyzeResponse response) {
        if (!props.enabled()) {
            return;
        }

        String key = buildCacheKey(request);
        try {
            String json = jsonMapper.writeValueAsString(response);
            redisTemplate.opsForValue().set(key, json, Duration.ofSeconds(props.ttlSeconds()));
        } catch (Exception ex) {
            // Fail-open: never break a successful AI response just because caching failed
            log.warn("Prompt cache PUT failed for key={}: {}", key, ex.getMessage());
        }
    }

    String buildCacheKey(AnalyzeRequest request) {
        String normalizedProvider = (request.provider() == null || request.provider().isBlank())
                ? "default"
                : request.provider().trim().toLowerCase(Locale.ROOT);

        String normalizedText = request.text()
                .trim()
                .replaceAll("\\s+", " ")
                .toLowerCase(Locale.ROOT);

        return KEY_PREFIX + normalizedProvider + ":" + sha256Hex(normalizedText);
    }

    private static String sha256Hex(String input) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hashBytes = digest.digest(input.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(hashBytes);
        } catch (NoSuchAlgorithmException ex) {
            // SHA-256 is guaranteed to exist in every standard JVM
            throw new IllegalStateException("SHA-256 algorithm unavailable", ex);
        }
    }
}
