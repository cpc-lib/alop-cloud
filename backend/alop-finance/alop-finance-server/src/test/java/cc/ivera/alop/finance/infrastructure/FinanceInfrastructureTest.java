package cc.ivera.alop.finance.infrastructure;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import cc.ivera.alop.finance.api.enums.ReceivableStatus;
import cc.ivera.alop.finance.application.saga.PaymentRefundPort;
import cc.ivera.alop.finance.domain.allocation.PaymentAllocation;
import cc.ivera.alop.finance.domain.allocationreversal.AllocationReversal;
import cc.ivera.alop.finance.domain.collection.CollectionRecord;
import cc.ivera.alop.finance.domain.event.ReceivableCreatedEvent;
import cc.ivera.alop.finance.domain.receivable.Receivable;
import cc.ivera.alop.finance.domain.reconciliation.ReconciliationBatch;
import cc.ivera.alop.finance.domain.refundreservation.RefundAmountReservation;
import cc.ivera.alop.finance.domain.refundreservation.RefundReservationTarget;
import cc.ivera.alop.finance.domain.securitydeposit.SecurityDepositAccount;
import cc.ivera.alop.finance.domain.unidentifiedcollection.UnidentifiedCollection;
import cc.ivera.alop.finance.infrastructure.client.HttpPaymentRefundClient;
import cc.ivera.alop.finance.infrastructure.integration.FinanceEventEnvelopeSerializer;
import cc.ivera.alop.finance.infrastructure.integration.OutboxFinanceEventPublisher;
import cc.ivera.alop.finance.infrastructure.mq.FinanceEventRouter;
import cc.ivera.alop.finance.infrastructure.persistence.repository.MybatisFinanceRepository;
import cc.ivera.alop.framework.common.error.BusinessException;
import cc.ivera.alop.framework.common.error.CommonErrors;
import cc.ivera.alop.framework.common.messaging.InternalEventContext;
import cc.ivera.alop.framework.outbox.JdbcOutboxStore;
import com.sun.net.httpserver.HttpServer;
import java.math.BigDecimal;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.Statement;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.Test;

class FinanceInfrastructureTest {

  private static final Instant NOW = Instant.parse("2026-12-20T00:00:00Z");
  private static final LocalDate DUE = LocalDate.of(2026, 12, 10);

