package cc.ivera.alop.invoice.application.saga;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import cc.ivera.alop.framework.saga.DurableSagaExecutor;
import cc.ivera.alop.framework.saga.JdbcSagaStore;
import cc.ivera.alop.framework.saga.SagaAlertSink;
import cc.ivera.alop.framework.saga.SagaInstance;
import cc.ivera.alop.framework.saga.SagaRecoveryJob;
import cc.ivera.alop.framework.saga.SagaRetryPolicy;
import cc.ivera.alop.framework.saga.SagaStatus;
import cc.ivera.alop.invoice.application.service.InvoiceQuotaReservationPort;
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

class InvoiceQuotaSagaTest {

  private static final Instant T0 = Instant.parse("2026-12-29T11:00:00Z");

  private JdbcDataSource dataSource;
  private JdbcSagaStore sagaStore;
  private List<String> alerts;
  private final AtomicLong ids = new AtomicLong(22000L);

  static final class RecordingQuotaPort implements InvoiceQuotaReservationPort {
    final List<Long> reservedApps = new ArrayList<>();
    final List<Long> releasedApps = new ArrayList<>();
    boolean failRelease = false;

    @Override
    public void reserveQuota(long tenantId, long invoiceApplicationId, long allocationId, BigDecimal amount) {
      reservedApps.add(invoiceApplicationId);
    }

    @Override
    public void releaseQuotaBestEffort(long tenantId, long invoiceApplicationId) {
      if (failRelease) {
        throw new IllegalStateException("finance quota release rejected");
      }
      releasedApps.add(invoiceApplicationId);
    }
  }

  @BeforeEach
  void setUp() throws Exception {
    dataSource = new JdbcDataSource();
    dataSource.setURL("jdbc:h2:mem:inv_quota_"
        + UUID.randomUUID().toString().replace("-", "") + ";MODE=MySQL;DB_CLOSE_DELAY=-1");
    try (InputStream in = getClass().getResourceAsStream("/db/extensions/V102__durable_saga_tables.sql");
         Connection conn = dataSource.getConnection();
         Statement st = conn.createStatement()) {
      for (String raw : new String(in.readAllBytes(), StandardCharsets.UTF_8).split(";")) {
        String sql = raw.strip();
        if (!sql.isEmpty()) {
          st.execute(sql);
        }
      }
    }
    sagaStore = new JdbcSagaStore(ids::incrementAndGet, Clock.fixed(T0, ZoneOffset.UTC));
    alerts = new ArrayList<>();
  }

  private InvoiceQuotaSaga sagaAt(RecordingQuotaPort port, Instant at, SagaRetryPolicy retryPolicy) {
    SagaAlertSink sink = (saga, reason) -> alerts.add(saga.sagaKey() + ":" + reason);
    DurableSagaExecutor executor =
        new DurableSagaExecutor(sagaStore, retryPolicy, sink, Clock.fixed(at, ZoneOffset.UTC));
    return new InvoiceQuotaSaga(port, dataSource, sagaStore, executor);
  }

