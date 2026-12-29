package com.portfolio.webhook.infrastructure.persistence;

import com.portfolio.webhook.domain.model.WebhookEndpoint;
import com.portfolio.webhook.domain.port.WebhookEndpointRepository;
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
public class JdbcWebhookEndpointRepository implements WebhookEndpointRepository {

    private static final RowMapper<WebhookEndpoint> ROW_MAPPER = JdbcWebhookEndpointRepository::mapRow;

    private final JdbcClient jdbcClient;

    public JdbcWebhookEndpointRepository(JdbcClient jdbcClient) {
        this.jdbcClient = jdbcClient;
    }

    @Override
    public Optional<WebhookEndpoint> findById(UUID id) {
        return jdbcClient.sql("""
                        SELECT id, endpoint_key, name, target_url, signing_secret,
                               rate_limit_per_second, max_attempts, active, created_at, updated_at
                        FROM webhook_endpoints
                        WHERE id = :id
                        """)
                .param("id", id)
                .query(ROW_MAPPER)
                .optional();
    }

    @Override
    public Optional<WebhookEndpoint> findByEndpointKey(String endpointKey) {
        return jdbcClient.sql("""
                        SELECT id, endpoint_key, name, target_url, signing_secret,
                               rate_limit_per_second, max_attempts, active, created_at, updated_at
                        FROM webhook_endpoints
                        WHERE endpoint_key = :endpointKey
                        """)
                .param("endpointKey", endpointKey)
                .query(ROW_MAPPER)
                .optional();
    }

    @Override
    public List<WebhookEndpoint> findAll() {
        return jdbcClient.sql("""
                        SELECT id, endpoint_key, name, target_url, signing_secret,
                               rate_limit_per_second, max_attempts, active, created_at, updated_at
                        FROM webhook_endpoints
                        ORDER BY created_at ASC
                        """)
                .query(ROW_MAPPER)
                .list();
    }

    @Override
    public WebhookEndpoint save(WebhookEndpoint endpoint) {
        jdbcClient.sql("""
                        INSERT INTO webhook_endpoints (
                            id, endpoint_key, name, target_url, signing_secret,
                            rate_limit_per_second, max_attempts, active, created_at, updated_at
                        ) VALUES (
                            :id, :endpointKey, :name, :targetUrl, :signingSecret,
                            :rateLimitPerSecond, :maxAttempts, :active, :createdAt, :updatedAt
                        )
                        """)
                .param("id", endpoint.id())
                .param("endpointKey", endpoint.endpointKey())
                .param("name", endpoint.name())
                .param("targetUrl", endpoint.targetUrl())
                .param("signingSecret", endpoint.signingSecret())
                .param("rateLimitPerSecond", endpoint.rateLimitPerSecond())
                .param("maxAttempts", endpoint.maxAttempts())
                .param("active", endpoint.active())
                .param("createdAt", OffsetDateTime.ofInstant(endpoint.createdAt(), ZoneOffset.UTC))
                .param("updatedAt", OffsetDateTime.ofInstant(endpoint.updatedAt(), ZoneOffset.UTC))
                .update();
        return endpoint;
    }

    private static WebhookEndpoint mapRow(ResultSet rs, int rowNum) throws SQLException {
        return new WebhookEndpoint(
                rs.getObject("id", UUID.class),
                rs.getString("endpoint_key"),
                rs.getString("name"),
                rs.getString("target_url"),
                rs.getString("signing_secret"),
                rs.getInt("rate_limit_per_second"),
                rs.getInt("max_attempts"),
                rs.getBoolean("active"),
                rs.getTimestamp("created_at").toInstant(),
                rs.getTimestamp("updated_at").toInstant()
        );
    }
}
