package cc.ivera.alop.tenant.infrastructure.security;

import cc.ivera.alop.framework.common.rpc.TenantTerminationReadinessRpcService;
import cc.ivera.alop.framework.common.rpc.TenantTerminationReadinessRpcService.TerminationReadinessReply;
import cc.ivera.alop.framework.rpc.RpcTenantContext;
import cc.ivera.alop.tenant.application.port.TenantTerminationReadinessPort;
import cc.ivera.alop.tenant.domain.tenant.TenantTerminationReadiness;
import java.util.List;
import java.util.Objects;

/**
 * Cross-service fail-closed Dubbo 3 Triple aggregator polling all 8 financial/contract domains
 * ({@code agreement}, {@code billing}, {@code tax}, {@code payment}, {@code finance},
 * {@code invoice}, {@code ap}, {@code owner-settlement}) via Nacos service discovery.
 *
 * <p>Returns {@link TenantTerminationReadiness#ready()} only when at least one probe is wired and
 * every probe explicitly returns {@code ok=true && ready=true}.
 */
public final class DubboCompositeTenantTerminationReadinessChecker
    implements TenantTerminationReadinessPort {

  private final List<TenantTerminationReadinessRpcService> domainProbes;

  public DubboCompositeTenantTerminationReadinessChecker(
      List<TenantTerminationReadinessRpcService> domainProbes) {
    this.domainProbes = domainProbes == null
        ? List.of()
        : domainProbes.stream().filter(Objects::nonNull).toList();
  }

  @Override
  public TenantTerminationReadiness check(long tenantId) {
    if (tenantId <= 0 || domainProbes.isEmpty()) {
      return TenantTerminationReadiness.blocked();
    }
    for (TenantTerminationReadinessRpcService probe : domainProbes) {
      try {
        TerminationReadinessReply reply = RpcTenantContext.withTenant(
            tenantId, () -> probe.checkReadiness(tenantId));
        if (reply == null || !reply.ok() || !reply.ready()) {
          return TenantTerminationReadiness.blocked();
        }
      } catch (RuntimeException ex) {
        return TenantTerminationReadiness.blocked();
      }
    }
    return TenantTerminationReadiness.ready();
  }
}
