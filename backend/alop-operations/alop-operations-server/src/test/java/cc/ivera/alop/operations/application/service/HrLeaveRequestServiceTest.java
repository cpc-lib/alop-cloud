package cc.ivera.alop.operations.application.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import cc.ivera.alop.framework.common.error.BusinessException;
import cc.ivera.alop.framework.common.workflow.WorkflowApprovalPort;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.Statement;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.Test;

class HrLeaveRequestServiceTest {

  private static JdbcDataSource setupDb() throws Exception {
    JdbcDataSource ds = new JdbcDataSource();
    ds.setURL("jdbc:h2:mem:hr_leave_" + UUID.randomUUID().toString().replace("-", "") + ";MODE=MySQL;DB_CLOSE_DELAY=-1");
    Path root = Path.of("").toAbsolutePath();
    while (!Files.isDirectory(root.resolve("spec/alop-v7.0"))) {
      root = root.getParent();
    }
    String ddl = Files.readString(root.resolve(
        "backend/alop-operations/alop-operations-server/src/main/resources/db/extensions/V101__hr_leave_request.sql"));
    // H2 compat: strip ENGINE/DEFAULT CHARSET suffix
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

  @Test
  void supportsDraftSubmitWorkflowSelfApprovalGuardAndCancel() throws Exception {
    JdbcDataSource ds = setupDb();
    Clock fixed = Clock.fixed(Instant.parse("2026-12-26T00:00:00Z"), ZoneOffset.UTC);
    HrLeaveRequestService svc = new HrLeaveRequestService(ds, new AtomicLong(500L)::incrementAndGet, fixed);

    boolean[] wfApproved = {false};
    String[] lastLevel = {null};
    svc.setWorkflowApprovalPort(new WorkflowApprovalPort() {
      @Override
      public ApprovalSnapshot startApproval(StartApprovalRequest req) {
        assertEquals("hr-leave-approval", req.processKey());
        assertEquals("HR_LEAVE", req.businessType());
        lastLevel[0] = req.amountLevel();
        return new ApprovalSnapshot(9L, "wf-100-9", req.processKey(), "RUNNING", 10L);
      }

      @Override
      public Optional<ApprovalSnapshot> findApproval(long tenantId, String businessType, long businessId) {
        return Optional.of(new ApprovalSnapshot(9L, "wf-100-9", "hr-leave-approval",
            wfApproved[0] ? "APPROVED" : "RUNNING", 10L));
      }
    });

    // 1. Create 5-day annual leave -> amountLevel should be LONG
    var draft = svc.createDraft(100L, 1001L, new HrLeaveRequestService.CreateLeaveCmd(
        "LV-2026-001", "ANNUAL",
        Instant.parse("2027-01-04T09:00:00Z"), Instant.parse("2027-01-08T18:00:00Z"),
        new BigDecimal("5.0"), "Family vacation", null));
    assertEquals("DRAFT", draft.status());

    // 2. Submit -> PENDING with workflowInstanceId
    var pending = svc.submitForApproval(100L, 1001L, draft.id(), 0);
    assertEquals("PENDING", pending.status());
    assertEquals("wf-100-9", pending.workflowInstanceId());
    assertEquals("LONG", lastLevel[0]);

    // 3. Self-approval blocked (403)
    BusinessException selfEx = assertThrows(BusinessException.class,
        () -> svc.approve(100L, 1001L, draft.id(), 1));
    assertEquals("HR_LEAVE_SELF_APPROVAL_FORBIDDEN", selfEx.error().code());

    // 4. Approve while workflow RUNNING blocked (409)
    BusinessException pendEx = assertThrows(BusinessException.class,
        () -> svc.approve(100L, 1002L, draft.id(), 1));
    assertEquals("HR_LEAVE_WORKFLOW_PENDING", pendEx.error().code());

    // 5. Cross-tenant isolated
    assertThrows(BusinessException.class, () -> svc.approve(200L, 1002L, draft.id(), 1));

    // 6. Workflow approved -> manager approves cleanly
    wfApproved[0] = true;
    var approved = svc.approve(100L, 1002L, draft.id(), 1);
    assertEquals("APPROVED", approved.status());
    assertEquals(1002L, approved.approverId());

    // 7. Short leave (1 day) -> SHORT and applicant cancels
    var shortDraft = svc.createDraft(100L, 1001L, new HrLeaveRequestService.CreateLeaveCmd(
        "LV-2026-002", "SICK",
        Instant.parse("2027-01-12T09:00:00Z"), Instant.parse("2027-01-12T18:00:00Z"),
        new BigDecimal("1.0"), "Medical checkup", null));
    var shortPending = svc.submitForApproval(100L, 1001L, shortDraft.id(), 0);
    assertEquals("SHORT", lastLevel[0]);
    var cancelled = svc.cancel(100L, 1001L, shortPending.id(), 1);
    assertEquals("CANCELLED", cancelled.status());
    assertEquals(2, svc.listMyRequests(100L, 1001L, 20).size());
  }
}
