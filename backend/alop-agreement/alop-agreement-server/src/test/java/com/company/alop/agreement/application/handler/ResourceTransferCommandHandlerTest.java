package com.company.alop.agreement.application.handler;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.company.alop.agreement.api.enums.AgreementType;
import com.company.alop.agreement.api.enums.ResourceTransferStatus;
import com.company.alop.agreement.application.command.ResourceTransferCommands;
import com.company.alop.agreement.domain.agreement.Agreement;
import com.company.alop.agreement.domain.event.ResourceTransferCompletedEvent;
import com.company.alop.agreement.domain.event.ResourceTransferFailedEvent;
import com.company.alop.agreement.domain.event.ResourceTransferRequestedEvent;
import com.company.alop.agreement.domain.model.AgreementErrors;
import com.company.alop.agreement.domain.resourcetransfer.ResourceTransfer;
import com.company.alop.agreement.support.InMemoryAgreementRepositories;
import com.company.alop.framework.common.error.BusinessException;
import com.company.alop.framework.common.error.CommonErrors;
import java.math.BigDecimal;
import java.time.Instant;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class ResourceTransferCommandHandlerTest {

  private static final Instant NOW = Instant.parse("2025-12-01T00:00:00Z");
  private static final Instant START = Instant.parse("2026-01-01T00:00:00Z");
  private static final Instant END = Instant.parse("2027-01-01T00:00:00Z");

  private InMemoryAgreementRepositories repos;
  private ResourceTransferCommandHandler handler;

  @BeforeEach
  void setUp() {
    repos = new InMemoryAgreementRepositories();
    Agreement agreement = Agreement.createDraft(
        10L, 100L, "AGR-001", AgreementType.LEASE, 200L, 1L, 2L, null, START, END, "CNY",
        new BigDecimal("12000"), new BigDecimal("2000"), NOW);
    agreement.submit(NOW);
    agreement.approve(NOW);
    agreement.startSignature(NOW);
    agreement.sign(NOW, NOW);
    repos.agreements.create(agreement);
    handler = new ResourceTransferCommandHandler(
        repos.agreements, repos.transfers, repos.publisher, repos.txPort());
  }

  private ResourceTransfer create(long id) {
    return handler.create(new ResourceTransferCommands.CreateResourceTransferCommand(
        100L, id, "RT-" + id, 10L, 200L, 300L, 301L, START.plusSeconds(3600), "UPGRADE",
        "room upgrade", true, true, NOW));
  }

  @Test
  void createQuoteAndExecuteToCompletedWithEvents() {
    ResourceTransfer t = create(900L);
    assertEquals(ResourceTransferStatus.DRAFT, t.status());
    assertTrue(repos.publisher.events.stream().anyMatch(ResourceTransferRequestedEvent.class::isInstance));

    t = handler.quote(new ResourceTransferCommands.QuoteResourceTransferCommand(
        100L, 900L, 0, new BigDecimal("100.01"), new BigDecimal("-20"), NOW));
    assertEquals(ResourceTransferStatus.QUOTED, t.status());
    assertEquals(new BigDecimal("100.01"), t.priceDifference());
    assertEquals(new BigDecimal("-20.00"), t.depositDifference());

    t = handler.execute(action(900L, 1, ResourceTransferCommands.Action.HOLD_TARGET));
    t = handler.execute(action(900L, 2, ResourceTransferCommands.Action.REQUEST_APPROVAL));
    t = handler.execute(new ResourceTransferCommands.ResourceTransferActionCommand(
        100L, 900L, 3, ResourceTransferCommands.Action.APPROVE, "wf-1", null, NOW));
    t = handler.execute(action(900L, 4, ResourceTransferCommands.Action.START_SIGNATURE));
    t = handler.execute(new ResourceTransferCommands.ResourceTransferActionCommand(
        100L, 900L, 5, ResourceTransferCommands.Action.SCHEDULE, null, NOW.plusSeconds(7200), NOW));
    t = handler.execute(action(900L, 6, ResourceTransferCommands.Action.START_EXECUTION));
    t = handler.execute(new ResourceTransferCommands.ResourceTransferActionCommand(
        100L, 900L, 7, ResourceTransferCommands.Action.COMPLETE, null, NOW.plusSeconds(8000), NOW));
    assertEquals(ResourceTransferStatus.COMPLETED, t.status());
    assertEquals("APPLIED", t.billingImpactStatus());
    assertEquals(8, t.version());
    assertTrue(repos.publisher.events.stream().anyMatch(ResourceTransferCompletedEvent.class::isInstance));
  }

  @Test
  void failureDuringExecutionPublishesFailedEvent() {
    create(901L);
    handler.quote(new ResourceTransferCommands.QuoteResourceTransferCommand(
        100L, 901L, 0, BigDecimal.TEN, BigDecimal.ZERO, NOW));
    handler.execute(action(901L, 1, ResourceTransferCommands.Action.HOLD_TARGET));
    handler.execute(action(901L, 2, ResourceTransferCommands.Action.REQUEST_APPROVAL));
    handler.execute(new ResourceTransferCommands.ResourceTransferActionCommand(
        100L, 901L, 3, ResourceTransferCommands.Action.APPROVE, "wf-1", null, NOW));
    handler.execute(action(901L, 4, ResourceTransferCommands.Action.START_SIGNATURE));
    handler.execute(new ResourceTransferCommands.ResourceTransferActionCommand(
        100L, 901L, 5, ResourceTransferCommands.Action.SCHEDULE, null, START, NOW));
    handler.execute(action(901L, 6, ResourceTransferCommands.Action.START_EXECUTION));
    ResourceTransfer failed = handler.execute(action(901L, 7, ResourceTransferCommands.Action.FAIL));
    assertEquals(ResourceTransferStatus.FAILED, failed.status());
    assertTrue(repos.publisher.events.stream().anyMatch(ResourceTransferFailedEvent.class::isInstance));
  }

  @Test
  void rejectsTargetConflictAndStaleVersion() {
    BusinessException conflict = assertThrows(BusinessException.class, () ->
        handler.create(new ResourceTransferCommands.CreateResourceTransferCommand(
            100L, 902L, "RT-902", 10L, 200L, 300L, 301L, START, "UPGRADE", null, true, false, NOW)));
    assertEquals(AgreementErrors.RESOURCE_TRANSFER_TARGET_CONFLICT.code(), conflict.error().code());

    create(903L);
    BusinessException stale = assertThrows(BusinessException.class, () ->
        handler.quote(new ResourceTransferCommands.QuoteResourceTransferCommand(
            100L, 903L, 5, BigDecimal.TEN, BigDecimal.ZERO, NOW)));
    assertEquals(CommonErrors.OPTIMISTIC_LOCK_CONFLICT.code(), stale.error().code());
  }

  private static ResourceTransferCommands.ResourceTransferActionCommand action(
      long id, int version, ResourceTransferCommands.Action action) {
    return new ResourceTransferCommands.ResourceTransferActionCommand(
        100L, id, version, action, null, null, NOW);
  }
}
