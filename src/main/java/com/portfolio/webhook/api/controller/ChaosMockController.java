package com.portfolio.webhook.api.controller;

import com.portfolio.webhook.api.dto.ChaosConfigRequest;
import com.portfolio.webhook.application.usecase.ChaosSimulatorService;
import com.portfolio.webhook.domain.model.ChaosConfig;
import jakarta.validation.Valid;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.util.Map;

@RestController
@RequestMapping("/api/v1/mock")
@ConditionalOnProperty(name = "webhook.chaos.enabled", havingValue = "true", matchIfMissing = true)
public class ChaosMockController {

    private static final Logger log = LoggerFactory.getLogger(ChaosMockController.class);

    private final ChaosSimulatorService chaosSimulatorService;

    public ChaosMockController(ChaosSimulatorService chaosSimulatorService) {
        this.chaosSimulatorService = chaosSimulatorService;
    }

    @GetMapping("/chaos")
    public ResponseEntity<ChaosConfig> getChaosConfig() {
        return ResponseEntity.ok(chaosSimulatorService.getConfig());
    }

    @PutMapping("/chaos")
    public ResponseEntity<ChaosConfig> updateChaosConfig(@Valid @RequestBody ChaosConfigRequest request) {
        ChaosConfig updated = chaosSimulatorService.updateConfig(
                request.failureRate(),
                request.failureStatus(),
                request.latencyMs()
        );
        log.info("Updated chaos mock config: {}", updated);
        return ResponseEntity.ok(updated);
    }

    @PostMapping("/receiver")
    public ResponseEntity<Map<String, Object>> receiveWebhook(
            @RequestHeader(value = "X-Webhook-Event-Id", required = false) String eventId,
            @RequestHeader(value = "X-Webhook-Attempt", required = false) String attempt,
            @RequestBody(required = false) String body
    ) {
        int status = chaosSimulatorService.simulateOutcomeAndSleep();
        boolean simulatedFailure = status >= 400;
        if (simulatedFailure) {
            log.warn("Chaos mock returning simulated failure: eventId={}, attempt={}, status={}",
                    eventId, attempt, status);
            return ResponseEntity.status(status).body(Map.of(
                    "mock", "chaos-receiver",
                    "simulatedFailure", true,
                    "status", status,
                    "eventId", eventId == null ? "" : eventId,
                    "timestamp", Instant.now().toString()
            ));
        }
        log.info("Chaos mock accepted webhook: eventId={}, attempt={}", eventId, attempt);
        return ResponseEntity.ok(Map.of(
                "mock", "chaos-receiver",
                "simulatedFailure", false,
                "status", 200,
                "eventId", eventId == null ? "" : eventId,
                "timestamp", Instant.now().toString()
        ));
    }
}
