package cc.ivera.alop.finance.api.rpc;

import java.io.Serializable;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;

/**
 * Dubbo 3 Triple internal RPC contract exposed by {@code alop-finance} for invoice quota
 * reservation, agreement close-readiness gating, and deposit withdraw status sync.
 */
public interface FinanceInternalRpcService {

  InvoiceQuotaReply reserveInvoiceQuota(InvoiceQuotaReserveRequest request);

  InvoiceQuotaReply releaseInvoiceQuota(long tenantId, long invoiceApplicationId);

  AgreementCloseReadinessReply checkAgreementCloseReadiness(long tenantId, long agreementId);

  DepositWithdrawSyncReply syncDepositWithdrawStatus(DepositWithdrawSyncRequest request);

  RefundReservationReply reserveRefundAmount(RefundReservationRequest request);

  RefundReservationReply confirmRefundReservation(ConfirmRefundReservationRequest request);

  RefundReservationReply releaseRefundReservation(ReleaseRefundReservationRequest request);

  record InvoiceQuotaReserveRequest(
      long tenantId,
      long invoiceApplicationId,
      long allocationId,
      BigDecimal amount) implements Serializable {}

  record InvoiceQuotaReply(
      boolean ok,
      long reservationId,
      long allocationId,
      long invoiceApplicationId,
      BigDecimal reservedAmount,
      String status,
      int httpStatus,
      String errorCode,
      String errorMessage) implements Serializable {

    public static InvoiceQuotaReply success(
        long id, long allocationId, long appId, BigDecimal amount, String status) {
      return new InvoiceQuotaReply(true, id, allocationId, appId, amount, status, 200, null, null);
    }

    public static InvoiceQuotaReply failure(int httpStatus, String code, String message) {
      return new InvoiceQuotaReply(false, 0L, 0L, 0L, null, null, httpStatus, code, message);
    }
  }

  record AgreementCloseReadinessReply(
      boolean ok,
      long tenantId,
      long agreementId,
      boolean ready,
      long openReceivableCount,
      long openCriticalReconciliationCount,
      List<String> blockers,
      int httpStatus,
      String errorCode,
      String errorMessage) implements Serializable {

    public AgreementCloseReadinessReply {
      blockers = blockers == null ? new ArrayList<>() : new ArrayList<>(blockers);
    }

    public static AgreementCloseReadinessReply success(
        long tenantId, long agreementId, boolean ready,
        long openReceivableCount, long openCriticalCount, List<String> blockers) {
      return new AgreementCloseReadinessReply(
          true, tenantId, agreementId, ready, openReceivableCount, openCriticalCount, blockers, 200, null, null);
    }

    public static AgreementCloseReadinessReply failure(int httpStatus, String code, String message) {
      return new AgreementCloseReadinessReply(
          false, 0L, 0L, false, 0L, 0L, new ArrayList<>(), httpStatus, code, message);
    }
  }

  record DepositWithdrawSyncRequest(
      long tenantId,
      long withdrawId,
      String withdrawNo,
      long depositAccountId,
      String status,
      BigDecimal amount,
      String currency,
      String providerBillNo,
      String failReason,
      Long reviewerId) implements Serializable {}

  record DepositWithdrawSyncReply(
      boolean ok,
      long depositAccountId,
      String withdrawNo,
      String depositStatus,
      String recordedTxType,
      boolean idempotentReplay,
      int httpStatus,
      String errorCode,
      String errorMessage) implements Serializable {

    public static DepositWithdrawSyncReply success(
        long depositAccountId, String withdrawNo, String depositStatus,
        String recordedTxType, boolean idempotentReplay) {
      return new DepositWithdrawSyncReply(
          true, depositAccountId, withdrawNo, depositStatus, recordedTxType, idempotentReplay, 200, null, null);
    }

    public static DepositWithdrawSyncReply failure(int httpStatus, String code, String message) {
      return new DepositWithdrawSyncReply(
          false, 0L, null, null, null, false, httpStatus, code, message);
    }
  }

  record RefundReservationRequest(
      long tenantId,
      long paymentOrderId,
      BigDecimal amount,
      String currency,
      String refundRequestId) implements Serializable {}

  record ConfirmRefundReservationRequest(
      long tenantId,
      String reservationNo,
      String refundNo,
      BigDecimal amount) implements Serializable {}

  record ReleaseRefundReservationRequest(
      long tenantId,
      String reservationNo,
      String reason) implements Serializable {}

  record RefundReservationReply(
      boolean ok,
      String reservationNo,
      BigDecimal reservedAmount,
      String currency,
      String status,
      int httpStatus,
      String errorCode,
      String errorMessage) implements Serializable {

    public static RefundReservationReply success(
        String reservationNo, BigDecimal reservedAmount, String currency, String status) {
      return new RefundReservationReply(
          true, reservationNo, reservedAmount, currency, status, 200, null, null);
    }

    public static RefundReservationReply failure(int httpStatus, String code, String message) {
      return new RefundReservationReply(
          false, null, null, null, null, httpStatus, code, message);
    }
  }
}
