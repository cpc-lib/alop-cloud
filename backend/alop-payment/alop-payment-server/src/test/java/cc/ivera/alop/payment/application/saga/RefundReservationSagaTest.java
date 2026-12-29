package cc.ivera.alop.payment.application.saga;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import cc.ivera.alop.framework.saga.DurableSagaExecutor;
import cc.ivera.alop.framework.saga.JdbcSagaStore;
import cc.ivera.alop.framework.saga.SagaAlertSink;
import cc.ivera.alop.framework.saga.SagaInstance;
import cc.ivera.alop.framework.saga.SagaRecoveryJob;
import cc.ivera.alop.framework.saga.SagaRetryPolicy;
import cc.ivera.alop.framework.saga.SagaStatus;
import cc.ivera.alop.framework.saga.SagaStepRecord;
import cc.ivera.alop.framework.saga.SagaStepStatus;
import cc.ivera.alop.payment.api.enums.MerchantMode;
import cc.ivera.alop.payment.api.enums.PaymentChannel;
import cc.ivera.alop.payment.api.enums.PaymentMethod;
import cc.ivera.alop.payment.api.enums.PaymentOrderStatus;
import cc.ivera.alop.payment.api.enums.PaymentScene;
import cc.ivera.alop.payment.api.enums.PaymentTransactionStatus;
import cc.ivera.alop.payment.api.enums.ProviderResultType;
import cc.ivera.alop.payment.api.enums.RefundOrderStatus;
import cc.ivera.alop.payment.api.enums.StatusSource;
import cc.ivera.alop.payment.domain.merchantconfig.TenantPaymentMerchant;
import cc.ivera.alop.payment.domain.model.Money;
import cc.ivera.alop.payment.domain.model.PaymentDomainException;
import cc.ivera.alop.payment.domain.paymentattempt.PaymentAttempt;
import cc.ivera.alop.payment.domain.paymentorder.PaymentOrder;
import cc.ivera.alop.payment.domain.paymenttransaction.PaymentTransaction;
import cc.ivera.alop.payment.domain.policy.RefundApprovalPolicy;
import cc.ivera.alop.payment.domain.refund.RefundOrder;
import cc.ivera.alop.payment.domain.service.RefundDomainService;
import java.io.InputStream;
import java.math.BigDecimal;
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

class RefundReservationSagaTest {

  private static final Instant NOW = Instant.parse("2026-12-29T05:00:00Z");

  private JdbcDataSource dataSource;
  private final AtomicLong ids = new AtomicLong(5000L);
  private JdbcSagaStore sagaStore;
  private List<String> alerts;

  static final class RecordingFinancePort implements FinanceRefundReservationPort {
    final List<String> reserved = new ArrayList<>();
    final List<String> confirmed = new ArrayList<>();
    final List<String> released = new ArrayList<>();
    int failConfirmTimes = 0;
    boolean failRelease = false;

    @Override
    public String reserveRefundAmount(
        long tenantId, long paymentOrderId, Money refundAmount, String refundRequestId) {
      String reservationId = "RES-" + refundRequestId;
      reserved.add(reservationId);
      return reservationId;
    }

    @Override
    public void confirmRefundReservation(long tenantId, String reservationId, String refundNo) {
      if (failConfirmTimes > 0) {
        failConfirmTimes--;
        throw new IllegalStateException("finance confirm temporarily unavailable");
      }
      confirmed.add(reservationId);
    }

    @Override
    public void releaseRefundReservation(long tenantId, String reservationId, String reason) {
      if (failRelease) {
        throw new IllegalStateException("finance release rejected");
      }
      released.add(reservationId);
    }
  }

