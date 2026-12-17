package com.aiengine.core.dto;

import java.util.List;

public record AnalysisPayload(
        String summary,
        String category,
        String sentiment,
        List<String> actionItems,
        double confidence
) {
}
