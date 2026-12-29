package com.portfolio.webhook.api.dto;

import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;

public record ChaosConfigRequest(
        @DecimalMin("0.0")
        @DecimalMax("1.0")
        double failureRate,
        @Min(400)
        @Max(599)
        int failureStatus,
        @Min(0)
        @Max(30000)
        long latencyMs
) {
}
