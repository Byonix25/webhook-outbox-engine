package com.portfolio.webhook.domain.model;

public record ChaosConfig(
        double failureRate,
        int failureStatus,
        long latencyMs
) {
}
