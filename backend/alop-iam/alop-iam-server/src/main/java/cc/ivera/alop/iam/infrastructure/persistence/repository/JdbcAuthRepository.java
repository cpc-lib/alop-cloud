package cc.ivera.alop.iam.infrastructure.persistence.repository;

import cc.ivera.alop.iam.application.service.AuthRepository;
import cc.ivera.alop.iam.infrastructure.persistence.entity.PlatformUserRowEntity;
import cc.ivera.alop.iam.infrastructure.persistence.entity.RoleRowEntity;
import cc.ivera.alop.iam.infrastructure.persistence.entity.TenantUserMembershipRowEntity;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import javax.sql.DataSource;
import org.apache.ibatis.session.SqlSessionFactory;

/**
 * Lock-free MyBatis-Plus + XML repository for IAM authentication, memberships, roles, and
 * effective permissions.
 */
public class JdbcAuthRepository implements AuthRepository {

  private final SqlSessionFactory sqlSessionFactory;

  public JdbcAuthRepository(DataSource dataSource) {
    this(IamMapperSupport.factoryFrom(dataSource));
  }

  public JdbcAuthRepository(SqlSessionFactory sqlSessionFactory) {
    this.sqlSessionFactory =
        Objects.requireNonNull(sqlSessionFactory, "sqlSessionFactory must not be null");
  }

  @Override
  public Optional<UserRecord> findUserByUsername(String username) throws SQLException {
    PlatformUserRowEntity row = IamMapperSupport.inAutoCommitSession(
        sqlSessionFactory, mapper -> mapper.findPlatformUserByUsername(username));
    return row == null ? Optional.empty() : Optional.of(mapUser(row));
  }

  @Override
  public Optional<UserRecord> findUserById(long userId) throws SQLException {
    PlatformUserRowEntity row = IamMapperSupport.inAutoCommitSession(
        sqlSessionFactory, mapper -> mapper.findPlatformUserById(userId));
    return row == null ? Optional.empty() : Optional.of(mapUser(row));
  }

  @Override
  public List<MembershipRecord> findActiveMembershipsByUserId(long userId) throws SQLException {
    List<TenantUserMembershipRowEntity> rows = IamMapperSupport.inAutoCommitSession(
        sqlSessionFactory, mapper -> mapper.findActiveMembershipsByUserId(userId));
    List<MembershipRecord> list = new ArrayList<>(rows.size());
    for (TenantUserMembershipRowEntity row : rows) {
      list.add(new MembershipRecord(
          row.getId(),
          row.getTenantId(),
          row.getUserId(),
          row.getDisplayName(),
          row.getStatus(),
          row.getPrimaryOrgId()));
    }
    return List.copyOf(list);
  }

  @Override
  public List<RoleSummary> findActiveRolesByMembership(long tenantId, long membershipId)
      throws SQLException {
    List<RoleRowEntity> rows = IamMapperSupport.inAutoCommitSession(
        sqlSessionFactory, mapper -> mapper.findActiveRolesByMembership(tenantId, membershipId));
    List<RoleSummary> list = new ArrayList<>(rows.size());
    for (RoleRowEntity row : rows) {
      list.add(new RoleSummary(
          row.getId(),
          row.getRoleCode(),
          row.getRoleName(),
          row.getStatus()));
    }
    return List.copyOf(list);
  }

  @Override
  public List<String> findEffectivePermissions(long tenantId, long membershipId)
      throws SQLException {
    List<String> list = IamMapperSupport.inAutoCommitSession(
        sqlSessionFactory, mapper -> mapper.findEffectivePermissions(tenantId, membershipId));
    return List.copyOf(list);
  }

  private static UserRecord mapUser(PlatformUserRowEntity row) {
    return new UserRecord(
        row.getId(),
        row.getUsername(),
        row.getPasswordHash(),
        row.getStatus());
  }
}
