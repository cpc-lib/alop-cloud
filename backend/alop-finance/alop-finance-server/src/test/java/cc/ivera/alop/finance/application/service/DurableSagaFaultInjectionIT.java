package cc.ivera.alop.finance.application.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import cc.ivera.alop.finance.api.enums.RefundReservationStatus;
import cc.ivera.alop.finance.application.saga.PaymentRefundPort;
import cc.ivera.alop.finance.application.saga.RefundReservationSagaCoordinator;
import cc.ivera.alop.finance.domain.refundreservation.RefundAmountReservation;
import cc.ivera.alop.finance.domain.refundreservation.RefundReservationTarget;
import cc.ivera.alop.finance.domain.repository.RefundReservationRepository;
import cc.ivera.alop.finance.infrastructure.persistence.mapper.ReconciliationCenterMapper;
import cc.ivera.alop.finance.infrastructure.persistence.repository.MybatisFinanceRepository;
import cc.ivera.alop.framework.mybatis.MybatisSqlSessionFactoryHelper;
import cc.ivera.alop.framework.saga.DurableSagaExecutor;
import cc.ivera.alop.framework.saga.JdbcSagaStore;
import cc.ivera.alop.framework.saga.SagaAlertSink;
import cc.ivera.alop.framework.saga.SagaInstance;
import cc.ivera.alop.framework.saga.SagaRecoveryJob;
import cc.ivera.alop.framework.saga.SagaRetryPolicy;
import cc.ivera.alop.framework.saga.SagaStatus;
import cc.ivera.alop.framework.saga.SagaStepRecord;
import cc.ivera.alop.framework.saga.SagaStepStatus;
import com.mysql.cj.jdbc.MysqlDataSource;
import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.Statement;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import org.apache.ibatis.session.SqlSessionFactory;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

/**
 * Real MySQL 8.4 durable Saga fault-injection IT covering:
 * 1) Crash/failure mid-flight -> durable resume via SagaRecoveryJob without re-running SUCCEEDED step;
 * 2) UNKNOWN payment outcome -> MANUAL_INTERVENTION parking, zero blind retry, Reconciliation Center
 *    discrepancy detection & agreement close-readiness blocking;
 * 3) Running-lease mutual exclusion & crashed-worker expired-lease takeover.
 */
class DurableSagaFaultInjectionIT {

  private static final Instant T0 = Instant.parse("2026-12-29T08:00:00Z");

  private static MysqlDataSource requireMysql() {
    String jdbcUrl = System.getProperty("alop.mysql.jdbcUrl");
    String password = System.getProperty("alop.mysql.password");
    Assumptions.assumeTrue(
        jdbcUrl != null && !jdbcUrl.isBlank(),
        "Requires Docker MySQL system properties (-Dalop.mysql.jdbcUrl)");
    MysqlDataSource ds = new MysqlDataSource();
    ds.setURL(jdbcUrl);
    ds.setUser("root");
    ds.setPassword(password);
    return ds;
  }

  private static void cleanTenant(MysqlDataSource ds, long tenantId) throws Exception {
    try (Connection conn = ds.getConnection(); Statement st = conn.createStatement()) {
      st.execute("DELETE FROM saga_step WHERE tenant_id = " + tenantId);
      st.execute("DELETE FROM saga_instance WHERE tenant_id = " + tenantId);
      st.execute("DELETE FROM refund_reservation_target WHERE tenant_id = " + tenantId);
      st.execute("DELETE FROM refund_amount_reservation WHERE tenant_id = " + tenantId);
      st.execute("DELETE FROM reconciliation_exception WHERE tenant_id = " + tenantId);
    }
  }

  private static RefundAmountReservation newReservation(
      long id, long tenantId, String reservationNo, String refundRequestId, BigDecimal amount) {
    return RefundAmountReservation.reserve(
        id,
        tenantId,
        reservationNo,
        refundRequestId,
        77001L,
        77002L,
        1001L,
        "CNY",
        amount,
        amount,
        T0.plusSeconds(7200),
        List.of(new RefundReservationTarget("ALLOCATION", 77003L, amount)));
  }

