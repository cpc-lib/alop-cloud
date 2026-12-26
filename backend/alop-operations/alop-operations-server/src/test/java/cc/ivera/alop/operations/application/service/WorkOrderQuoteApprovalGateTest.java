package cc.ivera.alop.operations.application.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import cc.ivera.alop.framework.common.error.BusinessException;
import cc.ivera.alop.framework.common.workflow.WorkflowApprovalPort;
import cc.ivera.alop.framework.mybatis.MybatisSqlSessionFactoryHelper;
import cc.ivera.alop.operations.infrastructure.persistence.mapper.WorkOrderBillingDispatchMapper;
import java.time.Clock;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;
import org.apache.ibatis.session.SqlSessionFactory;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.Test;

class WorkOrderQuoteApprovalGateTest {

  @Test
  void blocksConfirmQuoteUntilWorkflowApproved() {
    JdbcDataSource ds = new JdbcDataSource();
    ds.setURL("jdbc:h2:mem:wo_wf_" + UUID.randomUUID().toString().replace("-", "") + ";MODE=MySQL;DB_CLOSE_DELAY=-1");
    SqlSessionFactory factory = MybatisSqlSessionFactoryHelper.build(
        ds, List.of(WorkOrderBillingDispatchMapper.class), List.of("mapper/WorkOrderBillingDispatchMapper.xml"));
    WorkOrderBillingDispatchService svc = new WorkOrderBillingDispatchService(
        factory, new AtomicLong(100L)::incrementAndGet, Clock.systemUTC());
    svc.setWorkflowApprovalPort(new WorkflowApprovalPort() {
      @Override
      public ApprovalSnapshot startApproval(StartApprovalRequest req) {
        return new ApprovalSnapshot(1L, "wf-1", req.processKey(), "RUNNING", 2L);
      }

      @Override
      public Optional<ApprovalSnapshot> findApproval(long tenantId, String businessType, long businessId) {
        assertEquals("WORK_ORDER_CHARGE", businessType);
        return Optional.of(new ApprovalSnapshot(1L, "wf-1", "work-order-quote-approval", "RUNNING", 2L));
      }
    });

    BusinessException ex = assertThrows(BusinessException.class,
        () -> svc.confirmQuote(100L, 985001L, 0));
    assertEquals("QUOTE_APPROVAL_REQUIRED", ex.error().code());
  }
}
