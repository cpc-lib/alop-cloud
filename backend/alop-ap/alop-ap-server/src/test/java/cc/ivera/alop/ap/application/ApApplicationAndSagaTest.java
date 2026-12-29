package cc.ivera.alop.ap.application;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import cc.ivera.alop.ap.api.enums.PayableStatus;
import cc.ivera.alop.ap.api.enums.PaymentRequestStatus;
import cc.ivera.alop.ap.api.enums.PayoutStatus;
import cc.ivera.alop.ap.api.enums.SupplierType;
import cc.ivera.alop.ap.application.command.ApCommandHandler;
import cc.ivera.alop.ap.application.command.ApCommands;
import cc.ivera.alop.ap.application.query.ApQueries;
import cc.ivera.alop.ap.application.query.ApQueryHandler;
import cc.ivera.alop.ap.application.query.ApQueryViews;
import cc.ivera.alop.ap.application.saga.OwnerSettlementPayableSagaCoordinator;
import cc.ivera.alop.ap.application.saga.PayoutExecutionSagaCoordinator;
import cc.ivera.alop.ap.application.saga.PayoutProviderPort;
import cc.ivera.alop.ap.domain.approval.PaymentRequestApproval;
import cc.ivera.alop.ap.domain.model.ApDomainException;
import cc.ivera.alop.ap.domain.model.Money;
import cc.ivera.alop.ap.domain.payable.Payable;
import cc.ivera.alop.ap.domain.paymentrequest.PaymentRequest;
import cc.ivera.alop.ap.domain.paymentrequest.PaymentRequestItem;
import cc.ivera.alop.ap.domain.supplier.Supplier;
import cc.ivera.alop.ap.infrastructure.client.StubPayoutProviderAdapter;
import cc.ivera.alop.ap.infrastructure.mq.ApOutboxEventPublisher;
import cc.ivera.alop.ap.infrastructure.mq.OwnerSettlementApprovedConsumer;
import cc.ivera.alop.ap.infrastructure.persistence.converter.ApPersistenceConverter;
import cc.ivera.alop.ap.infrastructure.persistence.entity.SupplierEntity;
import cc.ivera.alop.ap.infrastructure.persistence.repository.InMemoryPayableRepository;
import cc.ivera.alop.ap.infrastructure.persistence.repository.InMemoryPaymentRequestRepository;
import cc.ivera.alop.ap.infrastructure.persistence.repository.InMemoryPayoutOrderRepository;
import cc.ivera.alop.framework.saga.DurableSagaExecutor;
import cc.ivera.alop.framework.saga.JdbcSagaStore;
import cc.ivera.alop.framework.saga.SagaAlertSink;
import cc.ivera.alop.framework.saga.SagaRecoveryJob;
import cc.ivera.alop.framework.saga.SagaRetryPolicy;
import cc.ivera.alop.framework.saga.SagaStatus;
import java.io.InputStream;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.Statement;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.Test;

class ApApplicationAndSagaTest {
  private static final Instant NOW = Instant.parse("2026-12-23T00:00:00Z");
  private static final Clock CLOCK = Clock.fixed(NOW, ZoneOffset.UTC);

