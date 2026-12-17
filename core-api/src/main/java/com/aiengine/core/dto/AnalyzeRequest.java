package com.aiengine.core.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public record AnalyzeRequest(
        @NotBlank(message = "text must not be blank")
        @Size(max = 4000, message = "text must be at most 4000 characters")
        String text,

        @Pattern(regexp = "^(groq|gemini)$", message = "provider must be 'groq' or 'gemini'")
        String provider
) {
}
