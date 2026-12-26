package cc.ivera.alop.organization.interfaces.rest;

import cc.ivera.alop.framework.common.error.BusinessException;
import cc.ivera.alop.framework.common.tenant.TenantContext;
import cc.ivera.alop.framework.common.web.ApiEnvelope;
import cc.ivera.alop.framework.datascope.DataScope;
import cc.ivera.alop.framework.datascope.RequirePermission;
import cc.ivera.alop.organization.application.service.OrganizationDataScopeService;
import cc.ivera.alop.organization.domain.policy.DataScopeType;
import cc.ivera.alop.organization.infrastructure.persistence.repository.JdbcOrganizationRepository;
import java.sql.SQLException;
import java.time.Instant;
import java.util.List;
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

  public record TeamIdResponse(long teamId) {}
  public record AclIdResponse(long aclId) {}
  public record AllowedResponse(boolean allowed) {}

  @RequirePermission("organization:team:manage")
  @PostMapping("/organizations")
  public ResponseEntity<ApiEnvelope<JdbcOrganizationRepository.OrgUnit>> createOrg(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @RequestBody CreateOrgReq req,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> service.createOrganizationUnit(
        actor.tenantId(), req.parentId(), req.orgCode(), req.orgName(), req.orgType()));
  }

  @RequirePermission("organization:team:manage")
  @GetMapping("/organizations")
  public ResponseEntity<ApiEnvelope<List<JdbcOrganizationRepository.OrgUnit>>> listOrgs(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> service.listOrganizationTree(actor.tenantId()));
  }

  @RequirePermission("organization:team:manage")
  @PostMapping("/management-teams")
  public ResponseEntity<ApiEnvelope<TeamIdResponse>> createTeam(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @RequestBody CreateTeamReq req,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> new TeamIdResponse(
        service.createManagementTeam(actor.tenantId(), req.teamCode(), req.teamName())));
  }

  @RequirePermission("organization:team:manage")
  @PostMapping("/resource-acls")
  public ResponseEntity<ApiEnvelope<AclIdResponse>> grantAcl(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @RequestBody GrantAclReq req,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> new AclIdResponse(
        service.grantResourceAcl(actor.tenantId(), req.principalType(), req.principalId(),
            req.resourceType(), req.resourceId(), req.permissionCode(),
            req.effectiveFrom() != null ? req.effectiveFrom() : Instant.now(), req.effectiveTo())));
  }

  @RequirePermission("organization:team:manage")
  @PostMapping("/data-scope/evaluate")
  public ResponseEntity<ApiEnvelope<AllowedResponse>> evaluateScope(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @RequestBody EvaluateScopeReq req,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> new AllowedResponse(
        service.canAccessResource(actor.tenantId(), actor.membershipId(), req.userOrgId(),
            req.dataScope(), req.resourceType(), req.resourceId(), req.resourceOrgId(),
            req.permissionCode(), Instant.now())));
  }

  @FunctionalInterface
  private interface SqlAction<T> {
    T run() throws SQLException;
  }

  private static <T> ResponseEntity<ApiEnvelope<T>> execute(String traceId, SqlAction<T> action) {
    String tid = (traceId != null && !traceId.isBlank()) ? traceId.trim() : UUID.randomUUID().toString();
    try {
      T data = action.run();
      return ResponseEntity.ok(ApiEnvelope.ok(data, tid));
    } catch (BusinessException ex) {
      return ResponseEntity.status(HttpStatus.valueOf(ex.error().httpStatus()))
          .body(ApiEnvelope.error(ex.error().code(), ex.getMessage(), tid));
    } catch (SQLException | RuntimeException ex) {
      return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
          .body(ApiEnvelope.error("ORGANIZATION_UNAVAILABLE", "Organization dependency unavailable", tid));
    }
  }
}
