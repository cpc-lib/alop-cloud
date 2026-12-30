package cc.ivera.alop.operations.application.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import cc.ivera.alop.framework.common.error.BusinessException;
import cc.ivera.alop.framework.common.workflow.WorkflowApprovalPort;
import cc.ivera.alop.framework.mybatis.MybatisSqlSessionFactoryHelper;
import cc.ivera.alop.operations.infrastructure.persistence.mapper.WorkOrderBillingDispatchMapper;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.Statement;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import org.apache.ibatis.session.SqlSessionFactory;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.Test;

/**
 * Concurrency hardening unit tests for P0-12 (work order charge BILLED immutability & single bill trigger)
 * and P1-22 (concurrent HR leave submit starts exactly one workflow instance).
 */
class OperationsConcurrencyHardeningTest {

  private static JdbcDataSource setupHrDb() throws Exception {
    JdbcDataSource ds = new JdbcDataSource();
    ds.setURL("jdbc:h2:mem:hr_conc_" + UUID.randomUUID().toString().replace("-", "") + ";MODE=MySQL;DB_CLOSE_DELAY=-1");
    Path root = Path.of("").toAbsolutePath();
    while (!Files.isDirectory(root.resolve("spec/alop-v7.0"))) {
      root = root.getParent();
    }
    String ddl = Files.readString(root.resolve(
        "backend/alop-operations/alop-operations-server/src/main/resources/db/extensions/V101__hr_leave_request.sql"));
    ddl = ddl.replaceAll("\\)\\s*ENGINE=InnoDB[^;]*;", ");");
    try (Connection conn = ds.getConnection(); Statement st = conn.createStatement()) {
      for (String stmt : ddl.split(";")) {
        String s = stmt.trim();
        if (!s.isEmpty()) {
          st.execute(s);
        }
      }
    }
    return ds;
  }

  private static JdbcDataSource setupChargeDb() throws Exception {
    JdbcDataSource ds = new JdbcDataSource();
    ds.setURL("jdbc:h2:mem:wo_conc_" + UUID.randomUUID().toString().replace("-", "") + ";MODE=MySQL;DB_CLOSE_DELAY=-1");
    try (Connection conn = ds.getConnection(); Statement st = conn.createStatement()) {
      st.execute("CREATE TABLE work_order_charge ("
          + "id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, work_order_id BIGINT NOT NULL, "
          + "charge_mode VARCHAR(32) NOT NULL, payer_type VARCHAR(32) NOT NULL, "
          + "responsibility_reason VARCHAR(256) NULL, "
          + "material_fee DECIMAL(12,2) NOT NULL DEFAULT 0.00, labor_fee DECIMAL(12,2) NOT NULL DEFAULT 0.00, "
          + "total_amount DECIMAL(12,2) NOT NULL DEFAULT 0.00, vendor_settle_amount DECIMAL(12,2) NOT NULL DEFAULT 0.00, "
          + "currency CHAR(3) NOT NULL DEFAULT 'CNY', payment_status VARCHAR(32) NOT NULL DEFAULT 'NOT_REQUIRED', "
          + "bill_id BIGINT NULL, ap_payable_id BIGINT NULL, user_confirmed_at TIMESTAMP NULL, "
          + "version INT NOT NULL DEFAULT 0, updated_at TIMESTAMP NOT NULL)");
      st.execute("CREATE TABLE work_order_dispatch ("
          + "id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, work_order_id BIGINT NOT NULL, "
          + "dispatch_mode VARCHAR(32) NOT NULL, assignee_type VARCHAR(32) NOT NULL, "
          + "assignee_id BIGINT NULL, supplier_id BIGINT NULL, status VARCHAR(32) NOT NULL, "
          + "respond_deadline_at TIMESTAMP NULL, accepted_at TIMESTAMP NULL, arrived_at TIMESTAMP NULL, "
          + "completed_at TIMESTAMP NULL, checkin_lat DECIMAL(10,7) NULL, checkin_lng DECIMAL(10,7) NULL, "
          + "before_file_ids VARCHAR(512) NULL, after_file_ids VARCHAR(512) NULL, "
          + "warranty_days INT NOT NULL DEFAULT 30, version INT NOT NULL DEFAULT 0, updated_at TIMESTAMP NOT NULL)");
    }
    return ds;
  }

