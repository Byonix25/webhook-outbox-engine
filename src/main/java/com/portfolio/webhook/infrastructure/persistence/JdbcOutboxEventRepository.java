package com.portfolio.webhook.infrastructure.persistence;

import com.portfolio.webhook.domain.model.EventStatus;
import com.portfolio.webhook.domain.model.OutboxEvent;
import com.portfolio.webhook.domain.port.OutboxEventRepository;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public class JdbcOutboxEventRepository implements OutboxEventRepository {

    private static final RowMapper<OutboxEvent> ROW_MAPPER = JdbcOutboxEventRepository::mapRow;

    private final JdbcClient jdbcClient;

    public JdbcOutboxEventRepository(JdbcClient jdbcClient) {
        this.jdbcClient = jdbcClient;
    }

    @Override
    public void insert(OutboxEvent outboxEvent) {
        jdbcClient.sql("""
                        INSERT INTO outbox_events (
                            id, event_id, endpoint_id, status, attempts, max_attempts,
                            next_attempt_at, locked_by, locked_at, last_error, created_at, updated_at
                        ) VALUES (
                            :id, :eventId, :endpointId, :status, :attempts, :maxAttempts,
                            :nextAttemptAt, :lockedBy, :lockedAt, :lastError, :createdAt, :updatedAt
                        )
                        """)
                .param("id", outboxEvent.id())
                .param("eventId", outboxEvent.eventId())
                .param("endpointId", outboxEvent.endpointId())
                .param("status", outboxEvent.status().name())
                .param("attempts", outboxEvent.attempts())
                .param("maxAttempts", outboxEvent.maxAttempts())
                .param("nextAttemptAt", OffsetDateTime.ofInstant(outboxEvent.nextAttemptAt(), ZoneOffset.UTC))
                .param("lockedBy", outboxEvent.lockedBy())
                .param("lockedAt", outboxEvent.lockedAt() == null ? null : OffsetDateTime.ofInstant(outboxEvent.lockedAt(), ZoneOffset.UTC))
                .param("lastError", outboxEvent.lastError())
                .param("createdAt", OffsetDateTime.ofInstant(outboxEvent.createdAt(), ZoneOffset.UTC))
                .param("updatedAt", OffsetDateTime.ofInstant(outboxEvent.updatedAt(), ZoneOffset.UTC))
                .update();
    }

    @Override
    public Optional<OutboxEvent> findByEventId(UUID eventId) {
        return jdbcClient.sql("""
                        SELECT id, event_id, endpoint_id, status, attempts, max_attempts,
                               next_attempt_at, locked_by, locked_at, last_error, created_at, updated_at
                        FROM outbox_events
                        WHERE event_id = :eventId
                        """)
                .param("eventId", eventId)
                .query(ROW_MAPPER)
                .optional();
    }

    @Override
    @Transactional
    public List<OutboxEvent> claimNextBatch(String workerId, int batchSize) {
        List<OutboxEvent> claimed = jdbcClient.sql("""
                        WITH candidates AS (
                            SELECT id
                            FROM outbox_events
                            WHERE status IN ('PENDING', 'FAILED')
                              AND next_attempt_at <= NOW()
                            ORDER BY next_attempt_at ASC
                            LIMIT :batchSize
                            FOR UPDATE SKIP LOCKED
                        )
                        UPDATE outbox_events o
                        SET status = 'PROCESSING',
                            locked_by = :workerId,
                            locked_at = NOW(),
                            updated_at = NOW()
                        FROM candidates c
                        WHERE o.id = c.id
                        RETURNING o.id, o.event_id, o.endpoint_id, o.status, o.attempts, o.max_attempts,
                                  o.next_attempt_at, o.locked_by, o.locked_at, o.last_error, o.created_at, o.updated_at
                        """)
                .param("batchSize", batchSize)
                .param("workerId", workerId)
                .query(ROW_MAPPER)
                .list();

        if (!claimed.isEmpty()) {
            List<UUID> eventIds = claimed.stream().map(OutboxEvent::eventId).toList();
            jdbcClient.sql("""
                            UPDATE events
                            SET status = 'PROCESSING', updated_at = NOW()
                            WHERE id IN (:eventIds)
                            """)
                    .param("eventIds", eventIds)
                    .update();
        }
        return claimed;
    }

    @Override
    @Transactional
    public int recoverStaleLocks(Instant staleBefore) {
        List<UUID> eventIds = jdbcClient.sql("""
                        UPDATE outbox_events
                        SET status = 'FAILED',
                            locked_by = NULL,
                            locked_at = NULL,
                            next_attempt_at = NOW(),
                            last_error = COALESCE(last_error, 'Recovered from stale worker lock'),
                            updated_at = NOW()
                        WHERE status = 'PROCESSING'
                          AND locked_at < :staleBefore
                        RETURNING event_id
                        """)
                .param("staleBefore", OffsetDateTime.ofInstant(staleBefore, ZoneOffset.UTC))
                .query(UUID.class)
                .list();

        if (!eventIds.isEmpty()) {
            jdbcClient.sql("""
                            UPDATE events
                            SET status = 'FAILED', updated_at = NOW()
                            WHERE id IN (:eventIds)
                            """)
                    .param("eventIds", eventIds)
                    .update();
        }
        return eventIds.size();
    }

    @Override
    @Transactional
    public void markDelivered(UUID outboxEventId, UUID eventId) {
        jdbcClient.sql("""
                        UPDATE outbox_events
                        SET status = 'DELIVERED',
                            attempts = attempts + 1,
                            locked_by = NULL,
                            locked_at = NULL,
                            last_error = NULL,
                            updated_at = NOW()
                        WHERE id = :outboxEventId
                        """)
                .param("outboxEventId", outboxEventId)
                .update();
        updateEventStatus(eventId, EventStatus.DELIVERED);
    }

    @Override
    @Transactional
    public void scheduleRetry(UUID outboxEventId, UUID eventId, int attempts, Instant nextAttemptAt, String lastError) {
        jdbcClient.sql("""
                        UPDATE outbox_events
                        SET status = 'FAILED',
                            attempts = :attempts,
                            next_attempt_at = :nextAttemptAt,
                            locked_by = NULL,
                            locked_at = NULL,
                            last_error = :lastError,
                            updated_at = NOW()
                        WHERE id = :outboxEventId
                        """)
                .param("outboxEventId", outboxEventId)
                .param("attempts", attempts)
                .param("nextAttemptAt", OffsetDateTime.ofInstant(nextAttemptAt, ZoneOffset.UTC))
                .param("lastError", lastError)
                .update();
        updateEventStatus(eventId, EventStatus.FAILED);
    }

    @Override
    @Transactional
    public void markDead(UUID outboxEventId, UUID eventId, int attempts, String lastError) {
        jdbcClient.sql("""
                        UPDATE outbox_events
                        SET status = 'DEAD',
                            attempts = :attempts,
                            locked_by = NULL,
                            locked_at = NULL,
                            last_error = :lastError,
                            updated_at = NOW()
                        WHERE id = :outboxEventId
                        """)
                .param("outboxEventId", outboxEventId)
                .param("attempts", attempts)
                .param("lastError", lastError)
                .update();
        updateEventStatus(eventId, EventStatus.DEAD);
    }

    @Override
    @Transactional
    public void releaseRateLimited(UUID outboxEventId, UUID eventId, Instant nextAttemptAt) {
        jdbcClient.sql("""
                        UPDATE outbox_events
                        SET status = 'PENDING',
                            next_attempt_at = :nextAttemptAt,
                            locked_by = NULL,
                            locked_at = NULL,
                            updated_at = NOW()
                        WHERE id = :outboxEventId
                        """)
                .param("outboxEventId", outboxEventId)
                .param("nextAttemptAt", OffsetDateTime.ofInstant(nextAttemptAt, ZoneOffset.UTC))
                .update();
        updateEventStatus(eventId, EventStatus.PENDING);
    }

    @Override
    @Transactional
    public boolean replayEvent(UUID eventId, Instant nextAttemptAt) {
        int updated = jdbcClient.sql("""
                        UPDATE outbox_events
                        SET status = 'PENDING',
                            attempts = 0,
                            next_attempt_at = :nextAttemptAt,
                            locked_by = NULL,
                            locked_at = NULL,
                            last_error = NULL,
                            updated_at = NOW()
                        WHERE event_id = :eventId
                          AND status IN ('DEAD', 'FAILED')
                        """)
                .param("eventId", eventId)
                .param("nextAttemptAt", OffsetDateTime.ofInstant(nextAttemptAt, ZoneOffset.UTC))
                .update();
        if (updated == 1) {
            updateEventStatus(eventId, EventStatus.PENDING);
            return true;
        }
        return false;
    }

    @Override
    public void updateEventStatus(UUID eventId, EventStatus status) {
        jdbcClient.sql("""
                        UPDATE events
                        SET status = :status, updated_at = NOW()
                        WHERE id = :eventId
                        """)
                .param("status", status.name())
                .param("eventId", eventId)
                .update();
    }

    private static OutboxEvent mapRow(ResultSet rs, int rowNum) throws SQLException {
        Timestamp lockedAtTs = rs.getTimestamp("locked_at");
        return new OutboxEvent(
                rs.getObject("id", UUID.class),
                rs.getObject("event_id", UUID.class),
                rs.getObject("endpoint_id", UUID.class),
                EventStatus.valueOf(rs.getString("status")),
                rs.getInt("attempts"),
                rs.getInt("max_attempts"),
                rs.getTimestamp("next_attempt_at").toInstant(),
                rs.getString("locked_by"),
                lockedAtTs == null ? null : lockedAtTs.toInstant(),
                rs.getString("last_error"),
                rs.getTimestamp("created_at").toInstant(),
                rs.getTimestamp("updated_at").toInstant()
        );
    }
}
