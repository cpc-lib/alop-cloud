package com.company.alop.tenant.infrastructure.persistence.repository;

import com.company.alop.framework.mybatis.MybatisSqlSessionFactoryHelper;
import com.company.alop.tenant.infrastructure.persistence.mapper.TenantMapper;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;
import javax.sql.DataSource;
import org.apache.ibatis.session.SqlSession;
import org.apache.ibatis.session.SqlSessionFactory;

/** Shared MyBatis-Plus session helpers for Tenant repositories. */
final class TenantMapperSupport {

  @FunctionalInterface
  interface MapperWork<T> {
    T apply(TenantMapper mapper) throws SQLException;
  }

  private TenantMapperSupport() {
  }

  static SqlSessionFactory factoryFrom(DataSource dataSource) {
    return MybatisSqlSessionFactoryHelper.build(
        Objects.requireNonNull(dataSource, "dataSource must not be null"),
        List.of(TenantMapper.class),
        List.of("mapper/TenantMapper.xml"));
  }

  /**
   * Executes mapper work on a caller-owned transaction connection. The session is intentionally
   * not closed because closing it would close the caller-owned connection.
   */
  static <T> T onConnection(Connection connection, SqlSessionFactory factory, MapperWork<T> work)
      throws SQLException {
    if (connection == null) {
      throw new NullPointerException("connection");
    }
    SqlSession session = factory.openSession(connection);
    try {
      return work.apply(session.getMapper(TenantMapper.class));
    } catch (RuntimeException failure) {
      SQLException sqlFailure = findSqlException(failure);
      if (sqlFailure != null) {
        throw sqlFailure;
      }
      throw failure;
    }
  }

  /** Executes mapper work in an auto-commit session that owns and closes its connection. */
  static <T> T inAutoCommitSession(SqlSessionFactory factory, MapperWork<T> work) throws SQLException {
    try (SqlSession session = factory.openSession(true)) {
      return work.apply(session.getMapper(TenantMapper.class));
    } catch (RuntimeException failure) {
      SQLException sqlFailure = findSqlException(failure);
      if (sqlFailure != null) {
        throw sqlFailure;
      }
      throw failure;
    }
  }

  static SQLException findSqlException(Throwable error) {
    for (Throwable current = error; current != null; current = current.getCause()) {
      if (current instanceof SQLException sql) {
        return sql;
      }
      if (current.getCause() == current) {
        break;
      }
    }
    return null;
  }

  static Object col(Map<String, Object> row, String key) {
    if (row.containsKey(key)) {
      return row.get(key);
    }
    Object upper = row.get(key.toUpperCase(java.util.Locale.ROOT));
    if (upper != null || row.containsKey(key.toUpperCase(java.util.Locale.ROOT))) {
      return upper;
    }
    return row.get(key.toLowerCase(java.util.Locale.ROOT));
  }
}
