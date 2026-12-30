package cc.ivera.alop.iam.application.service;

import java.sql.SQLException;
import java.util.List;
import java.util.Optional;

public interface TenantRbacRepository {

  record TenantUserView(
      long userId,
      long membershipId,
      String username,
      String displayName,
      String status,
      Long primaryOrgId,
      int version
  ) {
  }

  record RoleRecord(long roleId, long tenantId, String roleCode, String roleName, String status, int riskLevel) {
  }

  record PermissionRecord(long permissionId, String permissionCode, String permissionName, String moduleCode) {
  }

  List<TenantUserView> listUsers(long tenantId, String keyword, String status, int offset, int limit) throws SQLException;

  Optional<TenantUserView> findUserInTenant(long tenantId, long userId) throws SQLException;

  long createUserWithMembership(
      long userId,
      long membershipId,
      long tenantId,
      String username,
      String passwordHash,
      String displayName,
      Long primaryOrgId,
      List<Long> roleIds) throws SQLException;

  boolean updateUserMembership(
      long tenantId,
      long userId,
      String displayName,
      String status,
      List<Long> roleIds,
      Integer expectedVersion) throws SQLException;

  boolean disableUserMembership(long tenantId, long userId, Integer expectedVersion) throws SQLException;

  List<RoleRecord> listRoles(long tenantId) throws SQLException;

  long createRole(long roleId, long tenantId, String roleCode, String roleName, List<Long> permissionIds)
      throws SQLException;

  boolean updateRole(long tenantId, long roleId, String roleName, String status, List<Long> permissionIds)
      throws SQLException;

  default boolean updateRole(
      long tenantId, long roleId, String roleName, String status, List<Long> permissionIds,
      Integer expectedVersion) throws SQLException {
    return updateRole(tenantId, roleId, roleName, status, permissionIds);
  }

  List<PermissionRecord> listAllPermissions() throws SQLException;

  long addTenantMembership(long membershipId, long tenantId, long userId, Long primaryOrgId, List<Long> roleIds)
      throws SQLException;

  boolean removeTenantMembership(long tenantId, long membershipId, Integer expectedVersion) throws SQLException;
}
