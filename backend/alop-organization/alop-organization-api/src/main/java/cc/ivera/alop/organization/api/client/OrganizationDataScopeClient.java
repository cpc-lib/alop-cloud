package cc.ivera.alop.organization.api.client;

import cc.ivera.alop.organization.api.dto.DataScopeResolutionDto;
import cc.ivera.alop.organization.api.dto.OrganizationTreeNodeDto;
import java.time.Instant;
import java.util.List;

/**
 * Contract for cross-service queries against {@code alop-organization}.
 */
public interface OrganizationDataScopeClient {

  DataScopeResolutionDto resolveScopeTargets(
      long tenantId, long membershipId, Long orgId, String scopeType, Instant now);

  List<OrganizationTreeNodeDto> listOrganizationTree(long tenantId);

  boolean hasResourceAccess(
      long tenantId,
      long membershipId,
      Long userOrgId,
      String dataScope,
      String resourceType,
      long resourceId,
      Long resourceOrgId,
      String permissionCode,
      Instant now);
}
