package com.portfolio.webhook.infrastructure.persistence;

import com.portfolio.webhook.domain.model.DeliveryAttempt;
import com.portfolio.webhook.domain.port.DeliveryAttemptRepository;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;

@Repository
public class JdbcDeliveryAttemptRepository implements DeliveryAttemptRepository {

    private static final RowMapper<DeliveryAttempt> ROW_MAPPER = JdbcDeliveryAttemptRepository::mapRow;

    private final JdbcClient jdbcClient;

    public JdbcDeliveryAttemptRepository(JdbcClient jdbcClient) {
        this.jdbcClient = jdbcClient;
    }

    @Override
    public void insert(DeliveryAttempt attempt) {
        jdbcClient.sql("""
                        INSERT INTO delivery_attempts (
                            id, outbox_event_id, attempt_no, http_status,
                            latency_ms, response_body, error_message, created_at
                        ) VALUES (
                            :id, :outboxEventId, :attemptNo, :httpStatus,
                            :latencyMs, :responseBody, :errorMessage, :createdAt
                        )
                        """)
                .param("id", attempt.id())
                .param("outboxEventId", attempt.outboxEventId())
                .param("attemptNo", attempt.attemptNo())
                .param("httpStatus", attempt.httpStatus())
                .param("latencyMs", attempt.latencyMs())
                .param("responseBody", attempt.responseBody())
                .param("errorMessage", attempt.errorMessage())
                .param("createdAt", OffsetDateTime.ofInstant(attempt.createdAt(), ZoneOffset.UTC))
                .update();
    }

    @Override
    public int nextAttemptNo(UUID outboxEventId) {
        return jdbcClient.sql("""
                        SELECT COALESCE(MAX(attempt_no), 0) + 1
                        FROM delivery_attempts
                        WHERE outbox_event_id = :outboxEventId
                        """)
                .param("outboxEventId", outboxEventId)
                .query(Integer.class)
                .single();
    }

    @Override
    public List<DeliveryAttempt> findByEventId(UUID eventId) {
        return jdbcClient.sql("""
                        SELECT da.id, da.outbox_event_id, da.attempt_no, da.http_status,
                               da.latency_ms, da.response_body, da.error_message, da.created_at
                        FROM delivery_attempts da
                        JOIN outbox_events o ON o.id = da.outbox_event_id
                        WHERE o.event_id = :eventId
                        ORDER BY da.attempt_no ASC, da.created_at ASC
                        """)
                .param("eventId", eventId)
                .query(ROW_MAPPER)
                .list();
    }

    private static DeliveryAttempt mapRow(ResultSet rs, int rowNum) throws SQLException {
        int rawStatus = rs.getInt("http_status");
        Integer httpStatus = rs.wasNull() ? null : rawStatus;
        return new DeliveryAttempt(
                rs.getObject("id", UUID.class),
                rs.getObject("outbox_event_id", UUID.class),
                rs.getInt("attempt_no"),
                httpStatus,
                rs.getLong("latency_ms"),
                rs.getString("response_body"),
                rs.getString("error_message"),
                rs.getTimestamp("created_at").toInstant()
        );
    }
}
