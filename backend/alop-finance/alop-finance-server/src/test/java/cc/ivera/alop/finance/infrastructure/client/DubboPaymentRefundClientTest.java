package cc.ivera.alop.finance.infrastructure.client;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import cc.ivera.alop.finance.application.saga.PaymentRefundPort;
import cc.ivera.alop.framework.common.error.BusinessException;
import cc.ivera.alop.framework.common.error.CommonErrors;
import cc.ivera.alop.framework.rpc.RpcTenantContext;
import cc.ivera.alop.payment.api.rpc.PaymentInternalRpcService;
import java.util.concurrent.atomic.AtomicReference;
import org.apache.dubbo.rpc.RpcException;
import org.junit.jupiter.api.Test;

class DubboPaymentRefundClientTest {

  @Test
  void mapsOutcomesAndPreservesUnknownOnSentinelDegradeOrTimeout() {
    AtomicReference<Long> seenTenant = new AtomicReference<>();
    PaymentInternalRpcService stub = new PaymentInternalRpcService() {
      @Override
      public RefundOutcomeReply queryRefundOutcome(long tenantId, String refundRequestId) {
        seenTenant.set(RpcTenantContext.currentTenantId());
        return switch (refundRequestId) {
          case "RF-OK" -> RefundOutcomeReply.success("RF-OK", "SUCCEEDED", "CONFIRMED");
          case "RF-FAIL" -> RefundOutcomeReply.success("RF-FAIL", "FAILED", "FAILED");
          case "RF-404" -> RefundOutcomeReply.failure("RF-404", "FAILED", 404, "NOT_FOUND", "not found");
          case "RF-SENTINEL" -> throw new BusinessException(CommonErrors.SERVICE_DEGRADED);
          case "RF-TIMEOUT" -> throw new RpcException(RpcException.TIMEOUT_EXCEPTION, "timeout");
          case "RF-FORBIDDEN" -> throw new RpcException(RpcException.FORBIDDEN_EXCEPTION, "INTERNAL_TOKEN_REQUIRED");
          default -> RefundOutcomeReply.success(refundRequestId, "PENDING", "UNKNOWN");
        };
      }

      @Override
      public CreateWithdrawOrderReply createWithdrawOrder(CreateWithdrawOrderRequest request) {
        throw new UnsupportedOperationException();
      }
    };

    DubboPaymentRefundClient client = new DubboPaymentRefundClient(stub);
    assertEquals(PaymentRefundPort.Outcome.CONFIRMED, client.queryRefund(100L, "RF-OK"));
    assertEquals(100L, seenTenant.get());
    assertEquals(PaymentRefundPort.Outcome.FAILED, client.queryRefund(100L, "RF-FAIL"));
    assertEquals(PaymentRefundPort.Outcome.FAILED, client.queryRefund(100L, "RF-404"));
    // Financial invariant: Sentinel degrade and RPC timeout MUST map to UNKNOWN, never FAILED!
    assertEquals(PaymentRefundPort.Outcome.UNKNOWN, client.queryRefund(100L, "RF-SENTINEL"));
    assertEquals(PaymentRefundPort.Outcome.UNKNOWN, client.queryRefund(100L, "RF-TIMEOUT"));
    // Internal auth rejection must surface INTERNAL_AUTH_FAILED, never disguised as NOT_FOUND/FAILED!
    BusinessException authEx = assertThrows(BusinessException.class,
        () -> client.queryRefund(100L, "RF-FORBIDDEN"));
    assertEquals(CommonErrors.INTERNAL_AUTH_FAILED.code(), authEx.error().code());
  }
}
