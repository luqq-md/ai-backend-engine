package com.aiengine.core.service;

import com.aiengine.core.config.RequestContext;
import com.aiengine.core.dto.AnalyzeRequest;
import com.aiengine.core.dto.AnalyzeResponse;
import io.github.resilience4j.circuitbreaker.CallNotPermittedException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.HttpServerErrorException;
import org.springframework.web.client.ResourceAccessException;

@Service
public class ResilientAiService {

    private static final Logger log = LoggerFactory.getLogger(ResilientAiService.class);

    private final LlmProviderGateway gateway;

    public ResilientAiService(LlmProviderGateway gateway) {
        this.gateway = gateway;
    }

    public record AiExecutionResult(AnalyzeResponse response, boolean fallbackUsed) {}

    public AiExecutionResult analyze(AnalyzeRequest request) {
        String requestId = RequestContext.currentRequestId();
        boolean groqRequestedFirst = "groq".equalsIgnoreCase(request.provider());

        String primaryProvider = groqRequestedFirst ? "groq" : "gemini";
        String fallbackProvider = groqRequestedFirst ? "gemini" : "groq";

        try {
            AnalyzeResponse primaryResponse = invokeProvider(primaryProvider, request);
            return new AiExecutionResult(primaryResponse, false);
        } catch (Exception primaryEx) {
            if (!shouldFailover(primaryEx)) {
                throw primaryEx;
            }

            log.warn("[{}] Primary provider={} failed ({}: {}). Failing over to provider={}",
                    requestId,
                    primaryProvider,
                    primaryEx.getClass().getSimpleName(),
                    primaryEx.getMessage(),
                    fallbackProvider);

            try {
                AnalyzeResponse fallbackResponse = invokeProvider(fallbackProvider, request);
                return new AiExecutionResult(fallbackResponse, true);
            } catch (Exception fallbackEx) {
                log.error("[{}] Fallback provider={} also failed ({}: {})",
                        requestId,
                        fallbackProvider,
                        fallbackEx.getClass().getSimpleName(),
                        fallbackEx.getMessage());
                throw fallbackEx;
            }
        }
    }

    private AnalyzeResponse invokeProvider(String provider, AnalyzeRequest request) {
        return switch (provider) {
            case "groq" -> gateway.callGroq(request);
            default -> gateway.callGemini(request);
        };
    }

    private static boolean shouldFailover(Exception ex) {
        return ex instanceof CallNotPermittedException
                || ex instanceof HttpServerErrorException
                || ex instanceof ResourceAccessException
                || ex instanceof HttpClientErrorException.TooManyRequests;
    }
}
