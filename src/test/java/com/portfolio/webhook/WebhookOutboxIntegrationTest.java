package com.portfolio.webhook;

import com.github.tomakehurst.wiremock.WireMockServer;
import com.github.tomakehurst.wiremock.core.WireMockConfiguration;
import com.portfolio.webhook.application.usecase.ProcessOutboxUseCase;
import com.portfolio.webhook.domain.model.EventStatus;
import com.portfolio.webhook.domain.service.HmacSignatureService;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import com.github.tomakehurst.wiremock.client.WireMock;
import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureMockMvc
@Testcontainers
class WebhookOutboxIntegrationTest {

    private static final String INGEST_SECRET = "whsec_integration_test_secret";

    @Container
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>(DockerImageName.parse("postgres:16-alpine"))
            .withDatabaseName("webhooks_test")
            .withUsername("test")
            .withPassword("test");

    @Container
    static final GenericContainer<?> REDIS = new GenericContainer<>(DockerImageName.parse("redis:7-alpine"))
            .withExposedPorts(6379);

    static final WireMockServer WIREMOCK = new WireMockServer(WireMockConfiguration.options().dynamicPort());

    @BeforeAll
    static void startWireMock() {
        WIREMOCK.start();
    }

    @AfterAll
    static void stopWireMock() {
        WIREMOCK.stop();
    }

