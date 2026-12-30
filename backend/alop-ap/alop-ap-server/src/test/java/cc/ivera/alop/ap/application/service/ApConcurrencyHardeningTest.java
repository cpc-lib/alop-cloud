package cc.ivera.alop.ap.application.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import cc.ivera.alop.framework.common.error.BusinessException;
import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.Statement;
import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.Test;

/**
 * Multi-thread concurrency tests for P0-10 in alop-ap (concurrent createPaymentRequest over-request
 * prevention and withdraw bridge CAS claim).
 */
class ApConcurrencyHardeningTest {

  private static JdbcDataSource createDs() throws Exception {
    JdbcDataSource ds = new JdbcDataSource();
    ds.setURL("jdbc:h2:mem:ap_conc_" + UUID.randomUUID().toString().replace("-", "")
        + ";MODE=MySQL;DB_CLOSE_DELAY=-1");
    try (Connection conn = ds.getConnection(); Statement st = conn.createStatement()) {
      st.execute("CREATE TABLE supplier (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, supplier_no VARCHAR(64) NOT NULL, supplier_name VARCHAR(256) NOT NULL, supplier_type VARCHAR(32) NOT NULL, tax_no VARCHAR(128), bank_name VARCHAR(256), bank_account_ciphertext VARCHAR(512), status VARCHAR(32) NOT NULL, version INT NOT NULL DEFAULT 0, created_at TIMESTAMP NOT NULL, updated_at TIMESTAMP NOT NULL)");
      st.execute("CREATE TABLE payable (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, payable_no VARCHAR(64) NOT NULL, supplier_id BIGINT NOT NULL, source_type VARCHAR(32) NOT NULL, source_id BIGINT NOT NULL, currency CHAR(3) NOT NULL, original_amount DECIMAL(18,2) NOT NULL, adjustment_amount DECIMAL(18,2) NOT NULL DEFAULT 0, payable_amount DECIMAL(18,2) NOT NULL, paid_amount DECIMAL(18,2) NOT NULL DEFAULT 0, outstanding_amount DECIMAL(18,2) NOT NULL, due_date DATE NOT NULL, status VARCHAR(32) NOT NULL, version INT NOT NULL DEFAULT 0, created_at TIMESTAMP NOT NULL, updated_at TIMESTAMP NOT NULL)");
      st.execute("CREATE TABLE payment_request (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, request_no VARCHAR(64) NOT NULL, supplier_id BIGINT NOT NULL, currency CHAR(3) NOT NULL, requested_amount DECIMAL(18,2) NOT NULL, status VARCHAR(32) NOT NULL, version INT NOT NULL DEFAULT 0, created_at TIMESTAMP NOT NULL, updated_at TIMESTAMP NOT NULL)");
      st.execute("CREATE TABLE payment_request_item (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, payment_request_id BIGINT NOT NULL, payable_id BIGINT NOT NULL, amount DECIMAL(18,2) NOT NULL)");
    }
    return ds;
  }

  @Test
  void concurrentCreatePaymentRequestAllowsStrictlyOneWinnerForFullPayable() throws Exception {
    JdbcDataSource ds = createDs();
    AtomicLong ids = new AtomicLong(1000L);
    ApPayableService svc = new ApPayableService(ds, ids::incrementAndGet, Clock.systemUTC());
    var sup = svc.createSupplier(10L, "SUP-RACE", "VendorA", "VENDOR", "TAX-1", "BOC", "tok");
    long pid = svc.createPayable(10L, "AP-RACE-1", sup.id(), "OWNER_SETTLEMENT", 9001L,
        "CNY", new BigDecimal("10000.00"), LocalDate.of(2026, 12, 31));

    int threads = 12;
    ExecutorService pool = Executors.newFixedThreadPool(threads);
    CountDownLatch start = new CountDownLatch(1);
    AtomicInteger winners = new AtomicInteger();
    AtomicInteger conflicts = new AtomicInteger();
    List<Future<?>> futures = new ArrayList<>();
    for (int i = 0; i < threads; i++) {
      futures.add(pool.submit(() -> {
        try {
          start.await();
          svc.createPaymentRequest(10L, "CNY",
              List.of(new ApPayableService.PaymentRequestItemCmd(pid, new BigDecimal("10000.00"))));
          winners.incrementAndGet();
        } catch (BusinessException ex) {
          conflicts.incrementAndGet();
        } catch (Exception ex) {
          throw new RuntimeException(ex);
        }
      }));
    }
    start.countDown();
    for (Future<?> f : futures) {
      f.get();
    }
    pool.shutdown();

    assertEquals(1, winners.get(), "Strictly one payment request should succeed for full 10000.00");
    assertEquals(threads - 1, conflicts.get());
    assertEquals(1, svc.listPaymentRequests(10L, "SUBMITTED").size());

    // Claiming for withdraw must succeed strictly once
    long reqId = svc.listPaymentRequests(10L, "SUBMITTED").get(0).id();
    var claimed = svc.claimPaymentRequestForWithdraw(10L, reqId);
    assertEquals("SUBMITTED", claimed.previousStatus());
    assertThrows(BusinessException.class, () -> svc.claimPaymentRequestForWithdraw(10L, reqId));

    // Revert restores SUBMITTED cleanly
    svc.revertPaymentRequestFromProcessing(10L, reqId, claimed.previousStatus(), claimed.versionAfterClaim());
    assertEquals(1, svc.listPaymentRequests(10L, "SUBMITTED").size());
  }
}
