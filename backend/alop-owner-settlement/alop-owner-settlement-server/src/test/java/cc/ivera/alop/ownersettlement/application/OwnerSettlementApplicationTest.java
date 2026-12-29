package cc.ivera.alop.ownersettlement.application;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import cc.ivera.alop.ownersettlement.api.enums.OwnerPayableStatus;
import cc.ivera.alop.ownersettlement.api.enums.OwnerSettlementStatus;
import cc.ivera.alop.ownersettlement.api.enums.OwnerType;
import cc.ivera.alop.ownersettlement.api.enums.SettlementLineCategory;
import cc.ivera.alop.ownersettlement.api.enums.SettlementSourceType;
import cc.ivera.alop.ownersettlement.api.event.SourceFactRefreshEvent;
import cc.ivera.alop.ownersettlement.api.event.StatementApprovedEvent;
import cc.ivera.alop.ownersettlement.application.assembler.OwnerSettlementAssembler;
import cc.ivera.alop.ownersettlement.application.command.ApproveOwnerStatementCommand;
import cc.ivera.alop.ownersettlement.application.query.OwnerSettlementQueryService;
import cc.ivera.alop.ownersettlement.application.saga.StatementPayableSagaCoordinator;
import cc.ivera.alop.ownersettlement.domain.eligibility.EligibleSourceFact;
import cc.ivera.alop.ownersettlement.domain.model.MoneyAmount;
import cc.ivera.alop.ownersettlement.domain.model.SourceReference;
import cc.ivera.alop.ownersettlement.domain.owner.PropertyOwner;
import cc.ivera.alop.ownersettlement.domain.statement.OwnerStatement;
import cc.ivera.alop.ownersettlement.infrastructure.client.ApPayableClient;
import cc.ivera.alop.ownersettlement.infrastructure.integration.OwnerSettlementIntegrationTaskStore;
import cc.ivera.alop.ownersettlement.infrastructure.mq.OwnerSettlementEventPublisher;
import cc.ivera.alop.ownersettlement.infrastructure.persistence.converter.OwnerSettlementPersistenceConverter;
import cc.ivera.alop.ownersettlement.infrastructure.persistence.repository.InMemoryConsumedSourceRepository;
import cc.ivera.alop.ownersettlement.infrastructure.persistence.repository.InMemoryOwnerOperatingAgreementRepository;
import cc.ivera.alop.ownersettlement.infrastructure.persistence.repository.InMemoryOwnerSettlementBatchRepository;
import cc.ivera.alop.ownersettlement.infrastructure.persistence.repository.InMemoryOwnerStatementRepository;
import cc.ivera.alop.ownersettlement.infrastructure.persistence.repository.InMemoryPropertyOwnerRepository;
import cc.ivera.alop.ownersettlement.infrastructure.persistence.repository.InMemorySettlementRuleRepository;
import cc.ivera.alop.framework.saga.DurableSagaExecutor;
import cc.ivera.alop.framework.saga.JdbcSagaStore;
import cc.ivera.alop.framework.saga.SagaAlertSink;
import cc.ivera.alop.framework.saga.SagaRecoveryJob;
import cc.ivera.alop.framework.saga.SagaRetryPolicy;
import cc.ivera.alop.framework.saga.SagaStatus;
import cc.ivera.alop.ownersettlement.interfaces.mq.OwnerSettlementEventConsumer;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.Statement;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.Test;

class OwnerSettlementApplicationTest {

  private static final Instant NOW = Instant.parse("2026-07-31T08:00:00Z");
  private static final Clock CLOCK = Clock.fixed(NOW, ZoneOffset.UTC);

  private static JdbcDataSource newOsSagaDataSource() throws Exception {
    JdbcDataSource ds = new JdbcDataSource();
    ds.setURL("jdbc:h2:mem:os_saga_" + UUID.randomUUID().toString().replace("-", "") + ";MODE=MySQL;DB_CLOSE_DELAY=-1");
    try (InputStream in = OwnerSettlementApplicationTest.class
            .getResourceAsStream("/db/extensions/V100__durable_saga_tables.sql");
         Connection conn = ds.getConnection();
         Statement st = conn.createStatement()) {
      for (String raw : new String(in.readAllBytes(), StandardCharsets.UTF_8).split(";")) {
        String sql = raw.strip();
        if (!sql.isEmpty()) {
          st.execute(sql);
        }
      }
    }
    return ds;
  }

