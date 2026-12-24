package com.company.alop.ownersettlement.application;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.company.alop.ownersettlement.api.enums.OwnerPayableStatus;
import com.company.alop.ownersettlement.api.enums.OwnerSettlementStatus;
import com.company.alop.ownersettlement.api.enums.OwnerType;
import com.company.alop.ownersettlement.api.enums.SettlementLineCategory;
import com.company.alop.ownersettlement.api.enums.SettlementSourceType;
import com.company.alop.ownersettlement.api.event.SourceFactRefreshEvent;
import com.company.alop.ownersettlement.api.event.StatementApprovedEvent;
import com.company.alop.ownersettlement.application.assembler.OwnerSettlementAssembler;
import com.company.alop.ownersettlement.application.command.ApproveOwnerStatementCommand;
import com.company.alop.ownersettlement.application.query.OwnerSettlementQueryService;
import com.company.alop.ownersettlement.application.saga.StatementPayableSagaCoordinator;
import com.company.alop.ownersettlement.domain.eligibility.EligibleSourceFact;
import com.company.alop.ownersettlement.domain.model.MoneyAmount;
import com.company.alop.ownersettlement.domain.model.SourceReference;
import com.company.alop.ownersettlement.domain.owner.PropertyOwner;
import com.company.alop.ownersettlement.domain.statement.OwnerStatement;
import com.company.alop.ownersettlement.infrastructure.client.ApPayableClient;
import com.company.alop.ownersettlement.infrastructure.integration.OwnerSettlementIntegrationTaskStore;
import com.company.alop.ownersettlement.infrastructure.mq.OwnerSettlementEventPublisher;
import com.company.alop.ownersettlement.infrastructure.persistence.converter.OwnerSettlementPersistenceConverter;
import com.company.alop.ownersettlement.infrastructure.persistence.repository.InMemoryConsumedSourceRepository;
import com.company.alop.ownersettlement.infrastructure.persistence.repository.InMemoryOwnerOperatingAgreementRepository;
import com.company.alop.ownersettlement.infrastructure.persistence.repository.InMemoryOwnerSettlementBatchRepository;
import com.company.alop.ownersettlement.infrastructure.persistence.repository.InMemoryOwnerStatementRepository;
import com.company.alop.ownersettlement.infrastructure.persistence.repository.InMemoryPropertyOwnerRepository;
import com.company.alop.ownersettlement.infrastructure.persistence.repository.InMemorySettlementRuleRepository;
import com.company.alop.ownersettlement.interfaces.mq.OwnerSettlementEventConsumer;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

class OwnerSettlementApplicationTest {

  private static final Instant NOW = Instant.parse("2026-07-31T08:00:00Z");
  private static final Clock CLOCK = Clock.fixed(NOW, ZoneOffset.UTC);

  @Test
  void approveStatementIsIdempotentAndEmitsCanonicalEventToAp() {
    InMemoryOwnerStatementRepository stmtRepo = new InMemoryOwnerStatementRepository();
    OwnerStatement statement = new OwnerStatement(
        10L, 1L, "ST-202607", 100L, LocalDate.of(2026, 7, 1), LocalDate.of(2026, 8, 1),
        MoneyAmount.of("10000.00"), MoneyAmount.of("1020.00"), MoneyAmount.of("8980.00"),
        "CNY", List.of(500L), OwnerSettlementStatus.REVIEWING, null, null, 0, NOW, NOW);
    stmtRepo.save(statement);

    AtomicInteger apCallCount = new AtomicInteger();
    ApPayableClient apClient = req -> {
      apCallCount.incrementAndGet();
      return new ApPayableClient.CreateOwnerPayableResponse(9001L, OwnerPayableStatus.CREATED);
    };
    OwnerSettlementIntegrationTaskStore taskStore = new OwnerSettlementIntegrationTaskStore();
    OwnerSettlementEventPublisher publisher = new OwnerSettlementEventPublisher();
    StatementPayableSagaCoordinator saga =
        new StatementPayableSagaCoordinator(stmtRepo, apClient, taskStore, publisher, CLOCK);

    ApproveOwnerStatementCommand cmd =
        new ApproveOwnerStatementCommand(1L, 10L, 0, "Approved", "idem-stmt-10-v0");
    OwnerStatement first = saga.approveAndHandoffToAp(cmd, List.of("{\"ruleId\":11,\"versionNo\":3}"));
    OwnerStatement duplicate = saga.approveAndHandoffToAp(cmd, List.of("{\"ruleId\":11,\"versionNo\":3}"));

    assertEquals(1, apCallCount.get());
    assertEquals(OwnerSettlementStatus.PAYABLE_CREATED, first.status());
    assertEquals(Long.valueOf(9001L), duplicate.payableLink().apPayableId());
    assertEquals(1, publisher.publishedEvents().size());
    assertEquals(StatementApprovedEvent.EVENT_TYPE, publisher.publishedEvents().get(0).eventType());
  }

  @Test
  void tenantIsolationAndConverterRoundTripAndInboxDeduplication() {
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
    StatementPayableSagaCoordinator saga = new StatementPayableSagaCoordinator(
        new InMemoryOwnerStatementRepository(),
        req -> new ApPayableClient.CreateOwnerPayableResponse(1L, OwnerPayableStatus.CREATED),
        new OwnerSettlementIntegrationTaskStore(),
        new OwnerSettlementEventPublisher(),
        CLOCK);
    OwnerSettlementEventConsumer consumer = new OwnerSettlementEventConsumer(saga);
    SourceFactRefreshEvent evt = new SourceFactRefreshEvent(
        "evt-1", "finance.collection.created.v1", 100L, "RECEIVABLE_ALLOCATION", "RA-1",
        1L, 50L, LocalDate.of(2026, 7, 10), NOW);
    assertTrue(consumer.onSourceFactEvent(evt));
    assertFalse(consumer.onSourceFactEvent(evt));
    assertEquals(1, consumer.recordedRefreshSignals().size());
  }
}
