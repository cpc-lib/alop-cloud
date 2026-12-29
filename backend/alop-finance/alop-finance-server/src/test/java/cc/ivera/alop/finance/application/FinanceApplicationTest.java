package cc.ivera.alop.finance.application;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import cc.ivera.alop.finance.api.dto.AllocationDto;
import cc.ivera.alop.finance.api.dto.CollectionDto;
import cc.ivera.alop.finance.api.dto.ReceivableDto;
import cc.ivera.alop.finance.api.dto.RefundReservationDto;
import cc.ivera.alop.finance.api.dto.SecurityDepositDto;
import cc.ivera.alop.finance.api.dto.UnidentifiedCollectionDto;
import cc.ivera.alop.finance.application.command.FinanceCommandHandler;
import cc.ivera.alop.finance.application.command.FinanceCommands;
import cc.ivera.alop.finance.application.query.FinanceQueries;
import cc.ivera.alop.finance.application.query.FinanceQueryHandler;
import cc.ivera.alop.finance.application.saga.PaymentRefundPort;
import cc.ivera.alop.finance.application.saga.RefundReservationSagaCoordinator;
import cc.ivera.alop.finance.domain.event.DomainEvent;
import cc.ivera.alop.finance.domain.refundreservation.RefundAmountReservation;
import cc.ivera.alop.finance.domain.refundreservation.RefundReservationTarget;
import cc.ivera.alop.finance.domain.securitydeposit.SecurityDepositAccount;
import cc.ivera.alop.finance.domain.service.FinanceDomainService;
import cc.ivera.alop.finance.domain.unidentifiedcollection.UnidentifiedCollection;
import cc.ivera.alop.finance.support.InMemoryFinanceRepository;
import cc.ivera.alop.framework.saga.DurableSagaExecutor;
import cc.ivera.alop.framework.saga.JdbcSagaStore;
import cc.ivera.alop.framework.saga.SagaAlertSink;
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
import java.util.concurrent.atomic.AtomicLong;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.Test;

class FinanceApplicationTest {

  private static final Instant NOW = Instant.parse("2026-12-20T00:00:00Z");
  private static final Clock CLOCK = Clock.fixed(NOW, ZoneOffset.UTC);

  @Test
  void commandAndQueryHandlersCoverAllocationReversalAndFinance360() {
    InMemoryFinanceRepository repo = new InMemoryFinanceRepository();
    List<DomainEvent> events = new ArrayList<>();
    AtomicLong ids = new AtomicLong(1000L);
    FinanceCommandHandler commands = new FinanceCommandHandler(
        new FinanceDomainService(), repo, repo, repo, repo, repo, repo,
        events::addAll, ids::incrementAndGet, CLOCK);
    FinanceQueryHandler queries = new FinanceQueryHandler(repo, repo, repo);

    ReceivableDto recv = commands.createReceivable(new FinanceCommands.CreateReceivableFromBillCommand(
        10L, "AR-001", 300L, 200L, 100L, "PROPERTY_MANAGEMENT_FEE", LocalDate.of(2026, 12, 10),
        new BigDecimal("1000.00")));
    CollectionDto col = commands.recognizeCollection(new FinanceCommands.RecognizeCollectionCommand(
        10L, "COL-001", 300L, "RECEIPT", "PAYMENT", 500L, "CNY", new BigDecimal("800.00"), NOW));
    assertEquals("OPEN", recv.status().name());
    assertEquals("OPEN", col.status().name());
    assertTrue(events.stream().anyMatch(e -> e.eventType().equals("finance.receivable.created.v1")));
    assertTrue(events.stream().anyMatch(e -> e.eventType().equals("finance.collection.created.v1")));

    AllocationDto allocation = commands.allocate(new FinanceCommands.AllocateCollectionCommand(
        10L, col.id(), recv.id(), new BigDecimal("800.00"), "CNY", 9L));
    assertEquals(new BigDecimal("800.00"), allocation.amount());
    assertEquals(new BigDecimal("200.00"), queries.findReceivable(10L, recv.id()).orElseThrow().outstandingAmount());
    assertEquals(0, queries.collectionUnallocated(
        new FinanceQueries.CollectionUnallocatedQuery(10L, 300L)).stream()
        .map(CollectionDto::unallocatedAmount).reduce(BigDecimal.ZERO, BigDecimal::add)
        .compareTo(BigDecimal.ZERO));

    var finance360 = queries.finance360(new FinanceQueries.Finance360Query(10L, 300L));
    assertEquals(new BigDecimal("200.00"), finance360.totalOutstanding());
    assertEquals(new BigDecimal("0.00"), finance360.totalUnallocatedCollection());
    assertEquals(1, finance360.receivables().size());

    var aging = queries.receivableAging(new FinanceQueries.ReceivableAgingQuery(
        10L, 300L, LocalDate.of(2026, 12, 20)));
    assertEquals(new BigDecimal("200.00"), aging.buckets().stream()
        .filter(b -> b.bucket().equals("1_30")).findFirst().orElseThrow().outstandingAmount());
    assertTrue(queries.invoiceEligibility(new FinanceQueries.InvoiceEligibilityQuery(10L, allocation.id()))
        .invoiceable());

    var reversal = commands.reverse(new FinanceCommands.ReverseAllocationCommand(
        10L, allocation.id(), "wrong target", 9L));
    assertEquals(new BigDecimal("800.00"), reversal.reversalAmount());
    assertEquals(new BigDecimal("1000.00"), queries.findReceivable(10L, recv.id()).orElseThrow().outstandingAmount());
    assertTrue(events.stream().anyMatch(e -> e.eventType().equals("finance.allocation.reversed.v1")));
  }

