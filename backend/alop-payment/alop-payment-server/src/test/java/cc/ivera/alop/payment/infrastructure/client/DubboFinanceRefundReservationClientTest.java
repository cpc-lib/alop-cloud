package cc.ivera.alop.payment.infrastructure.client;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import cc.ivera.alop.finance.api.rpc.FinanceInternalRpcService;
import cc.ivera.alop.framework.common.error.BusinessException;
import cc.ivera.alop.framework.common.error.CommonErrors;
import cc.ivera.alop.framework.rpc.RpcTenantContext;
import cc.ivera.alop.payment.domain.model.Money;
import java.math.BigDecimal;
import java.util.concurrent.atomic.AtomicReference;
import org.apache.dubbo.rpc.RpcException;
import org.junit.jupiter.api.Test;

class DubboFinanceRefundReservationClientTest {

  @Test
  void propagatesTenantAndEnforcesFailClosedAndAuthSemantics() {
    AtomicReference<Long> seenTenant = new AtomicReference<>();
    FinanceInternalRpcService stub = new FinanceInternalRpcService() {
      @Override
      public InvoiceQuotaReply reserveInvoiceQuota(InvoiceQuotaReserveRequest request) {
        throw new UnsupportedOperationException();
      }

      @Override
      public InvoiceQuotaReply releaseInvoiceQuota(long tenantId, long invoiceApplicationId) {
        throw new UnsupportedOperationException();
      }

      @Override
      public AgreementCloseReadinessReply checkAgreementCloseReadiness(long tenantId, long agreementId) {
        throw new UnsupportedOperationException();
      }

      @Override
      public DepositWithdrawSyncReply syncDepositWithdrawStatus(DepositWithdrawSyncRequest request) {
        throw new UnsupportedOperationException();
      }

      @Override
      public RefundReservationReply reserveRefundAmount(RefundReservationRequest req) {
        seenTenant.set(RpcTenantContext.currentTenantId());
        if ("req-ok".equals(req.refundRequestId())) {
          return RefundReservationReply.success("RR-1001", req.amount(), req.currency(), "RESERVED");
        }
        if ("req-auth".equals(req.refundRequestId())) {
          throw new RpcException(RpcException.FORBIDDEN_EXCEPTION, "INTERNAL_TOKEN_REQUIRED");
        }
        return RefundReservationReply.failure(503, "FINANCE_UNAVAILABLE", "down");
      }

      @Override
      public RefundReservationReply confirmRefundReservation(ConfirmRefundReservationRequest req) {
        if ("RR-1001".equals(req.reservationNo())) {
          return RefundReservationReply.success("RR-1001", new BigDecimal("100.00"), "CNY", "CONFIRMED");
        }
        return RefundReservationReply.failure(403, "INTERNAL_ACCESS_DENIED", "bad token");
      }

      @Override
      public RefundReservationReply releaseRefundReservation(ReleaseRefundReservationRequest req) {
        if ("RR-1001".equals(req.reservationNo())) {
          return RefundReservationReply.success("RR-1001", new BigDecimal("100.00"), "CNY", "RELEASED");
        }
        throw new RpcException(RpcException.TIMEOUT_EXCEPTION, "timeout");
      }
    };

    DubboFinanceRefundReservationClient client = new DubboFinanceRefundReservationClient(stub);
    Money amt = new Money(new BigDecimal("100.00"), "CNY");

    assertEquals("RR-1001", client.reserveRefundAmount(100L, 500L, amt, "req-ok"));
    assertEquals(100L, seenTenant.get());

    BusinessException authEx = assertThrows(BusinessException.class,
        () -> client.reserveRefundAmount(100L, 500L, amt, "req-auth"));
    assertEquals(CommonErrors.INTERNAL_AUTH_FAILED.code(), authEx.error().code());

    assertThrows(IllegalStateException.class,
        () -> client.reserveRefundAmount(100L, 500L, amt, "req-down"));

    assertDoesNotThrow(() -> client.confirmRefundReservation(100L, "RR-1001", "REF-1"));
    BusinessException confirmAuthEx = assertThrows(BusinessException.class,
        () -> client.confirmRefundReservation(100L, "RR-403", "REF-2"));
    assertEquals(CommonErrors.INTERNAL_AUTH_FAILED.code(), confirmAuthEx.error().code());

    assertDoesNotThrow(() -> client.releaseRefundReservation(100L, "RR-1001", "cancel"));
    assertThrows(IllegalStateException.class,
        () -> client.releaseRefundReservation(100L, "RR-TIMEOUT", "cancel"));
  }
}
