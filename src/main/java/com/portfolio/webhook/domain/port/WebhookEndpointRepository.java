package com.portfolio.webhook.domain.port;

import com.portfolio.webhook.domain.model.WebhookEndpoint;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface WebhookEndpointRepository {

    Optional<WebhookEndpoint> findById(UUID id);

    Optional<WebhookEndpoint> findByEndpointKey(String endpointKey);

    List<WebhookEndpoint> findAll();

    WebhookEndpoint save(WebhookEndpoint endpoint);
}
