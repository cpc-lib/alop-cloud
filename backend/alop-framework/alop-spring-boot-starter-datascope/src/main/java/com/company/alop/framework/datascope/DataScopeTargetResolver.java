package com.company.alop.framework.datascope;

import java.util.List;

/**
 * Resolves organization subtree IDs and active management-team IDs for a verified {@link DataScopeContext}
 * without performing cross-database SQL subqueries. Implementations MUST fail closed (empty lists on error).
 */
@FunctionalInterface
public interface DataScopeTargetResolver {

  record ResolvedTargets(List<Long> allowedOrgIds, List<Long> allowedTeamIds) {
    public ResolvedTargets {
      allowedOrgIds = allowedOrgIds == null ? List.of() : List.copyOf(allowedOrgIds);
      allowedTeamIds = allowedTeamIds == null ? List.of() : List.copyOf(allowedTeamIds);
    }

    public static ResolvedTargets empty() {
      return new ResolvedTargets(List.of(), List.of());
    }
  }

  ResolvedTargets resolve(DataScopeContext context);
}
