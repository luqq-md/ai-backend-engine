package com.aiengine.core.controller;

import com.aiengine.core.cache.PromptCacheService;
import com.aiengine.core.client.AiWorkerClient;
import com.aiengine.core.config.RequestContext;
import com.aiengine.core.dto.AnalyzeRequest;
import com.aiengine.core.dto.AnalyzeResponse;
import com.aiengine.core.dto.StreamRequest;
import com.aiengine.core.repository.AiRequestRepository;
import com.aiengine.core.repository.AiRequestRepository.AiRequestLog;
import com.aiengine.core.service.ResilientAiService;
import jakarta.validation.Valid;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.concurrent.TimeUnit;

@RestController
@RequestMapping("/api/v1/ai")
public class AiController {

    private static final Logger log = LoggerFactory.getLogger(AiController.class);
    private static final String ANALYZE_ENDPOINT = "/api/v1/ai/analyze";
    private static final String STREAM_ENDPOINT = "/api/v1/ai/stream";

    private final AiWorkerClient aiWorkerClient;
    private final AiRequestRepository repository;
    private final PromptCacheService promptCacheService;
    private final ResilientAiService resilientAiService;

    public AiController(
            AiWorkerClient aiWorkerClient,
            AiRequestRepository repository,
            PromptCacheService promptCacheService,
            ResilientAiService resilientAiService
    ) {
        this.aiWorkerClient = aiWorkerClient;
        this.repository = repository;
        this.promptCacheService = promptCacheService;
        this.resilientAiService = resilientAiService;
    }

    @PostMapping("/analyze")
    public ResponseEntity<AnalyzeResponse> analyze(
            @Valid @RequestBody AnalyzeRequest request,
            @RequestHeader(value = "Cache-Control", required = false) String cacheControl
    ) {
        String requestId = RequestContext.currentRequestId();
        long startNanos = System.nanoTime();
        boolean bypassCache = cacheControl != null
                && cacheControl.toLowerCase(Locale.ROOT).contains("no-cache");

        log.info("[{}] POST {} provider={} bypassCache={}",
                requestId, ANALYZE_ENDPOINT, request.provider(), bypassCache);

        // Stage 1: Check Redis prompt cache (unless client requested no-cache)
        if (!bypassCache) {
            Optional<AnalyzeResponse> cached = promptCacheService.get(request);
            if (cached.isPresent()) {
                AnalyzeResponse hit = cached.get();
                int totalLatencyMs = elapsedMs(startNanos);

                repository.saveSuccess(
                        requestId,
                        ANALYZE_ENDPOINT,
                        hit.provider(),
                        hit.model(),
                        totalLatencyMs,
                        0,
                        0,
                        true,
                        false
                );

                log.info("[{}] Cache HIT latencyMs={}", requestId, totalLatencyMs);
                return ResponseEntity.ok()
                        .header("X-Cache", "HIT")
                        .header("X-Fallback-Used", "false")
                        .body(hit);
            }
        }

        // Stage 2: Cache MISS or BYPASS -> resilient Primary -> Fallback execution
        try {
            ResilientAiService.AiExecutionResult result = resilientAiService.analyze(request);
            AnalyzeResponse response = result.response();
            boolean fallbackUsed = result.fallbackUsed();
            int totalLatencyMs = elapsedMs(startNanos);

            // Never cache fallback answers under the primary provider's cache key
            if (!fallbackUsed && isCacheable(response)) {
                promptCacheService.put(request, response);
            }

            repository.saveSuccess(
                    requestId,
                    ANALYZE_ENDPOINT,
                    response.provider(),
                    response.model(),
                    totalLatencyMs,
                    response.promptTokens(),
                    response.completionTokens(),
                    false,
                    fallbackUsed
            );

            String cacheStatus = bypassCache ? "BYPASS" : "MISS";
            log.info("[{}] Analyze SUCCESS provider={} model={} latencyMs={} cache={} fallbackUsed={}",
                    requestId, response.provider(), response.model(), totalLatencyMs, cacheStatus, fallbackUsed);

            return ResponseEntity.ok()
                    .header("X-Cache", cacheStatus)
                    .header("X-Fallback-Used", String.valueOf(fallbackUsed))
                    .body(response);

        } catch (Exception ex) {
            int totalLatencyMs = elapsedMs(startNanos);
            repository.saveFailure(requestId, ANALYZE_ENDPOINT, request.provider(), totalLatencyMs, ex.getMessage());
            throw ex;
        }
    }

    @PostMapping(value = "/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter stream(@Valid @RequestBody StreamRequest request) {
        String requestId = RequestContext.currentRequestId();
        long startNanos = System.nanoTime();
        SseEmitter emitter = new SseEmitter(60_000L);

        log.info("[{}] POST {} provider={}", requestId, STREAM_ENDPOINT, request.provider());

        Thread.startVirtualThread(() -> {
            try {
                aiWorkerClient.stream(request, requestId, data -> {
                    try {
                        emitter.send(SseEmitter.event().data(data));
                    } catch (IOException e) {
                        throw new UncheckedIOException(e);
                    }
                });

                int totalLatencyMs = elapsedMs(startNanos);
                repository.saveSuccess(
                        requestId,
                        STREAM_ENDPOINT,
                        request.provider() != null ? request.provider() : "gemini",
                        "stream",
                        totalLatencyMs,
                        0,
                        0,
                        false,
                        false
                );
                emitter.complete();
            } catch (Exception ex) {
                int totalLatencyMs = elapsedMs(startNanos);
                repository.saveFailure(requestId, STREAM_ENDPOINT, request.provider(), totalLatencyMs, ex.getMessage());
                emitter.completeWithError(ex);
            }
        });

        return emitter;
    }

    @GetMapping("/requests")
    public List<AiRequestLog> recentRequests(@RequestParam(defaultValue = "20") int limit) {
        int safeLimit = Math.clamp(limit, 1, 100);
        return repository.findRecent(safeLimit);
    }

    private static boolean isCacheable(AnalyzeResponse response) {
        return response != null
                && response.analysis() != null
                && response.analysis().summary() != null
                && !response.analysis().summary().isBlank();
    }

    private static int elapsedMs(long startNanos) {
        return (int) TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startNanos);
    }
}
