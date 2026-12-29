package cc.ivera.alop.framework.saga;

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

/** Shared MyBatis-Plus session helper binding the saga mapper to a caller-owned connection. */
final class SagaMapperSupport {

  @FunctionalInterface
  interface MapperWork<T> {
    T apply(SagaMapper mapper) throws SQLException;
  }

  private static final SqlSessionFactory FACTORY = buildFactory();

  private SagaMapperSupport() {
  }

  private static SqlSessionFactory buildFactory() {
    MybatisConfiguration configuration = new MybatisConfiguration();
    configuration.setMapUnderscoreToCamelCase(true);
    // DataSource only satisfies the Environment contract; sessions bind to caller connections.
    configuration.setEnvironment(new Environment(
        "alop-saga", new JdbcTransactionFactory(), new UnpooledDataSource()));
    try (InputStream xml = SagaMapperSupport.class
        .getResourceAsStream("/mapper/SagaMapper.xml")) {
      if (xml == null) {
        throw new IllegalStateException("Missing mapper/SagaMapper.xml");
      }
      new XMLMapperBuilder(xml, configuration, "mapper/SagaMapper.xml",
          configuration.getSqlFragments()).parse();
    } catch (IOException ex) {
      throw new IllegalStateException("Failed to load mapper/SagaMapper.xml", ex);
    }
    return new DefaultSqlSessionFactory(configuration);
  }

  static <T> T onConnection(Connection connection, MapperWork<T> work) throws SQLException {
    Objects.requireNonNull(connection, "connection must not be null");
    SqlSession session = FACTORY.openSession(connection);
    try {
      return work.apply(session.getMapper(SagaMapper.class));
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
