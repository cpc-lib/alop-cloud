package cc.ivera.alop.iam.infrastructure.persistence.repository;

import cc.ivera.alop.iam.application.service.TenantRbacRepository;
import cc.ivera.alop.iam.infrastructure.persistence.entity.PermissionRowEntity;
import cc.ivera.alop.iam.infrastructure.persistence.entity.RoleRowEntity;
import cc.ivera.alop.iam.infrastructure.persistence.entity.TenantUserViewRowEntity;
import cc.ivera.alop.iam.infrastructure.persistence.mapper.IamMapper;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import javax.sql.DataSource;
import org.apache.ibatis.session.SqlSession;
import org.apache.ibatis.session.SqlSessionFactory;

/**
 * Lock-free, tenant-scoped MyBatis-Plus + XML repository for IAM RBAC (users, roles, permissions,
 * memberships). Never uses SELECT ... FOR UPDATE; membership status transitions use optimistic CAS
 * when version is supplied.
 */
public class JdbcTenantRbacRepository implements TenantRbacRepository {

  private final SqlSessionFactory sqlSessionFactory;

  public JdbcTenantRbacRepository(DataSource dataSource) {
    this(IamMapperSupport.factoryFrom(dataSource));
  }

  public JdbcTenantRbacRepository(SqlSessionFactory sqlSessionFactory) {
    this.sqlSessionFactory =
        Objects.requireNonNull(sqlSessionFactory, "sqlSessionFactory must not be null");
  }

  @Override
  public List<TenantUserView> listUsers(long tenantId, String keyword, String status, int offset, int limit)
      throws SQLException {
    String normalizedStatus = status != null && !status.isBlank() ? status.trim() : null;
    String keywordPattern =
        keyword != null && !keyword.isBlank() ? "%" + keyword.trim() + "%" : null;
    List<TenantUserViewRowEntity> rows = IamMapperSupport.inAutoCommitSession(sqlSessionFactory,
        mapper -> mapper.listTenantUsers(tenantId, normalizedStatus, keywordPattern, limit, offset));
    List<TenantUserView> list = new ArrayList<>(rows.size());
    for (TenantUserViewRowEntity row : rows) {
      list.add(mapUserView(row));
    }
    return List.copyOf(list);
  }

  @Override
  public Optional<TenantUserView> findUserInTenant(long tenantId, long userId) throws SQLException {
    TenantUserViewRowEntity row = IamMapperSupport.inAutoCommitSession(
        sqlSessionFactory, mapper -> mapper.findTenantUser(tenantId, userId));
    return row == null ? Optional.empty() : Optional.of(mapUserView(row));
  }

  @Override
  public long createUserWithMembership(
      long userId, long membershipId, long tenantId, String username,
      String passwordHash, String displayName, Long primaryOrgId, List<Long> roleIds) throws SQLException {
    IamMapperSupport.inTransaction(sqlSessionFactory, (session, mapper) -> {
      mapper.insertPlatformUser(userId, username, passwordHash);
      mapper.insertMembershipWithDisplayName(
          membershipId, tenantId, userId, displayName, primaryOrgId);
      replaceUserRoles(mapper, tenantId, membershipId, roleIds);
      return userId;
    });
    return userId;
  }

  @Override
  public boolean updateUserMembership(
      long tenantId, long userId, String displayName, String status,
      List<Long> roleIds, Integer expectedVersion) throws SQLException {
    return IamMapperSupport.inTransaction(sqlSessionFactory, (session, mapper) -> {
      Long membershipId = mapper.findMembershipId(tenantId, userId);
      if (membershipId == null) {
        session.rollback();
        return false;
      }
      int updated = mapper.updateMembership(
          membershipId, tenantId, displayName, status, expectedVersion);
      if (updated != 1) {
        session.rollback();
        return false;
      }
      if (roleIds != null) {
        replaceUserRoles(mapper, tenantId, membershipId, roleIds);
      }
      return true;
    });
  }

  @Override
  public boolean disableUserMembership(long tenantId, long userId, Integer expectedVersion) throws SQLException {
    int updated = IamMapperSupport.inAutoCommitSession(
        sqlSessionFactory, mapper -> mapper.disableMembershipByUser(tenantId, userId, expectedVersion));
    return updated == 1;
  }

