package com.aiengine.core.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public record StreamRequest(
        @NotBlank(message = "prompt must not be blank")
        @Size(max = 4000, message = "prompt must be at most 4000 characters")
        String prompt,

        @Pattern(regexp = "^(groq|gemini)$", message = "provider must be 'groq' or 'gemini'")
        String provider
) {
}