  @Test
  void approveStatementIsIdempotentResumesAfterApTransientFailureAndEmitsCanonicalEvent() throws Exception {
    JdbcDataSource ds = newOsSagaDataSource();
    AtomicLong ids = new AtomicLong(1000L);
    JdbcSagaStore store = new JdbcSagaStore(ids::incrementAndGet, CLOCK);
    DurableSagaExecutor executor =
        new DurableSagaExecutor(store, new SagaRetryPolicy(10, 3), SagaAlertSink.noop(), CLOCK);

    InMemoryOwnerStatementRepository stmtRepo = new InMemoryOwnerStatementRepository();
    OwnerStatement statement = new OwnerStatement(
        10L, 1L, "ST-202607", 100L, LocalDate.of(2026, 7, 1), LocalDate.of(2026, 8, 1),
        MoneyAmount.of("10000.00"), MoneyAmount.of("1020.00"), MoneyAmount.of("8980.00"),
        "CNY", List.of(500L), OwnerSettlementStatus.REVIEWING, null, null, 0, NOW, NOW);
    stmtRepo.save(statement);

    AtomicInteger apCallCount = new AtomicInteger();
    ApPayableClient apClient = req -> {
      if (apCallCount.incrementAndGet() == 1) {
        throw new IllegalStateException("AP service temporarily unavailable");
      }
      return new ApPayableClient.CreateOwnerPayableResponse(9001L, OwnerPayableStatus.CREATED);
    };
    OwnerSettlementIntegrationTaskStore taskStore = new OwnerSettlementIntegrationTaskStore();
    OwnerSettlementEventPublisher publisher = new OwnerSettlementEventPublisher();
    StatementPayableSagaCoordinator saga = new StatementPayableSagaCoordinator(
        stmtRepo, apClient, taskStore, publisher, CLOCK, ds, store, executor);

    ApproveOwnerStatementCommand cmd =
        new ApproveOwnerStatementCommand(1L, 10L, 0, "Approved", "idem-stmt-10-v0");
    // Attempt 1 approves & publishes (Step 1 SUCCEEDED), then AP call fails -> RETRY_WAIT.
    saga.approveAndHandoffToAp(cmd, List.of("{\"ruleId\":11,\"versionNo\":3}"));
    assertEquals(SagaStatus.RETRY_WAIT, saga.findSaga(1L, "idem-stmt-10-v0").orElseThrow().status());
    assertEquals(1, publisher.publishedEvents().size());

    // Recovery job drives Step 2 & Step 3 without re-publishing Step 1.
    try (Connection conn = ds.getConnection()) {
      assertEquals(1, store.claimDue(conn, "worker-a", NOW.plusSeconds(20), NOW.plusSeconds(80), 10).size());
      assertTrue(store.claimDue(conn, "worker-b", NOW.plusSeconds(30), NOW.plusSeconds(90), 10).isEmpty());
      SagaRecoveryJob job = new SagaRecoveryJob(
          store,
          new DurableSagaExecutor(store, new SagaRetryPolicy(10, 3), SagaAlertSink.noop(),
              Clock.fixed(NOW.plusSeconds(95), ZoneOffset.UTC)),
          SagaRecoveryJob.registry(saga.recoveryDefinition()),
          SagaAlertSink.noop(),
          Clock.fixed(NOW.plusSeconds(95), ZoneOffset.UTC),
          60);
      SagaRecoveryJob.Outcome outcome = job.runOnce(conn, 10);
      assertEquals(1, outcome.claimed());
      assertEquals(1, outcome.driven());
    }

    OwnerStatement duplicate = saga.approveAndHandoffToAp(cmd, List.of("{\"ruleId\":11,\"versionNo\":3}"));
    assertEquals(2, apCallCount.get());
    assertEquals(OwnerSettlementStatus.PAYABLE_CREATED, duplicate.status());
    assertEquals(Long.valueOf(9001L), duplicate.payableLink().apPayableId());
    assertEquals(1, publisher.publishedEvents().size());
    assertEquals(StatementApprovedEvent.EVENT_TYPE, publisher.publishedEvents().get(0).eventType());
    assertEquals(SagaStatus.COMPLETED, saga.findSaga(1L, "idem-stmt-10-v0").orElseThrow().status());
  }

