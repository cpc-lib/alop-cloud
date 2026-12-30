package cc.ivera.alop.iam.application.service;

import cc.ivera.alop.framework.audit.AuditLogEntry;
import cc.ivera.alop.framework.audit.JdbcAuditLogWriter;
import cc.ivera.alop.framework.common.error.BusinessException;
import cc.ivera.alop.framework.common.error.CommonErrors;
import cc.ivera.alop.framework.common.tenant.TenantContext;
import java.sql.SQLException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import cc.ivera.alop.framework.common.id.SnowflakeIdGenerator;
import java.util.function.LongSupplier;
import javax.sql.DataSource;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;

/**
 * Tenant-scoped RBAC application service (users, roles, permissions, memberships).
 */
public class TenantRbacService {

  private final TenantRbacRepository rbacRepository;
  private final AuthRepository authRepository;
  private final PasswordEncoder passwordEncoder;
  private final LongSupplier idGenerator;
  private final DataSource auditDataSource;
  private final JdbcAuditLogWriter auditLogWriter;

  private static final SnowflakeIdGenerator DEFAULT_IDS = new SnowflakeIdGenerator(23);

  public TenantRbacService(TenantRbacRepository rbacRepository, AuthRepository authRepository) {
    this(rbacRepository, authRepository, new BCryptPasswordEncoder(), DEFAULT_IDS::nextId, null, null);
  }

  public TenantRbacService(
      TenantRbacRepository rbacRepository,
      AuthRepository authRepository,
      PasswordEncoder passwordEncoder,
      LongSupplier idGenerator) {
    this(rbacRepository, authRepository, passwordEncoder, idGenerator, null, null);
  }

  public TenantRbacService(
      TenantRbacRepository rbacRepository,
      AuthRepository authRepository,
      PasswordEncoder passwordEncoder,
      LongSupplier idGenerator,
      DataSource auditDataSource,
      JdbcAuditLogWriter auditLogWriter) {
    this.rbacRepository = Objects.requireNonNull(rbacRepository, "rbacRepository must not be null");
    this.authRepository = Objects.requireNonNull(authRepository, "authRepository must not be null");
    this.passwordEncoder = Objects.requireNonNull(passwordEncoder, "passwordEncoder must not be null");
    this.idGenerator = Objects.requireNonNull(idGenerator, "idGenerator must not be null");
    this.auditDataSource = auditDataSource;
    this.auditLogWriter = auditLogWriter;
  }

  public record PermissionNode(
      long permissionId,
      String permissionCode,
      String name,
      String type,
      List<PermissionNode> children
  ) {
  }

  public List<TenantRbacRepository.TenantUserView> listUsers(
      TenantContext actor, String keyword, String status, int pageNo, int pageSize) throws SQLException {
    requirePermission(actor, "iam:user:read");
    int safePageNo = Math.max(1, pageNo);
    int safePageSize = Math.min(200, Math.max(1, pageSize));
    return rbacRepository.listUsers(actor.tenantId(), keyword, status, (safePageNo - 1) * safePageSize, safePageSize);
  }

  public long createUser(
      TenantContext actor, String username, String displayName, String initialPassword,
      List<Long> roleIds, Long organizationUnitId) throws SQLException {
    requirePermission(actor, "iam:user:create");
    if (username == null || username.isBlank() || username.length() < 3 || username.length() > 64) {
      throw new BusinessException(CommonErrors.TENANT_CONTEXT_REQUIRED);
    }
    PasswordPolicy.validate(username, initialPassword);
    String hash = passwordEncoder.encode(initialPassword);
    long userId = rbacRepository.createUserWithMembership(
        idGenerator.getAsLong(), idGenerator.getAsLong(), actor.tenantId(),
        username.trim(), hash, displayName != null ? displayName.trim() : username.trim(),
        organizationUnitId, roleIds);
    appendAudit(actor, "IAM_USER", userId, "USER_CREATED", null,
        "{\"username\":\"" + safeJson(username.trim()) + "\",\"roleCount\":" + (roleIds == null ? 0 : roleIds.size()) + "}",
        null);
    return userId;
  }

