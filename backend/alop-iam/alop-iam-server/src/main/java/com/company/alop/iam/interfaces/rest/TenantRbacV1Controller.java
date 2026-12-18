package com.company.alop.iam.interfaces.rest;

import com.company.alop.framework.common.error.BusinessException;
import com.company.alop.framework.common.tenant.TenantContext;
import com.company.alop.framework.datascope.DataScope;
import com.company.alop.framework.datascope.RequirePermission;
import com.company.alop.iam.application.service.TenantRbacService;
import java.sql.SQLException;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Frozen V1 IAM RBAC REST endpoints aligned with spec/alop-v7.0/04-openapi/iam.yaml.
 */
@RestController
@RequestMapping("/api/admin/v1")
@DataScope(resourceType = "IAM")
public class TenantRbacV1Controller {

  public static final String TENANT_CONTEXT_ATTR = "alop.tenantContext";

  private final TenantRbacService service;

  public TenantRbacV1Controller(TenantRbacService service) {
    this.service = Objects.requireNonNull(service, "service must not be null");
  }

  public record CreateUserReq(String username, String displayName, String initialPassword,
                              List<Long> roleIds, Long organizationUnitId) {}
  public record UpdateUserReq(String displayName, String status, List<Long> roleIds, Integer version) {}
  public record DisableUserReq(String reason, Long transferToUserId, Integer version) {}
  public record CreateRoleReq(String roleCode, String roleName, List<Long> permissionIds) {}
  public record UpdateRoleReq(String roleName, String status, List<Long> permissionIds, Integer version) {}
  public record AddMembershipReq(long userId, List<Long> roleIds, Long organizationUnitId) {}
  public record RemoveMembershipReq(String reason, Long transferToUserId, Integer version) {}

  @RequirePermission("tenant:user:manage")
  @GetMapping("/users")
  public ResponseEntity<Map<String, Object>> listUsers(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @RequestParam(value = "keyword", required = false) String keyword,
      @RequestParam(value = "status", required = false) String status,
      @RequestParam(value = "pageNo", defaultValue = "1") int pageNo,
      @RequestParam(value = "pageSize", defaultValue = "20") int pageSize,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> service.listUsers(actor, keyword, status, pageNo, pageSize));
  }

  @RequirePermission("tenant:user:manage")
  @PostMapping("/users")
  public ResponseEntity<Map<String, Object>> createUser(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @RequestBody CreateUserReq req,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> Map.of("userId",
        service.createUser(actor, req.username(), req.displayName(), req.initialPassword(),
            req.roleIds(), req.organizationUnitId())));
  }

  @RequirePermission("tenant:user:manage")
  @GetMapping("/users/{userId}")
  public ResponseEntity<Map<String, Object>> getUser(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @PathVariable("userId") long userId,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> service.getUser(actor, userId));
  }

  @RequirePermission("tenant:user:manage")
  @PutMapping("/users/{userId}")
  public ResponseEntity<Map<String, Object>> updateUser(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @PathVariable("userId") long userId,
      @RequestBody UpdateUserReq req,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> {
      service.updateUser(actor, userId, req.displayName(), req.status(), req.roleIds(), req.version());
      return null;
    });
  }

  @RequirePermission("tenant:user:manage")
  @PostMapping("/users/{userId}/disable")
  public ResponseEntity<Map<String, Object>> disableUser(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @PathVariable("userId") long userId,
      @RequestBody DisableUserReq req,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> {
      service.disableUser(actor, userId, req.reason(), req.version());
      return null;
    });
  }

  @RequirePermission("tenant:role:manage")
  @GetMapping("/roles")
  public ResponseEntity<Map<String, Object>> listRoles(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> service.listRoles(actor));
  }

  @RequirePermission("tenant:role:manage")
  @PostMapping("/roles")
  public ResponseEntity<Map<String, Object>> createRole(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @RequestBody CreateRoleReq req,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> Map.of("roleId",
        service.createRole(actor, req.roleCode(), req.roleName(), req.permissionIds())));
  }

  @RequirePermission("tenant:role:manage")
  @PutMapping("/roles/{roleId}")
  public ResponseEntity<Map<String, Object>> updateRole(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @PathVariable("roleId") long roleId,
      @RequestBody UpdateRoleReq req,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> {
      service.updateRole(actor, roleId, req.roleName(), req.status(), req.permissionIds());
      return null;
    });
  }

  @RequirePermission("tenant:role:manage")
  @GetMapping("/permissions")
  public ResponseEntity<Map<String, Object>> getPermissions(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> service.getPermissionTree(actor));
  }

  @RequirePermission("tenant:user:manage")
  @PostMapping("/tenants/{tenantId}/memberships")
  public ResponseEntity<Map<String, Object>> addMembership(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @PathVariable("tenantId") long tenantId,
      @RequestBody AddMembershipReq req,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> Map.of("membershipId",
        service.addTenantMembership(actor, tenantId, req.userId(), req.organizationUnitId(), req.roleIds())));
  }

  @RequirePermission("tenant:user:manage")
  @DeleteMapping("/tenants/{tenantId}/memberships/{membershipId}")
  public ResponseEntity<Map<String, Object>> removeMembership(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @PathVariable("tenantId") long tenantId,
      @PathVariable("membershipId") long membershipId,
      @RequestBody RemoveMembershipReq req,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> {
      service.removeTenantMembership(actor, tenantId, membershipId, req.reason(), req.version());
      return null;
    });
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
      Map<String, Object> body = new LinkedHashMap<>();
      body.put("code", ex.error().code());
      body.put("message", ex.getMessage());
      body.put("traceId", tid);
      return ResponseEntity.status(HttpStatus.valueOf(ex.error().httpStatus())).body(body);
    } catch (SQLException | RuntimeException ex) {
      Map<String, Object> body = new LinkedHashMap<>();
      body.put("code", "IAM_UNAVAILABLE");
      body.put("message", "IAM dependency unavailable");
      body.put("traceId", tid);
      return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).body(body);
    }
  }
}
