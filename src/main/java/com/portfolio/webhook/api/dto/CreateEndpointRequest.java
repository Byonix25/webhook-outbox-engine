package com.portfolio.webhook.api.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;

public record CreateEndpointRequest(
        @NotBlank
        @Pattern(regexp = "^[a-zA-Z0-9._-]+$", message = "endpointKey must contain only alphanumeric, dot, underscore, or hyphen characters")
        String endpointKey,
        @NotBlank
        String name,
        @NotBlank
        @Pattern(regexp = "^https?://.*", message = "targetUrl must start with http:// or https://")
        String targetUrl,
        @NotBlank
        String signingSecret,
        @Min(1)
        @Max(10000)
        int rateLimitPerSecond,
        @Min(1)
        @Max(20)
        int maxAttempts
) {
}
