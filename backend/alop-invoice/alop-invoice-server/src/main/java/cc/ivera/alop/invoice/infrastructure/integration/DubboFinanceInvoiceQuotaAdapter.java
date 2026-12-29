package cc.ivera.alop.invoice.infrastructure.integration;

import cc.ivera.alop.finance.api.rpc.FinanceInternalRpcService;
import cc.ivera.alop.framework.common.error.BusinessException;
import cc.ivera.alop.framework.rpc.RpcTenantContext;
import cc.ivera.alop.invoice.application.service.InvoiceQuotaReservationPort;
import cc.ivera.alop.invoice.application.service.InvoiceService;
import java.math.BigDecimal;
import java.util.Objects;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Fail-closed Dubbo 3 Triple adapter calling {@code alop-finance} {@link FinanceInternalRpcService}
 * for invoice quota reservation and compensating release.
 */
public class DubboFinanceInvoiceQuotaAdapter implements InvoiceQuotaReservationPort {

  private static final Logger log = LoggerFactory.getLogger(DubboFinanceInvoiceQuotaAdapter.class);

  private final FinanceInternalRpcService rpcService;

  public DubboFinanceInvoiceQuotaAdapter(FinanceInternalRpcService rpcService) {
    this.rpcService = Objects.requireNonNull(rpcService, "rpcService must not be null");
  }

  @Override
  public void reserveQuota(long tenantId, long invoiceApplicationId, long allocationId, BigDecimal amount) {
    FinanceInternalRpcService.InvoiceQuotaReply reply;
    try {
      reply = RpcTenantContext.withTenant(
          tenantId,
          () -> rpcService.reserveInvoiceQuota(new FinanceInternalRpcService.InvoiceQuotaReserveRequest(
              tenantId, invoiceApplicationId, allocationId, amount)));
    } catch (BusinessException ex) {
      throw ex;
    } catch (RuntimeException ex) {
      log.warn("Dubbo finance quota reserve failed for app={} alloc={}: {}",
          invoiceApplicationId, allocationId, ex.getMessage());
      throw new BusinessException(InvoiceService.INVOICE_QUOTA_UNAVAILABLE);
    }
    if (reply == null) {
      throw new BusinessException(InvoiceService.INVOICE_QUOTA_UNAVAILABLE);
    }
    if (reply.ok()) {
      return;
    }
    if (reply.httpStatus() == 409) {
      throw new BusinessException(InvoiceService.INVOICE_QUOTA_EXCEEDED);
    }
    if (reply.httpStatus() == 404) {
      throw new BusinessException(InvoiceService.INVOICE_ALLOCATION_NOT_FOUND);
    }
    log.warn("Dubbo finance quota reserve returned status={} code={} for app={}",
        reply.httpStatus(), reply.errorCode(), invoiceApplicationId);
    throw new BusinessException(InvoiceService.INVOICE_QUOTA_UNAVAILABLE);
  }

  @Override
  public void releaseQuotaBestEffort(long tenantId, long invoiceApplicationId) {
    try {
      RpcTenantContext.withTenant(
          tenantId, () -> rpcService.releaseInvoiceQuota(tenantId, invoiceApplicationId));
    } catch (RuntimeException ex) {
      log.warn("Compensating Dubbo finance quota release failed for app={}: {}",
          invoiceApplicationId, ex.getMessage());
    }
  }
}
