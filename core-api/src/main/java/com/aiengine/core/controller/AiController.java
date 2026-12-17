package com.aiengine.core.controller;

import com.aiengine.core.client.AiWorkerClient;
import com.aiengine.core.config.RequestContext;
import com.aiengine.core.dto.AnalyzeRequest;
import com.aiengine.core.dto.AnalyzeResponse;
import com.aiengine.core.dto.StreamRequest;
import com.aiengine.core.repository.AiRequestRepository;
import jakarta.validation.Valid;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.List;
import java.util.concurrent.TimeUnit;

@RestController
@RequestMapping("/api/v1/ai")
public class AiController {

    private static final Logger log = LoggerFactory.getLogger(AiController.class);

    private final AiWorkerClient aiWorkerClient;
    private final AiRequestRepository repository;

    public AiController(AiWorkerClient aiWorkerClient, AiRequestRepository repository) {
        this.aiWorkerClient = aiWorkerClient;
        this.repository = repository;
    }

    @PostMapping("/analyze")
    public ResponseEntity<AnalyzeResponse> analyze(@Valid @RequestBody AnalyzeRequest request) {
        String requestId = RequestContext.currentRequestId();
        long startNanos = System.nanoTime();
        log.info("[{}] POST /api/v1/ai/analyze provider={}", requestId, request.provider());

        try {
            AnalyzeResponse response = aiWorkerClient.analyze(request);
            int totalLatencyMs = elapsedMs(startNanos);

            repository.saveSuccess(
                    requestId,
                    "/api/v1/ai/analyze",
                    response.provider(),
                    response.model(),
                    totalLatencyMs,
                    response.promptTokens(),
                    response.completionTokens()
            );

            return ResponseEntity.ok(response);
        } catch (Exception ex) {
            int totalLatencyMs = elapsedMs(startNanos);
            repository.saveFailure(
                    requestId,
                    "/api/v1/ai/analyze",
                    request.provider(),
                    totalLatencyMs,
                    ex.getMessage()
            );
            throw ex;
        }
    }

    @PostMapping(value = "/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter stream(@Valid @RequestBody StreamRequest request) {
        String requestId = RequestContext.currentRequestId();
        long startNanos = System.nanoTime();
        log.info("[{}] POST /api/v1/ai/stream provider={}", requestId, request.provider());

        // 60s emitter timeout gives headroom above Python's 30s & RestClient's 45s timeouts
        SseEmitter emitter = new SseEmitter(60_000L);

        Thread.startVirtualThread(() -> {
            try {
                aiWorkerClient.stream(request, requestId, dataLine -> {
                    try {
                        emitter.send(SseEmitter.event().data(dataLine, MediaType.TEXT_PLAIN));
                    } catch (IOException ioEx) {
                        throw new UncheckedIOException(ioEx);
                    }
                });

                int totalLatencyMs = elapsedMs(startNanos);
                repository.saveSuccess(
                        requestId,
                        "/api/v1/ai/stream",
                        request.provider() != null ? request.provider() : "default",
                        null,
                        totalLatencyMs,
                        0,
                        0
                );
                emitter.complete();
            } catch (Exception ex) {
                int totalLatencyMs = elapsedMs(startNanos);
                log.error("[{}] Stream failed after {}ms: {}", requestId, totalLatencyMs, ex.getMessage());
                repository.saveFailure(
                        requestId,
                        "/api/v1/ai/stream",
                        request.provider(),
                        totalLatencyMs,
                        ex.getMessage()
                );
                emitter.completeWithError(ex);
            }
        });

        return emitter;
    }

    @GetMapping("/requests")
    public List<AiRequestRepository.AiRequestLog> recentRequests(
            @RequestParam(defaultValue = "20") int limit
    ) {
        int safeLimit = Math.clamp(limit, 1, 100);
        return repository.findRecent(safeLimit);
    }

    private static int elapsedMs(long startNanos) {
        return (int) TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startNanos);
    }
}