  public TenantRbacRepository.TenantUserView getUser(TenantContext actor, long userId) throws SQLException {
    requirePermission(actor, "iam:user:read");
    return rbacRepository.findUserInTenant(actor.tenantId(), userId)
        .orElseThrow(() -> new BusinessException(CommonErrors.TENANT_ACCESS_DENIED));
  }

  public void updateUser(
      TenantContext actor, long userId, String displayName, String status,
      List<Long> roleIds, Integer expectedVersion) throws SQLException {
    requirePermission(actor, "iam:user:update");
    boolean ok = rbacRepository.updateUserMembership(
        actor.tenantId(), userId, displayName, status, roleIds, expectedVersion);
    if (!ok) {
      throw new BusinessException(CommonErrors.OPTIMISTIC_LOCK_CONFLICT);
    }
  }

  public void disableUser(TenantContext actor, long userId, String reason, Integer expectedVersion)
      throws SQLException {
    requirePermission(actor, "iam:user:disable");
    if (reason == null || reason.isBlank() || reason.length() > 512) {
      throw new BusinessException(CommonErrors.TENANT_CONTEXT_REQUIRED);
    }
    boolean ok = rbacRepository.disableUserMembership(actor.tenantId(), userId, expectedVersion);
    if (!ok) {
      throw new BusinessException(CommonErrors.OPTIMISTIC_LOCK_CONFLICT);
    }
    appendAudit(actor, "IAM_USER", userId, "USER_DISABLED", null, "{\"status\":\"DISABLED\"}", reason.trim());
  }

  public List<TenantRbacRepository.RoleRecord> listRoles(TenantContext actor) throws SQLException {
    requirePermission(actor, "iam:role:read");
    return rbacRepository.listRoles(actor.tenantId());
  }

  public long createRole(TenantContext actor, String roleCode, String roleName, List<Long> permissionIds)
      throws SQLException {
    requirePermission(actor, "iam:role:create");
    if (roleCode == null || roleCode.isBlank() || roleName == null || roleName.isBlank()) {
      throw new BusinessException(CommonErrors.TENANT_CONTEXT_REQUIRED);
    }
    long roleId = rbacRepository.createRole(
        idGenerator.getAsLong(), actor.tenantId(), roleCode.trim(), roleName.trim(), permissionIds);
    appendAudit(actor, "IAM_ROLE", roleId, "ROLE_CREATED", null,
        "{\"roleCode\":\"" + safeJson(roleCode.trim()) + "\",\"permissionCount\":"
            + (permissionIds == null ? 0 : permissionIds.size()) + "}", null);
    return roleId;
  }

  public void updateRole(
      TenantContext actor, long roleId, String roleName, String status, List<Long> permissionIds)
      throws SQLException {
    updateRole(actor, roleId, roleName, status, permissionIds, null);
  }

  public void updateRole(
      TenantContext actor, long roleId, String roleName, String status, List<Long> permissionIds,
      Integer expectedVersion) throws SQLException {
    requirePermission(actor, "iam:role:update");
    boolean ok = rbacRepository.updateRole(
        actor.tenantId(), roleId, roleName, status, permissionIds, expectedVersion);
    if (!ok) {
      throw new BusinessException(expectedVersion != null
          ? CommonErrors.OPTIMISTIC_LOCK_CONFLICT
          : CommonErrors.TENANT_ACCESS_DENIED);
    }
    appendAudit(actor, "IAM_ROLE", roleId, "ROLE_UPDATED", null,
        "{\"roleName\":\"" + safeJson(roleName) + "\",\"status\":\"" + safeJson(status)
            + "\",\"permissionCount\":" + (permissionIds == null ? 0 : permissionIds.size()) + "}", null);
  }

