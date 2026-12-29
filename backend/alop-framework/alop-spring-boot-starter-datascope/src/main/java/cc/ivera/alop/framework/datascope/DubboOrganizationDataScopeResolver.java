package cc.ivera.alop.framework.datascope;

import cc.ivera.alop.framework.rpc.RpcTenantContext;
import cc.ivera.alop.organization.api.rpc.OrganizationDataScopeRpcService;
import java.util.Objects;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Fail-closed Dubbo 3 Triple client resolving {@code ORG_ONLY}/{@code ORG_AND_SUB}/{@code TEAM}
 * targets from {@code alop-organization} {@link OrganizationDataScopeRpcService}.
 */
public final class DubboOrganizationDataScopeResolver implements DataScopeTargetResolver {

  private static final Logger log = LoggerFactory.getLogger(DubboOrganizationDataScopeResolver.class);

  private final OrganizationDataScopeRpcService rpcService;

  public DubboOrganizationDataScopeResolver(OrganizationDataScopeRpcService rpcService) {
    this.rpcService = Objects.requireNonNull(rpcService, "rpcService must not be null");
  }

  @Override
  public ResolvedTargets resolve(DataScopeContext context) {
    if (context == null || context.tenantId() <= 0) {
      return ResolvedTargets.empty();
    }
    if (context.scopeType() == DataScopeType.ALL || context.scopeType() == DataScopeType.SELF) {
      return ResolvedTargets.empty();
    }
    try {
      OrganizationDataScopeRpcService.DataScopeResolveReply reply = RpcTenantContext.withTenant(
          context.tenantId(),
          () -> rpcService.resolveDataScope(new OrganizationDataScopeRpcService.DataScopeResolveRequest(
              context.tenantId(),
              context.membershipId(),
              context.orgId(),
              context.scopeType().name())));
      if (reply == null || !reply.ok()) {
        return ResolvedTargets.empty();
      }
      return new ResolvedTargets(reply.allowedOrgIds(), reply.allowedTeamIds());
    } catch (RuntimeException ex) {
      log.warn("Dubbo DataScope resolution failed closed for tenant={} membership={}: {}",
          context.tenantId(), context.membershipId(), ex.getMessage());
      return ResolvedTargets.empty();
    }
  }
}