  @Test
  void commandHandlerEnforcesSourceIdempotencyOverlapAndTenantIsolation() {
    AtomicLong ids = new AtomicLong(1);
    InMemoryPayableRepository payableRepo = new InMemoryPayableRepository();
    InMemoryPaymentRequestRepository requestRepo = new InMemoryPaymentRequestRepository();
    ApOutboxEventPublisher outbox = new ApOutboxEventPublisher();
    ApCommandHandler commands = new ApCommandHandler(payableRepo, requestRepo, outbox, ids::getAndIncrement, CLOCK);
    ApQueryHandler queries = new ApQueryHandler(payableRepo);

    Supplier supplier = commands.createSupplier(new ApCommands.CreateSupplierCommand(
        10L, "SUP-1", "Vendor A", SupplierType.VENDOR, "TAX-1", "BOC", "enc://1", "hash-1", "idem-s1"));
    SupplierEntity entity = ApPersistenceConverter.toEntity(supplier);
    Supplier restored = ApPersistenceConverter.toDomain(entity);
    assertEquals(supplier.supplierNo(), restored.supplierNo());
    assertEquals(supplier.bankAccountHash(), restored.bankAccountHash());

    Payable payable = commands.createPayable(new ApCommands.CreatePayableCommand(
        10L, "AP-1", supplier.id(), "SUPPLIER_INVOICE", 100L,
        Money.of("CNY", "300.00"), LocalDate.of(2026, 12, 20), "idem-p1"));
    assertEquals(1, outbox.records().size());
    assertEquals("ap.payable.created.v1", outbox.records().get(0).routingKey());

    ApDomainException dupErr = assertThrows(
        ApDomainException.class,
        () -> commands.createPayable(new ApCommands.CreatePayableCommand(
            10L, "AP-2", supplier.id(), "SUPPLIER_INVOICE", 100L,
            Money.of("CNY", "300.00"), LocalDate.of(2026, 12, 20), "idem-p2")));
    assertEquals("AP_PAYABLE_ALREADY_CONSUMED", dupErr.code());

    // Tenant isolation
    assertTrue(queries.getPayable(new ApQueries.GetPayableQuery(99L, payable.id()), false, false).isEmpty());
    assertTrue(queries.getPayable(new ApQueries.GetPayableQuery(10L, payable.id()), false, false).isPresent());

    commands.adjustPayable(new ApCommands.AdjustPayableCommand(
        10L, payable.id(), Money.of("CNY", "-50.00"), "rebate", "adj-1"));
    assertEquals(new BigDecimal("250.00"), payable.outstandingAmount().amount());

    PaymentRequest request = commands.createAndSubmitPaymentRequest(new ApCommands.CreatePaymentRequestCommand(
        10L, "PR-1", supplier.id(), Money.of("CNY", "100.00"),
        List.of(new PaymentRequestItem(payable.id(), Money.of("CNY", "100.00"))), "partial", "idem-r1"));
    assertEquals(PaymentRequestStatus.PENDING_APPROVAL, request.status());

    // Overlap blocked
    ApDomainException overlapErr = assertThrows(
        ApDomainException.class,
        () -> commands.createAndSubmitPaymentRequest(new ApCommands.CreatePaymentRequestCommand(
            10L, "PR-2", supplier.id(), Money.of("CNY", "50.00"),
            List.of(new PaymentRequestItem(payable.id(), Money.of("CNY", "50.00"))), "dup", "idem-r2")));
    assertEquals("AP_REQUEST_OVERLAPS_ACTIVE", overlapErr.code());

    PaymentRequestApproval approval = commands.approvePaymentRequest(new ApCommands.ApprovePaymentRequestCommand(
        10L, request.id(), "wf-1", "dec-1", 88L, "approved"));
    assertTrue(approval.isApproved());
    assertEquals(PaymentRequestStatus.APPROVED, request.status());

    ApQueryViews.PayableAgingReport report = queries.buildAgingReport(
        10L, LocalDate.of(2026, 12, 23), "CNY", List.of(payable));
    assertEquals(new BigDecimal("250.00"), report.grandTotalOutstanding());
  }

  private static JdbcDataSource newApSagaDataSource() throws Exception {
    JdbcDataSource ds = new JdbcDataSource();
    ds.setURL("jdbc:h2:mem:ap_saga_" + UUID.randomUUID().toString().replace("-", "") + ";MODE=MySQL;DB_CLOSE_DELAY=-1");
    try (InputStream in = ApApplicationAndSagaTest.class
            .getResourceAsStream("/db/extensions/V102__durable_saga_tables.sql");
         Connection conn = ds.getConnection();
         Statement st = conn.createStatement()) {
      for (String raw : new String(in.readAllBytes(), StandardCharsets.UTF_8).split(";")) {
        String sql = raw.strip();
        if (!sql.isEmpty()) {
          st.execute(sql);
        }
      }
    }
    return ds;
  }

