package com.company.alop.agreement.infrastructure.integration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.company.alop.agreement.api.enums.AgreementType;
import com.company.alop.agreement.domain.agreement.Agreement;
import com.company.alop.agreement.domain.event.AgreementPartyChangedEvent;
import com.company.alop.agreement.domain.event.AgreementSignedEvent;
import com.company.alop.agreement.infrastructure.persistence.repository.MybatisAgreementRepository;
import com.company.alop.agreement.infrastructure.persistence.repository.MybatisAgreementSessionSupport;
import com.company.alop.framework.common.messaging.InternalEventContext;
import com.company.alop.framework.outbox.JdbcOutboxStore;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.Statement;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.Test;

class AgreementIntegrationAdaptersTest {

  private static final Instant NOW = Instant.parse("2025-12-01T00:00:00Z");
  private static final Instant START = Instant.parse("2026-01-01T00:00:00Z");
  private static final Instant END = Instant.parse("2027-01-01T00:00:00Z");

  @Test
  void envelopeSerializerAlignsTenantIdTypeWithEventSchema() throws Exception {
    AgreementSignedEvent signed = new AgreementSignedEvent(
        100L, 10L, 4L, "AGR-001", 200L, "LEASE", START, END, "CNY",
        new BigDecimal("12000.00"), List.of(new AgreementSignedEvent.Item(300L, 400L, START, END)), NOW);
    JsonNode signedNode = new ObjectMapper().readTree(
        AgreementEventEnvelopeSerializer.serialize(signed, "evt-1"));
    assertEquals("agreement.agreement.signed.v1", signedNode.path("eventType").asText());
    assertEquals("1.0", signedNode.path("eventVersion").asText());
    assertTrue(signedNode.path("tenantId").isTextual());
    assertEquals("100", signedNode.path("tenantId").asText());
    assertEquals(300L, signedNode.path("data").path("items").get(0).path("resourceUnitId").asLong());

    AgreementPartyChangedEvent partyChanged = new AgreementPartyChangedEvent(
        100L, 10L, 6L, 55L, NOW);
    JsonNode partyNode = new ObjectMapper().readTree(
        AgreementEventEnvelopeSerializer.serialize(partyChanged, "evt-2"));
    assertTrue(partyNode.path("tenantId").isNumber());
    assertEquals(100L, partyNode.path("tenantId").asLong());
    assertEquals(55L, partyNode.path("data").path("changeId").asLong());
  }

