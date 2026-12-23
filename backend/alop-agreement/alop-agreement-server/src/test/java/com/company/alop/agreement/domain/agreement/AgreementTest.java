package com.company.alop.agreement.domain.agreement;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.company.alop.agreement.api.enums.AgreementStatus;
import com.company.alop.agreement.api.enums.AgreementType;
import com.company.alop.agreement.domain.model.AgreementClosureFacts;
import com.company.alop.agreement.domain.model.AgreementErrors;
import com.company.alop.agreement.domain.model.AgreementPeriod;
import com.company.alop.agreement.domain.model.Money;
import com.company.alop.agreement.domain.policy.AgreementExpiryPolicy;
import com.company.alop.framework.common.error.BusinessException;
import java.math.BigDecimal;
import java.time.Instant;
import org.junit.jupiter.api.Test;

class AgreementTest {

  static final Instant NOW = Instant.parse("2025-12-01T00:00:00Z");
  static final Instant START = Instant.parse("2026-01-01T00:00:00Z");
  static final Instant END = Instant.parse("2027-01-01T00:00:00Z");

  static Agreement draft() {
    return Agreement.createDraft(
        1L, 100L, "AGR-001", AgreementType.LEASE, 200L, 300L, 400L, null, START, END, "cny",
        new BigDecimal("12000.005"), new BigDecimal("2000"), NOW);
  }

  @Test
  void followsFrozenLifecycleToClosed() {
    Agreement a = draft();
    assertEquals(AgreementStatus.DRAFT, a.status());
    assertEquals(0, a.version());
    assertEquals("CNY", a.currency());
    assertEquals(new BigDecimal("12000.01"), a.totalAmount());

    a.submit(NOW.plusSeconds(1));
    a.approve(NOW.plusSeconds(2));
    a.startSignature(NOW.plusSeconds(3));
    a.sign(NOW.plusSeconds(4), NOW.plusSeconds(4));
    assertEquals(AgreementStatus.SIGNED, a.status());
    assertNotNull(a.signTime());
    a.activate(NOW.plusSeconds(5));
    a.markExpiring(NOW.plusSeconds(6));
    a.expire(NOW.plusSeconds(7));
    a.close(AgreementClosureFacts.allCompleted(), NOW.plusSeconds(8));

    assertEquals(AgreementStatus.CLOSED, a.status());
    assertEquals(8, a.version());
    assertTrue(a.status().isTerminal());
    assertTrue(a.status().isSignedOrLater());
  }

  @Test
  void rejectsInvalidTransitionAndAlreadySigned() {
    Agreement a = draft();
    BusinessException ex = assertThrows(BusinessException.class, () -> a.approve(NOW));
    assertEquals(AgreementErrors.AGREEMENT_INVALID_STATE.code(), ex.error().code());
    assertTrue(AgreementStateMachine.nextStates(AgreementStatus.DRAFT).contains(AgreementStatus.PENDING_APPROVAL));

    a.submit(NOW);
    a.approve(NOW);
    a.startSignature(NOW);
    a.sign(NOW, NOW);
    BusinessException signed = assertThrows(BusinessException.class, () -> a.sign(NOW, NOW));
    assertEquals(AgreementErrors.AGREEMENT_ALREADY_SIGNED.code(), signed.error().code());
  }

  @Test
  void pendingApprovalMayBeRejectedBackToDraft() {
    Agreement a = draft();
    a.submit(NOW);
    a.reject(NOW);
    assertEquals(AgreementStatus.DRAFT, a.status());
    assertEquals(2, a.version());
  }

  @Test
  void closureRequiresTerminalStateAndAllFacts() {
    Agreement a = draft();
    a.submit(NOW);
    a.approve(NOW);
    a.startSignature(NOW);
    a.sign(NOW, NOW);
    a.activate(NOW);
    AgreementClosureFacts partial = new AgreementClosureFacts(
        true, true, false, true, false, true, true, true);
    assertFalse(partial.closable());
    assertEquals(2, partial.blockers().size());
    BusinessException ex = assertThrows(BusinessException.class,
        () -> a.close(AgreementClosureFacts.allCompleted(), NOW));
    assertEquals(AgreementErrors.AGREEMENT_NOT_CLOSABLE.code(), ex.error().code());
  }

  @Test
  void expiryPolicyEmitsDeterministicReminderAndMarksExpiringAtD90() {
    Agreement a = draft();
    a.submit(NOW);
    a.approve(NOW);
    a.startSignature(NOW);
    a.sign(NOW, NOW);
    a.activate(NOW);
    Instant d90 = END.minus(90, java.time.temporal.ChronoUnit.DAYS);
    AgreementExpiryPolicy policy = new AgreementExpiryPolicy();
    var event = policy.reminderFor(a, d90);
    assertTrue(event.isPresent());
    assertEquals("AGR:1:D90", event.get().data().get("triggerKey"));
    assertEquals(AgreementStatus.EXPIRING, a.status());
    assertEquals("D90", a.expiryStage());

    var d30 = policy.reminderFor(a, END.minus(30, java.time.temporal.ChronoUnit.DAYS));
    assertTrue(d30.isPresent());
    assertEquals("AGR:1:D30", d30.get().data().get("triggerKey"));
    assertTrue(policy.reminderFor(a, END.minus(29, java.time.temporal.ChronoUnit.DAYS)).isEmpty());
    assertTrue(policy.reminderFor(a, END.plusSeconds(1)).isEmpty());
  }

  @Test
  void periodAndMoneyValueObjectsValidateInvariants() {
    assertThrows(IllegalArgumentException.class, () -> new AgreementPeriod(END, START));
    AgreementPeriod period = new AgreementPeriod(START, END);
    assertTrue(period.contains(START));
    assertFalse(period.contains(END));
    assertTrue(period.overlaps(new AgreementPeriod(START.minusSeconds(10), START.plusSeconds(10))));

    Money money = Money.of(new BigDecimal("10.005"), "cny");
    assertEquals(new BigDecimal("10.01"), money.amount());
    assertEquals(new BigDecimal("20.02"), money.plus(money).amount());
    assertThrows(IllegalArgumentException.class,
        () -> money.plus(Money.of(BigDecimal.ONE, "USD")));
  }
}
