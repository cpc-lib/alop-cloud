package cc.ivera.alop.finance.infrastructure.client;

import cc.ivera.alop.finance.application.saga.PaymentRefundPort;
import cc.ivera.alop.framework.common.error.BusinessException;
import cc.ivera.alop.framework.common.error.CommonErrors;
import cc.ivera.alop.framework.rpc.RpcTenantContext;
import cc.ivera.alop.payment.api.rpc.PaymentInternalRpcService;
import java.util.Locale;
import java.util.Objects;
import org.apache.dubbo.rpc.RpcException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Dubbo 3 Triple client querying refund outcome from {@code alop-payment}.
 *
 * <p>Preserves ALOP financial safety invariants: transport/timeout/Sentinel-degrade failures map
 * strictly to {@link Outcome#UNKNOWN} (never falsely releasing a refund reservation), while
 * internal auth rejection surfaces {@link CommonErrors#INTERNAL_AUTH_FAILED}.
 */
public class DubboPaymentRefundClient implements PaymentRefundPort {

  private static final Logger log = LoggerFactory.getLogger(DubboPaymentRefundClient.class);

  private final PaymentInternalRpcService rpcService;

  public DubboPaymentRefundClient(PaymentInternalRpcService rpcService) {
    this.rpcService = Objects.requireNonNull(rpcService, "rpcService must not be null");
  }

  @Override
  public Outcome queryRefund(long tenantId, String refundRequestId) {
    try {
      PaymentInternalRpcService.RefundOutcomeReply reply = RpcTenantContext.withTenant(
          tenantId, () -> rpcService.queryRefundOutcome(tenantId, refundRequestId));
      if (reply == null) {
        return Outcome.UNKNOWN;
      }
      if (reply.httpStatus() == 401 || reply.httpStatus() == 403) {
        throw new BusinessException(CommonErrors.INTERNAL_AUTH_FAILED);
      }
      if (reply.ok()) {
        String outcome = reply.outcome() == null ? "UNKNOWN" : reply.outcome().trim().toUpperCase(Locale.ROOT);
        return switch (outcome) {
          case "CONFIRMED", "SUCCEEDED", "SUCCESS" -> Outcome.CONFIRMED;
          case "FAILED", "CANCELLED", "RELEASED" -> Outcome.FAILED;
          default -> Outcome.UNKNOWN;
        };
      }
      if (reply.httpStatus() >= 400 && reply.httpStatus() < 500) {
        return Outcome.FAILED;
      }
      return Outcome.UNKNOWN;
    } catch (BusinessException ex) {
      if (CommonErrors.INTERNAL_AUTH_FAILED.code().equals(ex.error().code())) {
        throw ex;
      }
      // Sentinel consumer fallback (RATE_LIMITED / SERVICE_DEGRADED) MUST map to UNKNOWN, never FAILED.
      log.warn("Dubbo refund query degraded for tenant={} ref={}: {}", tenantId, refundRequestId, ex.error().code());
      return Outcome.UNKNOWN;
    } catch (RpcException ex) {
      if (ex.getCode() == RpcException.FORBIDDEN_EXCEPTION
          || (ex.getMessage() != null && ex.getMessage().contains("INTERNAL_TOKEN_REQUIRED"))) {
        throw new BusinessException(CommonErrors.INTERNAL_AUTH_FAILED);
      }
      log.warn("Dubbo refund query RPC error for tenant={} ref={}: {}", tenantId, refundRequestId, ex.getMessage());
      return Outcome.UNKNOWN;
    } catch (RuntimeException ex) {
      log.warn("Dubbo refund query unexpected error for tenant={} ref={}: {}", tenantId, refundRequestId, ex.getMessage());
      return Outcome.UNKNOWN;
    }
  }
}
