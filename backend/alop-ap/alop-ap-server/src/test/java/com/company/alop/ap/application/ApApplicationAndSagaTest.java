package com.company.alop.ap.application;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.company.alop.ap.api.enums.PayableStatus;
import com.company.alop.ap.api.enums.PaymentRequestStatus;
import com.company.alop.ap.api.enums.PayoutStatus;
import com.company.alop.ap.api.enums.SupplierType;
import com.company.alop.ap.application.command.ApCommandHandler;
import com.company.alop.ap.application.command.ApCommands;
import com.company.alop.ap.application.query.ApQueries;
import com.company.alop.ap.application.query.ApQueryHandler;
import com.company.alop.ap.application.query.ApQueryViews;
import com.company.alop.ap.application.saga.OwnerSettlementPayableSagaCoordinator;
import com.company.alop.ap.application.saga.PayoutExecutionSagaCoordinator;
import com.company.alop.ap.application.saga.PayoutProviderPort;
import com.company.alop.ap.domain.approval.PaymentRequestApproval;
import com.company.alop.ap.domain.model.ApDomainException;
import com.company.alop.ap.domain.model.Money;
import com.company.alop.ap.domain.payable.Payable;
import com.company.alop.ap.domain.paymentrequest.PaymentRequest;
import com.company.alop.ap.domain.paymentrequest.PaymentRequestItem;
import com.company.alop.ap.domain.supplier.Supplier;
import com.company.alop.ap.infrastructure.client.StubPayoutProviderAdapter;
import com.company.alop.ap.infrastructure.mq.ApOutboxEventPublisher;
import com.company.alop.ap.infrastructure.mq.OwnerSettlementApprovedConsumer;
import com.company.alop.ap.infrastructure.persistence.converter.ApPersistenceConverter;
import com.company.alop.ap.infrastructure.persistence.entity.SupplierEntity;
import com.company.alop.ap.infrastructure.persistence.repository.InMemoryPayableRepository;
import com.company.alop.ap.infrastructure.persistence.repository.InMemoryPaymentRequestRepository;
import com.company.alop.ap.infrastructure.persistence.repository.InMemoryPayoutOrderRepository;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;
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

  @Test
  void ownerSettlementConsumerCreatesPayableIdempotently() {
    AtomicLong ids = new AtomicLong(10);
    ApCommandHandler commands = new ApCommandHandler(
        new InMemoryPayableRepository(), new InMemoryPaymentRequestRepository(),
        new ApOutboxEventPublisher(), ids::getAndIncrement, CLOCK);
    OwnerSettlementApprovedConsumer consumer = new OwnerSettlementApprovedConsumer(
        new OwnerSettlementPayableSagaCoordinator(commands));

    OwnerSettlementApprovedConsumer.OwnerSettlementApprovedMessage msg =
        new OwnerSettlementApprovedConsumer.OwnerSettlementApprovedMessage(
            "evt-1", 10L, 501L, 20L, "CNY", new BigDecimal("1200.00"), LocalDate.of(2026, 12, 31));
    assertTrue(consumer.handle(msg).created());
    OwnerSettlementPayableSagaCoordinator.Outcome dup = consumer.handle(msg);
    assertFalse(dup.created());
    assertEquals("DUPLICATE_IGNORED", dup.status());
  }

  @Test
  void payoutExecutionSagaHandlesUnknownSafelyAndSettlesOnSuccess() {
    AtomicLong ids = new AtomicLong(100);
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

    // 1. Default stub returns UNKNOWN -> reservation held, no channel switch allowed
    PayoutExecutionSagaCoordinator unknownSaga = new PayoutExecutionSagaCoordinator(
        payableRepo, requestRepo, payoutRepo, new StubPayoutProviderAdapter(), outbox, ids::getAndIncrement, CLOCK);
    PayoutExecutionSagaCoordinator.ExecutionResult unknownRes = unknownSaga.execute(
        10L, request.id(), "PO-10", "BANK", "PRV-10");
    assertEquals(PayoutStatus.UNKNOWN, unknownRes.payoutOrder().status());
    assertTrue(unknownRes.reservationHeld());
    assertThrows(
        ApDomainException.class,
        () -> unknownSaga.execute(10L, request.id(), "PO-10", "ALIPAY", "PRV-10"));

    // 2. Fresh request with SUCCESS settles payable
    Payable payable2 = commands.createPayable(new ApCommands.CreatePayableCommand(
        10L, "AP-11", 20L, "SUPPLIER_INVOICE", 1001L,
        Money.of("CNY", "80.00"), LocalDate.of(2026, 12, 31), "p11"));
    PaymentRequest request2 = commands.createAndSubmitPaymentRequest(new ApCommands.CreatePaymentRequestCommand(
        10L, "PR-11", 20L, Money.of("CNY", "80.00"),
        List.of(new PaymentRequestItem(payable2.id(), Money.of("CNY", "80.00"))), "pay", "r11"));
    commands.approvePaymentRequest(new ApCommands.ApprovePaymentRequestCommand(
        10L, request2.id(), "wf-11", "dec-11", 9L, "ok"));

    PayoutProviderPort successPort = (t, po, ch, pr, amt) ->
        new PayoutProviderPort.PayoutSubmitResponse(
            PayoutProviderPort.ProviderResult.SUCCESS, "MCH-1", "TR-11", "ok");
    PayoutExecutionSagaCoordinator successSaga = new PayoutExecutionSagaCoordinator(
        payableRepo, requestRepo, payoutRepo, successPort, outbox, ids::getAndIncrement, CLOCK);
    PayoutExecutionSagaCoordinator.ExecutionResult okRes = successSaga.execute(
        10L, request2.id(), "PO-11", "BANK", "PRV-11");
    assertEquals(PayoutStatus.SUCCESS, okRes.payoutOrder().status());
    assertFalse(okRes.reservationHeld());
    assertEquals(PayableStatus.PAID, payable2.status());
  }
}
