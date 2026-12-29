package cc.ivera.alop.framework.datascope;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import cc.ivera.alop.framework.rpc.RpcTenantContext;
import cc.ivera.alop.organization.api.rpc.OrganizationDataScopeRpcService;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;

class DubboOrganizationDataScopeResolverTest {

  @Test
  void resolvesOrgAndTeamTargetsWithTenantContextAndFailsClosedOnError() {
    AtomicReference<Long> seenTenant = new AtomicReference<>();
    OrganizationDataScopeRpcService stub = req -> {
      seenTenant.set(RpcTenantContext.currentTenantId());
      return OrganizationDataScopeRpcService.DataScopeResolveReply.success(
          List.of(6002L, 6005L), List.of(7001L));
    };

    DubboOrganizationDataScopeResolver resolver = new DubboOrganizationDataScopeResolver(stub);
    DataScopeTargetResolver.ResolvedTargets targets = resolver.resolve(
        new DataScopeContext(100L, 10L, 501L, 6002L, DataScopeType.ORG_AND_SUB, "ASSET", Set.of()));
    assertEquals(100L, seenTenant.get());
    assertEquals(List.of(6002L, 6005L), targets.allowedOrgIds());
    assertEquals(List.of(7001L), targets.allowedTeamIds());

    // ALL / SELF short-circuit without RPC
    seenTenant.set(null);
    DataScopeTargetResolver.ResolvedTargets allTargets = resolver.resolve(
        new DataScopeContext(100L, 10L, 501L, 6002L, DataScopeType.ALL, "ASSET", Set.of()));
    assertTrue(allTargets.allowedOrgIds().isEmpty());
    assertEquals(null, seenTenant.get());

    // RPC error fails closed to empty targets
    DubboOrganizationDataScopeResolver failing = new DubboOrganizationDataScopeResolver(req -> {
      throw new RuntimeException("connection refused");
    });
    DataScopeTargetResolver.ResolvedTargets failed = failing.resolve(
        new DataScopeContext(100L, 10L, 501L, 6002L, DataScopeType.ORG_ONLY, "ASSET", Set.of()));
    assertTrue(failed.allowedOrgIds().isEmpty());
    assertTrue(failed.allowedTeamIds().isEmpty());
  }
}
