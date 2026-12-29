package cc.ivera.alop.iam.application.saga;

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

class IamTenantProvisioningSagaTest {

  private static final Instant T0 = Instant.parse("2026-12-29T09:00:00Z");

  private JdbcDataSource dataSource;
  private JdbcSagaStore sagaStore;
  private List<String> alerts;
  private final AtomicLong ids = new AtomicLong(15000L);

  @BeforeEach
  void setUp() throws Exception {
    dataSource = new JdbcDataSource();
    dataSource.setURL("jdbc:h2:mem:iam_saga_"
        + UUID.randomUUID().toString().replace("-", "") + ";MODE=MySQL;DB_CLOSE_DELAY=-1");
    try (InputStream in = getClass().getResourceAsStream("/db/extensions/V102__durable_saga_tables.sql");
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

  private DurableSagaExecutor executorAt(Instant at, SagaRetryPolicy policy) {
    SagaAlertSink sink = (saga, reason) -> alerts.add(saga.sagaKey() + ":" + reason);
    return new DurableSagaExecutor(sagaStore, policy, sink, Clock.fixed(at, ZoneOffset.UTC));
  }

  @Test
  void crashMidProvisioningResumesViaRecoveryJobWithoutReRunningSettledSteps() throws Exception {
    List<TenantProvisioningSagaState.Step> executed = new ArrayList<>();
    AtomicInteger roleAttempts = new AtomicInteger();
    IamTenantProvisioningSaga.ProvisioningStepExecutor stepExecutor = (step, ctx) -> {
      executed.add(step);
      if (step == TenantProvisioningSagaState.Step.ROLE_ASSIGNED && roleAttempts.incrementAndGet() == 1) {
        return SagaStepResult.retryableFailure("role grant db transient failure");
      }
      return SagaStepResult.completed();
    };

    IamTenantProvisioningSaga saga = new IamTenantProvisioningSaga(
        dataSource, sagaStore, executorAt(T0, new SagaRetryPolicy(10, 3)));
    SagaInstance waiting = saga.execute(1001L, "req-iam-1", 500L, stepExecutor, null);
    assertEquals(SagaStatus.RETRY_WAIT, waiting.status());
    assertEquals(TenantProvisioningSagaState.Step.MEMBERSHIP_CREATED,
        saga.loadState(1001L, "req-iam-1").orElseThrow().step());

    // Lease mutual exclusion check.
    try (Connection conn = dataSource.getConnection()) {
      assertEquals(1, sagaStore.claimDue(conn, "worker-a", T0.plusSeconds(20), T0.plusSeconds(80), 10).size());
      assertTrue(sagaStore.claimDue(conn, "worker-b", T0.plusSeconds(30), T0.plusSeconds(90), 10).isEmpty());

      SagaRecoveryJob recoveryJob = new SagaRecoveryJob(
          sagaStore,
          executorAt(T0.plusSeconds(95), new SagaRetryPolicy(10, 3)),
          SagaRecoveryJob.registry(IamTenantProvisioningSaga.recoveryDefinition(stepExecutor, null)),
          SagaAlertSink.noop(),
          Clock.fixed(T0.plusSeconds(95), ZoneOffset.UTC),
          60);
      SagaRecoveryJob.Outcome outcome = recoveryJob.runOnce(conn, 10);
      assertEquals(1, outcome.claimed());
      assertEquals(1, outcome.driven());
    }

    assertEquals(List.of(
        TenantProvisioningSagaState.Step.USER_CREATED,
        TenantProvisioningSagaState.Step.MEMBERSHIP_CREATED,
        TenantProvisioningSagaState.Step.ROLE_ASSIGNED,
        TenantProvisioningSagaState.Step.ROLE_ASSIGNED,
        TenantProvisioningSagaState.Step.COMPLETED), executed);
    assertEquals(SagaStatus.COMPLETED, saga.findSaga(1001L, "req-iam-1").orElseThrow().status());
    assertEquals(TenantProvisioningSagaState.Step.COMPLETED,
        saga.loadState(1001L, "req-iam-1").orElseThrow().step());
  }

  @Test
  void unknownOutcomeParksInManualInterventionWithZeroBlindRetry() throws Exception {
    AtomicInteger calls = new AtomicInteger();
    IamTenantProvisioningSaga saga = new IamTenantProvisioningSaga(
        dataSource, sagaStore, executorAt(T0, new SagaRetryPolicy(5, 3)));

    SagaInstance parked = saga.execute(1002L, "req-iam-u", 501L, (step, ctx) -> {
      if (step == TenantProvisioningSagaState.Step.MEMBERSHIP_CREATED) {
        calls.incrementAndGet();
        return SagaStepResult.unknown("membership write timeout, outcome unknown");
      }
      return SagaStepResult.completed();
    }, null);

    assertEquals(SagaStatus.MANUAL_INTERVENTION, parked.status());
    assertEquals(1, calls.get());
    assertEquals(1, alerts.size());

    SagaRecoveryJob recoveryJob = new SagaRecoveryJob(
        sagaStore,
        executorAt(T0.plusSeconds(300), new SagaRetryPolicy(5, 3)),
        SagaRecoveryJob.registry(IamTenantProvisioningSaga.recoveryDefinition(null, null)),
        SagaAlertSink.noop(),
        Clock.fixed(T0.plusSeconds(300), ZoneOffset.UTC),
        60);
    try (Connection conn = dataSource.getConnection()) {
      assertEquals(0, recoveryJob.runOnce(conn, 10).claimed());
    }
    assertEquals(1, calls.get());
  }

  @Test
  void reverseCompensationSucceedsAndCompensationFailureParksWithAlert() {
    List<TenantProvisioningSagaState.Step> compensated = new ArrayList<>();
    IamTenantProvisioningSaga saga = new IamTenantProvisioningSaga(
        dataSource, sagaStore, executorAt(T0, SagaRetryPolicy.defaults()));

    SagaInstance compOk = saga.execute(
        1003L, "req-iam-comp", 502L,
        (step, ctx) -> step == TenantProvisioningSagaState.Step.ROLE_ASSIGNED
            ? SagaStepResult.compensate("ROLE_NOT_FOUND")
            : SagaStepResult.completed(),
        (step, ctx) -> compensated.add(step));
    assertEquals(SagaStatus.COMPENSATED, compOk.status());
    assertEquals(List.of(
        TenantProvisioningSagaState.Step.MEMBERSHIP_CREATED,
        TenantProvisioningSagaState.Step.USER_CREATED), compensated);

    SagaInstance compFail = saga.execute(
        1004L, "req-iam-comp-fail", 503L,
        (step, ctx) -> step == TenantProvisioningSagaState.Step.MEMBERSHIP_CREATED
            ? SagaStepResult.compensate("MEMBERSHIP_CONFLICT")
            : SagaStepResult.completed(),
        (step, ctx) -> {
          throw new IllegalStateException("user rollback rejected");
        });
    assertEquals(SagaStatus.MANUAL_INTERVENTION, compFail.status());
    assertEquals(1, alerts.size());
  }
}
