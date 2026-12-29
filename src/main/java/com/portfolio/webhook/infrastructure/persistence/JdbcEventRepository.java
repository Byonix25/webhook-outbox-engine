package com.portfolio.webhook.infrastructure.persistence;

import com.portfolio.webhook.domain.model.EventStatus;
import com.portfolio.webhook.domain.model.WebhookEvent;
import com.portfolio.webhook.domain.port.EventRepository;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public class JdbcEventRepository implements EventRepository {

    private static final RowMapper<WebhookEvent> ROW_MAPPER = JdbcEventRepository::mapRow;

    private final JdbcClient jdbcClient;

    public JdbcEventRepository(JdbcClient jdbcClient) {
        this.jdbcClient = jdbcClient;
    }

    @Override
    public boolean insertIfAbsent(WebhookEvent event) {
        int rows = jdbcClient.sql("""
                        INSERT INTO events (
                            id, idempotency_key, endpoint_id, event_type, payload,
                            status, correlation_id, created_at, updated_at
                        ) VALUES (
                            :id, :idempotencyKey, :endpointId, :eventType, CAST(:payload AS JSONB),
                            :status, :correlationId, :createdAt, :updatedAt
                        )
                        ON CONFLICT (idempotency_key) DO NOTHING
                        """)
                .param("id", event.id())
                .param("idempotencyKey", event.idempotencyKey())
                .param("endpointId", event.endpointId())
                .param("eventType", event.eventType())
                .param("payload", event.payloadJson())
                .param("status", event.status().name())
                .param("correlationId", event.correlationId())
                .param("createdAt", OffsetDateTime.ofInstant(event.createdAt(), ZoneOffset.UTC))
                .param("updatedAt", OffsetDateTime.ofInstant(event.updatedAt(), ZoneOffset.UTC))
                .update();
        return rows == 1;
    }

    @Override
    public Optional<WebhookEvent> findById(UUID id) {
        return jdbcClient.sql("""
                        SELECT id, idempotency_key, endpoint_id, event_type, payload::text AS payload,
                               status, correlation_id, created_at, updated_at
                        FROM events
                        WHERE id = :id
                        """)
                .param("id", id)
                .query(ROW_MAPPER)
                .optional();
    }

    @Override
    public Optional<WebhookEvent> findByIdempotencyKey(String idempotencyKey) {
        return jdbcClient.sql("""
                        SELECT id, idempotency_key, endpoint_id, event_type, payload::text AS payload,
                               status, correlation_id, created_at, updated_at
                        FROM events
                        WHERE idempotency_key = :idempotencyKey
                        """)
                .param("idempotencyKey", idempotencyKey)
                .query(ROW_MAPPER)
                .optional();
    }

    @Override
    public List<WebhookEvent> findAll(EventStatus status, int offset, int limit) {
        if (status == null) {
            return jdbcClient.sql("""
                            SELECT id, idempotency_key, endpoint_id, event_type, payload::text AS payload,
                                   status, correlation_id, created_at, updated_at
                            FROM events
                            ORDER BY created_at DESC
                            LIMIT :limit OFFSET :offset
                            """)
                    .param("limit", limit)
                    .param("offset", offset)
                    .query(ROW_MAPPER)
                    .list();
        }
        return jdbcClient.sql("""
                        SELECT id, idempotency_key, endpoint_id, event_type, payload::text AS payload,
                               status, correlation_id, created_at, updated_at
                        FROM events
                        WHERE status = :status
                        ORDER BY created_at DESC
                        LIMIT :limit OFFSET :offset
                        """)
                .param("status", status.name())
                .param("limit", limit)
                .param("offset", offset)
                .query(ROW_MAPPER)
                .list();
    }

    @Override
    public long count(EventStatus status) {
        if (status == null) {
            return jdbcClient.sql("SELECT COUNT(*) FROM events")
                    .query(Long.class)
                    .single();
        }
        return jdbcClient.sql("SELECT COUNT(*) FROM events WHERE status = :status")
                .param("status", status.name())
                .query(Long.class)
                .single();
    }

    @Override
    public void updateStatus(UUID eventId, EventStatus status) {
        jdbcClient.sql("""
                        UPDATE events
                        SET status = :status, updated_at = NOW()
                        WHERE id = :eventId
                        """)
                .param("status", status.name())
                .param("eventId", eventId)
                .update();
    }

    private static WebhookEvent mapRow(ResultSet rs, int rowNum) throws SQLException {
        return new WebhookEvent(
                rs.getObject("id", UUID.class),
                rs.getString("idempotency_key"),
                rs.getObject("endpoint_id", UUID.class),
                rs.getString("event_type"),
                rs.getString("payload"),
                EventStatus.valueOf(rs.getString("status")),
                rs.getString("correlation_id"),
                rs.getTimestamp("created_at").toInstant(),
                rs.getTimestamp("updated_at").toInstant()
        );
    }
}
