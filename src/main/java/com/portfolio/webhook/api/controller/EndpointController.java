package com.portfolio.webhook.api.controller;

import com.portfolio.webhook.api.dto.CreateEndpointRequest;
import com.portfolio.webhook.api.dto.EndpointResponse;
import com.portfolio.webhook.application.usecase.ManageEndpointsUseCase;
import com.portfolio.webhook.domain.model.WebhookEndpoint;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/v1/endpoints")
public class EndpointController {

    private final ManageEndpointsUseCase manageEndpointsUseCase;

    public EndpointController(ManageEndpointsUseCase manageEndpointsUseCase) {
        this.manageEndpointsUseCase = manageEndpointsUseCase;
    }

    @GetMapping
    public ResponseEntity<List<EndpointResponse>> listEndpoints() {
        List<EndpointResponse> endpoints = manageEndpointsUseCase.listAll().stream()
                .map(EndpointResponse::from)
                .toList();
        return ResponseEntity.ok(endpoints);
    }

    @PostMapping
    public ResponseEntity<EndpointResponse> createEndpoint(@Valid @RequestBody CreateEndpointRequest request) {
        WebhookEndpoint created = manageEndpointsUseCase.create(
                request.endpointKey(),
                request.name(),
                request.targetUrl(),
                request.signingSecret(),
                request.rateLimitPerSecond(),
                request.maxAttempts()
        );
        return ResponseEntity.status(HttpStatus.CREATED).body(EndpointResponse.from(created));
    }
}
