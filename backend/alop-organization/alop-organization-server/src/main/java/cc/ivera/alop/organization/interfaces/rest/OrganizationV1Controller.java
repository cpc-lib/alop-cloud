package cc.ivera.alop.organization.interfaces.rest;

import cc.ivera.alop.framework.common.error.BusinessException;
import cc.ivera.alop.framework.common.tenant.TenantContext;
import cc.ivera.alop.framework.common.web.ApiEnvelope;
import cc.ivera.alop.framework.datascope.DataScope;
import cc.ivera.alop.framework.datascope.RequirePermission;
import cc.ivera.alop.organization.application.service.MembershipDepartmentService;
import cc.ivera.alop.organization.application.service.OrganizationDataScopeService;
import cc.ivera.alop.organization.domain.policy.DataScopeType;
import cc.ivera.alop.organization.infrastructure.persistence.repository.JdbcOrganizationRepository;
import java.sql.SQLException;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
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
  private final MembershipDepartmentService membershipDepartmentService;

  public OrganizationV1Controller(OrganizationDataScopeService service) {
    this(service, null);
  }

  @Autowired
  public OrganizationV1Controller(
      OrganizationDataScopeService service,
      MembershipDepartmentService membershipDepartmentService) {
    this.service = Objects.requireNonNull(service, "service must not be null");
    this.membershipDepartmentService = membershipDepartmentService;
  }

  public record ReplaceDepartmentsReq(List<MembershipDepartmentService.DeptAssignment> departments) {}

  public record CreateOrgReq(Long parentId, String orgCode, String orgName, String orgType) {}
  public record CreateTeamReq(String teamCode, String teamName) {}
  public record GrantAclReq(String principalType, long principalId, String resourceType,
                            long resourceId, String permissionCode, Instant effectiveFrom, Instant effectiveTo) {}
  public record EvaluateScopeReq(Long userOrgId, DataScopeType dataScope, String resourceType,
                                 long resourceId, Long resourceOrgId, String permissionCode) {}

  public record TeamIdResponse(long teamId) {}
  public record AclIdResponse(long aclId) {}
  public record AllowedResponse(boolean allowed) {}
  public record MyDepartmentView(long orgId, String orgName, boolean isPrimary, String title) {}

  @GetMapping("/organizations/my-departments")
  public ResponseEntity<ApiEnvelope<List<MyDepartmentView>>> getMyDepartments(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> {
      if (membershipDepartmentService == null) {
        return List.of();
      }
      var orgs = service.listOrganizationTree(actor.tenantId());
      var orgNames = orgs.stream()
          .collect(java.util.stream.Collectors.toMap(
              JdbcOrganizationRepository.OrgUnit::id,
              JdbcOrganizationRepository.OrgUnit::orgName,
              (a, b) -> a));
      return membershipDepartmentService.listByMembership(actor.tenantId(), actor.membershipId()).stream()
          .map(m -> new MyDepartmentView(
              m.orgId(),
              orgNames.getOrDefault(m.orgId(), "部门 #" + m.orgId()),
              m.isPrimary(),
              m.title()))
          .toList();
    });
  }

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
  @GetMapping("/organizations/memberships")
  public ResponseEntity<ApiEnvelope<List<MembershipDepartmentService.MembershipDepartmentView>>>
      listAllMembershipDepartments(
          @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
          @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> membershipDepartmentService.listAllActive(actor.tenantId()));
  }

  @RequirePermission("organization:team:manage")
  @GetMapping("/organizations/{orgId}/members")
  public ResponseEntity<ApiEnvelope<List<MembershipDepartmentService.MembershipDepartmentView>>>
      listOrgMembers(
          @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
          @PathVariable("orgId") long orgId,
          @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> membershipDepartmentService.listMembersByOrg(actor.tenantId(), orgId));
  }

  @RequirePermission("organization:team:manage")
  @PutMapping("/organizations/memberships/{membershipId}/departments")
  public ResponseEntity<ApiEnvelope<List<MembershipDepartmentService.MembershipDepartmentView>>>
      replaceMembershipDepartments(
          @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
          @PathVariable("membershipId") long membershipId,
          @RequestBody ReplaceDepartmentsReq req,
          @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> membershipDepartmentService.replaceDepartments(
        actor.tenantId(), membershipId, req == null ? List.of() : req.departments()));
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
