package com.portfolio.webhook.application.usecase;

import com.portfolio.webhook.domain.model.ChaosConfig;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.atomic.AtomicReference;

@Service
public class ChaosSimulatorService {

    private final AtomicReference<ChaosConfig> config;

    public ChaosSimulatorService(
            @Value("${webhook.chaos.failure-rate:0.0}") double failureRate,
            @Value("${webhook.chaos.failure-status:500}") int failureStatus,
            @Value("${webhook.chaos.latency-ms:0}") long latencyMs
    ) {
        this.config = new AtomicReference<>(new ChaosConfig(clampRate(failureRate), failureStatus, Math.max(0L, latencyMs)));
    }

    public ChaosConfig getConfig() {
        return config.get();
    }

    public ChaosConfig updateConfig(double failureRate, int failureStatus, long latencyMs) {
        ChaosConfig updated = new ChaosConfig(clampRate(failureRate), failureStatus, Math.max(0L, latencyMs));
        config.set(updated);
        return updated;
    }

    public int simulateOutcomeAndSleep() {
        ChaosConfig current = config.get();
        if (current.latencyMs() > 0) {
            try {
                Thread.sleep(current.latencyMs());
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
        if (current.failureRate() > 0.0 && ThreadLocalRandom.current().nextDouble() < current.failureRate()) {
            return current.failureStatus();
        }
        return 200;
    }

    private static double clampRate(double rate) {
        if (rate < 0.0) {
            return 0.0;
        }
        return Math.min(rate, 1.0);
    }
}
