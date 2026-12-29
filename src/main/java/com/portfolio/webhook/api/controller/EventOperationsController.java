package com.portfolio.webhook.api.controller;

import com.portfolio.webhook.application.dto.EventDetail;
import com.portfolio.webhook.application.dto.PageResult;
import com.portfolio.webhook.application.usecase.QueryEventsUseCase;
import com.portfolio.webhook.application.usecase.ReplayEventUseCase;
import com.portfolio.webhook.domain.model.DeliveryAttempt;
import com.portfolio.webhook.domain.model.EventStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/events")
public class EventOperationsController {

    private final QueryEventsUseCase queryEventsUseCase;
    private final ReplayEventUseCase replayEventUseCase;

    public EventOperationsController(
            QueryEventsUseCase queryEventsUseCase,
            ReplayEventUseCase replayEventUseCase
    ) {
        this.queryEventsUseCase = queryEventsUseCase;
        this.replayEventUseCase = replayEventUseCase;
    }

    @GetMapping
    public ResponseEntity<PageResult<EventDetail>> listEvents(
            @RequestParam(required = false) EventStatus status,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size
    ) {
        return ResponseEntity.ok(queryEventsUseCase.listEvents(status, page, size));
    }

    @GetMapping("/{id}")
    public ResponseEntity<EventDetail> getEvent(@PathVariable UUID id) {
        return ResponseEntity.ok(queryEventsUseCase.getEvent(id));
    }

    @GetMapping("/{id}/attempts")
    public ResponseEntity<List<DeliveryAttempt>> getAttempts(@PathVariable UUID id) {
        return ResponseEntity.ok(queryEventsUseCase.getAttempts(id));
    }

    @PostMapping("/{id}/replay")
    public ResponseEntity<EventDetail> replayEvent(@PathVariable UUID id) {
        return ResponseEntity.accepted().body(replayEventUseCase.replay(id));
    }
}
