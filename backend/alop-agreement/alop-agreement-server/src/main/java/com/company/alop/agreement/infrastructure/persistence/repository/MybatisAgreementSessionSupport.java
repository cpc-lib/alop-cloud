package com.company.alop.agreement.infrastructure.persistence.repository;

import com.company.alop.agreement.infrastructure.persistence.mapper.AgreementDomainMapper;
import com.company.alop.framework.mybatis.MybatisSqlSessionFactoryHelper;
import java.util.List;
import java.util.Objects;
import java.util.function.Function;
import java.util.function.Supplier;
import javax.sql.DataSource;
import org.apache.ibatis.session.SqlSession;
import org.apache.ibatis.session.SqlSessionFactory;

/** Shares a transaction-bound SqlSession across agreement repositories and outbox publisher. */
public class MybatisAgreementSessionSupport {

  private final SqlSessionFactory sqlSessionFactory;
  private final ThreadLocal<SqlSession> txSession = new ThreadLocal<>();

  public MybatisAgreementSessionSupport(DataSource dataSource) {
    this(MybatisSqlSessionFactoryHelper.build(
        Objects.requireNonNull(dataSource, "dataSource must not be null"),
        List.of(AgreementDomainMapper.class),
        List.of("mapper/AgreementDomainMapper.xml")));
  }

  public MybatisAgreementSessionSupport(SqlSessionFactory sqlSessionFactory) {
    this.sqlSessionFactory = Objects.requireNonNull(sqlSessionFactory, "sqlSessionFactory must not be null");
  }

  public <T> T execute(Function<AgreementDomainMapper, T> work) {
    SqlSession current = txSession.get();
    if (current != null) {
      return work.apply(current.getMapper(AgreementDomainMapper.class));
    }
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      return work.apply(session.getMapper(AgreementDomainMapper.class));
    }
  }

  public <T> T inTransaction(Supplier<T> work) {
    if (txSession.get() != null) {
      return work.get();
    }
    SqlSession session = sqlSessionFactory.openSession(false);
    txSession.set(session);
    boolean committed = false;
    try {
      T result = work.get();
      session.commit();
      committed = true;
      return result;
    } catch (RuntimeException | Error ex) {
      if (!committed) {
        try {
          session.rollback();
        } catch (RuntimeException rb) {
          ex.addSuppressed(rb);
        }
      }
      throw ex;
    } finally {
      txSession.remove();
      session.close();
    }
  }

  /** Returns the active transaction connection, or null outside a managed transaction. */
  public java.sql.Connection currentConnection() {
    SqlSession current = txSession.get();
    return current == null ? null : current.getConnection();
  }

  public SqlSessionFactory sqlSessionFactory() {
    return sqlSessionFactory;
  }
}
