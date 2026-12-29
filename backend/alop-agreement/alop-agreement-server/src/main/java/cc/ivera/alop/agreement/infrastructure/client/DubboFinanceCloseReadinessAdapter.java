package cc.ivera.alop.agreement.infrastructure.client;

import cc.ivera.alop.agreement.application.service.FinanceCloseReadinessPort;
import cc.ivera.alop.finance.api.rpc.FinanceInternalRpcService;
import cc.ivera.alop.framework.common.error.BusinessException;
import cc.ivera.alop.framework.common.error.ErrorDefinition;
import cc.ivera.alop.framework.rpc.RpcTenantContext;
import java.util.List;
import java.util.Objects;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Fail-closed Dubbo 3 Triple adapter querying {@code alop-finance}
 * {@link FinanceInternalRpcService#checkAgreementCloseReadiness(long, long)}.
 */
public class DubboFinanceCloseReadinessAdapter implements FinanceCloseReadinessPort {

  private static final Logger log = LoggerFactory.getLogger(DubboFinanceCloseReadinessAdapter.class);

  private static final ErrorDefinition GATE_UNAVAILABLE =
      new ErrorDefinition("FINANCE_CLOSE_GATE_UNAVAILABLE", 503, true,
          "Unable to verify finance close-readiness over RPC; refusing to close agreement (fail-closed)");

  private final FinanceInternalRpcService rpcService;

  public DubboFinanceCloseReadinessAdapter(FinanceInternalRpcService rpcService) {
    this.rpcService = Objects.requireNonNull(rpcService, "rpcService must not be null");
  }

  @Override
  public CloseReadinessResult checkCloseReadiness(long tenantId, long agreementId) {
    try {
      FinanceInternalRpcService.AgreementCloseReadinessReply reply = RpcTenantContext.withTenant(
          tenantId, () -> rpcService.checkAgreementCloseReadiness(tenantId, agreementId));
      if (reply == null || !reply.ok()) {
        throw new BusinessException(GATE_UNAVAILABLE);
      }
      List<String> blockers = reply.blockers() == null ? List.of() : reply.blockers();
      if (!reply.ready() && blockers.isEmpty()) {
        blockers = List.of("FINANCE_GATE_BLOCKED");
      }
      return new CloseReadinessResult(reply.ready(), blockers);
    } catch (BusinessException ex) {
      throw ex;
    } catch (RuntimeException ex) {
      log.warn("Dubbo finance close-readiness check failed for tenant={} agreement={}: {}",
          tenantId, agreementId, ex.getMessage());
      throw new BusinessException(GATE_UNAVAILABLE);
    }
  }
}