  private static JdbcDataSource newDb() throws Exception {
    JdbcDataSource ds = new JdbcDataSource();
    ds.setURL("jdbc:h2:mem:fin_infra_" + UUID.randomUUID().toString().replace("-", "")
        + ";MODE=MySQL;DB_CLOSE_DELAY=-1");
    try (Connection conn = ds.getConnection(); Statement st = conn.createStatement()) {
      st.execute("CREATE ALIAS IF NOT EXISTS UTC_TIMESTAMP AS 'java.sql.Timestamp utcTs(int scale) { return new java.sql.Timestamp(System.currentTimeMillis()); }'");
      st.execute("CREATE TABLE receivable (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, receivable_no VARCHAR(64) NOT NULL, customer_id BIGINT NOT NULL, agreement_id BIGINT NOT NULL, bill_id BIGINT NOT NULL, charge_type VARCHAR(32) NOT NULL, due_date DATE NOT NULL, original_amount DECIMAL(18,2) NOT NULL, adjustment_amount DECIMAL(18,2) NOT NULL DEFAULT 0, receivable_amount DECIMAL(18,2) NOT NULL, allocated_amount DECIMAL(18,2) NOT NULL DEFAULT 0, outstanding_amount DECIMAL(18,2) NOT NULL, status VARCHAR(32) NOT NULL, version INT NOT NULL DEFAULT 0, created_at TIMESTAMP NOT NULL, updated_at TIMESTAMP NOT NULL)");
      st.execute("CREATE TABLE collection_record (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, collection_no VARCHAR(64) NOT NULL, customer_id BIGINT NOT NULL, collection_type VARCHAR(32) NOT NULL, source_type VARCHAR(32) NOT NULL, source_id BIGINT NOT NULL, currency CHAR(3) NOT NULL, amount DECIMAL(18,2) NOT NULL, allocated_amount DECIMAL(18,2) NOT NULL DEFAULT 0, unallocated_amount DECIMAL(18,2) NOT NULL, collection_date TIMESTAMP NOT NULL, status VARCHAR(32) NOT NULL, version INT NOT NULL DEFAULT 0)");
      st.execute("CREATE TABLE payment_allocation (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, collection_id BIGINT NOT NULL, receivable_id BIGINT NOT NULL, allocation_amount DECIMAL(18,2) NOT NULL, reserved_invoice_amount DECIMAL(18,2) NOT NULL DEFAULT 0, reserved_refund_amount DECIMAL(18,2) NOT NULL DEFAULT 0, allocation_type VARCHAR(32) NOT NULL, operator_id BIGINT NULL, allocated_at TIMESTAMP NOT NULL, status VARCHAR(32) NOT NULL, version INT NOT NULL DEFAULT 0)");
      st.execute("CREATE TABLE allocation_reversal (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, original_allocation_id BIGINT NOT NULL, reversal_amount DECIMAL(18,2) NOT NULL, reason VARCHAR(512) NOT NULL, operator_id BIGINT NOT NULL, reversed_at TIMESTAMP NOT NULL)");
      st.execute("CREATE TABLE refund_amount_reservation (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, reservation_no VARCHAR(64) NOT NULL, refund_request_id VARCHAR(128) NOT NULL, payment_order_id BIGINT NOT NULL, original_payment_transaction_id BIGINT NOT NULL, customer_id BIGINT NOT NULL, currency CHAR(3) NOT NULL, requested_amount DECIMAL(18,2) NOT NULL, reserved_amount DECIMAL(18,2) NOT NULL, confirmed_amount DECIMAL(18,2) NOT NULL DEFAULT 0, status VARCHAR(32) NOT NULL, expire_at TIMESTAMP NULL, version INT NOT NULL DEFAULT 0, created_at TIMESTAMP NOT NULL, updated_at TIMESTAMP NOT NULL)");
      st.execute("CREATE TABLE refund_reservation_target (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, refund_reservation_id BIGINT NOT NULL, target_type VARCHAR(32) NOT NULL, target_id BIGINT NOT NULL, reserved_amount DECIMAL(18,2) NOT NULL, created_at TIMESTAMP NOT NULL)");
      st.execute("CREATE TABLE security_deposit_account (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, agreement_id BIGINT NOT NULL, customer_id BIGINT NOT NULL, currency CHAR(3) NOT NULL, required_amount DECIMAL(18,2) NOT NULL, received_amount DECIMAL(18,2) NOT NULL DEFAULT 0, deducted_amount DECIMAL(18,2) NOT NULL DEFAULT 0, refunded_amount DECIMAL(18,2) NOT NULL DEFAULT 0, reserved_refund_amount DECIMAL(18,2) NOT NULL DEFAULT 0, available_balance DECIMAL(18,2) NOT NULL DEFAULT 0, status VARCHAR(32) NOT NULL, version INT NOT NULL DEFAULT 0, created_at TIMESTAMP NOT NULL, updated_at TIMESTAMP NOT NULL)");
      st.execute("CREATE TABLE unidentified_collection (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, source_type VARCHAR(32) NOT NULL, source_id BIGINT NOT NULL, payer_name_raw VARCHAR(256) NULL, currency CHAR(3) NOT NULL, amount DECIMAL(18,2) NOT NULL, received_at TIMESTAMP NOT NULL, status VARCHAR(32) NOT NULL, claimed_customer_id BIGINT NULL, claimed_agreement_id BIGINT NULL, resulting_collection_id BIGINT NULL, claimed_by BIGINT NULL, claimed_at TIMESTAMP NULL, claim_reason VARCHAR(512) NULL, version INT NOT NULL DEFAULT 0, created_at TIMESTAMP NOT NULL, updated_at TIMESTAMP NOT NULL)");
      st.execute("CREATE TABLE reconciliation_batch (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, batch_no VARCHAR(64) NOT NULL, channel VARCHAR(32) NOT NULL, statement_date DATE NOT NULL, status VARCHAR(32) NOT NULL, total_channel_count BIGINT NOT NULL DEFAULT 0, total_local_count BIGINT NOT NULL DEFAULT 0, matched_count BIGINT NOT NULL DEFAULT 0, exception_count BIGINT NOT NULL DEFAULT 0, started_at TIMESTAMP NULL, finished_at TIMESTAMP NULL)");
      st.execute("CREATE TABLE mq_outbox (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, event_id VARCHAR(64) NOT NULL, aggregate_type VARCHAR(64) NOT NULL, aggregate_id VARCHAR(64) NOT NULL, aggregate_version BIGINT NOT NULL, event_type VARCHAR(128) NOT NULL, event_version VARCHAR(16) NOT NULL, payload VARCHAR(4096) NOT NULL, status VARCHAR(16) NOT NULL, retry_count INT NOT NULL DEFAULT 0, next_retry_at TIMESTAMP NULL, claim_token VARCHAR(128) NULL, created_at TIMESTAMP NOT NULL, published_at TIMESTAMP NULL)");
      st.execute("INSERT INTO security_deposit_account VALUES (600, 10, 200, 300, 'CNY', 1000.00, 1000.00, 0, 0, 0, 1000.00, 'PAID', 0, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)");
    }
    return ds;
  }

