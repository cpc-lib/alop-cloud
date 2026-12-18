package com.company.alop.finance.application.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

import com.company.alop.agreement.application.service.AgreementLifecycleService;
import com.company.alop.billing.application.service.BillingService;
import com.company.alop.payment.application.service.PaymentService;
import com.company.alop.reservation.application.service.ReservationService;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.mysql.cj.jdbc.MysqlDataSource;
import com.rabbitmq.client.Channel;
import com.rabbitmq.client.ConnectionFactory;
import com.rabbitmq.client.GetResponse;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.Statement;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

/**
 * End-to-end 5-stage cross-service business closure Saga over real MySQL 8.4 + real RabbitMQ 3.13:
 * Reservation -> Agreement Sign -> Billing Issue -> Payment Callback -> Finance Allocation & Ledger.
 */
class BusinessClosureSagaIT {

  private final ObjectMapper mapper = new ObjectMapper();

  @Test
  void executesFull5StageBusinessClosureSagaOverRealMysqlAndRabbitMq() throws Exception {
    String jdbcUrl = System.getProperty("alop.mysql.jdbcUrl");
    String mysqlPwd = System.getProperty("alop.mysql.password");
    String rabbitHost = System.getProperty("alop.rabbit.host");
    String rabbitPort = System.getProperty("alop.rabbit.port");
    String rabbitUser = System.getProperty("alop.rabbit.username");
    String rabbitPwd = System.getProperty("alop.rabbit.password");
    Assumptions.assumeTrue(jdbcUrl != null && rabbitHost != null && rabbitPort != null,
        "Requires Docker MySQL + RabbitMQ system properties");

    MysqlDataSource ds = new MysqlDataSource();
    ds.setURL(jdbcUrl);
    ds.setUser("root");
    ds.setPassword(mysqlPwd);

    long tenantId = 8901L;
    try (Connection conn = ds.getConnection(); Statement st = conn.createStatement()) {
      st.execute("DELETE FROM accounting_line WHERE tenant_id = " + tenantId);
      st.execute("DELETE FROM accounting_entry WHERE tenant_id = " + tenantId);
      st.execute("DELETE FROM payment_allocation WHERE tenant_id = " + tenantId);
      st.execute("DELETE FROM collection_record WHERE tenant_id = " + tenantId);
      st.execute("DELETE FROM receivable WHERE tenant_id = " + tenantId);
      st.execute("DELETE FROM payment_callback_log WHERE tenant_id = " + tenantId);
      st.execute("DELETE FROM payment_transaction WHERE tenant_id = " + tenantId);
      st.execute("DELETE FROM payment_order WHERE tenant_id = " + tenantId);
      st.execute("DELETE FROM bill_item WHERE tenant_id = " + tenantId);
      st.execute("DELETE FROM bill WHERE tenant_id = " + tenantId);
      st.execute("DELETE FROM agreement_sign_process WHERE tenant_id = " + tenantId);
      st.execute("DELETE FROM agreement WHERE tenant_id = " + tenantId);
      st.execute("DELETE FROM reservation_item WHERE tenant_id = " + tenantId);
      st.execute("DELETE FROM reservation WHERE tenant_id = " + tenantId);
      st.execute("DELETE FROM resource_occupancy WHERE tenant_id = " + tenantId);
      st.execute("DELETE FROM resource_schedule_guard WHERE tenant_id = " + tenantId);
    }

    AtomicLong ids = new AtomicLong(890000L);
    Clock clock = Clock.systemUTC();
    ReservationService reservationService = new ReservationService(ds, ids::incrementAndGet, clock);
    AgreementLifecycleService agreementService = new AgreementLifecycleService(ds, ids::incrementAndGet, clock);
    BillingService billingService = new BillingService(ds, ids::incrementAndGet, clock);
    PaymentService paymentService = new PaymentService(ds, ids::incrementAndGet, clock);
    FinanceAllocationService financeService = new FinanceAllocationService(ds, ids::incrementAndGet, clock);

    ConnectionFactory cf = new ConnectionFactory();
    cf.setHost(rabbitHost);
    cf.setPort(Integer.parseInt(rabbitPort));
    cf.setUsername(rabbitUser);
    cf.setPassword(rabbitPwd);

    try (com.rabbitmq.client.Connection mqConn = cf.newConnection();
         Channel ch = mqConn.createChannel()) {
      String exchange = "alop.business.saga";
      ch.exchangeDeclare(exchange, "topic", false, true, null);
      String qAgreement = ch.queueDeclare("", false, true, true, null).getQueue();
      String qBilling = ch.queueDeclare("", false, true, true, null).getQueue();
      String qPayment = ch.queueDeclare("", false, true, true, null).getQueue();
      String qFinance = ch.queueDeclare("", false, true, true, null).getQueue();
      ch.queueBind(qAgreement, exchange, "reservation.created.v1");
      ch.queueBind(qBilling, exchange, "agreement.signed.v1");
      ch.queueBind(qPayment, exchange, "billing.bill.issued.v1");
      ch.queueBind(qFinance, exchange, "payment.succeeded.v1");

      // Stage 1: Reservation HELD -> publish reservation.created.v1
      ReservationService.ReservationResult resv = reservationService.createReservation(
          tenantId, "SAGA-RES-1", 501L, 601L, Instant.parse("2026-12-19T00:00:00Z"),
          List.of(new ReservationService.ReservationItemCmd(
              101L, 701L, Instant.parse("2026-12-20T00:00:00Z"), Instant.parse("2027-12-20T00:00:00Z"),
              new BigDecimal("9500.00"), Set.of(100L))));
      publish(ch, exchange, "reservation.created.v1", Map.of("reservationId", resv.reservationId(), "customerId", 501L));

      // Stage 2: Consume reservation.created.v1 -> Agreement DRAFT -> SUBMITTED -> SIGNED -> publish agreement.signed.v1
      JsonNode ev1 = consume(ch, qAgreement);
      AgreementLifecycleService.AgreementRecord ag = agreementService.createDraft(
          tenantId, "SAGA-AG-1", "LEASE", ev1.path("customerId").asLong(), 601L,
          ev1.path("reservationId").asLong(),
          Instant.parse("2026-12-20T00:00:00Z"), Instant.parse("2027-12-20T00:00:00Z"),
          "CNY", new BigDecimal("9500.00"), new BigDecimal("2000.00"));
      agreementService.submit(tenantId, ag.id(), 0);
      agreementService.sign(tenantId, ag.id(), 1, "saga-sign-req-1");
      publish(ch, exchange, "agreement.signed.v1", Map.of("agreementId", ag.id(), "customerId", 501L));

      // Stage 3: Consume agreement.signed.v1 -> Billing DRAFT -> ISSUED -> publish billing.bill.issued.v1
      JsonNode ev2 = consume(ch, qBilling);
      BillingService.BillRecord bill = billingService.createDraftBill(
          tenantId, "SAGA-BILL-1", ev2.path("agreementId").asLong(), ev2.path("customerId").asLong(),
          Instant.parse("2026-12-20T00:00:00Z"), Instant.parse("2027-01-20T00:00:00Z"),
          LocalDate.of(2026, 12, 25),
          List.of(new BillingService.BillItemCmd("RENT", "First Month Rent",
              new BigDecimal("1"), new BigDecimal("9500.00"), BigDecimal.ZERO, 1L, "{\"saga\":true}")));
      billingService.issueBill(tenantId, bill.id(), 0);
      publish(ch, exchange, "billing.bill.issued.v1",
          Map.of("billId", bill.id(), "agreementId", ag.id(), "customerId", 501L, "amount", "9500.00"));

      // Stage 4: Consume billing.bill.issued.v1 -> Payment Order + Callback SUCCEEDED -> publish payment.succeeded.v1
      JsonNode ev3 = consume(ch, qPayment);
      BigDecimal amt = new BigDecimal(ev3.path("amount").asText());
      PaymentService.PaymentOrderRecord pay = paymentService.createOrder(
          tenantId, "SAGA-PAY-1", ev3.path("customerId").asLong(), "WECHAT", "CNY", amt, "saga-idem-1");
      assertEquals("SUCCEEDED", paymentService.processCallback(
          tenantId, pay.paymentNo(), "WECHAT", "WX-SAGA-1", amt, "CNY", true, "sha256-saga"));
      publish(ch, exchange, "payment.succeeded.v1",
          Map.of("paymentOrderId", pay.id(), "billId", ev3.path("billId").asLong(),
              "agreementId", ev3.path("agreementId").asLong(), "customerId", 501L, "amount", amt.toPlainString()));

      // Stage 5: Consume payment.succeeded.v1 -> Finance Receivable + Collection + Atomic Allocation + Balanced Ledger
      JsonNode ev4 = consume(ch, qFinance);
      BigDecimal paidAmt = new BigDecimal(ev4.path("amount").asText());
      long recvId = financeService.createReceivable(
          tenantId, "SAGA-AR-1", ev4.path("customerId").asLong(), ev4.path("agreementId").asLong(),
          ev4.path("billId").asLong(), "RENT", LocalDate.of(2026, 12, 25), paidAmt);
      long colId = financeService.createCollection(
          tenantId, "SAGA-COL-1", ev4.path("customerId").asLong(), "PAYMENT",
          ev4.path("paymentOrderId").asLong(), "CNY", paidAmt);
      financeService.allocateAndPostLedger(tenantId, colId, 0, recvId, 0, paidAmt, "CNY", 1L);

      // Final end-to-end verification across all 5 domains in real MySQL 8.4
      assertEquals("SIGNED", agreementService.findAgreement(tenantId, ag.id()).orElseThrow().status());
      assertEquals("ISSUED", billingService.findBill(tenantId, bill.id()).orElseThrow().status());
      assertEquals("SUCCEEDED", paymentService.findByPaymentNo(tenantId, pay.paymentNo()).orElseThrow().status());
      assertEquals(new BigDecimal("0.00"), financeService.findReceivableOutstanding(tenantId, recvId));

      try (Connection conn = ds.getConnection();
           Statement st = conn.createStatement();
           ResultSet rs = st.executeQuery(
               "SELECT SUM(CASE WHEN direction='DEBIT' THEN amount ELSE 0 END) AS d, "
                   + "SUM(CASE WHEN direction='CREDIT' THEN amount ELSE 0 END) AS c "
                   + "FROM accounting_line WHERE tenant_id = " + tenantId)) {
        rs.next();
        assertEquals(new BigDecimal("9500.00"), rs.getBigDecimal("d"));
        assertEquals(new BigDecimal("9500.00"), rs.getBigDecimal("c"));
      }
    }
  }

  private void publish(Channel ch, String exchange, String routingKey, Map<String, Object> body) throws Exception {
    byte[] bytes = mapper.writeValueAsBytes(body);
    ch.basicPublish(exchange, routingKey, null, bytes);
  }

  private JsonNode consume(Channel ch, String queue) throws Exception {
    long deadline = System.currentTimeMillis() + 5000L;
    while (System.currentTimeMillis() < deadline) {
      GetResponse resp = ch.basicGet(queue, true);
      if (resp != null) {
        return mapper.readTree(new String(resp.getBody(), StandardCharsets.UTF_8));
      }
      Thread.sleep(50L);
    }
    throw new AssertionError("Timed out waiting for RabbitMQ message on queue " + queue);
  }
}
