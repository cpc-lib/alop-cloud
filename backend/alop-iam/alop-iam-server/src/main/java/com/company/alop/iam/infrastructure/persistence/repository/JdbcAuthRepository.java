package com.company.alop.iam.infrastructure.persistence.repository;

import com.company.alop.iam.application.service.AuthRepository;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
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
    Map<String, Object> row = IamMapperSupport.inAutoCommitSession(
        sqlSessionFactory, mapper -> mapper.findPlatformUserByUsername(username));
    return row == null ? Optional.empty() : Optional.of(mapUser(row));
  }

  @Override
  public Optional<UserRecord> findUserById(long userId) throws SQLException {
    Map<String, Object> row = IamMapperSupport.inAutoCommitSession(
        sqlSessionFactory, mapper -> mapper.findPlatformUserById(userId));
    return row == null ? Optional.empty() : Optional.of(mapUser(row));
  }

  @Override
  public List<MembershipRecord> findActiveMembershipsByUserId(long userId) throws SQLException {
    List<Map<String, Object>> rows = IamMapperSupport.inAutoCommitSession(
        sqlSessionFactory, mapper -> mapper.findActiveMembershipsByUserId(userId));
    List<MembershipRecord> list = new ArrayList<>(rows.size());
    for (Map<String, Object> row : rows) {
      list.add(new MembershipRecord(
          ((Number) IamMapperSupport.col(row, "id")).longValue(),
          ((Number) IamMapperSupport.col(row, "tenant_id")).longValue(),
          ((Number) IamMapperSupport.col(row, "user_id")).longValue(),
          (String) IamMapperSupport.col(row, "display_name"),
          (String) IamMapperSupport.col(row, "status")));
    }
    return List.copyOf(list);
  }

  @Override
  public List<RoleSummary> findActiveRolesByMembership(long tenantId, long membershipId)
      throws SQLException {
    List<Map<String, Object>> rows = IamMapperSupport.inAutoCommitSession(
        sqlSessionFactory, mapper -> mapper.findActiveRolesByMembership(tenantId, membershipId));
    List<RoleSummary> list = new ArrayList<>(rows.size());
    for (Map<String, Object> row : rows) {
      list.add(new RoleSummary(
          ((Number) IamMapperSupport.col(row, "id")).longValue(),
          (String) IamMapperSupport.col(row, "role_code"),
          (String) IamMapperSupport.col(row, "role_name"),
          (String) IamMapperSupport.col(row, "status")));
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

  private static UserRecord mapUser(Map<String, Object> row) {
    return new UserRecord(
        ((Number) IamMapperSupport.col(row, "id")).longValue(),
        (String) IamMapperSupport.col(row, "username"),
        (String) IamMapperSupport.col(row, "password_hash"),
        (String) IamMapperSupport.col(row, "status"));
  }
}