  @Test
  void tenantIsolationAndConverterRoundTripAndInboxDeduplication() throws Exception {
    InMemoryPropertyOwnerRepository ownerRepo = new InMemoryPropertyOwnerRepository();
    PropertyOwner ownerA = PropertyOwner.create(1L, 100L, "OWN-A", OwnerType.COMPANY, "Alpha", "TX-A", NOW);
    PropertyOwner ownerB = PropertyOwner.create(2L, 200L, "OWN-B", OwnerType.PERSON, "Beta", "TX-B", NOW);
    ownerRepo.save(ownerA);
    ownerRepo.save(ownerB);

    OwnerSettlementQueryService query = new OwnerSettlementQueryService(
        ownerRepo,
        new InMemoryOwnerOperatingAgreementRepository(),
        new InMemorySettlementRuleRepository(),
        new InMemoryOwnerSettlementBatchRepository(),
        new InMemoryOwnerStatementRepository(),
        new InMemoryConsumedSourceRepository(),
        new OwnerSettlementAssembler());

    assertEquals(1, query.listOwners(100L).size());
    assertTrue(query.getOwner(100L, 2L).isEmpty());

    // Converter round-trip fidelity
    OwnerSettlementPersistenceConverter converter = new OwnerSettlementPersistenceConverter();
    PropertyOwner roundTripped = converter.toDomain(converter.toEntity(ownerA));
    assertEquals(ownerA.ownerNo(), roundTripped.ownerNo());
    assertEquals(ownerA.tenantId(), roundTripped.tenantId());

    // Cross-period fact rejected in EligibilityPreview
    EligibleSourceFact juneFact = new EligibleSourceFact(
        100L, 1L, 50L, SourceReference.of(SettlementSourceType.BILL, "B-JUNE"),
        SettlementLineCategory.REVENUE, MoneyAmount.of("500.00"), LocalDate.of(2026, 6, 30), true);
    var preview = query.previewEligibility(
        100L, 1L, LocalDate.of(2026, 7, 1), LocalDate.of(2026, 8, 1), List.of(juneFact));
    assertEquals(0, preview.eligibleCount());
    assertEquals(1, preview.rejectedCount());
    assertEquals("OUTSIDE_BATCH_PERIOD", preview.candidates().get(0).reason());

    // MQ consumer Inbox deduplication
    JdbcDataSource ds2 = newOsSagaDataSource();
    AtomicLong ids2 = new AtomicLong(2000L);
    JdbcSagaStore store2 = new JdbcSagaStore(ids2::incrementAndGet, CLOCK);
    StatementPayableSagaCoordinator saga = new StatementPayableSagaCoordinator(
        new InMemoryOwnerStatementRepository(),
        req -> new ApPayableClient.CreateOwnerPayableResponse(1L, OwnerPayableStatus.CREATED),
        new OwnerSettlementIntegrationTaskStore(),
        new OwnerSettlementEventPublisher(),
        CLOCK, ds2, store2,
        new DurableSagaExecutor(store2, SagaRetryPolicy.defaults(), SagaAlertSink.noop(), CLOCK));
    OwnerSettlementEventConsumer consumer = new OwnerSettlementEventConsumer(saga);
    SourceFactRefreshEvent evt = new SourceFactRefreshEvent(
        "evt-1", "finance.collection.created.v1", 100L, "RECEIVABLE_ALLOCATION", "RA-1",
        1L, 50L, LocalDate.of(2026, 7, 10), NOW);
    assertTrue(consumer.onSourceFactEvent(evt));
    assertFalse(consumer.onSourceFactEvent(evt));
    assertEquals(1, consumer.recordedRefreshSignals().size());
  }
}