  @Override
  public List<RoleRecord> listRoles(long tenantId) throws SQLException {
    List<RoleRowEntity> rows = IamMapperSupport.inAutoCommitSession(
        sqlSessionFactory, mapper -> mapper.listRoles(tenantId));
    List<RoleRecord> list = new ArrayList<>(rows.size());
    for (RoleRowEntity row : rows) {
      list.add(new RoleRecord(
          row.getId(),
          row.getTenantId(),
          row.getRoleCode(),
          row.getRoleName(),
          row.getStatus(),
          row.getRiskLevel() == null ? 0 : row.getRiskLevel()));
    }
    return List.copyOf(list);
  }

  @Override
  public long createRole(long roleId, long tenantId, String roleCode, String roleName, List<Long> permissionIds)
      throws SQLException {
    IamMapperSupport.inTransaction(sqlSessionFactory, (session, mapper) -> {
      mapper.insertRole(roleId, tenantId, roleCode, roleName);
      replaceRolePermissions(mapper, roleId, permissionIds);
      return roleId;
    });
    return roleId;
  }

  @Override
  public boolean updateRole(long tenantId, long roleId, String roleName, String status, List<Long> permissionIds)
      throws SQLException {
    return updateRole(tenantId, roleId, roleName, status, permissionIds, null);
  }

  @Override
  public boolean updateRole(
      long tenantId, long roleId, String roleName, String status, List<Long> permissionIds,
      Integer expectedVersion) throws SQLException {
    return IamMapperSupport.inTransaction(sqlSessionFactory, (session, mapper) -> {
      int updated = expectedVersion != null
          ? mapper.updateRoleCas(roleId, tenantId, roleName, status, expectedVersion)
          : mapper.updateRole(roleId, tenantId, roleName, status);
      if (updated != 1) {
        session.rollback();
        return false;
      }
      if (permissionIds != null) {
        replaceRolePermissions(mapper, roleId, permissionIds);
      }
      return true;
    });
  }

  @Override
  public List<PermissionRecord> listAllPermissions() throws SQLException {
    List<PermissionRowEntity> rows = IamMapperSupport.inAutoCommitSession(
        sqlSessionFactory, mapper -> mapper.listAllPermissions());
    List<PermissionRecord> list = new ArrayList<>(rows.size());
    for (PermissionRowEntity row : rows) {
      list.add(new PermissionRecord(
          row.getId(),
          row.getPermissionCode(),
          row.getPermissionName(),
          row.getModuleCode()));
    }
    return List.copyOf(list);
  }

  @Override
  public long addTenantMembership(long membershipId, long tenantId, long userId, Long primaryOrgId, List<Long> roleIds)
      throws SQLException {
    IamMapperSupport.inTransaction(sqlSessionFactory, (session, mapper) -> {
      mapper.insertMembershipWithoutDisplayName(membershipId, tenantId, userId, primaryOrgId);
      replaceUserRoles(mapper, tenantId, membershipId, roleIds);
      return membershipId;
    });
    return membershipId;
  }

  @Override
  public boolean removeTenantMembership(long tenantId, long membershipId, Integer expectedVersion) throws SQLException {
    int updated = IamMapperSupport.inAutoCommitSession(sqlSessionFactory,
        mapper -> mapper.disableMembershipById(tenantId, membershipId, expectedVersion));
    return updated == 1;
  }

  private static void replaceUserRoles(IamMapper mapper, long tenantId, long membershipId, List<Long> roleIds) {
    mapper.deleteUserRoles(tenantId, membershipId);
    if (roleIds == null || roleIds.isEmpty()) {
      return;
    }
    List<Long> sortedUniqueRoles = roleIds.stream()
        .filter(roleId -> roleId != null && roleId > 0)
        .distinct()
        .sorted()
        .toList();
    for (Long roleId : sortedUniqueRoles) {
      mapper.insertUserRole(tenantId, membershipId, roleId);
    }
  }

  private static void replaceRolePermissions(IamMapper mapper, long roleId, List<Long> permissionIds) {
    mapper.deleteRolePermissions(roleId);
    if (permissionIds == null || permissionIds.isEmpty()) {
      return;
    }
    List<Long> sortedUniquePerms = permissionIds.stream()
        .filter(permId -> permId != null && permId > 0)
        .distinct()
        .sorted()
        .toList();
    for (Long permId : sortedUniquePerms) {
      mapper.insertRolePermission(roleId, permId);
    }
  }

  private static TenantUserView mapUserView(TenantUserViewRowEntity row) {
    return new TenantUserView(
        row.getUserId(),
        row.getMembershipId(),
        row.getUsername(),
        row.getDisplayName(),
        row.getStatus(),
        row.getPrimaryOrgId(),
        row.getVersion() == null ? 0 : row.getVersion());
  }
}
