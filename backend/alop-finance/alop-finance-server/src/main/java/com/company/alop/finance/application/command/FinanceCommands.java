package com.company.alop.finance.application.command;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

/** Write-side command contracts for finance use cases. */
public final class FinanceCommands {

  private FinanceCommands() {}

  public record CreateReceivableFromBillCommand(
      long tenantId, String receivableNo, long customerId, long agreementId, long billId,
      String chargeType, LocalDate dueDate, BigDecimal amount) {}

  public record RecognizeCollectionCommand(
      long tenantId, String collectionNo, long customerId, String collectionType,
      String sourceType, long sourceId, String currency, BigDecimal amount, Instant collectedAt) {}

  public record AllocateCollectionCommand(
      long tenantId, long collectionId, long receivableId, BigDecimal amount,
      String currency, long operatorId) {}

  public record ReverseAllocationCommand(
      long tenantId, long allocationId, String reason, long operatorId) {}

  public record WriteOffReceivableCommand(
      long tenantId, long receivableId, String reason, long operatorId) {}

  public record ReserveInvoiceQuotaCommand(
      long tenantId, long invoiceApplicationId, long allocationId, BigDecimal amount) {}

  public record ConfirmInvoiceQuotaCommand(long tenantId, long invoiceApplicationId) {}

  public record ReleaseInvoiceQuotaCommand(long tenantId, long invoiceApplicationId) {}

  public record RunReconciliationCommand(long tenantId, String channel, LocalDate statementDate) {}

  public record ReserveRefundCommand(
      long tenantId, String reservationNo, String refundRequestId, long paymentOrderId,
      long originalPaymentTransactionId, long customerId, String currency,
      BigDecimal requestedAmount, BigDecimal reservedAmount, Instant expireAt,
      List<Target> targets) {

    public record Target(String targetType, long targetId, BigDecimal reservedAmount) {}
  }

  public record ConfirmRefundCommand(long tenantId, String reservationNo, BigDecimal amount) {}

  public record ReleaseRefundCommand(long tenantId, String reservationNo) {}

  public record ClaimUnidentifiedCommand(
      long tenantId, long unidentifiedId, long customerId, Long agreementId,
      long resultingCollectionId, long operatorId, String reason) {}

  public record SettleDepositCommand(
      long tenantId, long depositAccountId, BigDecimal deductionTotal, boolean refundRemaining) {}
}
