package com.company.alop.framework.outbox;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.reflect.Proxy;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.Savepoint;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import javax.sql.DataSource;
import org.junit.jupiter.api.Test;

class OutboxRelayTest {

  @Test
  void publishesRetriesAndMarksDeadWithAutoCommitRestored() throws Exception {
    List<String> sqls = new ArrayList<>();
    List<Boolean> autoCommitCalls = new ArrayList<>();
    AtomicInteger commits = new AtomicInteger();
    DataSource ds = stubOutboxDataSource(sqls, autoCommitCalls, commits, 2);

    AtomicLong taskIds = new AtomicLong(900L);
    OutboxRelay publishRelay = new OutboxRelay(
        ds, new JdbcOutboxStore(), claim -> {}, taskIds::incrementAndGet,
        "worker-a", 10, 30, 3, 5);
    OutboxRelay.RelayReport pub = publishRelay.relayOnce();
    assertEquals(new OutboxRelay.RelayReport(1, 1, 0, 0), pub);
    assertTrue(sqls.stream().anyMatch(s -> s.contains("status='PUBLISHED'")));
    assertEquals(2, commits.get());
    assertEquals(List.of(false, true, false, true), autoCommitCalls);

    sqls.clear();
    autoCommitCalls.clear();
    commits.set(0);
    // retryCount=0 < maxRetries-1 (2) -> RETRY
    DataSource retryDs = stubOutboxDataSource(sqls, autoCommitCalls, commits, 0);
    OutboxRelay retryRelay = new OutboxRelay(
        retryDs, new JdbcOutboxStore(), claim -> { throw new RuntimeException("broker down"); },
        taskIds::incrementAndGet, "worker-a", 10, 30, 3, 5);
    OutboxRelay.RelayReport ret = retryRelay.relayOnce();
    assertEquals(new OutboxRelay.RelayReport(1, 0, 1, 0), ret);
    assertTrue(sqls.stream().anyMatch(s -> s.contains("status='RETRY'")));

    sqls.clear();
    // retryCount=2 and retryCount+1 >= maxRetries (3) -> DEAD + integration_task
    DataSource deadDs = stubOutboxDataSource(sqls, new ArrayList<>(), new AtomicInteger(), 2);
    OutboxRelay deadRelay = new OutboxRelay(
        deadDs, new JdbcOutboxStore(), claim -> { throw new RuntimeException("still down"); },
        taskIds::incrementAndGet, "worker-a", 10, 30, 3, 5);
    OutboxRelay.RelayReport dead = deadRelay.relayOnce();
    assertEquals(new OutboxRelay.RelayReport(1, 0, 0, 1), dead);
    assertTrue(sqls.stream().anyMatch(s -> s.contains("status='DEAD'")));
    assertTrue(sqls.stream().anyMatch(s -> s.contains("INSERT INTO integration_task")));
  }

  private static DataSource stubOutboxDataSource(
      List<String> sqls, List<Boolean> autoCommitCalls, AtomicInteger commits, int retryCount) {
    Savepoint sp = (Savepoint) Proxy.newProxyInstance(
        OutboxRelayTest.class.getClassLoader(),
        new Class<?>[] {Savepoint.class},
        (p, m, a) -> defaultValue(m.getReturnType()));

    ResultSet rs = (ResultSet) Proxy.newProxyInstance(
        OutboxRelayTest.class.getClassLoader(),
        new Class<?>[] {ResultSet.class},
        (p, m, a) -> {
          return switch (m.getName()) {
            case "next" -> sqls.stream().filter(s -> s.startsWith("SELECT")).count() == 1 && !hasConsumedRow(sqls);
            case "getLong" -> ((int) a[0] == 1) ? 101L : 10L;
            case "getString" -> switch ((int) a[0]) {
              case 3 -> "evt-1";
              case 4 -> "payment.payment.succeeded.v1";
              case 5 -> "1.0";
              default -> "{}";
            };
            case "getInt" -> retryCount;
            default -> defaultValue(m.getReturnType());
          };
        });

    boolean[] autoCommit = {true};
    Connection conn = (Connection) Proxy.newProxyInstance(
        OutboxRelayTest.class.getClassLoader(),
        new Class<?>[] {Connection.class},
        (p, m, a) -> {
          return switch (m.getName()) {
            case "getAutoCommit" -> autoCommit[0];
            case "setAutoCommit" -> {
              autoCommit[0] = (Boolean) a[0];
              autoCommitCalls.add(autoCommit[0]);
              yield null;
            }
            case "commit" -> {
              commits.incrementAndGet();
              yield null;
            }
            case "setSavepoint" -> sp;
            case "prepareStatement" -> {
              String sql = ((String) a[0]).trim();
              sqls.add(sql);
              yield (PreparedStatement) Proxy.newProxyInstance(
                  OutboxRelayTest.class.getClassLoader(),
                  new Class<?>[] {PreparedStatement.class},
                  (pp, pm, pa) -> switch (pm.getName()) {
                    case "executeQuery" -> rs;
                    case "executeUpdate" -> 1;
                    default -> defaultValue(pm.getReturnType());
                  });
            }
            default -> defaultValue(m.getReturnType());
          };
        });

    return (DataSource) Proxy.newProxyInstance(
        OutboxRelayTest.class.getClassLoader(),
        new Class<?>[] {DataSource.class},
        (p, m, a) -> "getConnection".equals(m.getName()) ? conn : defaultValue(m.getReturnType()));
  }

  private static boolean hasConsumedRow(List<String> sqls) {
    // Allow exactly one SELECT row by tracking via a sentinel.
    if (sqls.contains("__ROW_READ__")) {
      return true;
    }
    sqls.add("__ROW_READ__");
    return false;
  }

  private static Object defaultValue(Class<?> type) {
    if (!type.isPrimitive()) return null;
    if (type == boolean.class) return false;
    if (type == int.class) return 0;
    if (type == long.class) return 0L;
    return null;
  }
}