  @BeforeEach
  void setUp() throws Exception {
    dataSource = new JdbcDataSource();
    dataSource.setURL("jdbc:h2:mem:pay_saga_"
        + UUID.randomUUID().toString().replace("-", "") + ";MODE=MySQL;DB_CLOSE_DELAY=-1");
    String ddl;
    try (InputStream in = getClass().getResourceAsStream("/db/extensions/V102__durable_saga_tables.sql")) {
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
    sagaStore = new JdbcSagaStore(ids::incrementAndGet, Clock.fixed(NOW, ZoneOffset.UTC));
    alerts = new ArrayList<>();
  }

  private RefundReservationSaga newSaga(
      FinanceRefundReservationPort port, Instant at, SagaRetryPolicy retryPolicy) {
    SagaAlertSink sink = (saga, reason) -> alerts.add(saga.sagaKey() + ":" + reason);
    DurableSagaExecutor executor =
        new DurableSagaExecutor(sagaStore, retryPolicy, sink, Clock.fixed(at, ZoneOffset.UTC));
    return new RefundReservationSaga(
        port, new RefundDomainService(RefundApprovalPolicy.defaultCnyPolicy()),
        dataSource, sagaStore, executor);
  }

  private PaymentOrder paidOrder(long tenantId, long id, String amount) {
    PaymentOrder order = PaymentOrder.create(id, tenantId, "PAY-" + id, 10L,
        PaymentScene.RECEIVABLE_PAYMENT, new Money(new BigDecimal(amount), "CNY"), NOW.plusSeconds(1800));
    TenantPaymentMerchant merchant = TenantPaymentMerchant.active(
        tenantId, PaymentChannel.WECHAT, MerchantMode.TENANT_MERCHANT, "1900001234", "wx123",
        "secret://payment/wechat/1", NOW.minusSeconds(60), null);
    PaymentAttempt attempt = PaymentAttempt.initiated(
        id + 100, tenantId, order.paymentNo(), PaymentChannel.WECHAT, PaymentMethod.WECHAT_MINI_PROGRAM,
        merchant.id(), merchant.credentialRef(), "REQ-" + id, NOW.plusSeconds(900));
    order.startAttempt(attempt);
    attempt.providerPrepayCreated();
    attempt.clientLaunched();
    order.succeed(new PaymentTransaction(
        id + 200, tenantId, order.id(), attempt.id(), PaymentChannel.WECHAT, "1900001234", "wx123",
        "TRD-" + id, order.amount(), PaymentTransactionStatus.SUCCESS, NOW, StatusSource.CALLBACK), false);
    return order;
  }

  @Test
  void unknownRefundOutcomeParksInManualInterventionAndNeverBlindRetries() throws Exception {
    RecordingFinancePort port = new RecordingFinancePort();
    RefundReservationSaga saga = newSaga(port, NOW, new SagaRetryPolicy(5, 3));
    PaymentOrder order = paidOrder(1L, 10L, "1000.00");
    RefundOrder refund = RefundOrder.draft(1L, 50L, order.id(), new Money(new BigDecimal("200.00"), "CNY"), "partial");

    saga.reserveAndSubmit(order, refund, new Money(BigDecimal.ZERO, "CNY"), "R1", PaymentScene.RECEIVABLE_PAYMENT);
    assertEquals(RefundOrderStatus.APPROVED, refund.status());
    refund.sendToProvider();

    RefundReservationSaga.OutcomeResult unknownResult =
        saga.handleProviderOutcome(order, refund, "RF-1", ProviderResultType.UNKNOWN, NOW);
    assertTrue(unknownResult.reservationKept());
    assertFalse(unknownResult.reservationReleased());
    assertFalse(unknownResult.reservationConfirmed());
    assertEquals(RefundOrderStatus.UNKNOWN, refund.status());
    assertTrue(port.released.isEmpty());
    assertTrue(port.confirmed.isEmpty());
    assertEquals(1, alerts.size());

    String sagaKey = RefundReservationSaga.outcomeSagaKey("RF-1", ProviderResultType.UNKNOWN);
    SagaInstance parked = saga.findSaga(1L, RefundReservationSaga.SAGA_TYPE_SETTLE_OUTCOME, sagaKey).orElseThrow();
    assertEquals(SagaStatus.MANUAL_INTERVENTION, parked.status());

    // Recovery job must NEVER claim or blind-retry a MANUAL_INTERVENTION saga.
    SagaRecoveryJob recoveryJob = new SagaRecoveryJob(
        sagaStore,
        new DurableSagaExecutor(sagaStore, new SagaRetryPolicy(5, 3), SagaAlertSink.noop(),
            Clock.fixed(NOW.plusSeconds(300), ZoneOffset.UTC)),
        SagaRecoveryJob.registry(saga.recoveryDefinitions()),
        SagaAlertSink.noop(),
        Clock.fixed(NOW.plusSeconds(300), ZoneOffset.UTC),
        60);
    try (Connection conn = dataSource.getConnection()) {
      assertEquals(0, recoveryJob.runOnce(conn, 10).claimed());
    }
    assertTrue(port.released.isEmpty());
    assertTrue(port.confirmed.isEmpty());
  }

  @Test
  void successConfirmsReservationAndUpdatesPaymentOrderStatus() {
    RecordingFinancePort port = new RecordingFinancePort();
    RefundReservationSaga saga = newSaga(port, NOW, SagaRetryPolicy.defaults());
    PaymentOrder order = paidOrder(1L, 11L, "400.00");
    RefundOrder refund = RefundOrder.draft(1L, 51L, order.id(), new Money(new BigDecimal("400.00"), "CNY"), "full");

    saga.reserveAndSubmit(order, refund, new Money(BigDecimal.ZERO, "CNY"), "R2", PaymentScene.RECEIVABLE_PAYMENT);
    refund.sendToProvider();

    RefundReservationSaga.OutcomeResult result =
        saga.handleProviderOutcome(order, refund, "RF-2", ProviderResultType.SUCCESS, NOW);
    assertTrue(result.reservationConfirmed());
    assertEquals(List.of("RES-R2"), port.confirmed);
    assertEquals(RefundOrderStatus.SUCCESS, refund.status());
    assertEquals(PaymentOrderStatus.REFUNDED, order.status());

    // Idempotent duplicate callback must not re-confirm Finance reservation.
    RefundReservationSaga.OutcomeResult duplicate =
        saga.handleProviderOutcome(order, refund, "RF-2", ProviderResultType.SUCCESS, NOW);
    assertTrue(duplicate.reservationConfirmed());
    assertEquals(1, port.confirmed.size());
  }

  @Test
  void failedAndExceededRefundsReleaseReservationViaDurableCompensation() {
    RecordingFinancePort port = new RecordingFinancePort();
    RefundReservationSaga saga = newSaga(port, NOW, SagaRetryPolicy.defaults());
    PaymentOrder order = paidOrder(1L, 12L, "300.00");
    RefundOrder refund = RefundOrder.draft(1L, 52L, order.id(), new Money(new BigDecimal("100.00"), "CNY"), "fail");

    saga.reserveAndSubmit(order, refund, new Money(BigDecimal.ZERO, "CNY"), "R3", PaymentScene.RECEIVABLE_PAYMENT);
    refund.sendToProvider();
    RefundReservationSaga.OutcomeResult failResult =
        saga.handleProviderOutcome(order, refund, "RF-3", ProviderResultType.FAILED, NOW);
    assertTrue(failResult.reservationReleased());
    assertEquals(List.of("RES-R3"), port.released);

    // Over-refund triggers reverse compensation releasing Finance reservation.
    RefundOrder overRefund = RefundOrder.draft(1L, 53L, order.id(), new Money(new BigDecimal("301.00"), "CNY"), "over");
    assertThrows(PaymentDomainException.class, () ->
        saga.reserveAndSubmit(order, overRefund, new Money(BigDecimal.ZERO, "CNY"), "R4", PaymentScene.RECEIVABLE_PAYMENT));
    assertEquals(List.of("RES-R3", "RES-R4"), port.released);
    SagaInstance compensated =
        saga.findSaga(1L, RefundReservationSaga.SAGA_TYPE_RESERVE_SUBMIT, "R4").orElseThrow();
    assertEquals(SagaStatus.COMPENSATED, compensated.status());
  }

  @Test
  void compensationFailureParksSagaForManualInterventionAndEmitsAlert() {
    RecordingFinancePort port = new RecordingFinancePort();
    port.failRelease = true;
    RefundReservationSaga saga = newSaga(port, NOW, SagaRetryPolicy.defaults());
    PaymentOrder order = paidOrder(1L, 13L, "300.00");
    RefundOrder overRefund = RefundOrder.draft(1L, 54L, order.id(), new Money(new BigDecimal("301.00"), "CNY"), "over");

    assertThrows(PaymentDomainException.class, () ->
        saga.reserveAndSubmit(order, overRefund, new Money(BigDecimal.ZERO, "CNY"), "R-COMP-FAIL",
            PaymentScene.RECEIVABLE_PAYMENT));

    SagaInstance parked =
        saga.findSaga(1L, RefundReservationSaga.SAGA_TYPE_RESERVE_SUBMIT, "R-COMP-FAIL").orElseThrow();
    assertEquals(SagaStatus.MANUAL_INTERVENTION, parked.status());
    assertEquals(1, alerts.size());
  }

  @Test
  void crashMidSettlementResumesViaRecoveryJobWithoutReRunningSettledStep() throws Exception {
    RecordingFinancePort port = new RecordingFinancePort();
    port.failConfirmTimes = 1;
    RefundReservationSaga firstWorker = newSaga(port, NOW, new SagaRetryPolicy(10, 3));
    PaymentOrder order = paidOrder(1L, 14L, "500.00");
    RefundOrder refund = RefundOrder.draft(1L, 55L, order.id(), new Money(new BigDecimal("200.00"), "CNY"), "partial");

    firstWorker.reserveAndSubmit(order, refund, new Money(BigDecimal.ZERO, "CNY"), "R-CRASH", PaymentScene.RECEIVABLE_PAYMENT);
    refund.sendToProvider();

    // First attempt applies domain outcome (Step 1 SUCCEEDED) and fails Step 2 (Finance confirm).
    RefundReservationSaga.OutcomeResult pending =
        firstWorker.handleProviderOutcome(order, refund, "RF-CRASH", ProviderResultType.SUCCESS, NOW);
    assertTrue(pending.reservationKept());
    assertFalse(pending.reservationConfirmed());
    assertEquals(RefundOrderStatus.SUCCESS, refund.status());
    String key = RefundReservationSaga.outcomeSagaKey("RF-CRASH", ProviderResultType.SUCCESS);
    SagaInstance waiting = firstWorker.findSaga(1L, RefundReservationSaga.SAGA_TYPE_SETTLE_OUTCOME, key).orElseThrow();
    assertEquals(SagaStatus.RETRY_WAIT, waiting.status());

    // Fresh worker (new JVM after crash) runs SagaRecoveryJob after retry delay.
    RefundReservationSaga secondWorker = newSaga(port, NOW.plusSeconds(30), new SagaRetryPolicy(10, 3));
    SagaRecoveryJob recoveryJob = new SagaRecoveryJob(
        sagaStore,
        new DurableSagaExecutor(sagaStore, new SagaRetryPolicy(10, 3), SagaAlertSink.noop(),
            Clock.fixed(NOW.plusSeconds(30), ZoneOffset.UTC)),
        SagaRecoveryJob.registry(secondWorker.recoveryDefinitions()),
        SagaAlertSink.noop(),
        Clock.fixed(NOW.plusSeconds(30), ZoneOffset.UTC),
        60);

    try (Connection conn = dataSource.getConnection()) {
      SagaRecoveryJob.Outcome outcome = recoveryJob.runOnce(conn, 10);
      assertEquals(1, outcome.claimed());
      assertEquals(1, outcome.driven());
      assertEquals(0, outcome.parked());

      List<SagaStepRecord> steps = sagaStore.findSteps(conn, 1L, waiting.id());
      assertEquals(2, steps.size());
      assertEquals(SagaStepStatus.SUCCEEDED, steps.get(0).status());
      assertEquals(1, steps.get(0).attemptCount()); // Step 1 never ran a second time.
      assertEquals(SagaStepStatus.SUCCEEDED, steps.get(1).status());
      assertEquals(2, steps.get(1).attemptCount());
    }
    assertEquals(List.of("RES-R-CRASH"), port.confirmed);
    assertEquals(SagaStatus.COMPLETED,
        secondWorker.findSaga(1L, RefundReservationSaga.SAGA_TYPE_SETTLE_OUTCOME, key).orElseThrow().status());
  }

  @Test
  void orphanedReservationAfterWorkerCrashIsCompensatedByRecoveryJobAndRespectsLeaseExclusion()
      throws Exception {
    RecordingFinancePort port = new RecordingFinancePort();
    RefundReservationSaga worker = newSaga(port, NOW, new SagaRetryPolicy(5, 3));

    // Simulate worker crashing right after Step 1 (reserve_finance_amount) committed SUCCEEDED.
    String payloadJson = "{\"tenantId\":1,\"paymentOrderId\":15,\"refundOrderId\":56,"
        + "\"refundRequestId\":\"R-ORPHAN\",\"amount\":150.00,\"currency\":\"CNY\","
        + "\"scene\":\"RECEIVABLE_PAYMENT\",\"reservationId\":\"RES-R-ORPHAN\"}";
    try (Connection conn = dataSource.getConnection()) {
      SagaInstance stuck = sagaStore.createIfAbsent(
          conn, 1L, RefundReservationSaga.SAGA_TYPE_RESERVE_SUBMIT, "R-ORPHAN", payloadJson, NOW);
      sagaStore.saveStep(conn, new SagaStepRecord(
          stuck.id(), 1L, RefundReservationSaga.STEP_RESERVE_FINANCE, 1,
          SagaStepStatus.SUCCEEDED, 1, null, NOW));

      // Worker A holds an active lease -> Worker B must not steal it.
      assertEquals(1, sagaStore.claimDue(conn, "worker-a", NOW, NOW.plusSeconds(60), 10).size());
      assertTrue(sagaStore.claimDue(conn, "worker-b", NOW.plusSeconds(10), NOW.plusSeconds(70), 10).isEmpty());

      // After lease expiry, recovery job claims and compensates the orphaned reservation without re-reserving.
      SagaRecoveryJob recoveryJob = new SagaRecoveryJob(
          sagaStore,
          new DurableSagaExecutor(sagaStore, new SagaRetryPolicy(5, 3), SagaAlertSink.noop(),
              Clock.fixed(NOW.plusSeconds(90), ZoneOffset.UTC)),
          SagaRecoveryJob.registry(worker.recoveryDefinitions()),
          SagaAlertSink.noop(),
          Clock.fixed(NOW.plusSeconds(90), ZoneOffset.UTC),
          60);
      SagaRecoveryJob.Outcome outcome = recoveryJob.runOnce(conn, 10);
      assertEquals(1, outcome.claimed());
      assertEquals(1, outcome.driven());
      assertEquals(1, outcome.leaseExpired());
    }
    assertTrue(port.reserved.isEmpty());
    assertEquals(List.of("RES-R-ORPHAN"), port.released);
    assertEquals(SagaStatus.COMPENSATED,
        worker.findSaga(1L, RefundReservationSaga.SAGA_TYPE_RESERVE_SUBMIT, "R-ORPHAN").orElseThrow().status());
  }

  @Test
  void cancelRefundPersistsAndReleasesReservationAcrossTenants() {
    RecordingFinancePort port = new RecordingFinancePort();
    RefundReservationSaga saga = newSaga(port, NOW, SagaRetryPolicy.defaults());
    PaymentOrder tenant1Order = paidOrder(1L, 16L, "200.00");
    PaymentOrder tenant2Order = paidOrder(2L, 16L, "200.00");
    RefundOrder refund1 = RefundOrder.draft(1L, 60L, tenant1Order.id(), new Money(new BigDecimal("50.00"), "CNY"), "t1");
    RefundOrder refund2 = RefundOrder.draft(2L, 60L, tenant2Order.id(), new Money(new BigDecimal("50.00"), "CNY"), "t2");

    saga.reserveAndSubmit(tenant1Order, refund1, new Money(BigDecimal.ZERO, "CNY"), "SHARED-KEY", PaymentScene.RECEIVABLE_PAYMENT);
    saga.reserveAndSubmit(tenant2Order, refund2, new Money(BigDecimal.ZERO, "CNY"), "SHARED-KEY", PaymentScene.RECEIVABLE_PAYMENT);
    saga.cancelRefund(refund1, "USER_CANCELLED");

    assertEquals(RefundOrderStatus.CANCELLED, refund1.status());
    assertEquals(RefundOrderStatus.APPROVED, refund2.status());
    assertEquals(List.of("RES-SHARED-KEY"), port.released);
    assertEquals(SagaStatus.COMPLETED,
        saga.findSaga(1L, RefundReservationSaga.SAGA_TYPE_CANCEL, RefundReservationSaga.cancelSagaKey(60L))
            .orElseThrow().status());
    assertTrue(saga.findSaga(2L, RefundReservationSaga.SAGA_TYPE_CANCEL, RefundReservationSaga.cancelSagaKey(60L))
        .isEmpty());
  }

  @Test
  void reserveStepRetryDoesNotReReserveAfterStepOneSucceeds() throws Exception {
    AtomicInteger reserveCalls = new AtomicInteger();
    FinanceRefundReservationPort port = new FinanceRefundReservationPort() {
      @Override
      public String reserveRefundAmount(long tenantId, long paymentOrderId, Money refundAmount, String refundRequestId) {
        reserveCalls.incrementAndGet();
        return "RES-" + refundRequestId;
      }

      @Override
      public void confirmRefundReservation(long tenantId, String reservationId, String refundNo) {}

      @Override
      public void releaseRefundReservation(long tenantId, String reservationId, String reason) {}
    };

    // Simulate Step 1 committed before crash, then a fresh worker resumes reserveAndSubmit.
    String payloadJson = "{\"tenantId\":1,\"paymentOrderId\":17,\"refundOrderId\":61,"
        + "\"refundRequestId\":\"R-RESUME\",\"amount\":100.00,\"currency\":\"CNY\","
        + "\"scene\":\"RECEIVABLE_PAYMENT\",\"reservationId\":\"RES-R-RESUME\"}";
    try (Connection conn = dataSource.getConnection()) {
      SagaInstance existing = sagaStore.createIfAbsent(
          conn, 1L, RefundReservationSaga.SAGA_TYPE_RESERVE_SUBMIT, "R-RESUME", payloadJson, NOW);
      sagaStore.saveStep(conn, new SagaStepRecord(
          existing.id(), 1L, RefundReservationSaga.STEP_RESERVE_FINANCE, 1,
          SagaStepStatus.SUCCEEDED, 1, null, NOW));
    }

    RefundReservationSaga resumedWorker = newSaga(port, NOW.plusSeconds(10), SagaRetryPolicy.defaults());
    PaymentOrder order = paidOrder(1L, 17L, "300.00");
    RefundOrder refund = RefundOrder.draft(1L, 61L, order.id(), new Money(new BigDecimal("100.00"), "CNY"), "resume");

    String reservationId = resumedWorker.reserveAndSubmit(
        order, refund, new Money(BigDecimal.ZERO, "CNY"), "R-RESUME", PaymentScene.RECEIVABLE_PAYMENT);

    assertEquals("RES-R-RESUME", reservationId);
    assertEquals(0, reserveCalls.get()); // Step 1 was already persisted as SUCCEEDED.
    assertEquals("RES-R-RESUME", refund.refundReservationId());
    assertEquals(RefundOrderStatus.APPROVED, refund.status());
  }
}
