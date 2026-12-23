package com.aiengine.core.service;

import com.aiengine.core.client.AiWorkerClient;
import com.aiengine.core.dto.AnalyzeRequest;
import com.aiengine.core.dto.AnalyzeResponse;
import io.github.resilience4j.circuitbreaker.annotation.CircuitBreaker;
import io.github.resilience4j.retry.annotation.Retry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

@Service
public class LlmProviderGateway {

    private static final Logger log = LoggerFactory.getLogger(LlmProviderGateway.class);

    private final AiWorkerClient aiWorkerClient;

    public LlmProviderGateway(AiWorkerClient aiWorkerClient) {
        this.aiWorkerClient = aiWorkerClient;
    }

    @CircuitBreaker(name = "geminiAnalyze")
    @Retry(name = "geminiAnalyze")
    public AnalyzeResponse callGemini(AnalyzeRequest request) {
        log.debug("Calling primary provider=gemini via ai-worker");
        AnalyzeRequest geminiRequest = new AnalyzeRequest(request.text(), "gemini");
        return aiWorkerClient.analyze(geminiRequest);
    }

    @CircuitBreaker(name = "groqAnalyze")
    @Retry(name = "groqAnalyze")
    public AnalyzeResponse callGroq(AnalyzeRequest request) {
        log.debug("Calling secondary provider=groq via ai-worker");
        AnalyzeRequest groqRequest = new AnalyzeRequest(request.text(), "groq");
        return aiWorkerClient.analyze(groqRequest);
    }
}
