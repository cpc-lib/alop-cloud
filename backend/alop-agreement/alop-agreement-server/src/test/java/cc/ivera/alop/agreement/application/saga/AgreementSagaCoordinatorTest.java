package cc.ivera.alop.agreement.application.saga;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import cc.ivera.alop.agreement.domain.saga.AgreementSignSaga;
import cc.ivera.alop.agreement.domain.saga.ResourceTransferSaga;
import cc.ivera.alop.agreement.support.InMemoryAgreementRepositories;
import cc.ivera.alop.framework.saga.DurableSagaExecutor;
import cc.ivera.alop.framework.saga.JdbcSagaStore;
import cc.ivera.alop.framework.saga.SagaAlertSink;
import cc.ivera.alop.framework.saga.SagaInstance;
import cc.ivera.alop.framework.saga.SagaRecoveryJob;
import cc.ivera.alop.framework.saga.SagaRetryPolicy;
import cc.ivera.alop.framework.saga.SagaStatus;
import cc.ivera.alop.framework.saga.SagaStepRecord;
import cc.ivera.alop.framework.saga.SagaStepResult;
import cc.ivera.alop.framework.saga.SagaStepStatus;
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

class AgreementSagaCoordinatorTest {

  private static final Instant NOW = Instant.parse("2025-12-01T00:00:00Z");

  private JdbcDataSource dataSource;
  private JdbcSagaStore sagaStore;
  private List<String> alerts;
  private InMemoryAgreementRepositories repos;
  private AgreementSignSagaCoordinator signCoordinator;
  private ResourceTransferSagaCoordinator transferCoordinator;
  private FakeReservationPort port;
  private final AtomicLong ids = new AtomicLong(500);

