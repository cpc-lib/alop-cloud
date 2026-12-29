package cc.ivera.alop.organization.api.rpc;

import java.io.Serializable;
import java.util.ArrayList;
import java.util.List;

/**
 * Dubbo 3 Triple internal RPC contract for resolving row-level DataScope targets
 * ({@code ORG_ONLY}, {@code ORG_AND_SUB}, {@code TEAM}) from {@code alop-organization}.
 */
public interface OrganizationDataScopeRpcService {

  DataScopeResolveReply resolveDataScope(DataScopeResolveRequest request);

  record DataScopeResolveRequest(
      long tenantId,
      long membershipId,
      Long orgId,
      String scopeType) implements Serializable {}

  record DataScopeResolveReply(
      boolean ok,
      List<Long> allowedOrgIds,
      List<Long> allowedTeamIds,
      String errorCode,
      String errorMessage) implements Serializable {

    public DataScopeResolveReply {
      allowedOrgIds = allowedOrgIds == null ? new ArrayList<>() : new ArrayList<>(allowedOrgIds);
      allowedTeamIds = allowedTeamIds == null ? new ArrayList<>() : new ArrayList<>(allowedTeamIds);
    }

    public static DataScopeResolveReply success(List<Long> orgIds, List<Long> teamIds) {
      return new DataScopeResolveReply(true, orgIds, teamIds, null, null);
    }

    public static DataScopeResolveReply failure(String code, String message) {
      return new DataScopeResolveReply(false, new ArrayList<>(), new ArrayList<>(), code, message);
    }
  }
}