  @Test
  void crashMidApplyResumesOnRealMysqlWithoutReQueryingPayment() throws Exception {
    MysqlDataSource ds = requireMysql();
    long tenantId = 8811L;
    cleanTenant(ds, tenantId);

    AtomicLong ids = new AtomicLong(8811000L);
    MybatisFinanceRepository realRepo = new MybatisFinanceRepository(ds, ids::incrementAndGet);
    realRepo.save(newReservation(881101L, tenantId, "RR-IT-RESUME", "req-it-resume", new BigDecimal("250.00")));

    // Fault-injected decorator: throws once during Step 2 save to simulate crash/lock-conflict after Step 1 succeeded.
    AtomicInteger remainingSaveFaults = new AtomicInteger(1);
    RefundReservationRepository faultyRepo = new RefundReservationRepository() {
      @Override
      public Optional<RefundAmountReservation> findByNo(long tId, String reservationNo) {
        return realRepo.findByNo(tId, reservationNo);
      }

      @Override
      public Optional<RefundAmountReservation> findByRequestId(long tId, String refundRequestId) {
        return realRepo.findByRequestId(tId, refundRequestId);
      }

      @Override
      public void save(RefundAmountReservation reservation) {
        if (remainingSaveFaults.getAndDecrement() > 0) {
          throw new IllegalStateException("Injected DB crash during Step 2 apply_reservation_outcome");
        }
        realRepo.save(reservation);
      }
    };

    AtomicInteger queryCalls = new AtomicInteger();
    PaymentRefundPort paymentPort = (tId, reqId) -> {
      queryCalls.incrementAndGet();
      return PaymentRefundPort.Outcome.CONFIRMED;
    };

    JdbcSagaStore storeT0 = new JdbcSagaStore(ids::incrementAndGet, Clock.fixed(T0, ZoneOffset.UTC));
    DurableSagaExecutor execT0 = new DurableSagaExecutor(
        storeT0, new SagaRetryPolicy(10, 3), SagaAlertSink.noop(), Clock.fixed(T0, ZoneOffset.UTC));
    RefundReservationSagaCoordinator worker1 =
        new RefundReservationSagaCoordinator(faultyRepo, paymentPort, ds, storeT0, execT0);

    RefundAmountReservation afterCrash = worker1.advance(tenantId, "req-it-resume").orElseThrow();
    assertEquals(RefundReservationStatus.RESERVED, afterCrash.status);
    assertEquals(1, queryCalls.get());
    SagaInstance waiting = worker1.findSaga(tenantId, "req-it-resume").orElseThrow();
    assertEquals(SagaStatus.RETRY_WAIT, waiting.status());

    // Worker 2 wakes up after backoff on real MySQL and completes Step 2 without re-calling Step 1.
    Clock clockT1 = Clock.fixed(T0.plusSeconds(30), ZoneOffset.UTC);
    JdbcSagaStore storeT1 = new JdbcSagaStore(ids::incrementAndGet, clockT1);
    DurableSagaExecutor execT1 = new DurableSagaExecutor(
        storeT1, new SagaRetryPolicy(10, 3), SagaAlertSink.noop(), clockT1);
    RefundReservationSagaCoordinator worker2 =
        new RefundReservationSagaCoordinator(realRepo, paymentPort, ds, storeT1, execT1);
    SagaRecoveryJob recoveryJob = new SagaRecoveryJob(
        storeT1, execT1, SagaRecoveryJob.registry(worker2.sagaDefinition()),
        SagaAlertSink.noop(), clockT1, 60);

    try (Connection conn = ds.getConnection()) {
      SagaRecoveryJob.Outcome outcome = recoveryJob.runOnce(conn, 20);
      assertEquals(1, outcome.claimed());
      assertEquals(1, outcome.driven());
      assertEquals(0, outcome.parked());

      List<SagaStepRecord> steps = storeT1.findSteps(conn, tenantId, waiting.id());
      assertEquals(2, steps.size());
      assertEquals(SagaStepStatus.SUCCEEDED, steps.get(0).status());
      assertEquals(1, steps.get(0).attemptCount(), "Step 1 must NOT re-execute on resume");
      assertEquals(SagaStepStatus.SUCCEEDED, steps.get(1).status());
      assertEquals(2, steps.get(1).attemptCount());
    }

    assertEquals(1, queryCalls.get());
    assertEquals(SagaStatus.COMPLETED, worker2.findSaga(tenantId, "req-it-resume").orElseThrow().status());
    assertEquals(
        RefundReservationStatus.CONFIRMED,
        realRepo.findByRequestId(tenantId, "req-it-resume").orElseThrow().status);
  }