  @Test
  void ownerSettlementConsumerCreatesPayableIdempotently() throws Exception {
    AtomicLong ids = new AtomicLong(10);
    JdbcDataSource ds = newApSagaDataSource();
    JdbcSagaStore store = new JdbcSagaStore(ids::incrementAndGet, CLOCK);
    DurableSagaExecutor executor =
        new DurableSagaExecutor(store, SagaRetryPolicy.defaults(), SagaAlertSink.noop(), CLOCK);
    ApCommandHandler commands = new ApCommandHandler(
        new InMemoryPayableRepository(), new InMemoryPaymentRequestRepository(),
        new ApOutboxEventPublisher(), ids::getAndIncrement, CLOCK);
    OwnerSettlementPayableSagaCoordinator coord =
        new OwnerSettlementPayableSagaCoordinator(commands, ds, store, executor);
    OwnerSettlementApprovedConsumer consumer = new OwnerSettlementApprovedConsumer(coord);

    OwnerSettlementApprovedConsumer.OwnerSettlementApprovedMessage msg =
        new OwnerSettlementApprovedConsumer.OwnerSettlementApprovedMessage(
            "evt-1", 10L, 501L, 20L, "CNY", new BigDecimal("1200.00"), LocalDate.of(2026, 12, 31));
    assertTrue(consumer.handle(msg).created());
    assertEquals(SagaStatus.COMPLETED, coord.findSaga(10L, "evt-1").orElseThrow().status());
    OwnerSettlementPayableSagaCoordinator.Outcome dup = consumer.handle(msg);
    assertFalse(dup.created());
    assertEquals("DUPLICATE_IGNORED", dup.status());
  }

