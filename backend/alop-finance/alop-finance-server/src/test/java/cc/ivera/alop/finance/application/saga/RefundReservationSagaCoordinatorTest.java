package cc.ivera.alop.finance.application.saga;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import cc.ivera.alop.finance.api.enums.RefundReservationStatus;
import cc.ivera.alop.finance.domain.refundreservation.RefundAmountReservation;
import cc.ivera.alop.finance.domain.refundreservation.RefundReservationTarget;
import cc.ivera.alop.finance.domain.repository.RefundReservationRepository;
import cc.ivera.alop.framework.saga.DurableSagaExecutor;
import cc.ivera.alop.framework.saga.JdbcSagaStore;
import cc.ivera.alop.framework.saga.SagaAlertSink;
import cc.ivera.alop.framework.saga.SagaInstance;
import cc.ivera.alop.framework.saga.SagaRecoveryJob;
import cc.ivera.alop.framework.saga.SagaRetryPolicy;
import cc.ivera.alop.framework.saga.SagaStatus;
import cc.ivera.alop.framework.saga.SagaStepRecord;
import cc.ivera.alop.framework.saga.SagaStepStatus;
import java.io.InputStream;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.Statement;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class RefundReservationSagaCoordinatorTest {

  private static final Instant T0 = Instant.parse("2026-12-29T06:00:00Z");

  private JdbcDataSource dataSource;
  private final AtomicLong ids = new AtomicLong(7000L);
  private JdbcSagaStore sagaStore;
  private List<String> alerts;

  static final class FlakyReservationRepository implements RefundReservationRepository {
    private final Map<String, RefundAmountReservation> byRequest = new HashMap<>();
    private final Map<String, RefundAmountReservation> byNo = new HashMap<>();
    int failSaveTimes = 0;

    @Override
    public Optional<RefundAmountReservation> findByNo(long tenantId, String reservationNo) {
      return Optional.ofNullable(byNo.get(tenantId + ":" + reservationNo)).map(FlakyReservationRepository::copy);
    }

    @Override
    public Optional<RefundAmountReservation> findByRequestId(long tenantId, String refundRequestId) {
      return Optional.ofNullable(byRequest.get(tenantId + ":" + refundRequestId)).map(FlakyReservationRepository::copy);
    }

    @Override
    public void save(RefundAmountReservation reservation) {
      if (failSaveTimes > 0) {
        failSaveTimes--;
        throw new IllegalStateException("optimistic lock conflict during save");
      }
      RefundAmountReservation snapshot = copy(reservation);
      byRequest.put(snapshot.tenantId + ":" + snapshot.refundRequestId, snapshot);
      byNo.put(snapshot.tenantId + ":" + snapshot.reservationNo, snapshot);
    }

    private static RefundAmountReservation copy(RefundAmountReservation r) {
      return RefundAmountReservation.rehydrate(
          r.id, r.tenantId, r.reservationNo, r.refundRequestId, r.paymentOrderId,
          r.originalPaymentTransactionId, r.customerId, r.currency, r.requestedAmount,
          r.reservedAmount, r.confirmedAmount, r.status, r.expireAt, r.version, r.targets);
    }
  }

  @BeforeEach
  void setUp() throws Exception {
    dataSource = new JdbcDataSource();
    dataSource.setURL("jdbc:h2:mem:fin_saga_"
        + UUID.randomUUID().toString().replace("-", "") + ";MODE=MySQL;DB_CLOSE_DELAY=-1");
    String ddl;
    try (InputStream in = getClass().getResourceAsStream("/db/extensions/V101__durable_saga_tables.sql")) {
      ddl = new String(in.readAllBytes(), StandardCharsets.UTF_8);
    }
    try (Connection conn = dataSource.getConnection(); Statement st = conn.createStatement()) {
      for (String raw : ddl.split(";")) {
        String sql = raw.strip();
        if (!sql.isEmpty()) {
          st.execute(sql);
        }
      }
    }
    sagaStore = new JdbcSagaStore(ids::incrementAndGet, Clock.fixed(T0, ZoneOffset.UTC));
    alerts = new ArrayList<>();
  }

  private RefundReservationSagaCoordinator newCoordinator(
      RefundReservationRepository repo,
      PaymentRefundPort port,
      Instant at,
      SagaRetryPolicy retryPolicy) {
    SagaAlertSink sink = (saga, reason) -> alerts.add(saga.sagaKey() + ":" + reason);
    DurableSagaExecutor executor =
        new DurableSagaExecutor(sagaStore, retryPolicy, sink, Clock.fixed(at, ZoneOffset.UTC));
    return new RefundReservationSagaCoordinator(repo, port, dataSource, sagaStore, executor);
  }

  private static RefundAmountReservation reserved(long id, long tenantId, String no, String requestId) {
    return RefundAmountReservation.reserve(
        id, tenantId, no, requestId, 500L, 501L, 300L, "CNY",
        new BigDecimal("100.00"), new BigDecimal("100.00"), T0.plusSeconds(3600),
        List.of(new RefundReservationTarget("ALLOCATION", 77L, new BigDecimal("100.00"))));
  }

  @Test
  void crashMidApplyResumesViaRecoveryJobWithoutReQueryingPayment() throws Exception {
    FlakyReservationRepository repo = new FlakyReservationRepository();
    repo.save(reserved(1L, 10L, "RR-1", "req-resume"));
    repo.failSaveTimes = 1;

    AtomicInteger queryCalls = new AtomicInteger();
    PaymentRefundPort port = (tenantId, requestId) -> {
      queryCalls.incrementAndGet();
      return PaymentRefundPort.Outcome.CONFIRMED;
    };

    RefundReservationSagaCoordinator worker1 = newCoordinator(repo, port, T0, new SagaRetryPolicy(10, 3));
    RefundAmountReservation afterFirstAttempt = worker1.advance(10L, "req-resume").orElseThrow();
    assertEquals(RefundReservationStatus.RESERVED, afterFirstAttempt.status);
    assertEquals(1, queryCalls.get());

    SagaInstance waiting = worker1.findSaga(10L, "req-resume").orElseThrow();
    assertEquals(SagaStatus.RETRY_WAIT, waiting.status());

    // Recovery job runs on a new worker after backoff; Step 1 is already SUCCEEDED and must not re-run.
    RefundReservationSagaCoordinator worker2 =
        newCoordinator(repo, port, T0.plusSeconds(30), new SagaRetryPolicy(10, 3));
    SagaRecoveryJob recoveryJob = new SagaRecoveryJob(
        sagaStore,
        new DurableSagaExecutor(sagaStore, new SagaRetryPolicy(10, 3), SagaAlertSink.noop(),
            Clock.fixed(T0.plusSeconds(30), ZoneOffset.UTC)),
        SagaRecoveryJob.registry(worker2.sagaDefinition()),
        SagaAlertSink.noop(),
        Clock.fixed(T0.plusSeconds(30), ZoneOffset.UTC),
        60);

    try (Connection conn = dataSource.getConnection()) {
      SagaRecoveryJob.Outcome outcome = recoveryJob.runOnce(conn, 10);
      assertEquals(1, outcome.claimed());
      assertEquals(1, outcome.driven());
      assertEquals(0, outcome.parked());

      List<SagaStepRecord> steps = sagaStore.findSteps(conn, 10L, waiting.id());
      assertEquals(2, steps.size());
      assertEquals(SagaStepStatus.SUCCEEDED, steps.get(0).status());
      assertEquals(1, steps.get(0).attemptCount());
      assertEquals(SagaStepStatus.SUCCEEDED, steps.get(1).status());
      assertEquals(2, steps.get(1).attemptCount());
    }

    assertEquals(1, queryCalls.get()); // PaymentRefundPort was never called twice!
    assertEquals(RefundReservationStatus.CONFIRMED,
        repo.findByRequestId(10L, "req-resume").orElseThrow().status);
    assertEquals(SagaStatus.COMPLETED, worker2.findSaga(10L, "req-resume").orElseThrow().status());
  }

  @Test
  void unknownOutcomeParksInManualInterventionKeepsReservationAndNeverBlindRetries() throws Exception {
    FlakyReservationRepository repo = new FlakyReservationRepository();
    repo.save(reserved(2L, 10L, "RR-U", "req-unknown"));

    AtomicInteger queryCalls = new AtomicInteger();
    PaymentRefundPort port = (tenantId, requestId) -> {
      queryCalls.incrementAndGet();
      return PaymentRefundPort.Outcome.UNKNOWN;
    };

    RefundReservationSagaCoordinator coordinator =
        newCoordinator(repo, port, T0, new SagaRetryPolicy(5, 3));
    RefundAmountReservation afterFirst = coordinator.advance(10L, "req-unknown").orElseThrow();
    assertEquals(RefundReservationStatus.RESERVED, afterFirst.status);
    assertEquals(1, queryCalls.get());
    assertEquals(1, alerts.size());

    SagaInstance parked = coordinator.findSaga(10L, "req-unknown").orElseThrow();
    assertEquals(SagaStatus.MANUAL_INTERVENTION, parked.status());

    // Subsequent advance and recovery job must NEVER blind-retry UNKNOWN.
    assertEquals(RefundReservationStatus.RESERVED,
        coordinator.advance(10L, "req-unknown").orElseThrow().status);
    SagaRecoveryJob recoveryJob = new SagaRecoveryJob(
        sagaStore,
        new DurableSagaExecutor(sagaStore, new SagaRetryPolicy(5, 3), SagaAlertSink.noop(),
            Clock.fixed(T0.plusSeconds(300), ZoneOffset.UTC)),
        SagaRecoveryJob.registry(coordinator.sagaDefinition()),
        SagaAlertSink.noop(),
        Clock.fixed(T0.plusSeconds(300), ZoneOffset.UTC),
        60);
    try (Connection conn = dataSource.getConnection()) {
      assertEquals(0, recoveryJob.runOnce(conn, 10).claimed());
    }
    assertEquals(1, queryCalls.get());
  }

  @Test
  void compensationReleasesReservedSagaAndParksOnConfirmedReversalFailure() throws Exception {
    FlakyReservationRepository repo = new FlakyReservationRepository();
    repo.save(reserved(3L, 10L, "RR-COMP-OK", "req-comp-ok"));
    repo.save(reserved(4L, 10L, "RR-COMP-FAIL", "req-comp-fail"));

    // 1. Compensation succeeds when Step 1 ran and reservation is still RESERVED (Step 2 failed).
    repo.failSaveTimes = 1;
    RefundReservationSagaCoordinator coordinator = newCoordinator(
        repo, (tenantId, reqId) -> PaymentRefundPort.Outcome.CONFIRMED, T0, new SagaRetryPolicy(10, 3));
    coordinator.advance(10L, "req-comp-ok");
    assertEquals(RefundReservationStatus.RESERVED,
        repo.findByRequestId(10L, "req-comp-ok").orElseThrow().status);

    SagaInstance compensated = coordinator.compensate(10L, "req-comp-ok");
    assertEquals(SagaStatus.COMPENSATED, compensated.status());
    assertEquals(RefundReservationStatus.RELEASED,
        repo.findByRequestId(10L, "req-comp-ok").orElseThrow().status);

    // 2. Compensation fails on already CONFIRMED reservation -> MANUAL_INTERVENTION + alert.
    coordinator.advance(10L, "req-comp-fail");
    assertEquals(RefundReservationStatus.CONFIRMED,
        repo.findByRequestId(10L, "req-comp-fail").orElseThrow().status);

    SagaInstance parked = coordinator.compensate(10L, "req-comp-fail");
    assertEquals(SagaStatus.MANUAL_INTERVENTION, parked.status());
    assertEquals(1, alerts.size());
  }

  @Test
  void leasePreventsConcurrentRecoveryAndTenantsStayIsolated() throws Exception {
    FlakyReservationRepository repo = new FlakyReservationRepository();
    repo.save(reserved(5L, 10L, "RR-T10", "shared-req"));
    repo.save(reserved(6L, 20L, "RR-T20", "shared-req"));
    repo.failSaveTimes = 2;

    PaymentRefundPort port = (tenantId, requestId) ->
        tenantId == 10L ? PaymentRefundPort.Outcome.CONFIRMED : PaymentRefundPort.Outcome.FAILED;

    RefundReservationSagaCoordinator coordinator =
        newCoordinator(repo, port, T0, new SagaRetryPolicy(10, 3));
    coordinator.advance(10L, "shared-req");
    coordinator.advance(20L, "shared-req");

    try (Connection conn = dataSource.getConnection()) {
      // Worker A claims both due sagas at T0+20 with 60s lease; Worker B gets none.
      List<SagaInstance> workerAClaims =
          sagaStore.claimDue(conn, "worker-a", T0.plusSeconds(20), T0.plusSeconds(80), 10);
      assertEquals(2, workerAClaims.size());
      assertTrue(sagaStore.claimDue(conn, "worker-b", T0.plusSeconds(30), T0.plusSeconds(90), 10).isEmpty());

      // After lease expiry at T0+90, recovery job drives both isolated tenants to their distinct outcomes.
      SagaRecoveryJob recoveryJob = new SagaRecoveryJob(
          sagaStore,
          new DurableSagaExecutor(sagaStore, new SagaRetryPolicy(10, 3), SagaAlertSink.noop(),
              Clock.fixed(T0.plusSeconds(90), ZoneOffset.UTC)),
          SagaRecoveryJob.registry(coordinator.sagaDefinition()),
          SagaAlertSink.noop(),
          Clock.fixed(T0.plusSeconds(90), ZoneOffset.UTC),
          60);
      SagaRecoveryJob.Outcome outcome = recoveryJob.runOnce(conn, 10);
      assertEquals(2, outcome.claimed());
      assertEquals(2, outcome.driven());
    }

    assertEquals(RefundReservationStatus.CONFIRMED,
        repo.findByRequestId(10L, "shared-req").orElseThrow().status);
    assertEquals(RefundReservationStatus.RELEASED,
        repo.findByRequestId(20L, "shared-req").orElseThrow().status);
    assertFalse(coordinator.advance(30L, "shared-req").isPresent());
  }
}