    @DynamicPropertySource
    static void registerProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
        registry.add("spring.data.redis.host", REDIS::getHost);
        registry.add("spring.data.redis.port", () -> REDIS.getMappedPort(6379));
        registry.add("webhook.security.ingest-secret", () -> INGEST_SECRET);
        registry.add("webhook.worker.enabled", () -> "false"); // Drive worker deterministically in tests
        registry.add("webhook.worker.base-backoff-ms", () -> "50");
        registry.add("webhook.worker.max-backoff-ms", () -> "200");
        registry.add("webhook.worker.max-attempts", () -> "3");
        registry.add("logging.structured.format.console", () -> "");
    }

    @Autowired
    MockMvc mockMvc;

    @Autowired
    JdbcClient jdbcClient;

    @Autowired
    ProcessOutboxUseCase processOutboxUseCase;

    @Autowired
    HmacSignatureService signatureService;

    @LocalServerPort
    int port;

    @BeforeEach
    void resetState() {
        WIREMOCK.resetAll();
        jdbcClient.sql("DELETE FROM delivery_attempts").update();
        jdbcClient.sql("DELETE FROM outbox_events").update();
        jdbcClient.sql("DELETE FROM events").update();
        jdbcClient.sql("""
                INSERT INTO webhook_endpoints (
                    id, endpoint_key, name, target_url, signing_secret,
                    rate_limit_per_second, max_attempts, active
                ) VALUES (
                    '00000000-0000-0000-0000-000000000099',
                    'wm-test',
                    'WireMock Test Endpoint',
                    :targetUrl,
                    'whsec_wm_outbound',
                    100,
                    3,
                    TRUE
                )
                ON CONFLICT (endpoint_key) DO UPDATE
                SET target_url = EXCLUDED.target_url, max_attempts = 3, active = TRUE
                """)
                .param("targetUrl", WIREMOCK.baseUrl() + "/webhook")
                .update();
    }

    @Test
    void shouldRejectInvalidHmacSignatureWith401() throws Exception {
        byte[] body = "{\"event_type\":\"order.created\"}".getBytes(StandardCharsets.UTF_8);
        String ts = String.valueOf(Instant.now().getEpochSecond());

        mockMvc.perform(post("/api/v1/webhooks/ingest")
                        .contentType(MediaType.APPLICATION_JSON)
                        .header("X-Timestamp", ts)
                        .header("X-Signature-256", "sha256=0000000000000000000000000000000000000000000000000000000000000000")
                        .header("X-Endpoint-Key", "wm-test")
                        .content(body))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.title").value("Unauthorized Webhook"));
    }

    @Test
    void shouldRejectExpiredTimestampWith401() throws Exception {
        byte[] body = "{\"event_type\":\"order.created\"}".getBytes(StandardCharsets.UTF_8);
        String expiredTs = String.valueOf(Instant.now().minusSeconds(600).getEpochSecond());
        String sig = signatureService.computeSignature(INGEST_SECRET, expiredTs, body);

        mockMvc.perform(post("/api/v1/webhooks/ingest")
                        .contentType(MediaType.APPLICATION_JSON)
                        .header("X-Timestamp", expiredTs)
                        .header("X-Signature-256", sig)
                        .header("X-Endpoint-Key", "wm-test")
                        .content(body))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.detail").value(org.hamcrest.Matchers.containsString("tolerance")));
    }

    @Test
    void shouldPersistOnlyOneEventForConcurrentDuplicateIdempotencyKeys() throws Exception {
        byte[] body = "{\"event_type\":\"payment.captured\",\"amount\":4999}".getBytes(StandardCharsets.UTF_8);
        String ts = String.valueOf(Instant.now().getEpochSecond());
        String sig = signatureService.computeSignature(INGEST_SECRET, ts, body);
        String idemKey = "idem-concurrent-" + UUID.randomUUID();

        int threads = 10;
        CountDownLatch startGate = new CountDownLatch(1);
        ExecutorService executor = Executors.newFixedThreadPool(threads);
        try {
            List<Callable<Integer>> tasks = new ArrayList<>();
            for (int i = 0; i < threads; i++) {
                tasks.add(() -> {
                    startGate.await(5, TimeUnit.SECONDS);
                    MvcResult result = mockMvc.perform(post("/api/v1/webhooks/ingest")
                                    .contentType(MediaType.APPLICATION_JSON)
                                    .header("X-Timestamp", ts)
                                    .header("X-Signature-256", sig)
                                    .header("Idempotency-Key", idemKey)
                                    .header("X-Endpoint-Key", "wm-test")
                                    .content(body))
                            .andReturn();
                    return result.getResponse().getStatus();
                });
            }

            List<Future<Integer>> futures = new ArrayList<>();
            for (Callable<Integer> task : tasks) {
                futures.add(executor.submit(task));
            }
            startGate.countDown();

            List<Integer> statuses = new ArrayList<>();
            for (Future<Integer> future : futures) {
                statuses.add(future.get(15, TimeUnit.SECONDS));
            }

            long acceptedCount = statuses.stream().filter(s -> s == 202).count();
            long duplicateCount = statuses.stream().filter(s -> s == 200).count();

            assertThat(acceptedCount).isEqualTo(1);
            assertThat(duplicateCount).isEqualTo(threads - 1);

            Long eventCount = jdbcClient.sql("SELECT COUNT(*) FROM events WHERE idempotency_key = :k")
                    .param("k", idemKey)
                    .query(Long.class)
                    .single();
            Long outboxCount = jdbcClient.sql("SELECT COUNT(*) FROM outbox_events")
                    .query(Long.class)
                    .single();

            assertThat(eventCount).isEqualTo(1L);
            assertThat(outboxCount).isEqualTo(1L);
        } finally {
            executor.shutdownNow();
        }
    }

    @Test
    void shouldRetryUntilDlqAndDeliverAfterManualReplay() throws Exception {
        WIREMOCK.stubFor(WireMock.post(urlEqualTo("/webhook"))
                .willReturn(aResponse().withStatus(500).withBody("downstream error")));

        byte[] body = "{\"event_type\":\"invoice.failed\",\"invoiceId\":\"inv-99\"}".getBytes(StandardCharsets.UTF_8);
        String ts = String.valueOf(Instant.now().getEpochSecond());
        String sig = signatureService.computeSignature(INGEST_SECRET, ts, body);

        MvcResult ingestResult = mockMvc.perform(post("/api/v1/webhooks/ingest")
                        .contentType(MediaType.APPLICATION_JSON)
                        .header("X-Timestamp", ts)
                        .header("X-Signature-256", sig)
                        .header("Idempotency-Key", "idem-dlq-replay-1")
                        .header("X-Endpoint-Key", "wm-test")
                        .content(body))
                .andExpect(status().isAccepted())
                .andReturn();

        String responseJson = ingestResult.getResponse().getContentAsString();
        String eventId = com.jayway.jsonpath.JsonPath.read(responseJson, "$.eventId");

        // Drive worker through 3 attempts (max_attempts = 3 for wm-test)
        for (int attempt = 1; attempt <= 3; attempt++) {
            forceReadyForWorker(UUID.fromString(eventId));
            int processed = processOutboxUseCase.processBatch();
            assertThat(processed).isEqualTo(1);
        }

        // Verify DEAD status and 3 failed delivery attempts recorded
        mockMvc.perform(get("/api/v1/events").param("status", EventStatus.DEAD.name()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.items[0].id").value(eventId))
                .andExpect(jsonPath("$.items[0].status").value("DEAD"))
                .andExpect(jsonPath("$.items[0].attempts").value(3));

        mockMvc.perform(get("/api/v1/events/{id}/attempts", eventId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(3))
                .andExpect(jsonPath("$[0].httpStatus").value(500))
                .andExpect(jsonPath("$[2].attemptNo").value(3));

        // Downstream recovers -> manual replay should deliver
        WIREMOCK.resetAll();
        WIREMOCK.stubFor(WireMock.post(urlEqualTo("/webhook"))
                .willReturn(aResponse().withStatus(200).withBody("{\"ok\":true}")));

        mockMvc.perform(post("/api/v1/events/{id}/replay", eventId))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.status").value("PENDING"))
                .andExpect(jsonPath("$.attempts").value(0));

        // Wait a tiny moment not needed because replay sets next_attempt_at = now()
        int processedReplay = processOutboxUseCase.processBatch();
        assertThat(processedReplay).isEqualTo(1);

        mockMvc.perform(get("/api/v1/events/{id}", eventId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("DELIVERED"));

        mockMvc.perform(get("/api/v1/events/{id}/attempts", eventId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(4))
                .andExpect(jsonPath("$[3].attemptNo").value(4))
                .andExpect(jsonPath("$[3].httpStatus").value(200));

        // Replaying an already DELIVERED event must be rejected with 409 Conflict
        mockMvc.perform(post("/api/v1/events/{id}/replay", eventId))
                .andExpect(status().isConflict());
    }

    private void forceReadyForWorker(UUID eventId) {
        jdbcClient.sql("""
                UPDATE outbox_events
                SET next_attempt_at = NOW() - INTERVAL '1 second'
                WHERE event_id = :eventId
                """)
                .param("eventId", eventId)
                .update();
    }
}
