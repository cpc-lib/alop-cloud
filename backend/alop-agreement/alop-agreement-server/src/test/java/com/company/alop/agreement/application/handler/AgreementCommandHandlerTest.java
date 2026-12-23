package com.company.alop.agreement.application.handler;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.company.alop.agreement.api.enums.AgreementStatus;
import com.company.alop.agreement.api.enums.AgreementType;
import com.company.alop.agreement.api.enums.PartyRole;
import com.company.alop.agreement.api.enums.PartyType;
import com.company.alop.agreement.application.command.AgreementCommands;
import com.company.alop.agreement.application.command.AgreementPartyCommands;
import com.company.alop.agreement.application.command.AgreementRenewalCommands;
import com.company.alop.agreement.domain.agreement.Agreement;
import com.company.alop.agreement.domain.change.AgreementChange;
import com.company.alop.agreement.domain.event.AgreementClosedEvent;
import com.company.alop.agreement.domain.event.AgreementEffectiveEvent;
import com.company.alop.agreement.domain.event.AgreementPartyChangedEvent;
import com.company.alop.agreement.domain.event.AgreementSignedEvent;
import com.company.alop.agreement.domain.event.RenewalPriorityCreatedEvent;
import com.company.alop.agreement.domain.item.AgreementItem;
import com.company.alop.agreement.domain.model.AgreementClosureFacts;
import com.company.alop.agreement.domain.model.AgreementErrors;
import com.company.alop.agreement.domain.renewal.RenewalPriority;
import com.company.alop.agreement.support.InMemoryAgreementRepositories;
import com.company.alop.framework.common.error.BusinessException;
import com.company.alop.framework.common.error.CommonErrors;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class AgreementCommandHandlerTest {

  private static final Instant NOW = Instant.parse("2025-12-01T00:00:00Z");
  private static final Instant START = Instant.parse("2026-01-01T00:00:00Z");
  private static final Instant END = Instant.parse("2027-01-01T00:00:00Z");

  private InMemoryAgreementRepositories repos;
  private AgreementCommandHandler handler;

  @BeforeEach
  void setUp() {
    repos = new InMemoryAgreementRepositories();
    AtomicLong ids = new AtomicLong(1000);
    handler = new AgreementCommandHandler(
        repos.agreements, repos.items, repos.parties, repos.changes, repos.signatures,
        repos.renewals, repos.publisher, repos.txPort(), ids::incrementAndGet);
  }

  private Agreement create() {
    return handler.createDraft(new AgreementCommands.CreateAgreementCommand(
        100L, "AGR-001", AgreementType.LEASE, 200L, 1L, 2L, null, START, END, "CNY",
        new BigDecimal("12000"), new BigDecimal("2000"), NOW));
  }

  private Agreement toEffective(Agreement agreement) {
    Agreement a = handler.submit(new AgreementCommands.SubmitAgreementCommand(100L, agreement.id(), 0, NOW));
    a = handler.approve(new AgreementCommands.ApproveAgreementCommand(100L, a.id(), 1, NOW));
    a = handler.startSignature(new AgreementCommands.StartSignatureCommand(100L, a.id(), 2, NOW));
    a = handler.sign(new AgreementCommands.SignAgreementCommand(
        100L, a.id(), 3, "req-1", "ELECTRONIC", "esign", 77L, "a".repeat(64), NOW, NOW));
    return handler.activate(new AgreementCommands.ActivateAgreementCommand(100L, a.id(), 4, NOW));
  }

  @Test
  void fullLifecyclePublishesSignedEffectiveAndClosedEvents() {
    Agreement created = create();
    repos.items.create(AgreementItem.create(
        500L, 100L, created.id(), 300L, 400L, START, END, new BigDecimal("1000"), BigDecimal.ONE,
        BigDecimal.ZERO, NOW, new BigDecimal("88.5"), "3.2", "MONTH", "electric:M-1", "T-1",
        "{\"plate\":\"A12345\"}"));

    Agreement effective = toEffective(created);
    assertEquals(AgreementStatus.EFFECTIVE, effective.status());
    assertEquals(5, effective.version());

    AgreementSignedEvent signed = repos.publisher.events.stream()
        .filter(AgreementSignedEvent.class::isInstance)
        .map(AgreementSignedEvent.class::cast).findFirst().orElseThrow();
    assertEquals("agreement.agreement.signed.v1", signed.eventType());
    assertEquals(1, signed.items().size());
    assertEquals(300L, signed.items().get(0).resourceUnitId());

    AgreementEffectiveEvent effectiveEvent = repos.publisher.events.stream()
        .filter(AgreementEffectiveEvent.class::isInstance)
        .map(AgreementEffectiveEvent.class::cast).findFirst().orElseThrow();
    assertEquals(java.util.List.of(300L), effectiveEvent.resourceUnitIds());

    Agreement expiring = handler.markExpiring(new AgreementCommands.MarkExpiringCommand(
        100L, effective.id(), 5, NOW));
    Agreement expired = handler.expire(new AgreementCommands.ExpireAgreementCommand(
        100L, expiring.id(), 6, NOW));
    Agreement closed = handler.close(new AgreementCommands.CloseAgreementCommand(
        100L, expired.id(), 7, AgreementClosureFacts.allCompleted(), "NORMAL_EXPIRY", NOW));
    assertEquals(AgreementStatus.CLOSED, closed.status());
    AgreementClosedEvent closedEvent = repos.publisher.events.stream()
        .filter(AgreementClosedEvent.class::isInstance)
        .map(AgreementClosedEvent.class::cast).findFirst().orElseThrow();
    assertEquals("NORMAL_EXPIRY", closedEvent.closureReason());
    assertTrue(closedEvent.settlementCompleted());
  }

  @Test
  void staleExpectedVersionFailsWithOptimisticLockConflict() {
    Agreement created = create();
    BusinessException ex = assertThrows(BusinessException.class,
        () -> handler.submit(new AgreementCommands.SubmitAgreementCommand(100L, created.id(), 9, NOW)));
    assertEquals(CommonErrors.OPTIMISTIC_LOCK_CONFLICT.code(), ex.error().code());
  }

  @Test
  void terminationAndCloseBlockedUntilFactsComplete() {
    Agreement effective = toEffective(create());
    Agreement terminating = handler.requestTermination(new AgreementCommands.RequestTerminationCommand(
        100L, effective.id(), 5, START.plusSeconds(86400), "customer request", NOW));
    assertEquals(AgreementStatus.TERMINATING, terminating.status());
    Agreement terminated = handler.terminate(new AgreementCommands.TerminateAgreementCommand(
        100L, terminating.id(), 6, NOW));
    assertEquals(AgreementStatus.TERMINATED, terminated.status());
    AgreementClosureFacts incomplete = new AgreementClosureFacts(
        true, true, false, true, true, true, true, true);
    BusinessException blocked = assertThrows(BusinessException.class,
        () -> handler.close(new AgreementCommands.CloseAgreementCommand(
            100L, terminated.id(), 7, incomplete, "EARLY", NOW)));
    assertEquals(AgreementErrors.AGREEMENT_NOT_CLOSABLE.code(), blocked.error().code());
    Agreement closed = handler.close(new AgreementCommands.CloseAgreementCommand(
        100L, terminated.id(), 7, AgreementClosureFacts.allCompleted(), "EARLY", NOW));
    assertEquals(AgreementStatus.CLOSED, closed.status());
  }

  @Test
  void draftPartyRulesEnforceSingleLesseeAndMasking() {
    Agreement agreement = create();
    var lessor = handler.addParty(new AgreementPartyCommands.AddAgreementPartyCommand(
        100L, agreement.id(), 9L, PartyRole.LESSOR, PartyType.COMPANY, null, 88L, null,
        "业主公司", "91310000MA1K", null, "李四", "13900139000", "lisi@example.com",
        "地址", "银行", "6222021234567890", "TAX-1", START, null, NOW));
    assertEquals("139****9000", lessor.phoneMaskedSnapshot());
    assertEquals("li***@example.com", lessor.emailMaskedSnapshot());

    handler.addParty(new AgreementPartyCommands.AddAgreementPartyCommand(
        100L, agreement.id(), 9L, PartyRole.LESSEE, PartyType.PERSON, 200L, null, null,
        "张三", null, "110101199001011234", "张三", "13800138000", "zhangsan@example.com",
        null, null, null, null, START, null, NOW));
    var lessee = repos.parties.rows.values().stream()
        .filter(p -> p.partyRole() == PartyRole.LESSEE).findFirst().orElseThrow();
    BusinessException secondLessee = assertThrows(BusinessException.class,
        () -> handler.addParty(new AgreementPartyCommands.AddAgreementPartyCommand(
            100L, agreement.id(), 9L, PartyRole.LESSEE, PartyType.PERSON, 201L, null, null,
            "王五", null, null, "王五", null, null, null, null, null, null, START, null, NOW)));
    assertEquals(AgreementErrors.AGREEMENT_PARTY_INVALID.code(), secondLessee.error().code());

    var removedLessee = handler.removeParty(new AgreementPartyCommands.RemoveAgreementPartyCommand(
        100L, agreement.id(), lessee.id(), lessee.version(), 9L, NOW));
    assertEquals("REMOVED", removedLessee.status());
    handler.addParty(new AgreementPartyCommands.AddAgreementPartyCommand(
        100L, agreement.id(), 9L, PartyRole.LESSEE, PartyType.PERSON, 201L, null, null,
        "王五", null, null, "王五", null, null, null, null, null, null, START, null, NOW));
    var removed = handler.removeParty(new AgreementPartyCommands.RemoveAgreementPartyCommand(
        100L, agreement.id(), lessor.id(), lessor.version(), 9L, NOW));
    assertEquals("REMOVED", removed.status());
  }

  @Test
  void signedPartyChangeAppendsChangeRecordAndKeepsHistory() {
    Agreement effective = toEffective(create());
    BusinessException direct = assertThrows(BusinessException.class,
        () -> handler.addParty(new AgreementPartyCommands.AddAgreementPartyCommand(
            100L, effective.id(), 9L, PartyRole.LESSEE, PartyType.PERSON, 200L, null, null,
            "张三", null, null, null, null, null, null, null, null, null, START, null, NOW)));
    assertEquals(AgreementErrors.AGREEMENT_PARTY_INVALID.code(), direct.error().code());

    AgreementChange change = handler.changeParty(new AgreementPartyCommands.ChangeAgreementPartyCommand(
        100L, effective.id(), 0L, "CHG-001", 9L, PartyRole.LESSEE, PartyType.PERSON, 201L, null,
        null, "李四", null, null, "李四", null, null, null, null, null, null,
        START.plusSeconds(86400), "change lessee", NOW));
    assertInstanceOf(AgreementChange.class, change);
    assertEquals("PARTY_CHANGE", change.changeType().name());
    assertTrue(repos.publisher.events.stream().anyMatch(AgreementPartyChangedEvent.class::isInstance));
  }

  @Test
  void renewalAndChangeCommandsCreateAggregatesAndEvents() {
    Agreement effective = toEffective(create());
    RenewalPriority priority = handler.createRenewal(new AgreementRenewalCommands.CreateRenewalCommand(
        100L, 0L, effective.id(), 300L, NOW, END.plusSeconds(10), "VIP", NOW));
    assertEquals(END, priority.priorityEnd());
    assertTrue(repos.publisher.events.stream().anyMatch(RenewalPriorityCreatedEvent.class::isInstance));

    AgreementChange change = handler.createChange(new AgreementRenewalCommands.CreateAgreementChangeCommand(
        100L, 0L, effective.id(), "CHG-002", com.company.alop.agreement.api.enums.AgreementChangeType.PRICE_CHANGE,
        START.plusSeconds(86400), "price", "{\"amount\":1000}", "{\"amount\":1100}", "wf-9", NOW));
    assertEquals("DRAFT", change.status().name());
    assertEquals(1, repos.changes.listByAgreement(100L, effective.id()).size());
  }
}
