package com.company.alop.framework.datascope;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.regex.Pattern;

/**
 * Parameterized row-level SQL predicate builder covering all 5 {@link DataScopeType} modes:
 * {@code ALL}, {@code ORG_AND_SUB}, {@code ORG_ONLY}, {@code TEAM}, and {@code SELF}.
 */
public final class DataScopeSqlBuilder {

  private static final Pattern SAFE_IDENTIFIER = Pattern.compile("^[a-zA-Z_][a-zA-Z0-9_.]*$");

  public record SqlPredicate(String sql, List<Object> params) {
  }

  private DataScopeSqlBuilder() {
  }

  public static SqlPredicate buildPredicate(
      DataScopeContext context,
      String orgColumn,
      String teamColumn,
      String ownerColumn,
      String orgPathPrefix) {
    Objects.requireNonNull(context, "context must not be null");
    String safeOrgCol = requireIdentifier(orgColumn, "orgColumn");
    String safeTeamCol = requireIdentifier(teamColumn, "teamColumn");
    String safeOwnerCol = requireIdentifier(ownerColumn, "ownerColumn");

    List<Object> params = new ArrayList<>();
    return switch (context.scopeType()) {
      case ALL -> new SqlPredicate("1=1", List.of());
      case ORG_AND_SUB -> {
        if (context.orgId() == null || orgPathPrefix == null || orgPathPrefix.isBlank()) {
          yield new SqlPredicate("1=0", List.of());
        }
        String cleanPrefix = orgPathPrefix.endsWith("/") ? orgPathPrefix : orgPathPrefix + "/";
        params.add(context.tenantId());
        params.add(cleanPrefix + "%");
        params.add(context.orgId());
        yield new SqlPredicate(
            "(" + safeOrgCol + " IN (SELECT id FROM organization_unit WHERE tenant_id=? AND (path LIKE ? OR id=?)))",
            List.copyOf(params));
      }
      case ORG_ONLY -> {
        if (context.orgId() == null) {
          yield new SqlPredicate("1=0", List.of());
        }
        params.add(context.orgId());
        yield new SqlPredicate(safeOrgCol + "=?", List.copyOf(params));
      }
      case TEAM -> {
        params.add(context.tenantId());
        params.add(context.membershipId());
        yield new SqlPredicate(
            "(" + safeTeamCol + " IN (SELECT team_id FROM management_team_member WHERE tenant_id=? AND membership_id=? AND status='ACTIVE'))",
            List.copyOf(params));
      }
      case SELF -> {
        params.add(context.userId());
        yield new SqlPredicate(safeOwnerCol + "=?", List.copyOf(params));
      }
    };
  }

  private static String requireIdentifier(String identifier, String label) {
    if (identifier == null || !SAFE_IDENTIFIER.matcher(identifier).matches()) {
      throw new IllegalArgumentException("Invalid SQL identifier for " + label);
    }
    return identifier;
  }
}
