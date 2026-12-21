package com.company.alop.iam.infrastructure.persistence.repository;

import com.company.alop.framework.mybatis.MybatisSqlSessionFactoryHelper;
import com.company.alop.iam.infrastructure.persistence.mapper.IamMapper;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import javax.sql.DataSource;
import org.apache.ibatis.session.SqlSession;
import org.apache.ibatis.session.SqlSessionFactory;

/** Shared MyBatis-Plus session helpers for IAM repositories. */
final class IamMapperSupport {

  @FunctionalInterface
  interface MapperWork<T> {
    T apply(IamMapper mapper) throws SQLException;
  }

  @FunctionalInterface
  interface TxWork<T> {
    T apply(SqlSession session, IamMapper mapper) throws SQLException;
  }

  private IamMapperSupport() {
  }

  static SqlSessionFactory factoryFrom(DataSource dataSource) {
    return MybatisSqlSessionFactoryHelper.build(
        Objects.requireNonNull(dataSource, "dataSource must not be null"),
        List.of(IamMapper.class),
        List.of("mapper/IamMapper.xml"));
  }

  /** Executes mapper work in an auto-commit session that owns and closes its connection. */
  static <T> T inAutoCommitSession(SqlSessionFactory factory, MapperWork<T> work) throws SQLException {
    try (SqlSession session = factory.openSession(true)) {
      return work.apply(session.getMapper(IamMapper.class));
    } catch (RuntimeException failure) {
      SQLException sqlFailure = findSqlException(failure);
      if (sqlFailure != null) {
        throw sqlFailure;
      }
      throw failure;
    }
  }

  /** Executes mapper work inside a local transaction committed only when work returns normally. */
  static <T> T inTransaction(SqlSessionFactory factory, TxWork<T> work) throws SQLException {
    SqlSession session = factory.openSession(false);
    try {
      T result = work.apply(session, session.getMapper(IamMapper.class));
      session.commit();
      return result;
    } catch (SQLException failure) {
      rollbackQuietly(session, failure);
      throw failure;
    } catch (RuntimeException | Error failure) {
      rollbackQuietly(session, failure);
      SQLException sqlFailure = findSqlException(failure);
      if (sqlFailure != null) {
        throw sqlFailure;
      }
      throw failure;
    } finally {
      try {
        session.close();
      } catch (RuntimeException ignored) {
        // The transaction connection is released by close(); ignore secondary cleanup failures.
      }
    }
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
      return work.apply(session.getMapper(IamMapper.class));
    } catch (RuntimeException failure) {
      SQLException sqlFailure = findSqlException(failure);
      if (sqlFailure != null) {
        throw sqlFailure;
      }
      throw failure;
    }
  }

  private static void rollbackQuietly(SqlSession session, Throwable primary) {
    try {
      session.rollback();
    } catch (RuntimeException rollbackFailure) {
      primary.addSuppressed(rollbackFailure);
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
    String upper = key.toUpperCase(Locale.ROOT);
    if (row.containsKey(upper)) {
      return row.get(upper);
    }
    return row.get(key.toLowerCase(Locale.ROOT));
  }
}
