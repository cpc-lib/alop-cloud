package com.company.alop.organization.interfaces.rest;

import com.company.alop.framework.common.error.BusinessException;
import com.company.alop.framework.common.tenant.TenantContext;
import com.company.alop.framework.datascope.DataScope;
import com.company.alop.framework.datascope.RequirePermission;
import com.company.alop.organization.application.service.OrganizationDataScopeService;
import com.company.alop.organization.domain.policy.DataScopeType;
import java.sql.SQLException;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Public V1 Organization / ManagementTeam / ResourceACL & DataScope evaluation endpoints.
 */
@RestController
@RequestMapping("/api/admin/v1")
@DataScope(resourceType = "ORGANIZATION")
public class OrganizationV1Controller {

  public static final String TENANT_CONTEXT_ATTR = "alop.tenantContext";

  private final OrganizationDataScopeService service;

  public OrganizationV1Controller(OrganizationDataScopeService service) {
    this.service = Objects.requireNonNull(service, "service must not be null");
  }

  public record CreateOrgReq(Long parentId, String orgCode, String orgName, String orgType) {}
  public record CreateTeamReq(String teamCode, String teamName) {}
  public record GrantAclReq(String principalType, long principalId, String resourceType,
                            long resourceId, String permissionCode, Instant effectiveFrom, Instant effectiveTo) {}
  public record EvaluateScopeReq(Long userOrgId, DataScopeType dataScope, String resourceType,
                                 long resourceId, Long resourceOrgId, String permissionCode) {}

  @RequirePermission("organization:team:manage")
  @PostMapping("/organizations")
  public ResponseEntity<Map<String, Object>> createOrg(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @RequestBody CreateOrgReq req,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> service.createOrganizationUnit(
        actor.tenantId(), req.parentId(), req.orgCode(), req.orgName(), req.orgType()));
  }

  @RequirePermission("organization:team:manage")
  @GetMapping("/organizations")
  public ResponseEntity<Map<String, Object>> listOrgs(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> service.listOrganizationTree(actor.tenantId()));
  }

  @RequirePermission("organization:team:manage")
  @PostMapping("/management-teams")
  public ResponseEntity<Map<String, Object>> createTeam(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @RequestBody CreateTeamReq req,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> Map.of("teamId",
        service.createManagementTeam(actor.tenantId(), req.teamCode(), req.teamName())));
  }

  @RequirePermission("organization:team:manage")
  @PostMapping("/resource-acls")
  public ResponseEntity<Map<String, Object>> grantAcl(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @RequestBody GrantAclReq req,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> Map.of("aclId",
        service.grantResourceAcl(actor.tenantId(), req.principalType(), req.principalId(),
            req.resourceType(), req.resourceId(), req.permissionCode(),
            req.effectiveFrom() != null ? req.effectiveFrom() : Instant.now(), req.effectiveTo())));
  }

  @RequirePermission("organization:team:manage")
  @PostMapping("/data-scope/evaluate")
  public ResponseEntity<Map<String, Object>> evaluateScope(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @RequestBody EvaluateScopeReq req,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> Map.of("allowed",
        service.canAccessResource(actor.tenantId(), actor.membershipId(), req.userOrgId(),
            req.dataScope(), req.resourceType(), req.resourceId(), req.resourceOrgId(),
            req.permissionCode(), Instant.now())));
  }

  @FunctionalInterface
  private interface SqlAction<T> {
    T run() throws SQLException;
  }

  private static ResponseEntity<Map<String, Object>> execute(String traceId, SqlAction<?> action) {
    String tid = (traceId != null && !traceId.isBlank()) ? traceId.trim() : UUID.randomUUID().toString();
    try {
      Object data = action.run();
      Map<String, Object> body = new LinkedHashMap<>();
      body.put("code", "0");
      body.put("message", "success");
      body.put("traceId", tid);
      if (data != null) {
        body.put("data", data);
      }
      return ResponseEntity.ok(body);
    } catch (BusinessException ex) {
      return ResponseEntity.status(HttpStatus.valueOf(ex.error().httpStatus()))
          .body(Map.of("code", ex.error().code(), "message", ex.getMessage(), "traceId", tid));
    } catch (SQLException | RuntimeException ex) {
      return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
          .body(Map.of("code", "ORGANIZATION_UNAVAILABLE", "message", "Organization dependency unavailable", "traceId", tid));
    }
  }
}
