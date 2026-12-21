package com.company.alop.iam.infrastructure.persistence.repository;

import java.sql.SQLException;
import java.util.Objects;
import javax.sql.DataSource;
import org.apache.ibatis.session.SqlSessionFactory;

/** MyBatis-Plus + XML writer for the authenticated user's effective tenant display name. */
public final class JdbcMembershipProfileRepository {

  private final SqlSessionFactory sqlSessionFactory;

  public JdbcMembershipProfileRepository(DataSource dataSource) {
    this(IamMapperSupport.factoryFrom(dataSource));
  }

  public JdbcMembershipProfileRepository(SqlSessionFactory sqlSessionFactory) {
    this.sqlSessionFactory =
        Objects.requireNonNull(sqlSessionFactory, "sqlSessionFactory must not be null");
  }

  public int updateDisplayName(long tenantId, long userId, String displayName) throws SQLException {
    return IamMapperSupport.inAutoCommitSession(
        sqlSessionFactory, mapper -> mapper.updateMembershipDisplayName(tenantId, userId, displayName));
  }
}