  @Test
  void billedChargeCannotBeRevertedToQuotedByUpsertOrNullVersion() throws Exception {
    JdbcDataSource ds = setupChargeDb();
    SqlSessionFactory factory = MybatisSqlSessionFactoryHelper.build(
        ds, List.of(WorkOrderBillingDispatchMapper.class), List.of("mapper/WorkOrderBillingDispatchMapper.xml"));
    Clock clock = Clock.fixed(Instant.parse("2026-12-30T01:00:00Z"), ZoneOffset.UTC);
    WorkOrderBillingDispatchService service = new WorkOrderBillingDispatchService(
        factory, new AtomicLong(5000L)::incrementAndGet, clock);

    var quoted = service.upsertCharge(
        100L, 901L, null, "PAID", "TENANT", "门锁维修",
        new BigDecimal("100.00"), new BigDecimal("50.00"), new BigDecimal("40.00"), "CNY");
    assertEquals("QUOTED", quoted.paymentStatus());

    // Null expectedVersion on existing row must be rejected (P0-12)
    assertThrows(BusinessException.class, () -> service.upsertCharge(
        100L, 901L, null, "PAID", "TENANT", "overwrite without version",
        new BigDecimal("10.00"), new BigDecimal("10.00"), new BigDecimal("10.00"), "CNY"));

    var confirmed = service.confirmQuote(100L, 901L, quoted.version());
    assertEquals("BILLED", confirmed.paymentStatus());

    // Even with current version, upsertCharge must NOT overwrite BILLED back to QUOTED
    BusinessException conflict = assertThrows(BusinessException.class, () -> service.upsertCharge(
        100L, 901L, confirmed.version(), "PAID", "TENANT", "late revise after confirm",
        new BigDecimal("200.00"), new BigDecimal("50.00"), new BigDecimal("40.00"), "CNY"));
    assertEquals("OPTIMISTIC_LOCK_CONFLICT", conflict.error().code());
    assertEquals("BILLED", service.getCharge(100L, 901L).paymentStatus());
  }

  @Test
  void concurrentHrLeaveSubmitInvokesWorkflowStartStrictlyOnce() throws Exception {
    JdbcDataSource ds = setupHrDb();
    Clock fixed = Clock.fixed(Instant.parse("2026-12-30T01:00:00Z"), ZoneOffset.UTC);
    HrLeaveRequestService svc = new HrLeaveRequestService(ds, new AtomicLong(900L)::incrementAndGet, fixed);

    AtomicInteger workflowStarts = new AtomicInteger();
    svc.setWorkflowApprovalPort(new WorkflowApprovalPort() {
      @Override
      public ApprovalSnapshot startApproval(StartApprovalRequest req) {
        int n = workflowStarts.incrementAndGet();
        return new ApprovalSnapshot(100L + n, "wf-100-" + n, req.processKey(), "RUNNING", 10L);
      }

      @Override
      public Optional<ApprovalSnapshot> findApproval(long tenantId, String businessType, long businessId) {
        return Optional.empty();
      }
    });

    var draft = svc.createDraft(100L, 1001L, new HrLeaveRequestService.CreateLeaveCmd(
        "LV-CONC-001", "ANNUAL",
        Instant.parse("2027-02-01T09:00:00Z"), Instant.parse("2027-02-03T18:00:00Z"),
        new BigDecimal("3.0"), "Concurrency test", null));

    int threads = 8;
    ExecutorService pool = Executors.newFixedThreadPool(threads);
    CountDownLatch ready = new CountDownLatch(threads);
    CountDownLatch go = new CountDownLatch(1);
    AtomicInteger succeeded = new AtomicInteger();
    AtomicInteger conflicts = new AtomicInteger();
    List<Future<?>> futures = new ArrayList<>();
    for (int i = 0; i < threads; i++) {
      futures.add(pool.submit(() -> {
        ready.countDown();
        try {
          go.await();
          svc.submitForApproval(100L, 1001L, draft.id(), 0);
          succeeded.incrementAndGet();
        } catch (BusinessException ex) {
          if ("OPTIMISTIC_LOCK_CONFLICT".equals(ex.error().code())) {
            conflicts.incrementAndGet();
          }
        } catch (Exception ignored) {
        }
      }));
    }
    ready.await();
    go.countDown();
    for (Future<?> f : futures) {
      f.get();
    }
    pool.shutdown();

    assertEquals(1, succeeded.get(), "Exactly 1 concurrent submit must win DRAFT -> PENDING CAS");
    assertEquals(threads - 1, conflicts.get(), "All losing threads must receive clean 409 conflict");
    assertEquals(1, workflowStarts.get(), "WorkflowApprovalPort.startApproval must be called strictly once");
    assertTrue(svc.listMyRequests(100L, 1001L, 10).get(0).workflowInstanceId().startsWith("wf-100-"));
  }
}
