package com.company.alop.agreement.domain.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.company.alop.agreement.api.enums.AgreementStatus;
import com.company.alop.agreement.api.enums.AgreementType;
import com.company.alop.agreement.domain.agreement.Agreement;
import com.company.alop.agreement.domain.model.AgreementClosureFacts;
import com.company.alop.agreement.domain.model.AgreementErrors;
import com.company.alop.agreement.domain.renewal.RenewalPriority;
import com.company.alop.agreement.domain.signature.SignatureProcess;
import com.company.alop.agreement.domain.termination.AgreementTermination;
import com.company.alop.framework.common.error.BusinessException;
import java.math.BigDecimal;
import java.time.Instant;
import org.junit.jupiter.api.Test;

class AgreementDomainServiceTest {

  private static final Instant NOW = Instant.parse("2025-12-01T00:00:00Z");
  private static final Instant START = Instant.parse("2026-01-01T00:00:00Z");
  private static final Instant END = Instant.parse("2027-01-01T00:00:00Z");
  private final AgreementDomainService service = new AgreementDomainService();

  private static Agreement waitingSignature() {
    Agreement a = Agreement.createDraft(
        1L, 100L, "AGR-1", AgreementType.LEASE, 200L, 1L, 2L, null, START, END, "CNY",
        new BigDecimal("1000"), BigDecimal.ZERO, NOW);
    a.submit(NOW);
    a.approve(NOW);
    a.startSignature(NOW);
    return a;
  }

  @Test
  void signRequiresSignedSignatureProcessBoundToSameAgreement() {
    Agreement agreement = waitingSignature();
    SignatureProcess process = SignatureProcess.create(5L, 100L, 1L, "esign", "ELECTRONIC", NOW);
    process.start("P-1", NOW);
    assertThrows(BusinessException.class, () -> service.sign(agreement, process, NOW));
    process.markSigned(9L, "a".repeat(64), NOW);
    service.sign(agreement, process, NOW);
    assertEquals(AgreementStatus.SIGNED, agreement.status());
    assertEquals(NOW, agreement.signTime());

    SignatureProcess otherTenant = SignatureProcess.create(6L, 999L, 1L, "esign", "ELECTRONIC", NOW);
    otherTenant.start("P-2", NOW);
    otherTenant.markSigned(9L, "a".repeat(64), NOW);
    Agreement second = waitingSignature();
    assertThrows(BusinessException.class, () -> service.sign(second, otherTenant, NOW));
  }

  @Test
  void terminationValidatesStateAndEffectiveDateInsidePeriod() {
    Agreement agreement = waitingSignature();
    agreement.sign(NOW, NOW);
    assertThrows(BusinessException.class,
        () -> service.requestTermination(agreement, AgreementTermination.of(START, "early"), NOW));
    agreement.activate(NOW);
    assertThrows(IllegalArgumentException.class,
        () -> service.requestTermination(agreement, AgreementTermination.of(END.plusSeconds(1), "late"), NOW));
    service.requestTermination(agreement, AgreementTermination.of(START.plusSeconds(86400), "move out"), NOW);
    assertEquals(AgreementStatus.TERMINATING, agreement.status());
    agreement.terminate(NOW);
    service.close(agreement, AgreementClosureFacts.allCompleted(), NOW);
    assertEquals(AgreementStatus.CLOSED, agreement.status());
  }

  @Test
  void closeFailsWhenFactsIncompleteOrStatusNotTerminal() {
    Agreement agreement = waitingSignature();
    agreement.sign(NOW, NOW);
    agreement.activate(NOW);
    BusinessException ex = assertThrows(BusinessException.class,
        () -> service.close(agreement, AgreementClosureFacts.allCompleted(), NOW));
    assertEquals(AgreementErrors.AGREEMENT_NOT_CLOSABLE.code(), ex.error().code());
  }

  @Test
  void renewalPriorityOnlyForEffectiveAgreementsAndCappedAtEnd() {
    Agreement agreement = waitingSignature();
    assertThrows(BusinessException.class,
        () -> service.createRenewalPriority(7L, agreement, 300L, NOW, END, "VIP"));
    agreement.sign(NOW, NOW);
    agreement.activate(NOW);
    RenewalPriority priority = service.createRenewalPriority(
        7L, agreement, 300L, NOW, END.plusSeconds(3600), "vip");
    assertEquals("VIP", priority.priorityMode());
    assertEquals(END, priority.priorityEnd());
    assertTrue(priority.activeAt(NOW));
  }
}
