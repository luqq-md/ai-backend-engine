package com.aiengine.core.dto;

public record AnalyzeResponse(
        String requestId,
        String provider,
        String model,
        int latencyMs,
        int promptTokens,
        int completionTokens,
        AnalysisPayload analysis
) {
}