  @Test
  void outboxPublisherWritesAtomicallyInsideAgreementTransaction() throws Exception {
    JdbcDataSource ds = new JdbcDataSource();
    ds.setURL("jdbc:h2:mem:agout_" + UUID.randomUUID().toString().replace("-", "") + ";MODE=MySQL;DB_CLOSE_DELAY=-1");
    try (Connection c = ds.getConnection(); Statement st = c.createStatement()) {
      st.execute("CREATE ALIAS IF NOT EXISTS UTC_TIMESTAMP AS 'java.sql.Timestamp utcTs(int scale) { return new java.sql.Timestamp(System.currentTimeMillis()); }'");
      st.execute("CREATE TABLE agreement (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, agreement_no VARCHAR(64) NOT NULL, agreement_type VARCHAR(32) NOT NULL, customer_id BIGINT NOT NULL, source_quotation_version_id BIGINT NOT NULL, source_reservation_id BIGINT NOT NULL, previous_agreement_id BIGINT NULL, sign_time TIMESTAMP NULL, start_time TIMESTAMP NOT NULL, end_time TIMESTAMP NOT NULL, currency VARCHAR(8) NOT NULL, total_amount DECIMAL(18,2) NOT NULL, deposit_amount DECIMAL(18,2) NOT NULL, status VARCHAR(32) NOT NULL, expiry_stage VARCHAR(16) NOT NULL, workflow_instance_id VARCHAR(128) NULL, version INT NOT NULL, created_at TIMESTAMP NOT NULL, updated_at TIMESTAMP NOT NULL)");
      st.execute("CREATE TABLE mq_outbox (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, event_id VARCHAR(64) NOT NULL, aggregate_type VARCHAR(64) NOT NULL, aggregate_id VARCHAR(64) NOT NULL, aggregate_version BIGINT NOT NULL, event_type VARCHAR(128) NOT NULL, event_version VARCHAR(16) NOT NULL, payload VARCHAR(8192) NOT NULL, status VARCHAR(16) NOT NULL, retry_count INT NOT NULL DEFAULT 0, next_retry_at TIMESTAMP NULL, claim_token VARCHAR(128) NULL, created_at TIMESTAMP NOT NULL, published_at TIMESTAMP NULL)");
    }
    var factory = InternalEventContext.class.getDeclaredMethod("provider", String.class);
    factory.setAccessible(true);
    InternalEventContext.Provider provider =
        (InternalEventContext.Provider) factory.invoke(null, "alop-agreement");
    MybatisAgreementSessionSupport support = new MybatisAgreementSessionSupport(ds);
    MybatisAgreementRepository repo = new MybatisAgreementRepository(support);
    AtomicLong ids = new AtomicLong(1000);
    OutboxAgreementEventPublisher publisher = new OutboxAgreementEventPublisher(
        ds, support, new JdbcOutboxStore(), provider, ids::incrementAndGet);

    Agreement agreement = Agreement.createDraft(
        1L, 100L, "AGR-001", AgreementType.LEASE, 200L, 1L, 2L, null, START, END, "CNY",
        new BigDecimal("12000"), BigDecimal.ZERO, NOW);
    AgreementSignedEvent event = new AgreementSignedEvent(
        100L, 1L, 0L, "AGR-001", 200L, "LEASE", START, END, "CNY",
        new BigDecimal("12000"), List.of(), NOW);
    support.inTransaction(() -> {
      repo.create(agreement);
      publisher.publish(List.of(event));
      return null;
    });

    try (Connection c = ds.getConnection(); Statement st = c.createStatement()) {
      try (ResultSet rs = st.executeQuery("SELECT COUNT(*) FROM agreement WHERE id = 1")) {
        assertTrue(rs.next());
        assertEquals(1, rs.getInt(1));
      }
      try (ResultSet rs = st.executeQuery("SELECT event_type, payload FROM mq_outbox WHERE tenant_id = 100")) {
        assertTrue(rs.next());
        assertEquals("agreement.agreement.signed.v1", rs.getString(1));
        JsonNode payload = new ObjectMapper().readTree(rs.getString(2));
        assertEquals("agreement.agreement.signed.v1", payload.path("eventType").asText());
        assertEquals("1", payload.path("aggregateId").asText());
      }
    }

    Agreement rolledBack = Agreement.createDraft(
        2L, 100L, "AGR-ROLLBACK", AgreementType.LEASE, 200L, 1L, 2L, null, START, END, "CNY",
        new BigDecimal("100"), BigDecimal.ZERO, NOW);
    AgreementSignedEvent event2 = new AgreementSignedEvent(
        100L, 2L, 0L, "AGR-ROLLBACK", 200L, "LEASE", START, END, "CNY",
        new BigDecimal("100"), List.of(), NOW);
    try {
      support.inTransaction(() -> {
        repo.create(rolledBack);
        publisher.publish(List.of(event2));
        throw new IllegalStateException("rollback");
      });
    } catch (IllegalStateException expected) {
      // expected rollback
    }
    try (Connection c = ds.getConnection(); Statement st = c.createStatement();
         ResultSet rs = st.executeQuery("SELECT COUNT(*) FROM mq_outbox WHERE tenant_id = 100")) {
      assertTrue(rs.next());
      assertEquals(1, rs.getInt(1));
    }
  }
}
