package cc.ivera.alop.payment.infrastructure.integration;

import cc.ivera.alop.finance.api.rpc.FinanceInternalRpcService;
import cc.ivera.alop.framework.rpc.RpcTenantContext;
import cc.ivera.alop.payment.application.service.DepositWithdrawSyncPort;
import java.util.Objects;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Best-effort Dubbo 3 Triple adapter pushing {@code DEPOSIT_REFUND} withdraw outcomes back to
 * {@code alop-finance}. Never rolls back a completed external payout if Finance is temporarily
 * unavailable.
 */
public class DubboDepositWithdrawSyncAdapter implements DepositWithdrawSyncPort {

  private static final Logger log = LoggerFactory.getLogger(DubboDepositWithdrawSyncAdapter.class);

  private final FinanceInternalRpcService rpcService;

  public DubboDepositWithdrawSyncAdapter(FinanceInternalRpcService rpcService) {
    this.rpcService = Objects.requireNonNull(rpcService, "rpcService must not be null");
  }

  @Override
  public void syncDepositWithdrawStatus(WithdrawStatusSyncReq req) {
    try {
      FinanceInternalRpcService.DepositWithdrawSyncReply reply = RpcTenantContext.withTenant(
          req.tenantId(),
          () -> rpcService.syncDepositWithdrawStatus(new FinanceInternalRpcService.DepositWithdrawSyncRequest(
              req.tenantId(),
              req.withdrawId(),
              req.withdrawNo(),
              req.depositAccountId(),
              req.status(),
              req.amount(),
              req.currency(),
              req.providerBillNo(),
              req.failReason(),
              req.reviewerId())));
      if (reply == null || !reply.ok()) {
        log.warn("Dubbo finance withdraw-status callback for {} returned error code={}",
            req.withdrawNo(), reply == null ? "null" : reply.errorCode());
      }
    } catch (RuntimeException ex) {
      log.warn("Dubbo finance withdraw-status callback failed for {}: {}", req.withdrawNo(), ex.getMessage());
    }
  }
}
