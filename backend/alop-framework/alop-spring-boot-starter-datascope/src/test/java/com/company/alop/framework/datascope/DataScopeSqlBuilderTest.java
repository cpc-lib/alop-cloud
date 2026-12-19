package com.company.alop.framework.datascope;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

class DataScopeSqlBuilderTest {

  private static DataScopeContext ctx(DataScopeType type, long userId) {
    return new DataScopeContext(10L, 100L, userId, 5L, type, "CUSTOMER", Set.of("crm:customer:view"));
  }

  @Test
  void buildScopedPredicateHandlesAllModesAndFailsClosed() {
    assertEquals("1=1", DataScopeSqlBuilder.buildScopedPredicate(
        ctx(DataScopeType.ALL, 1L), "org_id", "team_id", "owner_id", List.of(), List.of()).sql());

    DataScopeSqlBuilder.SqlPredicate self = DataScopeSqlBuilder.buildScopedPredicate(
        ctx(DataScopeType.SELF, 42L), null, "owner_team_id", "owner_user_id", List.of(), List.of());
    assertEquals("owner_user_id=?", self.sql());
    assertEquals(List.of(42L), self.params());

    DataScopeSqlBuilder.SqlPredicate team = DataScopeSqlBuilder.buildScopedPredicate(
        ctx(DataScopeType.TEAM, 42L), null, "owner_team_id", "owner_user_id", List.of(), List.of(7L, 8L));
    assertEquals("owner_team_id IN (?,?)", team.sql());
    assertEquals(List.of(7L, 8L), team.params());

    // Fail closed when required column or allowed IDs are empty/missing
    assertEquals("1=0", DataScopeSqlBuilder.buildScopedPredicate(
        ctx(DataScopeType.TEAM, 42L), null, "owner_team_id", "owner_user_id", List.of(), List.of()).sql());
    assertEquals("1=0", DataScopeSqlBuilder.buildScopedPredicate(
        ctx(DataScopeType.ORG_ONLY, 42L), null, "owner_team_id", "owner_user_id", List.of(5L), List.of()).sql());
    assertEquals("1=0", DataScopeSqlBuilder.buildScopedPredicate(
        ctx(DataScopeType.ORG_AND_SUB, 42L), "org_id", "owner_team_id", "owner_user_id", List.of(), List.of()).sql());
    assertEquals("1=0", DataScopeSqlBuilder.buildScopedPredicate(
        ctx(DataScopeType.SELF, 42L), null, "owner_team_id", null, List.of(), List.of()).sql());
  }
}
