package com.company.alop.framework.inbox;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import org.apache.ibatis.builder.xml.XMLMapperBuilder;
import org.apache.ibatis.datasource.unpooled.UnpooledDataSource;
import org.apache.ibatis.exceptions.PersistenceException;
import org.apache.ibatis.mapping.Environment;
import org.apache.ibatis.session.SqlSession;
import org.apache.ibatis.session.SqlSessionFactory;
import org.apache.ibatis.session.defaults.DefaultSqlSessionFactory;
import org.apache.ibatis.transaction.jdbc.JdbcTransactionFactory;

/**
 * Shared MyBatis-Plus session helper for the shared inbox table.
 * MyBatis swallows JDBC statement/result-set close failures while logging them; the wrapper here
 * captures them so the inbox guard can still surface cleanup failures to callers.
 */
final class InboxMapperSupport {

  @FunctionalInterface
  interface MapperWork<T> {
    T apply(InboxMapper mapper) throws SQLException;
  }

  private static final SqlSessionFactory FACTORY = buildFactory();

  private InboxMapperSupport() {
  }

  private static SqlSessionFactory buildFactory() {
    MybatisConfiguration configuration = new MybatisConfiguration();
    configuration.setMapUnderscoreToCamelCase(true);
    // DataSource only satisfies the Environment contract; sessions bind to caller connections.
    configuration.setEnvironment(new Environment(
        "alop-inbox", new JdbcTransactionFactory(), new UnpooledDataSource()));
    try (InputStream xml = InboxMapperSupport.class
        .getResourceAsStream("/mapper/InboxMapper.xml")) {
      if (xml == null) {
        throw new IllegalStateException("Missing mapper/InboxMapper.xml");
      }
      new XMLMapperBuilder(xml, configuration, "mapper/InboxMapper.xml",
          configuration.getSqlFragments()).parse();
    } catch (IOException ex) {
      throw new IllegalStateException("Failed to load mapper/InboxMapper.xml", ex);
    }
    return new DefaultSqlSessionFactory(configuration);
  }

  static <T> T onConnection(Connection connection, MapperWork<T> work) throws SQLException {
    Objects.requireNonNull(connection, "connection must not be null");
    List<SQLException> cleanupFailures = new ArrayList<>();
    Connection wrapped = wrapConnection(connection, cleanupFailures);
    SqlSession session = FACTORY.openSession(wrapped);
    T result;
    try {
      result = work.apply(session.getMapper(InboxMapper.class));
    } catch (RuntimeException failure) {
      Throwable cause = failure;
      while (cause instanceof PersistenceException && cause.getCause() != null
          && cause.getCause() != cause) {
        cause = cause.getCause();
      }
      for (SQLException cleanup : cleanupFailures) {
        if (cleanup != cause) {
          cause.addSuppressed(cleanup);
        }
      }
      if (cause instanceof SQLException sql) {
        throw sql;
      }
      throw cause instanceof RuntimeException runtime ? runtime : failure;
    }
    if (!cleanupFailures.isEmpty()) {
      throw combine(cleanupFailures);
    }
    return result;
  }

  private static SQLException combine(List<SQLException> cleanupFailures) {
    SQLException first = cleanupFailures.get(0);
    for (int i = 1; i < cleanupFailures.size(); i++) {
      SQLException next = cleanupFailures.get(i);
      if (next != first) {
        first.addSuppressed(next);
      }
    }
    return first;
  }

  private static Connection wrapConnection(Connection delegate, List<SQLException> cleanupFailures) {
    return (Connection) Proxy.newProxyInstance(
        InboxMapperSupport.class.getClassLoader(),
        new Class<?>[] {Connection.class},
        (proxy, method, args) -> {
          if ("prepareStatement".equals(method.getName()) && args != null && args.length > 0) {
            Object statement;
            try {
              statement = method.invoke(delegate, args);
            } catch (InvocationTargetException failure) {
              throw failure.getCause();
            }
            if (statement instanceof PreparedStatement ps) {
              return wrapStatement(ps, cleanupFailures);
            }
            return statement;
          }
          try {
            return method.invoke(delegate, args);
          } catch (InvocationTargetException failure) {
            throw failure.getCause();
          }
        });
  }

  private static PreparedStatement wrapStatement(
      PreparedStatement delegate, List<SQLException> cleanupFailures) {
    ResultSetHandle[] resultSetHandle = new ResultSetHandle[1];
    boolean[] closed = new boolean[1];
    return (PreparedStatement) Proxy.newProxyInstance(
        InboxMapperSupport.class.getClassLoader(),
        new Class<?>[] {PreparedStatement.class},
        (proxy, method, args) -> {
          String name = method.getName();
          try {
            if ("executeQuery".equals(name)) {
              Object rs = method.invoke(delegate, args);
              return rs == null ? null : wrapResultSet((ResultSet) rs, cleanupFailures, resultSetHandle);
            }
            if ("getResultSet".equals(name)) {
              Object rs = method.invoke(delegate, args);
              return rs == null ? null : wrapResultSet((ResultSet) rs, cleanupFailures, resultSetHandle);
            }
            if ("close".equals(name)) {
              if (closed[0]) {
                return null;
              }
              closed[0] = true;
              closeResultSetQuietly(resultSetHandle[0], cleanupFailures);
              try {
                method.invoke(delegate, args);
              } catch (InvocationTargetException failure) {
                handleCloseFailure(failure.getCause(), cleanupFailures);
              }
              return null;
            }
            return method.invoke(delegate, args);
          } catch (InvocationTargetException failure) {
            throw failure.getCause();
          }
        });
  }

  private static ResultSet wrapResultSet(
      ResultSet delegate, List<SQLException> cleanupFailures, ResultSetHandle[] resultSetHandle) {
    ResultSetHandle handle = new ResultSetHandle(delegate);
    resultSetHandle[0] = handle;
    return (ResultSet) Proxy.newProxyInstance(
        InboxMapperSupport.class.getClassLoader(),
        new Class<?>[] {ResultSet.class},
        (proxy, method, args) -> {
          if ("close".equals(method.getName())) {
            if (handle.closed) {
              return null;
            }
            handle.closed = true;
            try {
              method.invoke(delegate, args);
            } catch (InvocationTargetException failure) {
              handleCloseFailure(failure.getCause(), cleanupFailures);
            }
            return null;
          }
          try {
            return method.invoke(delegate, args);
          } catch (InvocationTargetException failure) {
            throw failure.getCause();
          }
        });
  }

  private static void closeResultSetQuietly(
      ResultSetHandle handle, List<SQLException> cleanupFailures) {
    if (handle == null || handle.closed) {
      return;
    }
    handle.closed = true;
    try {
      handle.delegate.close();
    } catch (SQLException | RuntimeException failure) {
      handleCloseFailure(failure, cleanupFailures);
    }
  }

  private static void handleCloseFailure(
      Throwable failure, List<SQLException> cleanupFailures) {
    if (failure instanceof SQLException sql) {
      cleanupFailures.add(sql);
      return;
    }
    if (failure instanceof RuntimeException runtime) {
      throw runtime;
    }
    if (failure instanceof Error error) {
      throw error;
    }
    throw new IllegalStateException(failure);
  }

  private static final class ResultSetHandle {
    private final ResultSet delegate;
    private boolean closed;

    private ResultSetHandle(ResultSet delegate) {
      this.delegate = delegate;
    }
  }
}