  public List<PermissionNode> getPermissionTree(TenantContext actor) throws SQLException {
    requirePermission(actor, "iam:permission:read");
    List<TenantRbacRepository.PermissionRecord> all = rbacRepository.listAllPermissions();
    Map<String, List<PermissionNode>> byModule = new LinkedHashMap<>();
    for (TenantRbacRepository.PermissionRecord p : all) {
      byModule.computeIfAbsent(p.moduleCode(), k -> new ArrayList<>())
          .add(new PermissionNode(p.permissionId(), p.permissionCode(), p.permissionName(), "ACTION", List.of()));
    }
    List<PermissionNode> roots = new ArrayList<>();
    long moduleIdx = 1;
    for (Map.Entry<String, List<PermissionNode>> entry : byModule.entrySet()) {
      roots.add(new PermissionNode(
          -moduleIdx++, entry.getKey(), entry.getKey(), "MENU", List.copyOf(entry.getValue())));
    }
    return List.copyOf(roots);
  }

  public long addTenantMembership(
      TenantContext actor, long pathTenantId, long userId, Long organizationUnitId, List<Long> roleIds)
      throws SQLException {
    requirePermission(actor, "iam:user:create");
    if (actor.tenantId() != pathTenantId) {
      throw new BusinessException(CommonErrors.TENANT_ACCESS_DENIED);
    }
    long membershipId = rbacRepository.addTenantMembership(
        idGenerator.getAsLong(), pathTenantId, userId, organizationUnitId, roleIds);
    appendAudit(actor, "IAM_MEMBERSHIP", membershipId, "MEMBERSHIP_ADDED", null,
        "{\"userId\":" + userId + ",\"roleCount\":" + (roleIds == null ? 0 : roleIds.size()) + "}", null);
    return membershipId;
  }

  public void removeTenantMembership(
      TenantContext actor, long pathTenantId, long membershipId, String reason, Integer expectedVersion)
      throws SQLException {
    requirePermission(actor, "iam:user:disable");
    if (actor.tenantId() != pathTenantId) {
      throw new BusinessException(CommonErrors.TENANT_ACCESS_DENIED);
    }
    if (reason == null || reason.isBlank() || reason.length() > 512) {
      throw new BusinessException(CommonErrors.TENANT_CONTEXT_REQUIRED);
    }
    boolean ok = rbacRepository.removeTenantMembership(pathTenantId, membershipId, expectedVersion);
    if (!ok) {
      throw new BusinessException(CommonErrors.OPTIMISTIC_LOCK_CONFLICT);
    }
    appendAudit(actor, "IAM_MEMBERSHIP", membershipId, "MEMBERSHIP_REMOVED", null,
        "{\"status\":\"REMOVED\"}", reason.trim());
  }

  private void appendAudit(
      TenantContext actor, String businessType, long businessId, String action,
      String beforeJson, String afterJson, String reason) throws SQLException {
    if (auditDataSource != null && auditLogWriter != null) {
      auditLogWriter.append(auditDataSource, AuditLogEntry.simple(
          actor.tenantId(), actor.userId(), businessType, businessId, action,
          beforeJson, afterJson, reason, null, Instant.now()));
    }
  }

  private static String safeJson(String raw) {
    return raw == null ? "" : raw.replace("\\", "\\\\").replace("\"", "\\\"");
  }

  private void requirePermission(TenantContext actor, String permissionCode) throws SQLException {
    if (actor == null || actor.tenantId() <= 0 || actor.membershipId() <= 0) {
      throw new BusinessException(CommonErrors.TENANT_CONTEXT_REQUIRED);
    }
    List<String> perms = authRepository.findEffectivePermissions(actor.tenantId(), actor.membershipId());
    if (!perms.contains(permissionCode)) {
      throw new BusinessException(CommonErrors.TENANT_ACCESS_DENIED);
    }
  }
}