  @Test
  void unknownOutcomeParksForeverAndTriggersReconciliationDiscrepancyAndCloseGate() throws Exception {
    MysqlDataSource ds = requireMysql();
    long tenantId = 8812L;
    cleanTenant(ds, tenantId);

    AtomicLong ids = new AtomicLong(8812000L);
    MybatisFinanceRepository realRepo = new MybatisFinanceRepository(ds, ids::incrementAndGet);
    realRepo.save(newReservation(881201L, tenantId, "RR-IT-UNK", "req-it-unknown", new BigDecimal("320.00")));
    // Age reservation created_at by 30 minutes so Reconciliation Center stale threshold (15m) detects it.
    try (Connection conn = ds.getConnection();
         PreparedStatement ps = conn.prepareStatement(
             "UPDATE refund_amount_reservation SET created_at = ? WHERE tenant_id = ? AND id = ?")) {
      ps.setTimestamp(1, Timestamp.from(T0.minusSeconds(1800)));
      ps.setLong(2, tenantId);
      ps.setLong(3, 881201L);
      assertEquals(1, ps.executeUpdate());
    }

    AtomicInteger queryCalls = new AtomicInteger();
    List<String> alerts = new ArrayList<>();
    PaymentRefundPort unknownPort = (tId, reqId) -> {
      queryCalls.incrementAndGet();
      return PaymentRefundPort.Outcome.UNKNOWN;
    };

    Clock clockT0 = Clock.fixed(T0, ZoneOffset.UTC);
    JdbcSagaStore store = new JdbcSagaStore(ids::incrementAndGet, clockT0);
    SagaAlertSink alertSink = (saga, reason) -> alerts.add(saga.sagaKey() + ":" + reason);
    DurableSagaExecutor executor = new DurableSagaExecutor(store, new SagaRetryPolicy(5, 3), alertSink, clockT0);
    RefundReservationSagaCoordinator coordinator =
        new RefundReservationSagaCoordinator(realRepo, unknownPort, ds, store, executor);

    RefundAmountReservation afterFirst = coordinator.advance(tenantId, "req-it-unknown").orElseThrow();
    assertEquals(RefundReservationStatus.RESERVED, afterFirst.status);
    assertEquals(SagaStatus.MANUAL_INTERVENTION,
        coordinator.findSaga(tenantId, "req-it-unknown").orElseThrow().status());
    assertEquals(1, queryCalls.get());
    assertEquals(1, alerts.size());

    // Subsequent advance and SagaRecoveryJob passes must NEVER blindly retry UNKNOWN.
    coordinator.advance(tenantId, "req-it-unknown");
    Clock clockLater = Clock.fixed(T0.plusSeconds(600), ZoneOffset.UTC);
    SagaRecoveryJob recoveryJob = new SagaRecoveryJob(
        new JdbcSagaStore(ids::incrementAndGet, clockLater),
        new DurableSagaExecutor(new JdbcSagaStore(ids::incrementAndGet, clockLater),
            new SagaRetryPolicy(5, 3), SagaAlertSink.noop(), clockLater),
        SagaRecoveryJob.registry(coordinator.sagaDefinition()),
        SagaAlertSink.noop(),
        clockLater,
        60);
    try (Connection conn = ds.getConnection()) {
      assertEquals(0, recoveryJob.runOnce(conn, 20).claimed());
    }
    assertEquals(1, queryCalls.get(), "UNKNOWN saga must never be blindly retried");
    assertEquals(
        RefundReservationStatus.RESERVED,
        realRepo.findByRequestId(tenantId, "req-it-unknown").orElseThrow().status);

    // Reconciliation Center detects both MANUAL_INTERVENTION + UNKNOWN step + parked refund reservation,
    // persists CRITICAL reconciliation_exception rows, and blocks agreement close readiness.
    SqlSessionFactory reconSsf = MybatisSqlSessionFactoryHelper.build(
        ds, List.of(ReconciliationCenterMapper.class), List.of("mapper/ReconciliationCenterMapper.xml"));
    ReconciliationCenterService recon = new ReconciliationCenterService(reconSsf, ids::incrementAndGet, clockT0);

    ReconciliationCenterService.SagaDiscrepancyReport preview = recon.getSagaDiscrepancyReport(tenantId, 15, 50);
    assertFalse(preview.healthy());
    assertEquals(1L, preview.manualInterventionCount());
    assertEquals(1L, preview.unknownStepCount());
    assertEquals(1L, preview.unreconciledRefundReservationCount());
    assertEquals("REFUND_RESERVATION_SAGA_PARKED",
        preview.unreconciledRefundReservations().get(0).discrepancyKind());

    ReconciliationCenterService.SagaDiscrepancyReport persisted =
        recon.reconcileSagaDiscrepancies(tenantId, 15, 50);
    assertTrue(persisted.recordedExceptionNos().size() >= 2);

    ReconciliationCenterService.AgreementCloseReadiness gate =
        recon.checkAgreementCloseReadiness(tenantId, 999888L);
    assertFalse(gate.ready());
    assertTrue(gate.blockers().contains("OPEN_CRITICAL_RECONCILIATION_EXCEPTIONS"));
  }

