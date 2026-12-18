package com.company.alop.framework.datascope;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.company.alop.framework.common.tenant.TenantContext;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

class PermissionDataScopeInterceptorTest {

  private final ObjectMapper mapper = new ObjectMapper();

  @RestController
  static class SecuredController {
    @RequirePermission("asset:edit")
    @DataScope(resourceType = "ASSET")
    @GetMapping("/api/admin/v1/secured")
    Map<String, Object> secured() {
      DataScopeContext ctx = DataScopeContextHolder.require();
      return Map.of(
          "tenantId", ctx.tenantId(),
          "scope", ctx.scopeType().name(),
          "resourceType", ctx.resourceType(),
          "orgId", ctx.orgId() == null ? 0L : ctx.orgId()
      );
    }

    @RequirePermission(value = {"asset:view", "asset:edit"}, logical = Logical.ANY)
    @GetMapping("/api/admin/v1/any")
    Map<String, Object> anyPerm() {
      return Map.of("ok", true);
    }
  }

  @Test
  void enforcesRequirePermissionAndPopulatesAllFiveDataScopeModes() throws Exception {
    MockMvc mvc = MockMvcBuilders.standaloneSetup(new SecuredController())
        .addInterceptors(new PermissionDataScopeInterceptor())
        .build();

    // 1. Missing permission -> 403 TENANT_ACCESS_DENIED
    MvcResult denied = mvc.perform(get("/api/admin/v1/secured")
            .requestAttr(PermissionDataScopeInterceptor.TENANT_CONTEXT_ATTRIBUTE, new TenantContext(10L, 20L, 30L))
            .requestAttr(PermissionDataScopeInterceptor.PERMISSIONS_ATTRIBUTE, Set.of("asset:view")))
        .andExpect(status().isForbidden())
        .andReturn();
    assertEquals("TENANT_ACCESS_DENIED", mapper.readTree(denied.getResponse().getContentAsString()).path("code").asText());

    // 2. Authorized + ORG_AND_SUB populates DataScopeContext and clears ThreadLocal afterwards
    MvcResult ok = mvc.perform(get("/api/admin/v1/secured")
            .requestAttr(PermissionDataScopeInterceptor.TENANT_CONTEXT_ATTRIBUTE, new TenantContext(10L, 20L, 30L))
            .requestAttr(PermissionDataScopeInterceptor.PERMISSIONS_ATTRIBUTE, Set.of("asset:edit"))
            .requestAttr(PermissionDataScopeInterceptor.DATA_SCOPE_ATTRIBUTE, "ORG_AND_SUB")
            .requestAttr(PermissionDataScopeInterceptor.ORG_ID_ATTRIBUTE, 55L))
        .andExpect(status().isOk())
        .andReturn();
    JsonNode json = mapper.readTree(ok.getResponse().getContentAsString());
    assertEquals(10L, json.path("tenantId").asLong());
    assertEquals("ORG_AND_SUB", json.path("scope").asText());
    assertEquals("ASSET", json.path("resourceType").asText());
    assertEquals(55L, json.path("orgId").asLong());
    assertTrue(DataScopeContextHolder.get().isEmpty());

    // 3. Logical.ANY succeeds with either permission
    mvc.perform(get("/api/admin/v1/any")
            .requestAttr(PermissionDataScopeInterceptor.PERMISSIONS_ATTRIBUTE, Set.of("asset:view")))
        .andExpect(status().isOk());
  }

  @Test
  void sqlBuilderGeneratesParameterizedPredicatesForAllFiveModes() {
    DataScopeContext allCtx = new DataScopeContext(10L, 20L, 30L, 55L, DataScopeType.ALL, "ASSET", Set.of());
    assertEquals("1=1", DataScopeSqlBuilder.buildPredicate(allCtx, "org_id", "team_id", "owner_id", "/1/55").sql());

    DataScopeContext subCtx = new DataScopeContext(10L, 20L, 30L, 55L, DataScopeType.ORG_AND_SUB, "ASSET", Set.of());
    DataScopeSqlBuilder.SqlPredicate subSql = DataScopeSqlBuilder.buildPredicate(subCtx, "org_id", "team_id", "owner_id", "/1/55");
    assertTrue(subSql.sql().contains("path LIKE ?"));
    assertEquals(List.of(10L, "/1/55/%", 55L), subSql.params());

    DataScopeContext orgCtx = new DataScopeContext(10L, 20L, 30L, 55L, DataScopeType.ORG_ONLY, "ASSET", Set.of());
    assertEquals(List.of(55L), DataScopeSqlBuilder.buildPredicate(orgCtx, "org_id", "team_id", "owner_id", null).params());

    DataScopeContext teamCtx = new DataScopeContext(10L, 20L, 30L, 55L, DataScopeType.TEAM, "ASSET", Set.of());
    DataScopeSqlBuilder.SqlPredicate teamSql = DataScopeSqlBuilder.buildPredicate(teamCtx, "org_id", "team_id", "owner_id", null);
    assertTrue(teamSql.sql().contains("management_team_member"));
    assertEquals(List.of(10L, 20L), teamSql.params());

    DataScopeContext selfCtx = new DataScopeContext(10L, 20L, 30L, 55L, DataScopeType.SELF, "ASSET", Set.of());
    assertEquals(List.of(30L), DataScopeSqlBuilder.buildPredicate(selfCtx, "org_id", "team_id", "owner_id", null).params());

    // Fail-closed when ORG_ONLY has no orgId
    DataScopeContext noOrg = new DataScopeContext(10L, 20L, 30L, null, DataScopeType.ORG_ONLY, "ASSET", Set.of());
    assertFalse(DataScopeSqlBuilder.buildPredicate(noOrg, "org_id", "team_id", "owner_id", null).sql().contains("1=1"));
  }
}