  @Test
  void mybatisRepositoryPersistsAndEnforcesOptimisticCas() throws Exception {
    JdbcDataSource ds = newDb();
    AtomicLong ids = new AtomicLong(1000L);
    MybatisFinanceRepository repo = new MybatisFinanceRepository(ds, ids::incrementAndGet);

    Receivable r = Receivable.create(1L, 10L, "AR-001", 300L, 200L, 100L,
        "PROPERTY_MANAGEMENT_FEE", DUE, new BigDecimal("1000.00"), NOW);
    repo.save(r);
    Receivable loaded = repo.findReceivable(10L, 1L).orElseThrow();
    assertEquals(ReceivableStatus.OPEN, loaded.status);
    loaded.allocate(new BigDecimal("400.00"), NOW);
    repo.save(loaded);
    Receivable afterAlloc = repo.findReceivable(10L, 1L).orElseThrow();
    assertEquals(new BigDecimal("600.00"), afterAlloc.outstandingAmount);
    assertEquals(1, afterAlloc.version);

    Receivable stale = Receivable.rehydrate(1L, 10L, "AR-001", 300L, 200L, 100L,
        "PROPERTY_MANAGEMENT_FEE", DUE, new BigDecimal("1000.00"), BigDecimal.ZERO,
        new BigDecimal("1000.00"), BigDecimal.ZERO, new BigDecimal("1000.00"),
        ReceivableStatus.OPEN, 1, NOW, NOW);
    assertThrows(BusinessException.class, () -> repo.save(stale));

    CollectionRecord c = CollectionRecord.create(2L, 10L, "COL-001", 300L, "RECEIPT",
        "PAYMENT", 500L, "CNY", new BigDecimal("800.00"), NOW);
    repo.save(c);
    CollectionRecord loadedC = repo.findCollection(10L, 2L).orElseThrow();
    loadedC.allocate(new BigDecimal("300.00"));
    repo.save(loadedC);
    assertEquals(new BigDecimal("500.00"), repo.findCollection(10L, 2L).orElseThrow().unallocatedAmount);

    PaymentAllocation allocation = PaymentAllocation.create(3L, 10L, 2L, 1L,
        new BigDecimal("300.00"), "MANUAL", 9L, NOW);
    repo.insert(allocation);
    PaymentAllocation loadedAlloc = repo.findAllocation(10L, 3L).orElseThrow();
    loadedAlloc.reverse();
    repo.reverse(loadedAlloc, AllocationReversal.create(4L, 10L, 3L,
        new BigDecimal("300.00"), "wrong target", 9L, NOW));
    assertEquals("REVERSED", repo.findAllocation(10L, 3L).orElseThrow().status.name());

    RefundAmountReservation reservation = RefundAmountReservation.reserve(5L, 10L, "RR-001", "req-001",
        500L, 501L, 300L, "CNY", new BigDecimal("200.00"), new BigDecimal("200.00"), NOW,
        List.of(new RefundReservationTarget("ALLOCATION", 3L, new BigDecimal("200.00"))));
    repo.save(reservation);
    RefundAmountReservation loadedReservation = repo.findByRequestId(10L, "req-001").orElseThrow();
    assertEquals(1, loadedReservation.targets.size());
    loadedReservation.confirm(new BigDecimal("150.00"));
    repo.save(loadedReservation);
    assertEquals("CONFIRMED", repo.findByNo(10L, "RR-001").orElseThrow().status.name());

    SecurityDepositAccount deposit = repo.findDeposit(10L, 600L).orElseThrow();
    deposit.deduct(new BigDecimal("100.00"));
    repo.save(deposit);
    assertEquals("PARTIALLY_DEDUCTED", repo.findDeposit(10L, 600L).orElseThrow().status.name());

    UnidentifiedCollection unidentified = UnidentifiedCollection.create(
        7L, 10L, "BANK", 901L, "Acme", "CNY", new BigDecimal("3000.00"), NOW);
    repo.save(unidentified);
    UnidentifiedCollection loadedU = repo.findUnidentified(10L, 7L).orElseThrow();
    loadedU.proposeMatch();
    loadedU.submitClaim();
    loadedU.claim(300L, 200L, 55L, 9L, "matched", NOW);
    repo.save(loadedU);
    assertEquals("CLAIMED", repo.findUnidentified(10L, 7L).orElseThrow().status.name());

    ReconciliationBatch batch = ReconciliationBatch.start(8L, 10L, "RB-001", "WECHAT", DUE, NOW);
    batch.complete(10, 10, 10, 0, NOW);
    repo.save(batch);
    assertEquals("COMPLETED", repo.findBatch(10L, 8L).orElseThrow().status.name());
  }

