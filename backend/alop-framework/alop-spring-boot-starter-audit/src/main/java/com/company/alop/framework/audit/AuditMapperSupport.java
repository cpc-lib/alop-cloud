package com.company.alop.framework.audit;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import java.io.IOException;
import java.io.InputStream;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.Objects;
import org.apache.ibatis.builder.xml.XMLMapperBuilder;
import org.apache.ibatis.datasource.unpooled.UnpooledDataSource;
import org.apache.ibatis.exceptions.PersistenceException;
import org.apache.ibatis.mapping.Environment;
import org.apache.ibatis.session.SqlSession;
import org.apache.ibatis.session.SqlSessionFactory;
import org.apache.ibatis.session.defaults.DefaultSqlSessionFactory;
import org.apache.ibatis.transaction.jdbc.JdbcTransactionFactory;

/** Shared MyBatis-Plus session helper for the shared audit table. */
final class AuditMapperSupport {

  @FunctionalInterface
  interface MapperWork<T> {
    T apply(AuditMapper mapper) throws SQLException;
  }

  private static final SqlSessionFactory FACTORY = buildFactory();

  private AuditMapperSupport() {
  }

  private static SqlSessionFactory buildFactory() {
    MybatisConfiguration configuration = new MybatisConfiguration();
    configuration.setMapUnderscoreToCamelCase(true);
    // DataSource is only required to satisfy the Environment contract; sessions always bind to
    // the caller-provided Connection so this placeholder is never opened.
    configuration.setEnvironment(new Environment(
        "alop-audit", new JdbcTransactionFactory(), new UnpooledDataSource()));
    try (InputStream xml = AuditMapperSupport.class
        .getResourceAsStream("/mapper/AuditMapper.xml")) {
      if (xml == null) {
        throw new IllegalStateException("Missing mapper/AuditMapper.xml");
      }
      new XMLMapperBuilder(xml, configuration, "mapper/AuditMapper.xml",
          configuration.getSqlFragments()).parse();
    } catch (IOException ex) {
      throw new IllegalStateException("Failed to load mapper/AuditMapper.xml", ex);
    }
    return new DefaultSqlSessionFactory(configuration);
  }

  static <T> T onConnection(Connection connection, MapperWork<T> work) throws SQLException {
    Objects.requireNonNull(connection, "connection must not be null");
    SqlSession session = FACTORY.openSession(connection);
    try {
      return work.apply(session.getMapper(AuditMapper.class));
    } catch (RuntimeException failure) {
      Throwable cause = failure;
      while (cause instanceof PersistenceException && cause.getCause() != null
          && cause.getCause() != cause) {
        cause = cause.getCause();
      }
      if (cause instanceof SQLException sql) {
        throw sql;
      }
      throw cause instanceof RuntimeException runtime ? runtime : failure;
    }
  }
}
