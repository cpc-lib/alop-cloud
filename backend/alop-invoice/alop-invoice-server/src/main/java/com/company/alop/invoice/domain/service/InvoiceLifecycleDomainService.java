package com.company.alop.invoice.domain.service;

import com.company.alop.framework.common.error.BusinessException;
import com.company.alop.invoice.domain.application.DeliveryMode;
import com.company.alop.invoice.domain.application.InvoiceApplicationItem;
import com.company.alop.invoice.domain.application.InvoiceApplicationRecord;
import com.company.alop.invoice.domain.delivery.DeliveryInstruction;
import com.company.alop.invoice.domain.invoice.Invoice;
import com.company.alop.invoice.domain.model.InvoiceErrors;
import com.company.alop.invoice.domain.quota.InvoiceQuotaCheck;
import com.company.alop.invoice.domain.reissue.ReissueRequest;
import com.company.alop.invoice.domain.relation.InvoiceRelation;
import com.company.alop.invoice.domain.relation.InvoiceRelationType;
import com.company.alop.invoice.domain.specification.RedFlushEligibilitySpecification;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

/** Pure domain service coordinating multi-aggregate invoice invariants without Spring dependencies. */
public final class InvoiceLifecycleDomainService {

  private final RedFlushEligibilitySpecification redFlushEligibility = new RedFlushEligibilitySpecification();

  public InvoiceApplicationRecord createApplicationWithQuotaCheck(
      long id,
      long tenantId,
      String applicationNo,
      long customerId,
      String invoiceType,
      String title,
      BigDecimal requestedAmount,
      BigDecimal reservedQuota,
      DeliveryMode deliveryMode,
      List<InvoiceApplicationItem> items) {
    new InvoiceQuotaCheck(reservedQuota, requestedAmount).requireWithinQuota();
    return InvoiceApplicationRecord.draft(
        id, tenantId, applicationNo, customerId, invoiceType, title, requestedAmount, deliveryMode, items);
  }

  /** Completes a red-flush by transitioning the original invoice and returning its immutable relation. */
  public InvoiceRelation completeRedFlush(
      long relationId, long tenantId, Invoice originalInvoice, long redInvoiceId, Instant now) {
    if (originalInvoice.tenantId() != tenantId) {
      throw new BusinessException(InvoiceErrors.INVALID_STATE);
    }
    originalInvoice.redSuccess();
    return new InvoiceRelation(
        relationId, tenantId, originalInvoice.id(), redInvoiceId, InvoiceRelationType.RED_FLUSH, now);
  }

  public void assertEligibleForRedFlush(long tenantId, Invoice originalInvoice) {
    if (!redFlushEligibility.isSatisfiedBy(tenantId, originalInvoice)) {
      throw new BusinessException(InvoiceErrors.INVALID_STATE);
    }
  }

  /** Reissue always produces a brand new application record referencing the red-flushed chain. */
  public InvoiceApplicationRecord createReissueApplication(
      long newApplicationId,
      ReissueRequest request,
      long customerId,
      String invoiceType,
      String title,
      BigDecimal requestedAmount,
      BigDecimal reservedQuota,
      DeliveryMode deliveryMode,
      List<InvoiceApplicationItem> items) {
    return createApplicationWithQuotaCheck(
        newApplicationId, request.tenantId(), request.newApplicationNo(),
        customerId, invoiceType, title, requestedAmount, reservedQuota, deliveryMode, items);
  }

  /** Creates a delivery instruction without modifying the immutable {@link Invoice} aggregate. */
  public DeliveryInstruction createDeliveryInstruction(
      long instructionId, long tenantId, Invoice invoice, Instant requestedAt) {
    if (invoice.tenantId() != tenantId) {
      throw new BusinessException(InvoiceErrors.INVALID_STATE);
    }
    return DeliveryInstruction.created(instructionId, tenantId, invoice.id(), requestedAt);
  }
}
