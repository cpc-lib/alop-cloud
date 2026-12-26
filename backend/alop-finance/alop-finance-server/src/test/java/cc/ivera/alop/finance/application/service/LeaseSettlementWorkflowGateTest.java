package cc.ivera.alop.finance.application.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import cc.ivera.alop.framework.common.error.BusinessException;
import cc.ivera.alop.framework.common.workflow.WorkflowApprovalPort;
import java.time.Clock;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.Test;

class LeaseSettlementWorkflowGateTest {

  @Test
  void blocksDepositSettlementUntilWorkflowApproved() {
    JdbcDataSource ds = new JdbcDataSource();
    ds.setURL("jdbc:h2:mem:fin_wf_" + UUID.randomUUID().toString().replace("-", "") + ";MODE=MySQL;DB_CLOSE_DELAY=-1");
    FinanceEnterpriseService svc = new FinanceEnterpriseService(
        ds, new AtomicLong(100L)::incrementAndGet, Clock.systemUTC());
    svc.setWorkflowApprovalPort(new WorkflowApprovalPort() {
      @Override
      public ApprovalSnapshot startApproval(StartApprovalRequest req) {
        return new ApprovalSnapshot(1L, "wf-1", req.processKey(), "RUNNING", 2L);
      }

      @Override
      public Optional<ApprovalSnapshot> findApproval(long tenantId, String businessType, long businessId) {
        assertEquals("LEASE_SETTLEMENT", businessType);
        return Optional.of(new ApprovalSnapshot(1L, "wf-1", "lease-settlement-approval", "RUNNING", 2L));
      }
    });

    BusinessException ex = assertThrows(BusinessException.class,
        () -> svc.settleSecurityDeposit(100L, 988001L, 0, List.of(), true, "lease end", 1001L));
    assertEquals("LEASE_SETTLEMENT_APPROVAL_REQUIRED", ex.error().code());
  }
}
