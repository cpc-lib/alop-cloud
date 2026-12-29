package cc.ivera.alop.finance.infrastructure.integration;

import cc.ivera.alop.finance.application.service.FinancePaymentWithdrawPort;
import cc.ivera.alop.framework.common.error.BusinessException;
import cc.ivera.alop.framework.common.error.ErrorDefinition;
import cc.ivera.alop.framework.rpc.RpcTenantContext;
import cc.ivera.alop.payment.api.rpc.PaymentInternalRpcService;
import java.util.Objects;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Fail-closed Dubbo 3 Triple adapter calling {@code alop-payment}
 * {@link PaymentInternalRpcService#createWithdrawOrder} for {@code DEPOSIT_REFUND} payouts.
 */
public class DubboFinancePaymentWithdrawAdapter implements FinancePaymentWithdrawPort {

  private static final Logger log = LoggerFactory.getLogger(DubboFinancePaymentWithdrawAdapter.class);

  private final PaymentInternalRpcService rpcService;

  public DubboFinancePaymentWithdrawAdapter(PaymentInternalRpcService rpcService) {
    this.rpcService = Objects.requireNonNull(rpcService, "rpcService must not be null");
  }

  @Override
  public CreateDepositWithdrawRes createWithdrawOrder(CreateDepositWithdrawReq req) {
    try {
      PaymentInternalRpcService.CreateWithdrawOrderReply reply = RpcTenantContext.withTenant(
          req.tenantId(),
          () -> rpcService.createWithdrawOrder(new PaymentInternalRpcService.CreateWithdrawOrderRequest(
              req.tenantId(),
              req.applicantUserId(),
              req.withdrawNo(),
              "DEPOSIT_REFUND",
              req.sourceId(),
              req.channel(),
              req.merchantMode(),
              req.credentialRef(),
              req.amount(),
              req.currency(),
              req.payeeName(),
              req.payeeAccount(),
              req.payeeBankName(),
              req.originalPaymentNo())));
      if (reply == null) {
        throw new BusinessException(HttpFinancePaymentWithdrawAdapter.BRIDGE_UNAVAILABLE);
      }
      if (!reply.ok()) {
        int status = reply.httpStatus() >= 400 && reply.httpStatus() < 500 ? reply.httpStatus() : 503;
        throw new BusinessException(new ErrorDefinition(
            HttpFinancePaymentWithdrawAdapter.BRIDGE_UNAVAILABLE.code(),
            status,
            status >= 500,
            reply.errorMessage() == null
                ? "alop-payment rejected deposit withdraw creation over RPC" : reply.errorMessage()));
      }
      String status = (reply.status() == null || reply.status().isBlank()) ? "PENDING_REVIEW" : reply.status();
      return new CreateDepositWithdrawRes(req.withdrawNo(), status, reply.providerBillNo());
    } catch (BusinessException ex) {
      throw ex;
    } catch (RuntimeException ex) {
      log.warn("Dubbo deposit withdraw creation failed for {}: {}", req.withdrawNo(), ex.getMessage());
      throw new BusinessException(HttpFinancePaymentWithdrawAdapter.BRIDGE_UNAVAILABLE);
    }
  }
}
