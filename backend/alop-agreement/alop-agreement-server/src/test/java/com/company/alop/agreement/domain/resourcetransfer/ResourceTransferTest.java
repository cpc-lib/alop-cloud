package com.company.alop.agreement.domain.resourcetransfer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.company.alop.agreement.api.enums.AgreementStatus;
import com.company.alop.agreement.api.enums.AgreementType;
import com.company.alop.agreement.api.enums.ResourceTransferStatus;
import com.company.alop.agreement.domain.agreement.Agreement;
import com.company.alop.agreement.domain.model.AgreementErrors;
import com.company.alop.agreement.domain.policy.ResourceTransferPolicy;
import com.company.alop.framework.common.error.BusinessException;
import java.math.BigDecimal;
import java.time.Instant;
import org.junit.jupiter.api.Test;

class ResourceTransferTest {

  private static final Instant NOW = Instant.parse("2025-12-01T00:00:00Z");
  private static final Instant START = Instant.parse("2026-01-01T00:00:00Z");
  private static final Instant END = Instant.parse("2027-01-01T00:00:00Z");

  @Test
  void walksFullTransferWorkflow() {
    ResourceTransfer t = ResourceTransfer.createDraft(
        1L, 100L, "RT-001", 10L, 200L, 300L, 301L, NOW.plusSeconds(3600), "UPGRADE", "room upgrade", NOW);
    assertEquals(ResourceTransferStatus.DRAFT, t.status());

    t.quote(new BigDecimal("100.005"), new BigDecimal("-20"), NOW);
    assertEquals(new BigDecimal("100.01"), t.priceDifference());
    assertEquals(new BigDecimal("-20.00"), t.depositDifference());
    t.holdTarget(NOW);
    t.requestApproval(NOW);
    t.approve("wf-1", NOW);
    t.startSignature(NOW);
    t.schedule(NOW.plusSeconds(7200), NOW);
    t.startExecution(NOW);
    t.complete(NOW.plusSeconds(8000), NOW);

    assertEquals(ResourceTransferStatus.COMPLETED, t.status());
    assertEquals("APPLIED", t.billingImpactStatus());
    assertEquals(8, t.version());
    assertThrows(BusinessException.class, () -> t.cancel(NOW));
  }

  @Test
  void rejectsSameResourceAndInvalidTransitions() {
    BusinessException same = assertThrows(BusinessException.class, () -> ResourceTransfer.createDraft(
        1L, 100L, "RT-001", 10L, 200L, 300L, 300L, NOW, "UPGRADE", null, NOW));
    assertEquals(AgreementErrors.RESOURCE_TRANSFER_SAME_RESOURCE.code(), same.error().code());

    ResourceTransfer t = ResourceTransfer.createDraft(
        1L, 100L, "RT-001", 10L, 200L, 300L, 301L, NOW, "UPGRADE", null, NOW);
    BusinessException invalid = assertThrows(BusinessException.class, () -> t.holdTarget(NOW));
    assertEquals(AgreementErrors.RESOURCE_TRANSFER_INVALID_STATE.code(), invalid.error().code());
    t.cancel(NOW);
    assertThrows(BusinessException.class, () -> t.startExecution(NOW));
  }

  @Test
  void policyChecksAgreementEligibilityTargetAndQuoteScale() {
    Agreement agreement = Agreement.createDraft(
        10L, 100L, "AGR-1", AgreementType.LEASE, 200L, 1L, 2L, null, START, END, "CNY",
        new BigDecimal("1000"), BigDecimal.ZERO, NOW);
    ResourceTransferPolicy policy = new ResourceTransferPolicy();
    assertThrows(BusinessException.class, () -> policy.ensureAgreementEligible(agreement, 1L, 2L, true, true));

    agreement.submit(NOW);
    agreement.approve(NOW);
    agreement.startSignature(NOW);
    agreement.sign(NOW, NOW);
    policy.ensureAgreementEligible(agreement, 1L, 2L, true, true);
    BusinessException conflict = assertThrows(BusinessException.class,
        () -> policy.ensureAgreementEligible(agreement, 1L, 2L, true, false));
    assertEquals(AgreementErrors.RESOURCE_TRANSFER_TARGET_CONFLICT.code(), conflict.error().code());
    BusinessException same = assertThrows(BusinessException.class,
        () -> policy.ensureAgreementEligible(agreement, 1L, 1L, true, true));
    assertEquals(AgreementErrors.RESOURCE_TRANSFER_SAME_RESOURCE.code(), same.error().code());

    ResourceTransfer t = ResourceTransfer.createDraft(
        1L, 100L, "RT-1", 10L, 200L, 1L, 2L, NOW, "UPGRADE", null, NOW);
    assertThrows(IllegalArgumentException.class,
        () -> policy.validateQuote(t, new BigDecimal("1.234"), BigDecimal.ZERO));
    assertEquals(new BigDecimal("15.50"),
        policy.netImpact(new BigDecimal("10.25"), new BigDecimal("5.25")));
  }
}