  @Test
  void eventEnvelopeAndOutboxAndRouterWork() throws Exception {
    ReceivableCreatedEvent event = new ReceivableCreatedEvent(
        1L, 10L, 300L, 200L, "RENT", DUE, new BigDecimal("1000.00"), NOW);
    String json = FinanceEventEnvelopeSerializer.serialize("evt-1", "trace-1", event);
    assertTrue(json.contains("\"eventType\":\"finance.receivable.created.v1\""));
    assertTrue(json.contains("\"aggregateType\":\"Receivable\""));
    assertTrue(json.contains("\"receivableId\":1"));

    JdbcDataSource ds = newDb();
    var factory = InternalEventContext.class.getDeclaredMethod("provider", String.class);
    factory.setAccessible(true);
    var provider = (InternalEventContext.Provider) factory.invoke(null, "alop-finance");
    AtomicLong ids = new AtomicLong(5000L);
    OutboxFinanceEventPublisher publisher = new OutboxFinanceEventPublisher(
        ds, new JdbcOutboxStore(), provider, ids::incrementAndGet);
    publisher.publish(List.of(event));
    try (Connection conn = ds.getConnection(); Statement st = conn.createStatement();
         ResultSet rs = st.executeQuery("SELECT COUNT(1), MAX(event_type) FROM mq_outbox")) {
      rs.next();
      assertEquals(1, rs.getInt(1));
      assertEquals("finance.receivable.created.v1", rs.getString(2));
    }

    AtomicInteger routed = new AtomicInteger();
    FinanceEventRouter router = new FinanceEventRouter()
        .register("payment.payment.succeeded.v1", payload -> routed.incrementAndGet());
    assertTrue(router.route("payment.payment.succeeded.v1", "{}"));
    assertFalse(router.route("unknown.event", "{}"));
    assertEquals(1, routed.get());
  }

  @Test
  void httpPaymentRefundClientMapsOutcomesAndFailuresToUnknown() throws Exception {
    HttpServer server = HttpServer.create(new InetSocketAddress(0), 0);
    server.createContext("/internal/v1/payments/refunds/ok/status", exchange -> {
      byte[] body = "{\"outcome\":\"CONFIRMED\"}".getBytes(StandardCharsets.UTF_8);
      exchange.sendResponseHeaders(200, body.length);
      exchange.getResponseBody().write(body);
      exchange.close();
    });
    server.createContext("/internal/v1/payments/refunds/fail/status", exchange -> {
      exchange.sendResponseHeaders(404, -1);
      exchange.close();
    });
    server.createContext("/internal/v1/payments/refunds/unknown/status", exchange -> {
      exchange.sendResponseHeaders(503, -1);
      exchange.close();
    });
    server.createContext("/internal/v1/payments/refunds/denied/status", exchange -> {
      exchange.sendResponseHeaders(403, -1);
      exchange.close();
    });
    server.start();
    try {
      HttpPaymentRefundClient client = new HttpPaymentRefundClient(
          "http://localhost:" + server.getAddress().getPort());
      assertEquals(PaymentRefundPort.Outcome.CONFIRMED, client.queryRefund(10L, "ok"));
      assertEquals(PaymentRefundPort.Outcome.FAILED, client.queryRefund(10L, "fail"));
      assertEquals(PaymentRefundPort.Outcome.UNKNOWN, client.queryRefund(10L, "unknown"));
      assertEquals(PaymentRefundPort.Outcome.FAILED, client.queryRefund(10L, "missing"));
      BusinessException denied = assertThrows(BusinessException.class,
          () -> client.queryRefund(10L, "denied"));
      assertEquals(CommonErrors.INTERNAL_AUTH_FAILED.code(), denied.error().code());
      assertNotNull(client);
    } finally {
      server.stop(0);
    }
  }
}
