package com.company.alop.invoice.domain;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.company.alop.framework.common.error.BusinessException;
import com.company.alop.invoice.api.enums.InvoiceStatus;
import com.company.alop.invoice.domain.application.DeliveryMode;
import com.company.alop.invoice.domain.application.InvoiceApplicationItem;
import com.company.alop.invoice.domain.application.InvoiceApplicationRecord;
import com.company.alop.invoice.domain.invoice.Invoice;
import com.company.alop.invoice.domain.policy.InvoiceUnknownResolutionPolicy;
import com.company.alop.invoice.domain.policy.InvoiceUnknownResolutionPolicy.ResolutionDecision;
import com.company.alop.invoice.domain.quota.InvoiceQuotaCheck;
import com.company.alop.invoice.domain.redflush.RedFlushApplication;
import com.company.alop.invoice.domain.redflush.RedFlushStatus;
import com.company.alop.invoice.domain.reissue.ReissueRequest;
import com.company.alop.invoice.domain.relation.InvoiceRelation;
import com.company.alop.invoice.domain.relation.InvoiceRelationType;
import com.company.alop.invoice.domain.service.InvoiceLifecycleDomainService;
import com.company.alop.invoice.domain.specification.InvoiceAmountWithinQuotaSpecification;
import com.company.alop.invoice.domain.specification.RedFlushEligibilitySpecification;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;

class InvoiceLifecycleAndQuotaTest {

  private static final Instant NOW = Instant.parse("2026-12-23T05:00:00Z");

  @Test
  void applicationUnknownCannotBeBlindlyRetriedAndMustBeResolvedByQuery() {
    InvoiceApplicationRecord app = InvoiceApplicationRecord.draft(
        101L, 1L, "APP-001", 200L, "NORMAL", "ACME Corp",
        new BigDecimal("500.00"), DeliveryMode.EMAIL_AUTO_AFTER_ISSUE,
        List.of(new InvoiceApplicationItem(
            1, "Rent", BigDecimal.ONE, new BigDecimal("500.00"),
            new BigDecimal("500.00"), new BigDecimal("0.06"), new BigDecimal("30.00"))));

    app.submit(NOW);
    assertEquals(InvoiceStatus.SUBMITTED, app.status());
    app.approve();
    assertEquals(InvoiceStatus.APPROVED, app.status());
    app.requestIssue("REQ-001");
    assertEquals(InvoiceStatus.ISSUING, app.status());
    app.markUnknown();
    assertEquals(InvoiceStatus.UNKNOWN, app.status());

    // Blind retry from UNKNOWN is rejected
    assertThrows(BusinessException.class, () -> app.requestIssue("REQ-002"));

    app.resolveUnknownIssued();
    assertEquals(InvoiceStatus.ISSUED, app.status());
    assertEquals(5, app.version());
  }

  @Test
  void quotaCheckRejectsInvoiceAmountAboveReservedQuota() {
    InvoiceAmountWithinQuotaSpecification spec = new InvoiceAmountWithinQuotaSpecification();
    assertTrue(spec.isSatisfiedBy(new BigDecimal("1000.00"), new BigDecimal("1000.00")));
    assertFalse(spec.isSatisfiedBy(new BigDecimal("999.99"), new BigDecimal("1000.00")));

    BusinessException ex = assertThrows(BusinessException.class,
        () -> new InvoiceQuotaCheck(new BigDecimal("100.00"), new BigDecimal("150.00")).requireWithinQuota());
    assertEquals("INVOICE_QUOTA_EXCEEDED", ex.error().code());
  }

  @Test
  void redFlushApplicationPreventsBlindRetryOnUnknown() {
    RedFlushApplication rf = RedFlushApplication.draft(301L, 1L, 401L, "Wrong title", NOW);
    rf.submit();
    rf.approve();
    rf.startProcessing("RF-REQ-1");
    rf.markUnknown();
    assertEquals(RedFlushStatus.UNKNOWN, rf.status());

    assertThrows(BusinessException.class, () -> rf.startProcessing("RF-REQ-2"));
    rf.resolveUnknownSucceeded(501L, "RED-2026-001");
    assertEquals(RedFlushStatus.SUCCEEDED, rf.status());
    assertEquals(501L, rf.redInvoiceId());
    assertEquals("RED-2026-001", rf.redInvoiceNo());
  }

  @Test
  void redFlushAndReissueChainPreservesOriginalAmountAndRequiresNewApplication() {
    InvoiceLifecycleDomainService domainService = new InvoiceLifecycleDomainService();
    RedFlushEligibilitySpecification eligibility = new RedFlushEligibilitySpecification();

    Invoice original = Invoice.draft(401L, 1L, "APP-ORIG", new BigDecimal("888.88"));
    original.submit();
    original.approve();
    original.requestIssue();
    original.providerSuccess("INV-ORIG-001");

    assertTrue(eligibility.isSatisfiedBy(1L, original));
    assertFalse(eligibility.isSatisfiedBy(2L, original));

    original.requestRedFlush();
    InvoiceRelation relation = domainService.completeRedFlush(601L, 1L, original, 501L, NOW);
    assertEquals(InvoiceStatus.RED_FLUSHED, original.status());
    assertEquals(new BigDecimal("888.88"), original.amount());
    assertEquals(InvoiceRelationType.RED_FLUSH, relation.relationType());
    assertEquals(401L, relation.sourceInvoiceId());
    assertEquals(501L, relation.targetInvoiceId());

    assertThrows(IllegalArgumentException.class,
        () -> new ReissueRequest(1L, 401L, 501L, " ", "Reissue", 99L, NOW));

    ReissueRequest reissueReq = new ReissueRequest(1L, 401L, 501L, "APP-REISSUE-1", "Reissue", 99L, NOW);
    InvoiceApplicationRecord newApp = domainService.createReissueApplication(
        701L, reissueReq, 200L, "NORMAL", "ACME Corp",
        new BigDecimal("888.88"), new BigDecimal("1000.00"), DeliveryMode.EMAIL_AUTO_AFTER_ISSUE, List.of());
    assertEquals("APP-REISSUE-1", newApp.applicationNo());
    assertEquals(InvoiceStatus.DRAFT, newApp.status());
  }

  @Test
  void unknownResolutionPolicyNeverFabricatesIssuedWithoutInvoiceNo() {
    assertEquals(ResolutionDecision.KEEP_UNKNOWN,
        InvoiceUnknownResolutionPolicy.decideInvoiceIssue("ISSUED", " "));
    assertEquals(ResolutionDecision.RESOLVE_SUCCEEDED,
        InvoiceUnknownResolutionPolicy.decideInvoiceIssue("ISSUED", "INV-123"));
    assertEquals(ResolutionDecision.RESOLVE_FAILED,
        InvoiceUnknownResolutionPolicy.decideInvoiceIssue("FAILED", null));
    assertEquals(ResolutionDecision.KEEP_UNKNOWN,
        InvoiceUnknownResolutionPolicy.decideRedFlush("PROCESSING"));
    assertEquals(ResolutionDecision.RESOLVE_SUCCEEDED,
        InvoiceUnknownResolutionPolicy.decideRedFlush("RED_FLUSHED"));
  }
}
