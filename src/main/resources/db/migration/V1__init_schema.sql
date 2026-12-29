CREATE TABLE webhook_endpoints (
    id                    UUID         PRIMARY KEY,
    endpoint_key          VARCHAR(100) NOT NULL UNIQUE,
    name                  VARCHAR(150) NOT NULL,
    target_url            TEXT         NOT NULL,
    signing_secret        VARCHAR(255) NOT NULL,
    rate_limit_per_second INT          NOT NULL DEFAULT 10 CHECK (rate_limit_per_second > 0),
    max_attempts          INT          NOT NULL DEFAULT 5 CHECK (max_attempts > 0),
    active                BOOLEAN      NOT NULL DEFAULT TRUE,
    created_at            TIMESTAMPTZ  NOT NULL DEFAULT NOW(),
    updated_at            TIMESTAMPTZ  NOT NULL DEFAULT NOW()
);

CREATE TABLE events (
    id              UUID         PRIMARY KEY,
    idempotency_key VARCHAR(255) NOT NULL UNIQUE,
    endpoint_id     UUID         NOT NULL REFERENCES webhook_endpoints (id),
    event_type      VARCHAR(150) NOT NULL,
    payload         JSONB        NOT NULL,
    status          VARCHAR(32)  NOT NULL,
    correlation_id  VARCHAR(100),
    created_at      TIMESTAMPTZ  NOT NULL DEFAULT NOW(),
    updated_at      TIMESTAMPTZ  NOT NULL DEFAULT NOW(),
    CONSTRAINT chk_events_status CHECK (status IN ('PENDING', 'PROCESSING', 'DELIVERED', 'FAILED', 'DEAD'))
);

CREATE INDEX idx_events_status_created_at ON events (status, created_at DESC);
CREATE INDEX idx_events_endpoint_id ON events (endpoint_id);

CREATE TABLE outbox_events (
    id              UUID         PRIMARY KEY,
    event_id        UUID         NOT NULL UNIQUE REFERENCES events (id) ON DELETE CASCADE,
    endpoint_id     UUID         NOT NULL REFERENCES webhook_endpoints (id),
    status          VARCHAR(32)  NOT NULL,
    attempts        INT          NOT NULL DEFAULT 0 CHECK (attempts >= 0),
    max_attempts    INT          NOT NULL DEFAULT 5 CHECK (max_attempts > 0),
    next_attempt_at TIMESTAMPTZ  NOT NULL DEFAULT NOW(),
    locked_by       VARCHAR(150),
    locked_at       TIMESTAMPTZ,
    last_error      TEXT,
    created_at      TIMESTAMPTZ  NOT NULL DEFAULT NOW(),
    updated_at      TIMESTAMPTZ  NOT NULL DEFAULT NOW(),
    CONSTRAINT chk_outbox_status CHECK (status IN ('PENDING', 'PROCESSING', 'DELIVERED', 'FAILED', 'DEAD'))
);

CREATE INDEX idx_outbox_poll
    ON outbox_events (next_attempt_at ASC)
    WHERE status IN ('PENDING', 'FAILED');

CREATE INDEX idx_outbox_stale_locks
    ON outbox_events (locked_at ASC)
    WHERE status = 'PROCESSING';

CREATE TABLE delivery_attempts (
    id              UUID        PRIMARY KEY,
    outbox_event_id UUID        NOT NULL REFERENCES outbox_events (id) ON DELETE CASCADE,
    attempt_no      INT         NOT NULL CHECK (attempt_no > 0),
    http_status     INT,
    latency_ms      BIGINT      NOT NULL DEFAULT 0,
    response_body   TEXT,
    error_message   TEXT,
    created_at      TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT uq_outbox_attempt_no UNIQUE (outbox_event_id, attempt_no)
);

CREATE INDEX idx_delivery_attempts_outbox_event_id
    ON delivery_attempts (outbox_event_id, attempt_no ASC);
