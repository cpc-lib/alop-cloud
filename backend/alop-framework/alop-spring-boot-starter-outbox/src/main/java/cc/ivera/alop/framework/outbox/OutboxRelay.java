package cc.ivera.alop.framework.outbox;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.List;
import java.util.Objects;
import java.util.function.Consumer;
import java.util.function.LongSupplier;
import javax.sql.DataSource;

/**
 * Lock-free, Claim-Token-leased Outbox relay runner using {@link JdbcOutboxStore}.
 * Claims a batch in a short committed transaction before invoking the external {@link OutboxPublisher},
 * then transitions each claim to PUBLISHED, RETRY, or DEAD (+ {@code integration_task}) in a separate short transaction.
 */
public final class OutboxRelay {

  @FunctionalInterface
  public interface OutboxPublisher {
    void publish(JdbcOutboxStore.Claim claim) throws Exception;
  }

  public record RelayReport(int claimed, int published, int retried, int dead) {}

  private final DataSource dataSource;
  private final JdbcOutboxStore outboxStore;
  private final OutboxPublisher publisher;
  private final LongSupplier taskIdGenerator;
  private final String workerLabel;
  private final int batchSize;
  private final int leaseSeconds;
  private final int maxRetries;
  private final int retryDelaySeconds;
  private final Consumer<RelayReport> reportListener;

  public OutboxRelay(
      DataSource dataSource,
      JdbcOutboxStore outboxStore,
      OutboxPublisher publisher,
      LongSupplier taskIdGenerator,
      String workerLabel,
      int batchSize,
      int leaseSeconds,
      int maxRetries,
      int retryDelaySeconds) {
    this(dataSource, outboxStore, publisher, taskIdGenerator, workerLabel,
        batchSize, leaseSeconds, maxRetries, retryDelaySeconds, null);
  }

  public OutboxRelay(
      DataSource dataSource,
      JdbcOutboxStore outboxStore,
      OutboxPublisher publisher,
      LongSupplier taskIdGenerator,
      String workerLabel,
      int batchSize,
      int leaseSeconds,
      int maxRetries,
      int retryDelaySeconds,
      Consumer<RelayReport> reportListener) {
    this.dataSource = Objects.requireNonNull(dataSource, "dataSource must not be null");
    this.outboxStore = Objects.requireNonNull(outboxStore, "outboxStore must not be null");
    this.publisher = Objects.requireNonNull(publisher, "publisher must not be null");
    this.taskIdGenerator = Objects.requireNonNull(taskIdGenerator, "taskIdGenerator must not be null");
    if (workerLabel == null || workerLabel.isBlank() || workerLabel.length() > 90) {
      throw new IllegalArgumentException("workerLabel must be 1..90 chars");
    }
    if (batchSize < 1 || batchSize > 500) {
      throw new IllegalArgumentException("batchSize must be 1..500");
    }
    if (leaseSeconds < 1 || leaseSeconds > 3600) {
      throw new IllegalArgumentException("leaseSeconds must be 1..3600");
    }
    if (maxRetries < 1 || maxRetries > 100) {
      throw new IllegalArgumentException("maxRetries must be 1..100");
    }
    if (retryDelaySeconds < 1 || retryDelaySeconds > 86400) {
      throw new IllegalArgumentException("retryDelaySeconds must be 1..86400");
    }
    this.workerLabel = workerLabel;
    this.batchSize = batchSize;
    this.leaseSeconds = leaseSeconds;
    this.maxRetries = maxRetries;
    this.retryDelaySeconds = retryDelaySeconds;
    this.reportListener = reportListener;
  }

  public RelayReport relayOnce() throws SQLException {
    List<JdbcOutboxStore.Claim> claims = claimBatch();
    int published = 0;
    int retried = 0;
    int dead = 0;
    for (JdbcOutboxStore.Claim claim : claims) {
      boolean publishSucceeded = false;
      Exception publishError = null;
      try {
        publisher.publish(claim);
        publishSucceeded = true;
      } catch (Exception ex) {
        publishError = ex;
      }

      if (publishSucceeded) {
        try {
          finishPublished(claim);
          published++;
        } catch (SQLException ex) {
          if (isClaimLost(ex)) {
            // Fencing token expired and another worker took over this item; skip cleanly and continue batch.
            continue;
          }
          throw ex;
        }
      } else {
        try {
          if (claim.retryCount() + 1 >= maxRetries) {
            finishDead(claim, "OUTBOX_PUBLISH_EXHAUSTED", safeMessage(publishError));
            dead++;
          } else {
            int delay = (int) Math.min(86400L, (long) retryDelaySeconds * (1L << Math.min(10, claim.retryCount())));
            finishRetry(claim, Math.max(1, delay));
            retried++;
          }
        } catch (SQLException ex) {
          if (isClaimLost(ex)) {
            continue;
          }
          throw ex;
        }
      }
    }
    RelayReport report = new RelayReport(claims.size(), published, retried, dead);
    if (reportListener != null) {
      reportListener.accept(report);
    }
    return report;
  }

  private List<JdbcOutboxStore.Claim> claimBatch() throws SQLException {
    return inTx(conn -> outboxStore.claim(conn, workerLabel, batchSize, leaseSeconds));
  }

  private void finishPublished(JdbcOutboxStore.Claim claim) throws SQLException {
    inTx(conn -> {
      outboxStore.markPublished(conn, claim);
      return null;
    });
  }

  private void finishRetry(JdbcOutboxStore.Claim claim, int delaySeconds) throws SQLException {
    inTx(conn -> {
      outboxStore.scheduleRetry(conn, claim, delaySeconds);
      return null;
    });
  }

  private void finishDead(JdbcOutboxStore.Claim claim, String errorCode, String message) throws SQLException {
    inTx(conn -> {
      outboxStore.markDead(conn, claim, taskIdGenerator.getAsLong(), errorCode, message);
      return null;
    });
  }

  @FunctionalInterface
  private interface TxAction<T> {
    T run(Connection conn) throws SQLException;
  }

  private <T> T inTx(TxAction<T> action) throws SQLException {
    try (Connection conn = dataSource.getConnection()) {
      boolean prev = conn.getAutoCommit();
      conn.setAutoCommit(false);
      boolean committed = false;
      boolean rolledBack = false;
      try {
        T result = action.run(conn);
        conn.commit();
        committed = true;
        return result;
      } catch (SQLException | RuntimeException | Error ex) {
        try {
          conn.rollback();
          rolledBack = true;
        } catch (SQLException rbEx) {
          ex.addSuppressed(rbEx);
        }
        throw ex;
      } finally {
        if (committed || rolledBack) {
          try {
            conn.setAutoCommit(prev);
          } catch (SQLException ignored) {
            // Connection pool validates connection on close.
          }
        }
      }
    }
  }

  private static boolean isClaimLost(SQLException ex) {
    String msg = ex.getMessage();
    return msg != null && msg.contains("Outbox claim expired or already finalized");
  }

  private static String safeMessage(Exception ex) {
    String msg = ex.getMessage();
    if (msg == null || msg.isBlank()) {
      return ex.getClass().getSimpleName();
    }
    String clean = msg.replace('\r', ' ').replace('\n', ' ').trim();
    return clean.length() > 500 ? clean.substring(0, 500) : clean;
  }
}
