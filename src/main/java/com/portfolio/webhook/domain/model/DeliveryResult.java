package com.portfolio.webhook.domain.model;

public record DeliveryResult(
        boolean success,
        boolean retryable,
        Integer httpStatus,
        long latencyMs,
        String responseBody,
        String errorMessage
) {
    public static DeliveryResult delivered(int httpStatus, long latencyMs, String responseBody) {
        return new DeliveryResult(true, false, httpStatus, latencyMs, responseBody, null);
    }

    public static DeliveryResult retryableFailure(Integer httpStatus, long latencyMs, String responseBody, String errorMessage) {
        return new DeliveryResult(false, true, httpStatus, latencyMs, responseBody, errorMessage);
    }

    public static DeliveryResult permanentFailure(int httpStatus, long latencyMs, String responseBody, String errorMessage) {
        return new DeliveryResult(false, false, httpStatus, latencyMs, responseBody, errorMessage);
    }
}
