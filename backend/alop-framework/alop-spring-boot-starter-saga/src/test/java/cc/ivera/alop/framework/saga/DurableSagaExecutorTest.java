package cc.ivera.alop.framework.saga;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.Statement;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class DurableSagaExecutorTest {

  private static final Instant T0 = Instant.parse("2026-12-29T00:00:00Z");

  private Connection connection;
  private JdbcSagaStore store;
  private final AtomicLong ids = new AtomicLong(1000L);

  @BeforeEach
  void setUp() throws Exception {
    connection = DriverManager.getConnection("jdbc:h2:mem:saga_"
        + UUID.randomUUID().toString().replace("-", "") + ";MODE=MySQL;DB_CLOSE_DELAY=-1");
    try (Statement st = connection.createStatement()) {
      st.execute("CREATE TABLE saga_instance ("
          + "id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, saga_type VARCHAR(64) NOT NULL,"
          + " saga_key VARCHAR(128) NOT NULL, status VARCHAR(32) NOT NULL, payload VARCHAR(4096),"
          + " attempt_count INT NOT NULL DEFAULT 0, last_error VARCHAR(512), next_retry_at TIMESTAMP,"
          + " claim_token VARCHAR(128), lease_until TIMESTAMP, version INT NOT NULL DEFAULT 0,"
          + " created_at TIMESTAMP NOT NULL, updated_at TIMESTAMP NOT NULL,"
          + " CONSTRAINT uk_saga_instance UNIQUE (tenant_id, saga_type, saga_key))");
      st.execute("CREATE TABLE saga_step ("
          + "id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, saga_id BIGINT NOT NULL,"
          + " step_name VARCHAR(128) NOT NULL, step_seq INT NOT NULL, status VARCHAR(32) NOT NULL,"
          + " attempt_count INT NOT NULL DEFAULT 0, last_error VARCHAR(512), executed_at TIMESTAMP,"
          + " CONSTRAINT uk_saga_step UNIQUE (tenant_id, saga_id, step_name))");
    }
    store = new JdbcSagaStore(ids::incrementAndGet, Clock.fixed(T0, ZoneOffset.UTC));
  }

  @AfterEach
  void tearDown() throws Exception {
    if (connection != null) {
      connection.close();
    }
  }

  @Test
  void runsAllStepsAndPersistsProgress() throws Exception {
    List<String> calls = new ArrayList<>();
    SagaDefinition definition = SagaDefinition.of("test-saga",
        step("reserve", 1, ctx -> {
          calls.add("reserve");
          return SagaStepResult.completed();
        }),
        step("confirm", 2, ctx -> {
          calls.add("confirm:" + ctx.payloadJson());
          return SagaStepResult.completed();
        }));

    SagaInstance saga = executorAt(T0).advance(connection, definition, 10L, "KEY-1", "{\"a\":1}");

    assertEquals(SagaStatus.COMPLETED, saga.status());
    assertEquals(List.of("reserve", "confirm:{\"a\":1}"), calls);
    List<SagaStepRecord> steps = store.findSteps(connection, 10L, saga.id());
    assertEquals(2, steps.size());
    assertTrue(steps.stream().allMatch(s -> s.status() == SagaStepStatus.SUCCEEDED));
    assertEquals("{\"a\":1}", store.findByKey(connection, 10L, "test-saga", "KEY-1")
        .orElseThrow().payloadJson());
  }

  @Test
  void resumesFromPersistedProgressAfterWorkerCrash() throws Exception {
    List<String> firstRun = new ArrayList<>();
    SagaDefinition failing = SagaDefinition.of("test-saga",
        step("reserve", 1, ctx -> {
          firstRun.add("reserve");
          return SagaStepResult.completed();
        }),
        step("confirm", 2, ctx -> {
          firstRun.add("confirm");
          throw new IllegalStateException("downstream unavailable");
        }));

    SagaInstance waiting = executorAt(T0, new SagaRetryPolicy(1, 3))
        .advance(connection, failing, 10L, "KEY-2", null);
    assertEquals(SagaStatus.RETRY_WAIT, waiting.status());
    assertEquals(1, waiting.attemptCount());
    assertNotNull(waiting.nextRetryAt());
    assertEquals(List.of("reserve", "confirm"), firstRun);

    List<String> secondRun = new ArrayList<>();
    SagaDefinition recovered = SagaDefinition.of("test-saga",
        step("reserve", 1, ctx -> {
          secondRun.add("reserve");
          return SagaStepResult.completed();
        }),
        step("confirm", 2, ctx -> {
          secondRun.add("confirm");
          return SagaStepResult.completed();
        }));

    SagaInstance done = executorAt(T0.plusSeconds(30), new SagaRetryPolicy(1, 3))
        .advance(connection, recovered, 10L, "KEY-2", null);

    assertEquals(SagaStatus.COMPLETED, done.status());
    // Step 1 was already committed before the crash and must not run twice.
    assertEquals(List.of("confirm"), secondRun);
  }

  @Test
  void unknownStepParksSagaAndIsNeverRetriedBlindly() throws Exception {
    List<String> alertReasons = new ArrayList<>();
    AtomicLong calls = new AtomicLong();
    SagaDefinition definition = SagaDefinition.of("test-saga",
        step("submit", 1, ctx -> {
          calls.incrementAndGet();
          return SagaStepResult.unknown("provider timeout, state unobservable");
        }));

    SagaAlertSink sink = (saga, reason) -> alertReasons.add(reason);
    DurableSagaExecutor executor = executorAt(T0, new SagaRetryPolicy(1, 5), sink);

    SagaInstance parked = executor.advance(connection, definition, 10L, "KEY-3", null);
    assertEquals(SagaStatus.MANUAL_INTERVENTION, parked.status());
    assertEquals(1, calls.get());
    assertEquals(1, alertReasons.size());

    // Re-driving must not execute the unknown step again.
    SagaInstance second = executor.advance(connection, definition, 10L, "KEY-3", null);
    assertEquals(SagaStatus.MANUAL_INTERVENTION, second.status());
    assertEquals(1, calls.get());
  }

  @Test
  void exhaustedRetriesParkSaga() throws Exception {
    AtomicLong calls = new AtomicLong();
    SagaDefinition definition = SagaDefinition.of("test-saga",
        step("charge", 1, ctx -> {
          calls.incrementAndGet();
          return SagaStepResult.retryableFailure("still failing");
        }));
    DurableSagaExecutor executor = executorAt(T0, new SagaRetryPolicy(1, 2), SagaAlertSink.noop());

    SagaInstance first = executor.advance(connection, definition, 10L, "KEY-4", null);
    assertEquals(SagaStatus.RETRY_WAIT, first.status());

    SagaInstance second = executorAt(T0.plusSeconds(60), new SagaRetryPolicy(1, 2),
        SagaAlertSink.noop()).advance(connection, definition, 10L, "KEY-4", null);

    assertEquals(SagaStatus.MANUAL_INTERVENTION, second.status());
    assertEquals(2, calls.get());
    assertEquals(SagaStepStatus.FAILED,
        store.findSteps(connection, 10L, second.id()).get(0).status());
  }

  @Test
  void compensatesSettledStepsInReverseOrder() throws Exception {
    List<String> compensations = new ArrayList<>();
    SagaDefinition definition = SagaDefinition.of("test-saga",
        new SagaDefinition.Step("reserve", 1,
            ctx -> SagaStepResult.completed(), ctx -> compensations.add("undo-reserve")),
        new SagaDefinition.Step("lock", 2,
            ctx -> SagaStepResult.completed(), ctx -> compensations.add("undo-lock")));
    DurableSagaExecutor executor = executorAt(T0);

    SagaInstance saga = executor.advance(connection, definition, 10L, "KEY-5", null);
    assertEquals(SagaStatus.COMPLETED, saga.status());

    SagaInstance compensated = executor.compensate(connection, definition, 10L, "KEY-5");
    assertEquals(SagaStatus.COMPENSATED, compensated.status());
    assertEquals(List.of("undo-lock", "undo-reserve"), compensations);
    assertTrue(store.findSteps(connection, 10L, saga.id()).stream()
        .allMatch(s -> s.status() == SagaStepStatus.COMPENSATED));

    // Idempotent: a repeated compensation performs no extra work.
    executor.compensate(connection, definition, 10L, "KEY-5");
    assertEquals(2, compensations.size());
  }

  @Test
  void compensationFailureParksSagaForManualIntervention() throws Exception {
    List<String> alerts = new ArrayList<>();
    SagaDefinition definition = SagaDefinition.of("test-saga",
        new SagaDefinition.Step("reserve", 1,
            ctx -> SagaStepResult.completed(), ctx -> {
              throw new IllegalStateException("release rejected");
            }));
    DurableSagaExecutor executor = executorAt(T0, SagaRetryPolicy.defaults(),
        (saga, reason) -> alerts.add(reason));

    executor.advance(connection, definition, 10L, "KEY-6", null);
    SagaInstance parked = executor.compensate(connection, definition, 10L, "KEY-6");

    assertEquals(SagaStatus.MANUAL_INTERVENTION, parked.status());
    assertEquals(1, alerts.size());
  }

  @Test
  void recoveryJobRedrivesDueSagaAndRespectsRetryTime() throws Exception {
    AtomicLong attempts = new AtomicLong();
    SagaDefinition flaky = SagaDefinition.of("test-saga",
        step("call", 1, ctx -> {
          if (attempts.incrementAndGet() == 1) {
            return SagaStepResult.retryableFailure("transient");
          }
          return SagaStepResult.completed();
        }));
    executorAt(T0, new SagaRetryPolicy(10, 5), SagaAlertSink.noop())
        .advance(connection, flaky, 10L, "KEY-7", null);

    Map<String, SagaDefinition> registry = SagaRecoveryJob.registry(flaky);
    SagaRecoveryJob earlyJob = new SagaRecoveryJob(store,
        executorAt(T0, new SagaRetryPolicy(10, 5), SagaAlertSink.noop()), registry,
        SagaAlertSink.noop(), Clock.fixed(T0.plusSeconds(1), ZoneOffset.UTC), 60);
    assertEquals(0, earlyJob.runOnce(connection, 10).claimed());

    SagaRecoveryJob dueJob = new SagaRecoveryJob(store,
        executorAt(T0.plusSeconds(20), new SagaRetryPolicy(10, 5), SagaAlertSink.noop()), registry,
        SagaAlertSink.noop(), Clock.fixed(T0.plusSeconds(20), ZoneOffset.UTC), 60);
    SagaRecoveryJob.Outcome outcome = dueJob.runOnce(connection, 10);

    assertEquals(1, outcome.claimed());
    assertEquals(1, outcome.driven());
    assertEquals(0, outcome.parked());
    assertEquals(SagaStatus.COMPLETED,
        store.findByKey(connection, 10L, "test-saga", "KEY-7").orElseThrow().status());
  }

  @Test
  void recoveryJobSkipsUnregisteredSagaAndAlerts() throws Exception {
    store.createIfAbsent(connection, 10L, "unregistered-saga", "KEY-8", null, T0);
    // Simulate a live worker holding the lease: the saga must not be stolen yet.
    assertEquals(1, store.claimDue(connection, "worker-a", T0, T0.plusSeconds(60), 10).size());

    List<String> alerts = new ArrayList<>();
    SagaRecoveryJob liveLeaseJob = new SagaRecoveryJob(store, executorAt(T0), Map.of(),
        (saga, reason) -> alerts.add(reason), Clock.fixed(T0.plusSeconds(1), ZoneOffset.UTC), 60);
    assertEquals(0, liveLeaseJob.runOnce(connection, 10).claimed());

    SagaRecoveryJob expiredLeaseJob = new SagaRecoveryJob(store, executorAt(T0), Map.of(),
        (saga, reason) -> alerts.add(reason), Clock.fixed(T0.plusSeconds(120), ZoneOffset.UTC), 60);
    SagaRecoveryJob.Outcome outcome = expiredLeaseJob.runOnce(connection, 10);

    assertEquals(1, outcome.claimed());
    assertEquals(1, outcome.skipped());
    assertEquals(0, outcome.driven());
    assertEquals(1, outcome.leaseExpired());
    assertEquals(1, alerts.size());
    // The claim must be released so a later pass can still pick the saga up.
    assertEquals(1, new SagaRecoveryJob(store, executorAt(T0), Map.of(),
        SagaAlertSink.noop(), Clock.fixed(T0.plusSeconds(200), ZoneOffset.UTC), 60)
        .runOnce(connection, 10).claimed());
    assertEquals(SagaStatus.RUNNING, store.findByKey(connection, 10L, "unregistered-saga", "KEY-8")
        .orElseThrow().status());
  }

  @Test
  void leasePreventsTwoWorkersFromDrivingTheSameSaga() throws Exception {
    store.createIfAbsent(connection, 10L, "test-saga", "KEY-9", null, T0);

    List<SagaInstance> first =
        store.claimDue(connection, "worker-a", T0, T0.plusSeconds(60), 10);
    assertEquals(1, first.size());

    assertTrue(store.claimDue(connection, "worker-b", T0, T0.plusSeconds(60), 10).isEmpty());

    List<SagaInstance> afterLease = store.claimDue(connection, "worker-b", T0.plusSeconds(61),
        T0.plusSeconds(120), 10);
    assertEquals(1, afterLease.size());
    assertEquals(SagaStatus.RUNNING, afterLease.get(0).status());
  }

  @Test
  void sameKeyInDifferentTenantsStaysIsolated() throws Exception {
    SagaDefinition definition = SagaDefinition.of("test-saga",
        step("one", 1, ctx -> SagaStepResult.completed()));

    SagaInstance tenant10 = executorAt(T0).advance(connection, definition, 10L, "SHARED", null);
    SagaInstance tenant20 = executorAt(T0).advance(connection, definition, 20L, "SHARED", null);

    assertFalse(tenant10.id() == tenant20.id());
    assertNull(store.findByKey(connection, 30L, "test-saga", "SHARED").orElse(null));
    assertEquals(10L, tenant10.tenantId());
    assertEquals(20L, tenant20.tenantId());
  }

  @Test
  void definitionRejectsDuplicateNamesAndSequences() {
    SagaStepHandler noop = ctx -> SagaStepResult.completed();
    assertThrows(IllegalArgumentException.class, () -> SagaDefinition.of("bad",
        new SagaDefinition.Step("same", 1, noop, null),
        new SagaDefinition.Step("same", 2, noop, null)));
    assertThrows(IllegalArgumentException.class, () -> SagaDefinition.of("bad",
        new SagaDefinition.Step("a", 1, noop, null),
        new SagaDefinition.Step("b", 1, noop, null)));
    assertThrows(IllegalArgumentException.class, () -> SagaDefinition.of("bad"));
  }

  @Test
  void stepCanPersistUpdatedPayloadForDownstreamStepsAndCompensation() throws Exception {
    List<String> observed = new ArrayList<>();
    SagaDefinition definition = SagaDefinition.of("payload-saga",
        new SagaDefinition.Step("reserve", 1,
            ctx -> SagaStepResult.completedWithPayload("{\"reservationId\":\"RES-99\"}"),
            ctx -> observed.add("undo:" + ctx.payloadJson())),
        new SagaDefinition.Step("submit", 2,
            ctx -> {
              observed.add("submit:" + ctx.payloadJson());
              return SagaStepResult.compensate("DOMAIN_REJECTED");
            },
            null));

    SagaInstance compensated = executorAt(T0).advance(
        connection, definition, 10L, "KEY-PAYLOAD", "{\"reservationId\":null}");

    assertEquals(SagaStatus.COMPENSATED, compensated.status());
    assertEquals("{\"reservationId\":\"RES-99\"}", compensated.payloadJson());
    assertEquals(List.of(
        "submit:{\"reservationId\":\"RES-99\"}",
        "undo:{\"reservationId\":\"RES-99\"}"), observed);
    List<SagaStepRecord> steps = store.findSteps(connection, 10L, compensated.id());
    assertEquals(SagaStepStatus.COMPENSATED, steps.get(0).status());
    assertEquals(SagaStepStatus.FAILED, steps.get(1).status());
  }

  @Test
  void recoveryJobResumesCompensatingSagaAfterLeaseExpiry() throws Exception {
    List<String> compensatedSteps = new ArrayList<>();
    SagaInstance saga = store.createIfAbsent(connection, 10L, "comp-saga", "KEY-COMP", "{}", T0);
    store.saveStep(connection, new SagaStepRecord(
        saga.id(), 10L, "step-1", 1, SagaStepStatus.SUCCEEDED, 1, null, T0));
    store.transition(connection, 10L, saga.id(), SagaStatus.RUNNING, SagaStatus.COMPENSATING,
        1, "interrupted", null, T0);
    assertEquals(1, store.claimDue(connection, "dead-worker", T0, T0.plusSeconds(30), 10).size());

    SagaDefinition definition = SagaDefinition.of("comp-saga",
        new SagaDefinition.Step("step-1", 1,
            ctx -> SagaStepResult.completed(),
            ctx -> compensatedSteps.add("compensated-step-1")));
    SagaRecoveryJob recoveryJob = new SagaRecoveryJob(
        store,
        executorAt(T0.plusSeconds(60)),
        SagaRecoveryJob.registry(definition),
        SagaAlertSink.noop(),
        Clock.fixed(T0.plusSeconds(60), ZoneOffset.UTC),
        60);

    SagaRecoveryJob.Outcome outcome = recoveryJob.runOnce(connection, 10);
    assertEquals(1, outcome.claimed());
    assertEquals(1, outcome.driven());
    assertEquals(1, outcome.leaseExpired());
    assertEquals(List.of("compensated-step-1"), compensatedSteps);
    assertEquals(SagaStatus.COMPENSATED,
        store.findByKey(connection, 10L, "comp-saga", "KEY-COMP").orElseThrow().status());
  }

  @Test
  void truncatesOverlongErrorMessagesToColumnLimit() throws Exception {
    String longMessage = "E".repeat(1200);
    SagaDefinition definition = SagaDefinition.of("long-err-saga",
        step("fail-long", 1, ctx -> SagaStepResult.retryableFailure(longMessage)));

    SagaInstance waiting = executorAt(T0, new SagaRetryPolicy(10, 3))
        .advance(connection, definition, 10L, "KEY-LONG-ERR", null);

    assertEquals(SagaStatus.RETRY_WAIT, waiting.status());
    assertNotNull(waiting.lastError());
    assertEquals(512, waiting.lastError().length());
    assertTrue(waiting.lastError().endsWith("..."));
    List<SagaStepRecord> steps = store.findSteps(connection, 10L, waiting.id());
    assertEquals(1, steps.size());
    assertEquals(512, steps.get(0).lastError().length());
  }

  @Test
  void advanceAcquiresInitialLeaseBlockingConcurrentRecoveryAndConcurrentAdvance() throws Exception {
    AtomicLong stepCalls = new AtomicLong();
    AtomicLong recoveryClaimedDuringLiveStep = new AtomicLong(-1L);
    AtomicLong concurrentAdvanceStatusChecks = new AtomicLong();

    SagaDefinition definition = SagaDefinition.of("live-lease-saga",
        step("slow-step", 1, ctx -> {
          stepCalls.incrementAndGet();
          try {
            // While step 1 is actively running in T1, recovery job MUST NOT hijack this live RUNNING saga.
            SagaRecoveryJob midFlightRecovery = new SagaRecoveryJob(
                store,
                executorAt(T0.plusSeconds(5)),
                SagaRecoveryJob.registry(SagaDefinition.of("live-lease-saga",
                    step("slow-step", 1, c -> SagaStepResult.unknown("hijacked")))),
                SagaAlertSink.noop(),
                Clock.fixed(T0.plusSeconds(5), ZoneOffset.UTC),
                60);
            recoveryClaimedDuringLiveStep.set(midFlightRecovery.runOnce(connection, 10).claimed());

            // A concurrent advance() on the same sagaKey MUST NOT re-execute step 1 while lease is held.
            SagaInstance concurrentView = executorAt(T0.plusSeconds(5)).advance(
                connection,
                SagaDefinition.of("live-lease-saga",
                    step("slow-step", 1, c -> {
                      stepCalls.incrementAndGet();
                      return SagaStepResult.completed();
                    })),
                10L, "KEY-LIVE-LEASE", null);
            if (concurrentView.status() == SagaStatus.RUNNING) {
              concurrentAdvanceStatusChecks.incrementAndGet();
            }
          } catch (Exception ex) {
            throw new RuntimeException(ex);
          }
          return SagaStepResult.completed();
        }));

    SagaInstance done = executorAt(T0).advance(connection, definition, 10L, "KEY-LIVE-LEASE", "{}");
    assertEquals(SagaStatus.COMPLETED, done.status());
    assertEquals(1L, stepCalls.get(), "Live step must execute exactly once");
    assertEquals(0L, recoveryClaimedDuringLiveStep.get(), "Recovery must NOT steal an actively leased saga");
    assertEquals(1L, concurrentAdvanceStatusChecks.get(), "Concurrent advance must observe RUNNING and back off");
  }

  @Test
  void claimByIdRejectsAlreadyTerminalSagaEvenAfterClaimTokenCleared() throws Exception {
    SagaDefinition definition = SagaDefinition.of("terminal-guard-saga",
        step("fail-unknown", 1, ctx -> SagaStepResult.unknown("provider timeout")));
    SagaInstance parked = executorAt(T0).advance(connection, definition, 10L, "KEY-TERM", null);
    assertEquals(SagaStatus.MANUAL_INTERVENTION, parked.status());

    // Even direct claimById on a MANUAL_INTERVENTION row with NULL claim_token must return 0.
    int stolen = SagaMapperSupport.onConnection(connection, mapper -> mapper.claimById(
        parked.id(), 10L, "lagging-worker",
        java.sql.Timestamp.from(T0.plusSeconds(60)),
        java.sql.Timestamp.from(T0.plusSeconds(10))));
    assertEquals(0, stolen, "Terminal MANUAL_INTERVENTION saga must never be claimable");
  }

  private DurableSagaExecutor executorAt(Instant now) {
    return executorAt(now, SagaRetryPolicy.defaults(), SagaAlertSink.noop());
  }

  private DurableSagaExecutor executorAt(Instant now, SagaRetryPolicy policy) {
    return executorAt(now, policy, SagaAlertSink.noop());
  }

  private DurableSagaExecutor executorAt(Instant now, SagaRetryPolicy policy, SagaAlertSink sink) {
    return new DurableSagaExecutor(store, policy, sink, Clock.fixed(now, ZoneOffset.UTC));
  }

  private static SagaDefinition.Step step(String name, int seq, SagaStepHandler action) {
    return new SagaDefinition.Step(name, seq, action, null);
  }
}
