package cc.ivera.alop.billing.application.saga;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import cc.ivera.alop.framework.saga.DurableSagaExecutor;
import cc.ivera.alop.framework.saga.JdbcSagaStore;
import cc.ivera.alop.framework.saga.SagaAlertSink;
import cc.ivera.alop.framework.saga.SagaInstance;
import cc.ivera.alop.framework.saga.SagaRecoveryJob;
import cc.ivera.alop.framework.saga.SagaRetryPolicy;
import cc.ivera.alop.framework.saga.SagaStatus;
import cc.ivera.alop.framework.saga.SagaStepResult;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.Statement;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class BillingSagaCoordinatorTest {

  private static final Instant T0 = Instant.parse("2026-12-29T10:00:00Z");

  private JdbcDataSource dataSource;
  private JdbcSagaStore sagaStore;
  private List<String> alerts;
  private final AtomicLong ids = new AtomicLong(18000L);

  @BeforeEach
  void setUp() throws Exception {
    dataSource = new JdbcDataSource();
    dataSource.setURL("jdbc:h2:mem:bill_saga_"
        + UUID.randomUUID().toString().replace("-", "") + ";MODE=MySQL;DB_CLOSE_DELAY=-1");
    try (InputStream in = getClass().getResourceAsStream("/db/extensions/V103__durable_saga_tables.sql");
         Connection conn = dataSource.getConnection();
         Statement st = conn.createStatement()) {
      for (String raw : new String(in.readAllBytes(), StandardCharsets.UTF_8).split(";")) {
        String sql = raw.strip();
        if (!sql.isEmpty()) {
          st.execute(sql);
        }
      }
    }
    sagaStore = new JdbcSagaStore(ids::incrementAndGet, Clock.fixed(T0, ZoneOffset.UTC));
    alerts = new ArrayList<>();
  }

  private BillingSagaCoordinator coordinatorAt(Instant at, SagaRetryPolicy retryPolicy) {
    SagaAlertSink sink = (saga, reason) -> alerts.add(saga.sagaKey() + ":" + reason);
    DurableSagaExecutor executor =
        new DurableSagaExecutor(sagaStore, retryPolicy, sink, Clock.fixed(at, ZoneOffset.UTC));
    return new BillingSagaCoordinator(retryPolicy.maxAttempts(), dataSource, sagaStore, executor);
  }

  @Test
  void crashMidHandoffResumesViaRecoveryJobWithoutReRunningReceivableStep() throws Exception {
    AtomicInteger step1Calls = new AtomicInteger();
    AtomicInteger step2Calls = new AtomicInteger();
    BillingSagaCoordinator coordinator = coordinatorAt(T0, new SagaRetryPolicy(10, 3));

    SagaInstance waiting = coordinator.executeHandoff(
        10L, "bill-issue-1", "{\"billId\":101}",
        ctx -> {
          step1Calls.incrementAndGet();
          return SagaStepResult.completed();
        },
        null,
        ctx -> {
          if (step2Calls.incrementAndGet() == 1) {
            return SagaStepResult.retryableFailure("outbox busy");
          }
          return SagaStepResult.completed();
        });
    assertEquals(SagaStatus.RETRY_WAIT, waiting.status());
    assertEquals(1, step1Calls.get());
    assertEquals(1, step2Calls.get());

    try (Connection conn = dataSource.getConnection()) {
      assertEquals(1, sagaStore.claimDue(conn, "worker-a", T0.plusSeconds(20), T0.plusSeconds(80), 10).size());
      assertTrue(sagaStore.claimDue(conn, "worker-b", T0.plusSeconds(30), T0.plusSeconds(90), 10).isEmpty());

      SagaRecoveryJob recoveryJob = new SagaRecoveryJob(
          sagaStore,
          new DurableSagaExecutor(sagaStore, new SagaRetryPolicy(10, 3), SagaAlertSink.noop(),
              Clock.fixed(T0.plusSeconds(95), ZoneOffset.UTC)),
          SagaRecoveryJob.registry(coordinator.recoveryDefinition(
              ctx -> {
                step1Calls.incrementAndGet();
                return SagaStepResult.completed();
              },
              null,
              ctx -> {
                step2Calls.incrementAndGet();
                return SagaStepResult.completed();
              })),
          SagaAlertSink.noop(),
          Clock.fixed(T0.plusSeconds(95), ZoneOffset.UTC),
          60);
      SagaRecoveryJob.Outcome outcome = recoveryJob.runOnce(conn, 10);
      assertEquals(1, outcome.claimed());
      assertEquals(1, outcome.driven());
    }

    assertEquals(1, step1Calls.get()); // Already SUCCEEDED, never re-run!
    assertEquals(2, step2Calls.get());
    assertEquals(SagaStatus.COMPLETED, coordinator.findSaga(10L, "bill-issue-1").orElseThrow().status());
  }

  @Test
  void unknownParksWithZeroBlindRetryAndCompensationHandlesSuccessAndFailure() throws Exception {
    AtomicInteger unknownCalls = new AtomicInteger();
    BillingSagaCoordinator coordinator = coordinatorAt(T0, new SagaRetryPolicy(5, 3));

    SagaInstance parked = coordinator.executeHandoff(
        10L, "bill-unknown", "{\"billId\":102}",
        ctx -> {
          unknownCalls.incrementAndGet();
          return SagaStepResult.unknown("finance receivable rpc timed out");
        },
        null,
        ctx -> SagaStepResult.completed());
    assertEquals(SagaStatus.MANUAL_INTERVENTION, parked.status());
    assertEquals(1, alerts.size());
    assertEquals(1, unknownCalls.get());

    SagaRecoveryJob recoveryJob = new SagaRecoveryJob(
        sagaStore,
        new DurableSagaExecutor(sagaStore, new SagaRetryPolicy(5, 3), SagaAlertSink.noop(),
            Clock.fixed(T0.plusSeconds(300), ZoneOffset.UTC)),
        SagaRecoveryJob.registry(coordinator.recoveryDefinition(null, null, null)),
        SagaAlertSink.noop(),
        Clock.fixed(T0.plusSeconds(300), ZoneOffset.UTC),
        60);
    try (Connection conn = dataSource.getConnection()) {
      assertEquals(0, recoveryJob.runOnce(conn, 10).claimed());
    }
    assertEquals(1, unknownCalls.get());

    // Reverse compensation success
    List<String> undone = new ArrayList<>();
    SagaInstance compensated = coordinator.executeHandoff(
        10L, "bill-comp-ok", "{\"billId\":103}",
        ctx -> SagaStepResult.completed(),
        ctx -> undone.add("void-receivable"),
        ctx -> SagaStepResult.compensate("BILL_VOIDED"));
    assertEquals(SagaStatus.COMPENSATED, compensated.status());
    assertEquals(List.of("void-receivable"), undone);

    // Reverse compensation failure -> MANUAL_INTERVENTION + alert
    SagaInstance compFail = coordinator.executeHandoff(
        10L, "bill-comp-fail", "{\"billId\":104}",
        ctx -> SagaStepResult.completed(),
        ctx -> {
          throw new IllegalStateException("receivable already allocated");
        },
        ctx -> SagaStepResult.compensate("BILL_VOIDED"));
    assertEquals(SagaStatus.MANUAL_INTERVENTION, compFail.status());
    assertEquals(2, alerts.size());
  }
}
