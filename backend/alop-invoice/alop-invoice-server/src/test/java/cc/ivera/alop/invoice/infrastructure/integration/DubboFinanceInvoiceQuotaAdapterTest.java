package cc.ivera.alop.invoice.infrastructure.integration;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import cc.ivera.alop.finance.api.rpc.FinanceInternalRpcService;
import cc.ivera.alop.framework.common.error.BusinessException;
import cc.ivera.alop.invoice.application.service.InvoiceService;
import java.math.BigDecimal;
import org.junit.jupiter.api.Test;

class DubboFinanceInvoiceQuotaAdapterTest {

  @Test
  void reserveAndReleaseMapExactFinanceStatusCodes() {
    FinanceInternalRpcService stub = new FinanceInternalRpcService() {
      @Override
      public InvoiceQuotaReply reserveInvoiceQuota(InvoiceQuotaReserveRequest req) {
        if (req.allocationId() == 1L) {
          return InvoiceQuotaReply.success(10L, 1L, req.invoiceApplicationId(), req.amount(), "RESERVED");
        }
        if (req.allocationId() == 2L) {
          return InvoiceQuotaReply.failure(409, "INVOICE_QUOTA_EXCEEDED", "exceeded");
        }
        if (req.allocationId() == 3L) {
          return InvoiceQuotaReply.failure(404, "ALLOCATION_NOT_FOUND", "missing");
        }
        throw new RuntimeException("rpc down");
      }

      @Override
      public InvoiceQuotaReply releaseInvoiceQuota(long tenantId, long invoiceApplicationId) {
        throw new RuntimeException("best-effort ignore");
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
      public RefundReservationReply reserveRefundAmount(RefundReservationRequest request) {
        throw new UnsupportedOperationException();
      }

      @Override
      public RefundReservationReply confirmRefundReservation(ConfirmRefundReservationRequest request) {
        throw new UnsupportedOperationException();
      }

      @Override
      public RefundReservationReply releaseRefundReservation(ReleaseRefundReservationRequest request) {
        throw new UnsupportedOperationException();
      }
    };

    DubboFinanceInvoiceQuotaAdapter adapter = new DubboFinanceInvoiceQuotaAdapter(stub);
    assertDoesNotThrow(() -> adapter.reserveQuota(100L, 11L, 1L, new BigDecimal("500.00")));

    BusinessException ex409 = assertThrows(BusinessException.class,
        () -> adapter.reserveQuota(100L, 12L, 2L, new BigDecimal("500.00")));
    assertEquals(InvoiceService.INVOICE_QUOTA_EXCEEDED.code(), ex409.error().code());

    BusinessException ex404 = assertThrows(BusinessException.class,
        () -> adapter.reserveQuota(100L, 13L, 3L, new BigDecimal("500.00")));
    assertEquals(InvoiceService.INVOICE_ALLOCATION_NOT_FOUND.code(), ex404.error().code());

    BusinessException ex503 = assertThrows(BusinessException.class,
        () -> adapter.reserveQuota(100L, 14L, 4L, new BigDecimal("500.00")));
    assertEquals(InvoiceService.INVOICE_QUOTA_UNAVAILABLE.code(), ex503.error().code());

    assertDoesNotThrow(() -> adapter.releaseQuotaBestEffort(100L, 14L));
  }
}
