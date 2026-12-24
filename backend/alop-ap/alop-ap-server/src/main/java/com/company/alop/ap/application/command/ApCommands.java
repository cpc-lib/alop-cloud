package com.company.alop.ap.application.command;

import com.company.alop.ap.api.enums.SupplierType;
import com.company.alop.ap.domain.model.Money;
import com.company.alop.ap.domain.paymentrequest.PaymentRequestItem;
import java.time.LocalDate;
import java.util.List;

/** Application command contracts for the AP bounded context. */
public final class ApCommands {
  private ApCommands() {}

  public record CreateSupplierCommand(
      long tenantId,
      String supplierNo,
      String supplierName,
      SupplierType supplierType,
      String taxNo,
      String bankName,
      String bankAccountCiphertext,
      String bankAccountHash,
      String idempotencyKey) {}

  public record CreatePayableCommand(
      long tenantId,
      String payableNo,
      long supplierId,
      String sourceType,
      long sourceId,
      Money originalAmount,
      LocalDate dueDate,
      String idempotencyKey) {}

  public record AdjustPayableCommand(
      long tenantId,
      long payableId,
      Money adjustmentDelta,
      String reason,
      String adjustmentRequestId) {}

  public record CancelPayableCommand(long tenantId, long payableId, String reason) {}

  public record WriteOffPayableCommand(
      long tenantId, long payableId, String reason, String approvalRef) {}

  public record CreatePaymentRequestCommand(
      long tenantId,
      String requestNo,
      long supplierId,
      Money requestedAmount,
      List<PaymentRequestItem> items,
      String reason,
      String idempotencyKey) {}

  public record ApprovePaymentRequestCommand(
      long tenantId,
      long requestId,
      String workflowInstanceId,
      String workflowDecisionId,
      long approverId,
      String comment) {}

  public record ExecutePayoutCommand(
      long tenantId,
      long requestId,
      String payoutNo,
      String channel,
      String providerRequestNo) {}

  public record RecordLateSuccessCommand(
      long tenantId,
      long requestId,
      String providerRequestNo,
      String providerMerchantId,
      String channelTradeNo) {}
}