  @BeforeEach
  void setUp() throws Exception {
    dataSource = new JdbcDataSource();
    dataSource.setURL("jdbc:h2:mem:agr_saga_"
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
    sagaStore = new JdbcSagaStore(ids::incrementAndGet, Clock.fixed(NOW, ZoneOffset.UTC));
    alerts = new ArrayList<>();
    SagaAlertSink sink = (saga, reason) -> alerts.add(saga.sagaKey() + ":" + reason);
    DurableSagaExecutor executor = new DurableSagaExecutor(
        sagaStore, new SagaRetryPolicy(10, 3), sink, Clock.fixed(NOW, ZoneOffset.UTC));

    repos = new InMemoryAgreementRepositories();
    port = new FakeReservationPort();
    signCoordinator = new AgreementSignSagaCoordinator(
        repos.signSagas, port, ids::incrementAndGet, dataSource, sagaStore, executor);
    transferCoordinator = new ResourceTransferSagaCoordinator(
        repos.transferSagas, ids::incrementAndGet, dataSource, sagaStore, executor);
  }

  @Test
  void signSagaStartsIdempotentlyAndCommitsAssetThenLocal() {
    AgreementSignSaga saga = signCoordinator.startOrResume(100L, 10L, 20L, "req-1", NOW);
    AgreementSignSaga again = signCoordinator.startOrResume(100L, 10L, 20L, "req-1", NOW);
    assertEquals(saga.id(), again.id());
    assertEquals(1, repos.signSagas.rows.size());

    port.commitResult = ReservationCommitPort.Result.COMMITTED;
    saga = signCoordinator.advance(saga, NOW);
    assertEquals(AgreementSignSaga.Status.ASSET_COMMITTED, saga.status());
    assertEquals(1, port.commitCalls.get());

    assertTrue(signCoordinator.commitLocalSign(saga, () -> {}, NOW));
    assertEquals(AgreementSignSaga.Status.SIGNED, saga.status());
    assertEquals(0, port.releaseCalls.get());
    assertEquals(SagaStatus.COMPLETED, signCoordinator.findDurableSaga(100L, "req-1").orElseThrow().status());
  }

  @Test
  void unknownAssetOutcomeQueriesInsteadOfBlindRetryAndParksInManualIntervention() throws Exception {
    AgreementSignSaga saga = signCoordinator.startOrResume(100L, 10L, 20L, "req-2", NOW);
    port.commitResult = ReservationCommitPort.Result.UNKNOWN;
    saga = signCoordinator.advance(saga, NOW);
    assertEquals(AgreementSignSaga.Status.ASSET_COMMIT_UNKNOWN, saga.status());
    assertEquals(1, port.commitCalls.get());
    assertEquals(SagaStatus.MANUAL_INTERVENTION,
        signCoordinator.findDurableSaga(100L, "req-2").orElseThrow().status());

    // Recovery job must NEVER blind-retry a MANUAL_INTERVENTION saga.
    SagaRecoveryJob recoveryJob = new SagaRecoveryJob(
        sagaStore,
        new DurableSagaExecutor(sagaStore, new SagaRetryPolicy(10, 3), SagaAlertSink.noop(),
            Clock.fixed(NOW.plusSeconds(120), ZoneOffset.UTC)),
        SagaRecoveryJob.registry(signCoordinator.recoveryDefinition()),
        SagaAlertSink.noop(),
        Clock.fixed(NOW.plusSeconds(120), ZoneOffset.UTC),
        60);
    try (Connection conn = dataSource.getConnection()) {
      assertEquals(0, recoveryJob.runOnce(conn, 10).claimed());
    }

    port.queryResult = ReservationCommitPort.Result.UNKNOWN;
    saga = signCoordinator.advance(saga, NOW);
    assertEquals(AgreementSignSaga.Status.ASSET_COMMIT_UNKNOWN, saga.status());
    assertEquals(1, port.commitCalls.get());
    assertEquals(1, port.queryCalls.get());

    port.queryResult = ReservationCommitPort.Result.COMMITTED;
    saga = signCoordinator.advance(saga, NOW);
    assertEquals(AgreementSignSaga.Status.ASSET_COMMITTED, saga.status());
    assertEquals(1, port.commitCalls.get());
    assertEquals(2, port.queryCalls.get());
  }

  @Test
  void assetCommitFailureMarksSagaFailed() {
    AgreementSignSaga saga = signCoordinator.startOrResume(100L, 10L, 20L, "req-3", NOW);
    port.commitResult = ReservationCommitPort.Result.FAILED;
    saga = signCoordinator.advance(saga, NOW);
    assertEquals(AgreementSignSaga.Status.FAILED, saga.status());
    assertEquals(0, port.releaseCalls.get());
  }

  @Test
  void localCommitFailureCompensatesWithIdempotentReleaseAndReleaseFailureParks() {
    AgreementSignSaga saga = signCoordinator.startOrResume(100L, 10L, 20L, "req-4", NOW);
    port.commitResult = ReservationCommitPort.Result.COMMITTED;
    saga = signCoordinator.advance(saga, NOW);
    boolean committed = signCoordinator.commitLocalSign(
        saga, () -> { throw new IllegalStateException("local db failure"); }, NOW);
    assertFalse(committed);
    assertEquals(AgreementSignSaga.Status.COMPENSATED, saga.status());
    assertEquals("local db failure", saga.lastError());
    assertEquals(1, port.releaseCalls.get());
    assertEquals("req-4", port.lastReleaseRequestId);
    assertEquals(SagaStatus.COMPENSATED,
        signCoordinator.findDurableSaga(100L, "req-4").orElseThrow().status());

    // Release failure during compensation parks in MANUAL_INTERVENTION + alert.
    port.failRelease = true;
    AgreementSignSaga saga2 = signCoordinator.startOrResume(100L, 11L, 21L, "req-4-fail", NOW);
    saga2 = signCoordinator.advance(saga2, NOW);
    boolean committed2 = signCoordinator.commitLocalSign(
        saga2, () -> { throw new IllegalStateException("local db failure"); }, NOW);
    assertFalse(committed2);
    assertEquals(SagaStatus.MANUAL_INTERVENTION,
        signCoordinator.findDurableSaga(100L, "req-4-fail").orElseThrow().status());
    assertEquals(1, alerts.size());
  }

  @Test
  void signRecoveryJobCompensatesOrphanedAssetCommitAfterLeaseExpiry() throws Exception {
    // Simulate crash right after Step 1 (commit_asset_reservation) committed SUCCEEDED.
    AgreementSignSaga domain = signCoordinator.startOrResume(100L, 12L, 22L, "req-orphan", NOW);
    port.commitResult = ReservationCommitPort.Result.COMMITTED;
    signCoordinator.advance(domain, NOW);

    try (Connection conn = dataSource.getConnection()) {
      // Worker A acquires lease; Worker B must be mutually excluded.
      assertEquals(1, sagaStore.claimDue(conn, "worker-a", NOW, NOW.plusSeconds(60), 10).size());
      assertTrue(sagaStore.claimDue(conn, "worker-b", NOW.plusSeconds(10), NOW.plusSeconds(70), 10).isEmpty());

      // After lease expires, recovery job skips Step 1 and compensates orphaned asset reservation.
      SagaRecoveryJob recoveryJob = new SagaRecoveryJob(
          sagaStore,
          new DurableSagaExecutor(sagaStore, new SagaRetryPolicy(10, 3), SagaAlertSink.noop(),
              Clock.fixed(NOW.plusSeconds(90), ZoneOffset.UTC)),
          SagaRecoveryJob.registry(signCoordinator.recoveryDefinition()),
          SagaAlertSink.noop(),
          Clock.fixed(NOW.plusSeconds(90), ZoneOffset.UTC),
          60);
      SagaRecoveryJob.Outcome outcome = recoveryJob.runOnce(conn, 10);
      assertEquals(1, outcome.claimed());
      assertEquals(1, outcome.driven());
      assertEquals(1, outcome.leaseExpired());
    }

    assertEquals(1, port.releaseCalls.get());
    assertEquals("req-orphan", port.lastReleaseRequestId);
    assertEquals(SagaStatus.COMPENSATED,
        signCoordinator.findDurableSaga(100L, "req-orphan").orElseThrow().status());
  }

  @Test
  void transferSagaCommitsTargetExecutesOrderedStepsAndSupportsDurableResumeAndCompensation() throws Exception {
    ResourceTransferSaga saga = transferCoordinator.start(100L, 30L, 10L, 300L, 301L, NOW);
    assertEquals(saga.id(), transferCoordinator.start(100L, 30L, 10L, 300L, 301L, NOW).id());

    assertTrue(transferCoordinator.commitTarget(saga, () -> {}, NOW));
    assertEquals(ResourceTransferSaga.Status.TARGET_COMMITTED, saga.status());
    List<String> steps = new ArrayList<>();
    assertTrue(transferCoordinator.moveOutSource(saga, false, () -> steps.add("SOURCE_OUT"), NOW));
    transferCoordinator.completeRemaining(
        saga, () -> steps.add("TARGET_IN"), () -> steps.add("OCCUPANCY"),
        () -> steps.add("BILLING"), NOW);
    assertEquals(List.of("SOURCE_OUT", "TARGET_IN", "OCCUPANCY", "BILLING"), steps);
    assertEquals(ResourceTransferSaga.Status.COMPLETED, saga.status());
    assertTrue(saga.sourceReleased());
    assertEquals(SagaStatus.COMPLETED,
        transferCoordinator.findDurableSaga(100L, 30L).orElseThrow().status());

    // Durable crash resume + reverse compensation on executeTransfer.
    List<String> executed = new ArrayList<>();
    List<String> compensated = new ArrayList<>();
    AtomicInteger moveInAttempts = new AtomicInteger();
    ResourceTransferSagaCoordinator.TransferPayload payload =
        new ResourceTransferSagaCoordinator.TransferPayload(100L, 32L, 10L, 300L, 301L);
    ResourceTransferSagaCoordinator.TransferStepHandler flaky = (step, ctx) -> {
      executed.add(step);
      if (ResourceTransferSagaCoordinator.STEP_MOVE_IN_TARGET.equals(step)
          && moveInAttempts.incrementAndGet() == 1) {
        return SagaStepResult.retryableFailure("target lock timeout");
      }
      return SagaStepResult.completed();
    };
    SagaInstance waiting = transferCoordinator.executeTransfer(payload, flaky, (s, c) -> compensated.add(s));
    assertEquals(SagaStatus.RETRY_WAIT, waiting.status());

    SagaRecoveryJob recoveryJob = new SagaRecoveryJob(
        sagaStore,
        new DurableSagaExecutor(sagaStore, new SagaRetryPolicy(10, 3), SagaAlertSink.noop(),
            Clock.fixed(NOW.plusSeconds(30), ZoneOffset.UTC)),
        SagaRecoveryJob.registry(transferCoordinator.recoveryDefinition(flaky, (s, c) -> compensated.add(s))),
        SagaAlertSink.noop(),
        Clock.fixed(NOW.plusSeconds(30), ZoneOffset.UTC),
        60);
    try (Connection conn = dataSource.getConnection()) {
      SagaRecoveryJob.Outcome outcome = recoveryJob.runOnce(conn, 10);
      assertEquals(1, outcome.claimed());
      assertEquals(1, outcome.driven());
      List<SagaStepRecord> persisted = sagaStore.findSteps(conn, 100L, waiting.id());
      assertEquals(5, persisted.size());
      assertTrue(persisted.stream().allMatch(s -> s.status() == SagaStepStatus.SUCCEEDED));
    }
    // Step 1 and Step 2 were settled and never re-run.
    assertEquals(List.of(
        ResourceTransferSagaCoordinator.STEP_COMMIT_TARGET,
        ResourceTransferSagaCoordinator.STEP_MOVE_OUT_SOURCE,
        ResourceTransferSagaCoordinator.STEP_MOVE_IN_TARGET,
        ResourceTransferSagaCoordinator.STEP_MOVE_IN_TARGET,
        ResourceTransferSagaCoordinator.STEP_SWITCH_OCCUPANCY,
        ResourceTransferSagaCoordinator.STEP_ADJUST_BILLING), executed);

    // Reverse compensation on rejected transfer step.
    ResourceTransferSagaCoordinator.TransferPayload compPayload =
        new ResourceTransferSagaCoordinator.TransferPayload(100L, 33L, 10L, 300L, 301L);
    SagaInstance comp = transferCoordinator.executeTransfer(
        compPayload,
        (step, ctx) -> ResourceTransferSagaCoordinator.STEP_MOVE_IN_TARGET.equals(step)
            ? SagaStepResult.compensate("TARGET_UNAVAILABLE")
            : SagaStepResult.completed(),
        (step, ctx) -> compensated.add(step));
    assertEquals(SagaStatus.COMPENSATED, comp.status());
    assertEquals(List.of(
        ResourceTransferSagaCoordinator.STEP_MOVE_OUT_SOURCE,
        ResourceTransferSagaCoordinator.STEP_COMMIT_TARGET), compensated);
  }

  @Test
  void transferSagaFailureKeepsSourceUntouched() {
    ResourceTransferSaga saga = transferCoordinator.start(100L, 31L, 10L, 300L, 301L, NOW);
    assertFalse(transferCoordinator.commitTarget(
        saga, () -> { throw new IllegalStateException("target conflict"); }, NOW));
    assertEquals(ResourceTransferSaga.Status.FAILED, saga.status());
    assertFalse(saga.sourceReleased());
    AtomicInteger sourceCalls = new AtomicInteger();
    assertFalse(transferCoordinator.moveOutSource(saga, false, sourceCalls::incrementAndGet, NOW));
    assertEquals(0, sourceCalls.get());
  }

  private static final class FakeReservationPort implements ReservationCommitPort {
    Result commitResult = Result.COMMITTED;
    Result queryResult = Result.UNKNOWN;
    boolean failRelease = false;
    final AtomicInteger commitCalls = new AtomicInteger();
    final AtomicInteger queryCalls = new AtomicInteger();
    final AtomicInteger releaseCalls = new AtomicInteger();
    String lastReleaseRequestId;

    @Override public Result commitReservation(long tenantId, long reservationId, long agreementId, String requestId) {
      commitCalls.incrementAndGet();
      return commitResult;
    }
    @Override public Result queryCommitStatus(long tenantId, long reservationId, String requestId) {
      queryCalls.incrementAndGet();
      return queryResult;
    }
    @Override public void releaseCommittedReservation(long tenantId, long reservationId, String requestId) {
      if (failRelease) {
        throw new IllegalStateException("release rejected");
      }
      releaseCalls.incrementAndGet();
      lastReleaseRequestId = requestId;
    }
  }
}