  @Test
  void crashAfterIssuanceResumesViaRecoveryJobWithoutReReservingOrReIssuing() throws Exception {
    RecordingQuotaPort port = new RecordingQuotaPort();
    AtomicInteger issueCalls = new AtomicInteger();
    AtomicInteger confirmCalls = new AtomicInteger();
    List<String> confirmedInvoiceNos = new ArrayList<>();

    InvoiceQuotaSaga.InvoiceIssuer issuer = p -> {
      issueCalls.incrementAndGet();
      return InvoiceQuotaSaga.IssueOutcome.issued("INV-2026-0001");
    };
    InvoiceQuotaSaga.QuotaConfirmHook flakyConfirm = p -> {
      if (confirmCalls.incrementAndGet() == 1) {
        throw new IllegalStateException("outbox write timeout");
      }
      confirmedInvoiceNos.add(p.invoiceNo());
    };

    InvoiceQuotaSaga worker1 = sagaAt(port, T0, new SagaRetryPolicy(10, 3));
    SagaInstance waiting = worker1.execute(10L, 501L, 9001L, new BigDecimal("500.00"), issuer, flakyConfirm);
    assertEquals(SagaStatus.RETRY_WAIT, waiting.status());
    assertEquals(List.of(501L), port.reservedApps);
    assertEquals(1, issueCalls.get());

    // Lease mutual exclusion + recovery skips settled Steps 1 & 2, passes persisted invoiceNo to Step 3!
    try (Connection conn = dataSource.getConnection()) {
      assertEquals(1, sagaStore.claimDue(conn, "worker-a", T0.plusSeconds(20), T0.plusSeconds(80), 10).size());
      assertTrue(sagaStore.claimDue(conn, "worker-b", T0.plusSeconds(30), T0.plusSeconds(90), 10).isEmpty());

      SagaRecoveryJob job = new SagaRecoveryJob(
          sagaStore,
          new DurableSagaExecutor(sagaStore, new SagaRetryPolicy(10, 3), SagaAlertSink.noop(),
              Clock.fixed(T0.plusSeconds(95), ZoneOffset.UTC)),
          SagaRecoveryJob.registry(worker1.recoveryDefinition(issuer, flakyConfirm)),
          SagaAlertSink.noop(),
          Clock.fixed(T0.plusSeconds(95), ZoneOffset.UTC),
          60);
      SagaRecoveryJob.Outcome outcome = job.runOnce(conn, 10);
      assertEquals(1, outcome.claimed());
      assertEquals(1, outcome.driven());
    }

    assertEquals(1, port.reservedApps.size());
    assertEquals(1, issueCalls.get());
    assertEquals(List.of("INV-2026-0001"), confirmedInvoiceNos);
    assertEquals(SagaStatus.COMPLETED, worker1.findSaga(10L, 501L).orElseThrow().status());
  }

  @Test
  void unknownProviderOutcomeParksAndKeepsQuotaReservedWhileRejectionCompensates() throws Exception {
    RecordingQuotaPort port = new RecordingQuotaPort();
    InvoiceQuotaSaga saga = sagaAt(port, T0, new SagaRetryPolicy(5, 3));

    // 1. UNKNOWN -> MANUAL_INTERVENTION + alert, quota stays RESERVED, zero blind retry.
    AtomicInteger unknownIssueCalls = new AtomicInteger();
    SagaInstance parked = saga.execute(
        10L, 502L, 9002L, new BigDecimal("200.00"),
        p -> {
          unknownIssueCalls.incrementAndGet();
          return InvoiceQuotaSaga.IssueOutcome.unknown("nuonuo gateway timeout");
        },
        null);
    assertEquals(SagaStatus.MANUAL_INTERVENTION, parked.status());
    assertTrue(port.releasedApps.isEmpty());
    assertEquals(1, alerts.size());

    try (Connection conn = dataSource.getConnection()) {
      SagaRecoveryJob job = new SagaRecoveryJob(
          sagaStore,
          new DurableSagaExecutor(sagaStore, new SagaRetryPolicy(5, 3), SagaAlertSink.noop(),
              Clock.fixed(T0.plusSeconds(300), ZoneOffset.UTC)),
          SagaRecoveryJob.registry(saga.recoveryDefinition(null, null)),
          SagaAlertSink.noop(),
          Clock.fixed(T0.plusSeconds(300), ZoneOffset.UTC),
          60);
      assertEquals(0, job.runOnce(conn, 10).claimed());
    }
    assertEquals(1, unknownIssueCalls.get());

    // 2. Definitive rejection -> reverse compensation releases quota -> COMPENSATED.
    SagaInstance compensated = saga.execute(
        10L, 503L, 9003L, new BigDecimal("300.00"),
        p -> InvoiceQuotaSaga.IssueOutcome.rejected("TAX_NO_INVALID"),
        null);
    assertEquals(SagaStatus.COMPENSATED, compensated.status());
    assertEquals(List.of(503L), port.releasedApps);

    // 3. Compensation failure -> MANUAL_INTERVENTION + alert.
    port.failRelease = true;
    SagaInstance compFail = saga.execute(
        10L, 504L, 9004L, new BigDecimal("300.00"),
        p -> InvoiceQuotaSaga.IssueOutcome.rejected("TAX_NO_INVALID"),
        null);
    assertEquals(SagaStatus.MANUAL_INTERVENTION, compFail.status());
    assertEquals(2, alerts.size());
  }
}
