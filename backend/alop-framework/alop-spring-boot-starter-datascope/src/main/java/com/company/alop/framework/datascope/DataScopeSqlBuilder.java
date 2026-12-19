package com.company.alop.framework.datascope;

import java.util.ArrayList;
import java.util.Collection;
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

  /**
   * Microservice-safe row-level SQL predicate using pre-resolved org/team IDs (no cross-DB subqueries).
   * Fails closed ({@code 1=0}) when the requested scope requires a missing column or empty ID set.
   */
  public static SqlPredicate buildScopedPredicate(
      DataScopeContext context,
      String orgColumn,
      String teamColumn,
      String ownerColumn,
      Collection<Long> allowedOrgIds,
      Collection<Long> allowedTeamIds) {
    Objects.requireNonNull(context, "context must not be null");
    return switch (context.scopeType()) {
      case ALL -> new SqlPredicate("1=1", List.of());
      case ORG_AND_SUB, ORG_ONLY -> {
        if (orgColumn == null || orgColumn.isBlank() || allowedOrgIds == null || allowedOrgIds.isEmpty()) {
          yield new SqlPredicate("1=0", List.of());
        }
        String safeOrgCol = requireIdentifier(orgColumn, "orgColumn");
        yield inPredicate(safeOrgCol, allowedOrgIds);
      }
      case TEAM -> {
        if (teamColumn == null || teamColumn.isBlank() || allowedTeamIds == null || allowedTeamIds.isEmpty()) {
          yield new SqlPredicate("1=0", List.of());
        }
        String safeTeamCol = requireIdentifier(teamColumn, "teamColumn");
        yield inPredicate(safeTeamCol, allowedTeamIds);
      }
      case SELF -> {
        if (ownerColumn == null || ownerColumn.isBlank()) {
          yield new SqlPredicate("1=0", List.of());
        }
        String safeOwnerCol = requireIdentifier(ownerColumn, "ownerColumn");
        yield new SqlPredicate(safeOwnerCol + "=?", List.of(context.userId()));
      }
    };
  }

  private static SqlPredicate inPredicate(String safeColumn, Collection<Long> ids) {
    List<Object> params = new ArrayList<>(ids.size());
    StringBuilder placeholders = new StringBuilder();
    for (Long id : ids) {
      if (id == null || id <= 0) {
        continue;
      }
      if (!placeholders.isEmpty()) {
        placeholders.append(',');
      }
      placeholders.append('?');
      params.add(id);
    }
    if (params.isEmpty()) {
      return new SqlPredicate("1=0", List.of());
    }
    return new SqlPredicate(safeColumn + " IN (" + placeholders + ")", List.copyOf(params));
  }

  private static String requireIdentifier(String identifier, String label) {
    if (identifier == null || !SAFE_IDENTIFIER.matcher(identifier).matches()) {
      throw new IllegalArgumentException("Invalid SQL identifier for " + label);
    }
    return identifier;
  }
}