  @Test
  void refundReservationAndUnidentifiedAndDepositCommands() {
    InMemoryFinanceRepository repo = new InMemoryFinanceRepository();
    List<DomainEvent> events = new ArrayList<>();
    AtomicLong ids = new AtomicLong(2000L);
    FinanceCommandHandler commands = new FinanceCommandHandler(
        new FinanceDomainService(), repo, repo, repo, repo, repo, repo,
        events::addAll, ids::incrementAndGet, CLOCK);

    RefundReservationDto reservation = commands.reserveRefund(new FinanceCommands.ReserveRefundCommand(
        10L, "RR-001", "req-001", 500L, 501L, 300L, "CNY",
        new BigDecimal("200.00"), new BigDecimal("200.00"), NOW.plusSeconds(1800),
        List.of(new FinanceCommands.ReserveRefundCommand.Target("ALLOCATION", 77L, new BigDecimal("200.00")))));
    assertEquals("RESERVED", reservation.status().name());
    assertEquals(1, reservation.targets().size());
    RefundReservationDto confirmed = commands.confirmRefund(
        new FinanceCommands.ConfirmRefundCommand(10L, "RR-001", new BigDecimal("150.00")));
    assertEquals("CONFIRMED", confirmed.status().name());

    repo.save(UnidentifiedCollection.create(500L, 10L, "BANK", 901L, "Acme", "CNY",
        new BigDecimal("3000.00"), NOW));
    UnidentifiedCollectionDto claimed = commands.claimUnidentified(
        new FinanceCommands.ClaimUnidentifiedCommand(10L, 500L, 300L, 200L, 55L, 9L, "matched"));
    assertEquals("CLAIMED", claimed.status().name());
    assertTrue(events.stream().anyMatch(e -> e.eventType().equals("finance.unidentified-collection.claimed.v1")));

    SecurityDepositAccount deposit = SecurityDepositAccount.create(
        600L, 10L, 200L, 300L, "CNY", new BigDecimal("1000.00"));
    deposit.receive(new BigDecimal("1000.00"));
    repo.save(deposit);
    SecurityDepositDto settled = commands.settleDeposit(
        new FinanceCommands.SettleDepositCommand(10L, 600L, new BigDecimal("100.00"), true));
    assertEquals("CLOSED", settled.status().name());
    assertEquals(new BigDecimal("0.00"), settled.availableBalance());
    assertTrue(events.stream().anyMatch(e -> e.eventType().equals("finance.security-deposit.settled.v1")));
  }

  @Test
  void refundSagaKeepsReservationOnUnknownAndReleasesOnFailure() throws Exception {
    InMemoryFinanceRepository repo = new InMemoryFinanceRepository();
    repo.save(RefundAmountReservation.reserve(1L, 10L, "RR-U", "req-u", 500L, 501L, 300L,
        "CNY", new BigDecimal("100.00"), new BigDecimal("100.00"), NOW,
        List.of(new RefundReservationTarget("ALLOCATION", 77L, new BigDecimal("100.00")))));
    repo.save(RefundAmountReservation.reserve(2L, 10L, "RR-F", "req-f", 500L, 501L, 300L,
        "CNY", new BigDecimal("100.00"), new BigDecimal("100.00"), NOW,
        List.of(new RefundReservationTarget("ALLOCATION", 78L, new BigDecimal("100.00")))));
    PaymentRefundPort port = (tenantId, requestId) -> requestId.equals("req-u")
        ? PaymentRefundPort.Outcome.UNKNOWN : PaymentRefundPort.Outcome.FAILED;
    JdbcDataSource ds = new JdbcDataSource();
    ds.setURL("jdbc:h2:mem:fin_app_saga_"
        + UUID.randomUUID().toString().replace("-", "") + ";MODE=MySQL;DB_CLOSE_DELAY=-1");
    try (InputStream in = getClass().getResourceAsStream("/db/extensions/V101__durable_saga_tables.sql");
         Connection conn = ds.getConnection();
         Statement st = conn.createStatement()) {
      for (String raw : new String(in.readAllBytes(), StandardCharsets.UTF_8).split(";")) {
        String sql = raw.strip();
        if (!sql.isEmpty()) {
          st.execute(sql);
        }
      }
    }
    AtomicLong sagaIds = new AtomicLong(9000L);
    JdbcSagaStore store = new JdbcSagaStore(sagaIds::incrementAndGet, CLOCK);
    DurableSagaExecutor executor =
        new DurableSagaExecutor(store, SagaRetryPolicy.defaults(), SagaAlertSink.noop(), CLOCK);
    RefundReservationSagaCoordinator saga =
        new RefundReservationSagaCoordinator(repo, port, ds, store, executor);
    assertEquals("RESERVED", saga.advance(10L, "req-u").orElseThrow().status.name());
    assertEquals(SagaStatus.MANUAL_INTERVENTION, saga.findSaga(10L, "req-u").orElseThrow().status());
    assertEquals("RELEASED", saga.advance(10L, "req-f").orElseThrow().status.name());
    assertEquals(SagaStatus.COMPLETED, saga.findSaga(10L, "req-f").orElseThrow().status());
    assertFalse(saga.advance(10L, "missing").isPresent());
  }
}
