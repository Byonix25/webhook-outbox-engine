package com.portfolio.webhook.domain.port;

import com.portfolio.webhook.domain.model.DeliveryResult;
import com.portfolio.webhook.domain.model.WebhookEndpoint;
import com.portfolio.webhook.domain.model.WebhookEvent;

public interface WebhookHttpClient {

    DeliveryResult deliver(WebhookEndpoint endpoint, WebhookEvent event, int attemptNo);
}