  @Test
  void payoutExecutionSagaHandlesUnknownSafelyCompensatesFailedAndSettlesOnSuccess() throws Exception {
    AtomicLong ids = new AtomicLong(100);
    JdbcDataSource ds = newApSagaDataSource();
    JdbcSagaStore store = new JdbcSagaStore(ids::incrementAndGet, CLOCK);
    List<String> alerts = new ArrayList<>();
    DurableSagaExecutor executor = new DurableSagaExecutor(
        store, new SagaRetryPolicy(10, 3), (s, r) -> alerts.add(s.sagaKey() + ":" + r), CLOCK);
    InMemoryPayableRepository payableRepo = new InMemoryPayableRepository();
    InMemoryPaymentRequestRepository requestRepo = new InMemoryPaymentRequestRepository();
    InMemoryPayoutOrderRepository payoutRepo = new InMemoryPayoutOrderRepository(10L);
    ApOutboxEventPublisher outbox = new ApOutboxEventPublisher();
    ApCommandHandler commands = new ApCommandHandler(payableRepo, requestRepo, outbox, ids::getAndIncrement, CLOCK);

    Payable payable = commands.createPayable(new ApCommands.CreatePayableCommand(
        10L, "AP-10", 20L, "SUPPLIER_INVOICE", 1000L,
        Money.of("CNY", "100.00"), LocalDate.of(2026, 12, 31), "p10"));
    PaymentRequest request = commands.createAndSubmitPaymentRequest(new ApCommands.CreatePaymentRequestCommand(
        10L, "PR-10", 20L, Money.of("CNY", "100.00"),
        List.of(new PaymentRequestItem(payable.id(), Money.of("CNY", "100.00"))), "pay", "r10"));
    commands.approvePaymentRequest(new ApCommands.ApprovePaymentRequestCommand(
        10L, request.id(), "wf-10", "dec-10", 9L, "ok"));

    // 1. Default stub returns UNKNOWN -> parks in MANUAL_INTERVENTION + alert, reservation held, zero blind retry
    PayoutExecutionSagaCoordinator unknownSaga = new PayoutExecutionSagaCoordinator(
        payableRepo, requestRepo, payoutRepo, new StubPayoutProviderAdapter(),
        outbox, ids::getAndIncrement, CLOCK, ds, store, executor);
    PayoutExecutionSagaCoordinator.ExecutionResult unknownRes = unknownSaga.execute(
        10L, request.id(), "PO-10", "BANK", "PRV-10");
    assertEquals(PayoutStatus.UNKNOWN, unknownRes.payoutOrder().status());
    assertTrue(unknownRes.reservationHeld());
    assertEquals(SagaStatus.MANUAL_INTERVENTION, unknownSaga.findSaga(10L, "PRV-10").orElseThrow().status());
    assertEquals(1, alerts.size());
    assertThrows(
        ApDomainException.class,
        () -> unknownSaga.execute(10L, request.id(), "PO-10", "ALIPAY", "PRV-10"));

    // Recovery job must never claim MANUAL_INTERVENTION payout saga.
    try (Connection conn = ds.getConnection()) {
      SagaRecoveryJob job = new SagaRecoveryJob(
          store, executor, SagaRecoveryJob.registry(unknownSaga.recoveryDefinition()),
          SagaAlertSink.noop(), Clock.fixed(NOW.plusSeconds(300), ZoneOffset.UTC), 60);
      assertEquals(0, job.runOnce(conn, 10).claimed());
    }

    // 2. FAILED provider response compensates step 1 releasing reservation -> COMPENSATED
    Payable payableFail = commands.createPayable(new ApCommands.CreatePayableCommand(
        10L, "AP-12", 20L, "SUPPLIER_INVOICE", 1002L,
        Money.of("CNY", "60.00"), LocalDate.of(2026, 12, 31), "p12"));
    PaymentRequest requestFail = commands.createAndSubmitPaymentRequest(new ApCommands.CreatePaymentRequestCommand(
        10L, "PR-12", 20L, Money.of("CNY", "60.00"),
        List.of(new PaymentRequestItem(payableFail.id(), Money.of("CNY", "60.00"))), "pay", "r12"));
    commands.approvePaymentRequest(new ApCommands.ApprovePaymentRequestCommand(
        10L, requestFail.id(), "wf-12", "dec-12", 9L, "ok"));
    PayoutProviderPort failPort = (t, po, ch, pr, amt) ->
        new PayoutProviderPort.PayoutSubmitResponse(
            PayoutProviderPort.ProviderResult.FAILED, "MCH-1", null, "insufficient_balance");
    PayoutExecutionSagaCoordinator failSaga = new PayoutExecutionSagaCoordinator(
        payableRepo, requestRepo, payoutRepo, failPort,
        outbox, ids::getAndIncrement, CLOCK, ds, store, executor);
    PayoutExecutionSagaCoordinator.ExecutionResult failRes = failSaga.execute(
        10L, requestFail.id(), "PO-12", "BANK", "PRV-12");
    assertEquals(PayoutStatus.FAILED, failRes.payoutOrder().status());
    assertFalse(failRes.reservationHeld());
    assertEquals(SagaStatus.COMPENSATED, failSaga.findSaga(10L, "PRV-12").orElseThrow().status());

    // 3. Fresh request with SUCCESS settles payable durably
    Payable payable2 = commands.createPayable(new ApCommands.CreatePayableCommand(
        10L, "AP-11", 20L, "SUPPLIER_INVOICE", 1001L,
        Money.of("CNY", "80.00"), LocalDate.of(2026, 12, 31), "p11"));
    PaymentRequest request2 = commands.createAndSubmitPaymentRequest(new ApCommands.CreatePaymentRequestCommand(
        10L, "PR-11", 20L, Money.of("CNY", "80.00"),
        List.of(new PaymentRequestItem(payable2.id(), Money.of("CNY", "80.00"))), "pay", "r11"));
    commands.approvePaymentRequest(new ApCommands.ApprovePaymentRequestCommand(
        10L, request2.id(), "wf-11", "dec-11", 9L, "ok"));

    AtomicInteger submitCalls = new AtomicInteger();
    PayoutProviderPort successPort = (t, po, ch, pr, amt) -> {
      submitCalls.incrementAndGet();
      return new PayoutProviderPort.PayoutSubmitResponse(
          PayoutProviderPort.ProviderResult.SUCCESS, "MCH-1", "TR-11", "ok");
    };
    PayoutExecutionSagaCoordinator successSaga = new PayoutExecutionSagaCoordinator(
        payableRepo, requestRepo, payoutRepo, successPort,
        outbox, ids::getAndIncrement, CLOCK, ds, store, executor);
    PayoutExecutionSagaCoordinator.ExecutionResult okRes = successSaga.execute(
        10L, request2.id(), "PO-11", "BANK", "PRV-11");
    assertEquals(PayoutStatus.SUCCESS, okRes.payoutOrder().status());
    assertFalse(okRes.reservationHeld());
    assertEquals(PayableStatus.PAID, payable2.status());
    assertEquals(SagaStatus.COMPLETED, successSaga.findSaga(10L, "PRV-11").orElseThrow().status());
    assertEquals(1, submitCalls.get());
  }
}
