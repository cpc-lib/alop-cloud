package cc.ivera.alop.payment.api.rpc;

import java.io.Serializable;
import java.math.BigDecimal;

/**
 * Dubbo 3 Triple internal RPC contract exposed by {@code alop-payment} for read-only refund
 * outcome reconciliation and withdraw order creation.
 *
 * <p>Per ALOP Cloud V7.0 payment invariants, this contract intentionally exposes NO
 * {@code markPaymentSuccess} mutation method.
 */
public interface PaymentInternalRpcService {

  RefundOutcomeReply queryRefundOutcome(long tenantId, String refundRequestId);

  CreateWithdrawOrderReply createWithdrawOrder(CreateWithdrawOrderRequest request);

  record RefundOutcomeReply(
      boolean ok,
      String refundNo,
      String status,
      String outcome,
      int httpStatus,
      String errorCode,
      String errorMessage) implements Serializable {

    public static RefundOutcomeReply success(String refundNo, String status, String outcome) {
      return new RefundOutcomeReply(true, refundNo, status, outcome, 200, null, null);
    }

    public static RefundOutcomeReply failure(String refundNo, String outcome, int httpStatus, String code, String message) {
      return new RefundOutcomeReply(false, refundNo, null, outcome, httpStatus, code, message);
    }
  }

  record CreateWithdrawOrderRequest(
      long tenantId,
      long applicantUserId,
      String withdrawNo,
      String sourceType,
      long sourceId,
      String channel,
      String merchantMode,
      String credentialRef,
      BigDecimal amount,
      String currency,
      String payeeName,
      String payeeAccount,
      String payeeBankName,
      String originalPaymentNo) implements Serializable {}

  record CreateWithdrawOrderReply(
      boolean ok,
      long id,
      String withdrawNo,
      String status,
      String providerBillNo,
      int httpStatus,
      String errorCode,
      String errorMessage) implements Serializable {

    public static CreateWithdrawOrderReply success(long id, String withdrawNo, String status, String providerBillNo) {
      return new CreateWithdrawOrderReply(true, id, withdrawNo, status, providerBillNo, 200, null, null);
    }

    public static CreateWithdrawOrderReply failure(int httpStatus, String code, String message) {
      return new CreateWithdrawOrderReply(false, 0L, null, null, null, httpStatus, code, message);
    }
  }
}
