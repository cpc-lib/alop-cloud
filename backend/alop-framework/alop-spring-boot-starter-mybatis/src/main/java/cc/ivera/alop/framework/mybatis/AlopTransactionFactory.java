package cc.ivera.alop.framework.mybatis;

import java.sql.Connection;
import java.sql.SQLException;
import javax.sql.DataSource;
import org.apache.ibatis.session.TransactionIsolationLevel;
import org.apache.ibatis.transaction.Transaction;
import org.apache.ibatis.transaction.jdbc.JdbcTransaction;
import org.mybatis.spring.transaction.SpringManagedTransactionFactory;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * Spring-aware MyBatis {@link org.apache.ibatis.transaction.TransactionFactory} that fixes a critical
 * {@link SpringManagedTransactionFactory} pitfall:
 *
 * <p>Standard {@code SpringManagedTransactionFactory.newTransaction(ds, level, autoCommit)} ignores the
 * {@code autoCommit} flag completely, leaving {@code sqlSessionFactory.openSession(false)} in
 * {@code autoCommit=true} mode (with no-op {@code commit}/{@code rollback}) whenever no Spring
 * {@code @Transactional} is active. Under high concurrency this breaks optimistic-CAS multi-statement
 * invariants (such as {@code resource_schedule_guard} + {@code resource_occupancy} in
 * {@code alop-reservation}).
 *
 * <p>When a Spring transaction IS active (or {@code autoCommit=true}), this factory delegates unchanged
 * to {@link SpringManagedTransactionFactory}. When the caller explicitly requests
 * {@code openSession(false)} outside a Spring transaction, it returns a real {@link JdbcTransaction}
 * with {@code autoCommit=false} so {@code commit()}, {@code rollback()}, and InnoDB row-lock lifetimes
 * strictly honor the caller's explicit local transaction boundary (and safely roll back any uncommitted
 * statements before resetting {@code autoCommit=true} on close).
 */
public class AlopTransactionFactory extends SpringManagedTransactionFactory {

  @Override
  public Transaction newTransaction(DataSource dataSource, TransactionIsolationLevel level, boolean autoCommit) {
    if (!autoCommit && !TransactionSynchronizationManager.isActualTransactionActive()) {
      return new LocalJdbcTransaction(dataSource, level);
    }
    return super.newTransaction(dataSource, level, autoCommit);
  }

  @Override
  public Transaction newTransaction(Connection conn) {
    return new JdbcTransaction(conn);
  }

  private static final class LocalJdbcTransaction extends JdbcTransaction {
    private boolean ended;

    LocalJdbcTransaction(DataSource dataSource, TransactionIsolationLevel level) {
      super(dataSource, level, false);
    }

    @Override
    public void commit() throws SQLException {
      super.commit();
      ended = true;
    }

    @Override
    public void rollback() throws SQLException {
      super.rollback();
      ended = true;
    }

    @Override
    public void close() throws SQLException {
      if (connection != null && !ended) {
        try {
          if (!connection.getAutoCommit()) {
            connection.rollback();
          }
        } catch (SQLException ignored) {
          // Best-effort rollback so resetAutoCommit() in super.close() never implicitly commits uncommitted work.
        }
      }
      super.close();
    }
  }
}
