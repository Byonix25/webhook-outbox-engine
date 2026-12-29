package com.portfolio.webhook.infrastructure.worker;

import com.portfolio.webhook.application.usecase.ProcessOutboxUseCase;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
@ConditionalOnProperty(name = "webhook.worker.enabled", havingValue = "true", matchIfMissing = true)
public class OutboxWorkerScheduler {

    private static final Logger log = LoggerFactory.getLogger(OutboxWorkerScheduler.class);

    private final ProcessOutboxUseCase processOutboxUseCase;

    public OutboxWorkerScheduler(ProcessOutboxUseCase processOutboxUseCase) {
        this.processOutboxUseCase = processOutboxUseCase;
    }

    @Scheduled(fixedDelayString = "${webhook.worker.poll-interval-ms:1000}")
    public void pollAndDeliver() {
        try {
            processOutboxUseCase.processBatch();
        } catch (Exception e) {
            log.error("Outbox worker poll cycle failed", e);
        }
    }
}