  @Test
  void liveLeaseBlocksConcurrentWorkerAndExpiredLeaseIsStolenAfterCrash() throws Exception {
    MysqlDataSource ds = requireMysql();
    long tenantId = 8813L;
    cleanTenant(ds, tenantId);

    AtomicLong ids = new AtomicLong(8813000L);
    MybatisFinanceRepository realRepo = new MybatisFinanceRepository(ds, ids::incrementAndGet);
    realRepo.save(newReservation(881301L, tenantId, "RR-IT-LEASE", "req-it-lease", new BigDecimal("180.00")));

    // Insert a RUNNING saga held by a crashed worker with lease expiring at T0 + 60s.
    String payload = "{\"tenantId\":" + tenantId
        + ",\"refundRequestId\":\"req-it-lease\""
        + ",\"reservationNo\":\"RR-IT-LEASE\""
        + ",\"resolvedOutcome\":null}";
    Clock clockT0 = Clock.fixed(T0, ZoneOffset.UTC);
    JdbcSagaStore storeT0 = new JdbcSagaStore(ids::incrementAndGet, clockT0);
    try (Connection conn = ds.getConnection()) {
      SagaInstance created = storeT0.createIfAbsent(
          conn, tenantId, RefundReservationSagaCoordinator.SAGA_TYPE, "req-it-lease", payload, T0);
      // Acquire lease for worker-crashed until T0 + 60s via explicit CAS update simulating live execution.
      try (PreparedStatement ps = conn.prepareStatement(
          "UPDATE saga_instance SET status = 'RUNNING', claim_token = 'worker-crashed', "
              + "lease_until = ?, version = version + 1 WHERE tenant_id = ? AND id = ?")) {
        ps.setTimestamp(1, Timestamp.from(T0.plusSeconds(60)));
        ps.setLong(2, tenantId);
        ps.setLong(3, created.id());
        assertEquals(1, ps.executeUpdate());
      }

      // While lease is live (T0 + 20s), worker-b MUST NOT steal the saga.
      List<SagaInstance> stolenEarly = storeT0.claimDue(
          conn, "worker-b", T0.plusSeconds(20), T0.plusSeconds(80), 20);
      assertTrue(stolenEarly.isEmpty(), "Live lease must exclude concurrent recovery workers");

      // After lease expiry (T0 + 90s), worker-b's SagaRecoveryJob takes over and completes the saga.
      Clock clockExpired = Clock.fixed(T0.plusSeconds(90), ZoneOffset.UTC);
      JdbcSagaStore storeExpired = new JdbcSagaStore(ids::incrementAndGet, clockExpired);
      DurableSagaExecutor execExpired = new DurableSagaExecutor(
          storeExpired, new SagaRetryPolicy(10, 3), SagaAlertSink.noop(), clockExpired);
      RefundReservationSagaCoordinator coordinator = new RefundReservationSagaCoordinator(
          realRepo, (tId, reqId) -> PaymentRefundPort.Outcome.CONFIRMED, ds, storeExpired, execExpired);
      SagaRecoveryJob recoveryJob = new SagaRecoveryJob(
          storeExpired, execExpired, SagaRecoveryJob.registry(coordinator.sagaDefinition()),
          SagaAlertSink.noop(), clockExpired, 60);

      SagaRecoveryJob.Outcome outcome = recoveryJob.runOnce(conn, 20);
      assertEquals(1, outcome.claimed());
      assertEquals(1, outcome.leaseExpired(), "Expired RUNNING lease must be counted as leaseExpired takeover");
      assertEquals(1, outcome.driven());
      assertEquals(SagaStatus.COMPLETED,
          storeExpired.findByKey(conn, tenantId, RefundReservationSagaCoordinator.SAGA_TYPE, "req-it-lease")
              .orElseThrow().status());
    }

    assertEquals(
        RefundReservationStatus.CONFIRMED,
        realRepo.findByRequestId(tenantId, "req-it-lease").orElseThrow().status);
  }

