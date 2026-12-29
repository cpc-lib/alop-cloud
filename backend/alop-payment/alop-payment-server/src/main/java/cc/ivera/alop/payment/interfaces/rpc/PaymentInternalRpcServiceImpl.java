package cc.ivera.alop.payment.interfaces.rpc;

import cc.ivera.alop.framework.common.error.BusinessException;
import cc.ivera.alop.payment.api.rpc.PaymentInternalRpcService;
import cc.ivera.alop.payment.application.service.PaymentLifecycleService;
import cc.ivera.alop.payment.application.service.WithdrawOrderService;
import java.sql.SQLException;
import java.util.Locale;
import java.util.Objects;
import org.apache.dubbo.config.annotation.DubboService;

/**
 * Dubbo 3 Triple provider exposing {@link PaymentInternalRpcService} over {@code alop-payment}.
 */
@DubboService(version = "1.0.0", group = "alop")
public class PaymentInternalRpcServiceImpl implements PaymentInternalRpcService {

  private final PaymentLifecycleService lifecycleService;
  private final WithdrawOrderService withdrawOrderService;

  public PaymentInternalRpcServiceImpl(
      PaymentLifecycleService lifecycleService,
      WithdrawOrderService withdrawOrderService) {
    this.lifecycleService = Objects.requireNonNull(lifecycleService, "lifecycleService must not be null");
    this.withdrawOrderService = Objects.requireNonNull(withdrawOrderService, "withdrawOrderService must not be null");
  }

  @Override
  public RefundOutcomeReply queryRefundOutcome(long tenantId, String refundRequestId) {
    if (tenantId <= 0 || refundRequestId == null || refundRequestId.isBlank()) {
      return RefundOutcomeReply.failure(null, "UNKNOWN", 400, "INVALID_REQUEST",
          "tenantId and refundRequestId are required");
    }
    String cleanRef = refundRequestId.trim();
    try {
      PaymentLifecycleService.RefundOrderView refund = lifecycleService.getRefund(tenantId, cleanRef);
      String rawStatus = refund.status() == null ? "UNKNOWN" : refund.status().trim().toUpperCase(Locale.ROOT);
      String outcome = mapOutcome(rawStatus);
      return RefundOutcomeReply.success(refund.refundNo(), rawStatus, outcome);
    } catch (BusinessException ex) {
      int httpStatus = ex.error().httpStatus();
      return RefundOutcomeReply.failure(
          cleanRef, httpStatus == 404 ? "FAILED" : "UNKNOWN", httpStatus, ex.error().code(), ex.getMessage());
    } catch (SQLException | RuntimeException ex) {
      return RefundOutcomeReply.failure(
          cleanRef, "UNKNOWN", 503, "PAYMENT_UNAVAILABLE", "Refund status lookup unavailable");
    }
  }

  @Override
  public CreateWithdrawOrderReply createWithdrawOrder(CreateWithdrawOrderRequest req) {
    if (req == null || req.tenantId() <= 0) {
      return CreateWithdrawOrderReply.failure(400, "INVALID_ARGUMENT", "tenantId is required");
    }
    try {
      WithdrawOrderService.CreateWithdrawCmd cmd = new WithdrawOrderService.CreateWithdrawCmd(
          req.withdrawNo(),
          req.sourceType(),
          req.sourceId(),
          req.channel(),
          req.merchantMode(),
          req.credentialRef(),
          req.amount(),
          req.currency(),
          req.payeeName(),
          req.payeeAccount(),
          req.payeeBankName(),
          req.originalPaymentNo());
      WithdrawOrderService.WithdrawOrderView view =
          withdrawOrderService.createWithdrawRequest(req.tenantId(), req.applicantUserId(), cmd);
      return CreateWithdrawOrderReply.success(view.id(), view.withdrawNo(), view.status(), view.providerBillNo());
    } catch (BusinessException ex) {
      return CreateWithdrawOrderReply.failure(ex.error().httpStatus(), ex.error().code(), ex.getMessage());
    } catch (IllegalArgumentException ex) {
      return CreateWithdrawOrderReply.failure(400, "INVALID_ARGUMENT", ex.getMessage());
    } catch (RuntimeException ex) {
      return CreateWithdrawOrderReply.failure(503, "PAYMENT_UNAVAILABLE", "Withdraw order creation unavailable");
    }
  }

  private static String mapOutcome(String rawStatus) {
    return switch (rawStatus) {
      case "SUCCEEDED", "SUCCESS", "CONFIRMED" -> "CONFIRMED";
      case "FAILED", "CLOSED", "CANCELLED" -> "FAILED";
      default -> "UNKNOWN";
    };
  }
}
