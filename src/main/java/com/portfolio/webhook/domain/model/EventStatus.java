package com.portfolio.webhook.domain.model;

public enum EventStatus {
    PENDING,
    PROCESSING,
    DELIVERED,
    FAILED,
    DEAD;

    public boolean canReplay() {
        return this == DEAD || this == FAILED;
    }
}