  @Test
  void concurrentAdvanceExecutesExternalQueryStrictlyOnceUnderClaimTokenFencingOnMysql84() throws Exception {
    MysqlDataSource ds = requireMysql();
    long tenantId = 8814L;
    cleanTenant(ds, tenantId);

    AtomicLong ids = new AtomicLong(8814000L);
    MybatisFinanceRepository realRepo = new MybatisFinanceRepository(ds, ids::incrementAndGet);
    realRepo.save(newReservation(881401L, tenantId, "RR-IT-FENCE", "req-it-fence", new BigDecimal("420.00")));

    AtomicInteger queryCalls = new AtomicInteger();
    PaymentRefundPort slowConfirmedPort = (tId, reqId) -> {
      queryCalls.incrementAndGet();
      try {
        Thread.sleep(60L);
      } catch (InterruptedException e) {
        Thread.currentThread().interrupt();
      }
      return PaymentRefundPort.Outcome.CONFIRMED;
    };

    Clock fixedClock = Clock.fixed(T0, ZoneOffset.UTC);
    int threads = 8;
    ExecutorService pool = Executors.newFixedThreadPool(threads);
    CountDownLatch ready = new CountDownLatch(threads);
    CountDownLatch go = new CountDownLatch(1);
    AtomicInteger errors = new AtomicInteger();
    List<Future<?>> futures = new ArrayList<>();
    for (int i = 0; i < threads; i++) {
      futures.add(pool.submit(() -> {
        JdbcSagaStore store = new JdbcSagaStore(ids::incrementAndGet, fixedClock);
        DurableSagaExecutor exec = new DurableSagaExecutor(
            store, new SagaRetryPolicy(10, 3), SagaAlertSink.noop(), fixedClock);
        RefundReservationSagaCoordinator coord =
            new RefundReservationSagaCoordinator(realRepo, slowConfirmedPort, ds, store, exec);
        ready.countDown();
        try {
          go.await();
          coord.advance(tenantId, "req-it-fence");
        } catch (Exception ex) {
          errors.incrementAndGet();
        }
      }));
    }
    ready.await();
    go.countDown();
    for (Future<?> f : futures) {
      f.get();
    }
    pool.shutdown();

    assertEquals(0, errors.get(), "Zero unhandled exceptions under 8-thread Saga advance race");
    assertEquals(1, queryCalls.get(),
        "Atomic initial claim + claim_token fencing must execute Step 1 external query strictly once");
    assertEquals(
        RefundReservationStatus.CONFIRMED,
        realRepo.findByRequestId(tenantId, "req-it-fence").orElseThrow().status);
    JdbcSagaStore verifyStore = new JdbcSagaStore(ids::incrementAndGet, fixedClock);
    try (Connection conn = ds.getConnection()) {
      assertEquals(SagaStatus.COMPLETED,
          verifyStore.findByKey(conn, tenantId, RefundReservationSagaCoordinator.SAGA_TYPE, "req-it-fence")
              .orElseThrow().status());
    }
  }
}
