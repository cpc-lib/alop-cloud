package cc.ivera.alop.operations.interfaces.rest;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

import cc.ivera.alop.framework.common.tenant.TenantContext;
import cc.ivera.alop.framework.common.web.ApiEnvelope;
import cc.ivera.alop.framework.common.workflow.WorkflowApprovalPort;
import cc.ivera.alop.framework.mybatis.MybatisSqlSessionFactoryHelper;
import cc.ivera.alop.operations.application.service.OperationsWorkOrderService;
import cc.ivera.alop.operations.application.service.WorkOrderBillingDispatchService;
import cc.ivera.alop.operations.infrastructure.persistence.mapper.WorkOrderBillingDispatchMapper;
import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.Statement;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import org.apache.ibatis.session.SqlSessionFactory;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

class AppWorkOrderV1ControllerTest {

  @Test
  void createsListsQuotesRejectsConfirmsAndVerifiesWorkOrderScopedByTenant() throws Exception {
    JdbcDataSource ds = new JdbcDataSource();
    ds.setURL("jdbc:h2:mem:app_wo_" + UUID.randomUUID().toString().replace("-", "") + ";MODE=MySQL;DB_CLOSE_DELAY=-1");
    try (Connection conn = ds.getConnection(); Statement st = conn.createStatement()) {
      st.execute("CREATE TABLE operation_work_order (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, work_order_no VARCHAR(64) NOT NULL, work_order_type VARCHAR(32) NOT NULL, resource_unit_id BIGINT NULL, customer_id BIGINT NULL, priority VARCHAR(16) NOT NULL, status VARCHAR(32) NOT NULL, assignee_id BIGINT NULL, sla_due_at TIMESTAMP NULL, description VARCHAR(512) NULL, version INT NOT NULL DEFAULT 0, created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP, updated_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP)");
      st.execute("CREATE TABLE operation_work_order_log (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, work_order_id BIGINT NOT NULL, action VARCHAR(32) NOT NULL, from_status VARCHAR(32) NULL, to_status VARCHAR(32) NULL, operator_id BIGINT NULL, remark VARCHAR(512) NULL, occurred_at TIMESTAMP NOT NULL)");
      st.execute("CREATE TABLE work_order_charge (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, work_order_id BIGINT NOT NULL, charge_mode VARCHAR(32) NOT NULL, payer_type VARCHAR(32) NOT NULL, responsibility_reason VARCHAR(256) NULL, material_fee DECIMAL(12,2) NOT NULL DEFAULT 0.00, labor_fee DECIMAL(12,2) NOT NULL DEFAULT 0.00, total_amount DECIMAL(12,2) NOT NULL DEFAULT 0.00, vendor_settle_amount DECIMAL(12,2) NOT NULL DEFAULT 0.00, currency CHAR(3) NOT NULL DEFAULT 'CNY', payment_status VARCHAR(32) NOT NULL DEFAULT 'NOT_REQUIRED', bill_id BIGINT NULL, ap_payable_id BIGINT NULL, user_confirmed_at TIMESTAMP NULL, version INT NOT NULL DEFAULT 0, updated_at TIMESTAMP NOT NULL)");
      st.execute("CREATE TABLE work_order_dispatch (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, work_order_id BIGINT NOT NULL, dispatch_mode VARCHAR(32) NOT NULL, assignee_type VARCHAR(32) NOT NULL, assignee_id BIGINT NULL, supplier_id BIGINT NULL, status VARCHAR(32) NOT NULL, respond_deadline_at TIMESTAMP NULL, accepted_at TIMESTAMP NULL, arrived_at TIMESTAMP NULL, completed_at TIMESTAMP NULL, checkin_lat DECIMAL(10,7) NULL, checkin_lng DECIMAL(10,7) NULL, before_file_ids VARCHAR(512) NULL, after_file_ids VARCHAR(512) NULL, warranty_days INT NOT NULL DEFAULT 30, version INT NOT NULL DEFAULT 0, updated_at TIMESTAMP NOT NULL)");
    }

    AtomicLong ids = new AtomicLong(500L);
    OperationsWorkOrderService service = new OperationsWorkOrderService(ds, ids::incrementAndGet);
    SqlSessionFactory billingFactory = MybatisSqlSessionFactoryHelper.build(
        ds, List.of(WorkOrderBillingDispatchMapper.class), List.of("mapper/WorkOrderBillingDispatchMapper.xml"));
    WorkOrderBillingDispatchService billingService =
        new WorkOrderBillingDispatchService(billingFactory, ids::incrementAndGet, Clock.systemUTC());
    AtomicBoolean approvedFlag = new AtomicBoolean(false);
    billingService.setWorkflowApprovalPort(new WorkflowApprovalPort() {
      @Override
      public ApprovalSnapshot startApproval(StartApprovalRequest req) {
        return new ApprovalSnapshot(1L, "wf-1", req.processKey(), "RUNNING", 2L);
      }

      @Override
      public Optional<ApprovalSnapshot> findApproval(long tenantId, String businessType, long businessId) {
        return Optional.of(new ApprovalSnapshot(
            1L, "wf-1", "work-order-quote-approval", approvedFlag.get() ? "APPROVED" : "RUNNING", 2L));
      }
    });

    AppWorkOrderV1Controller controller = new AppWorkOrderV1Controller(service, billingService);

    TenantContext t10 = new TenantContext(10L, 100L, 300L);
    TenantContext otherSameTenant = new TenantContext(10L, 101L, 999L);
    TenantContext t20 = new TenantContext(20L, 200L, 301L);
    ResponseEntity<ApiEnvelope<AppWorkOrderV1Controller.WorkOrderCreatedResponse>> created = controller.createWorkOrder(
        t10,
        new AppWorkOrderV1Controller.AppCreateWorkOrderReq(
            "WO-APP-01", "REPAIR", 701L, "HIGH", Instant.now().plusSeconds(3600), "Light bulb replacement"),
        "t1");
    assertEquals(HttpStatus.OK, created.getStatusCode());
    long woId = created.getBody().data().workOrderId();

    ResponseEntity<ApiEnvelope<List<AppWorkOrderV1Controller.CustomerWorkOrderItem>>> list = controller.listMyWorkOrders(t10, "t2");
    assertEquals(1, list.getBody().data().size());

    assertEquals(HttpStatus.OK, controller.getMyWorkOrder(t10, woId, "t3").getStatusCode());
    assertEquals(HttpStatus.NOT_FOUND, controller.getMyWorkOrder(t20, woId, "t4").getStatusCode());
    assertEquals(0, controller.listMyWorkOrders(otherSameTenant, "t5").getBody().data().size());
    assertEquals(HttpStatus.NOT_FOUND, controller.getMyWorkOrder(otherSameTenant, woId, "t6").getStatusCode());

    // Manager quotes PAID charge; before workflow approval, confirm-quote blocked (409), reject allowed
    var quoted = billingService.upsertCharge(
        10L, woId, null, "PAID", "TENANT", "人为损坏换芯",
        new BigDecimal("120.00"), new BigDecimal("180.00"), new BigDecimal("150.00"), "CNY");
    var summaryBefore = controller.getBillingSummary(t10, woId, "t7");
    assertEquals(HttpStatus.OK, summaryBefore.getStatusCode());
    assertEquals("RUNNING", summaryBefore.getBody().data().charge().quoteApprovalStatus());
    assertEquals(HttpStatus.CONFLICT, controller.confirmQuote(
        t10, woId, new AppWorkOrderV1Controller.AppConfirmQuoteReq(quoted.version()), "t8").getStatusCode());

    // Other same-tenant user cannot reject or verify
    assertEquals(HttpStatus.NOT_FOUND, controller.rejectQuote(
        otherSameTenant, woId, new AppWorkOrderV1Controller.AppRejectQuoteReq(quoted.version(), "idor"), "t9").getStatusCode());
    assertEquals(HttpStatus.NOT_FOUND, controller.verifyAndRate(
        otherSameTenant, woId, new AppWorkOrderV1Controller.AppVerifyRateReq(5, "idor"), "t9b").getStatusCode());

    // Owner rejects quote -> QUOTE_REJECTED -> manager re-quotes -> internal workflow approves -> owner confirms
    var rejected = controller.rejectQuote(
        t10, woId, new AppWorkOrderV1Controller.AppRejectQuoteReq(quoted.version(), "价格偏高"), "t10");
    assertEquals(HttpStatus.OK, rejected.getStatusCode());
    assertEquals("QUOTE_REJECTED", rejected.getBody().data().paymentStatus());

    var revised = billingService.upsertCharge(
        10L, woId, rejected.getBody().data().version(), "PAID", "TENANT", "优惠调整后报价",
        new BigDecimal("100.00"), new BigDecimal("120.00"), new BigDecimal("110.00"), "CNY");
    approvedFlag.set(true);
    var confirmed = controller.confirmQuote(
        t10, woId, new AppWorkOrderV1Controller.AppConfirmQuoteReq(revised.version()), "t11");
    assertEquals(HttpStatus.OK, confirmed.getStatusCode());
    assertEquals("BILLED", confirmed.getBody().data().paymentStatus());
    assertEquals("APPROVED", confirmed.getBody().data().quoteApprovalStatus());

    // Verify & rate blocked while OPEN (409), succeeds once COMPLETED -> CLOSED, duplicate 409
    assertEquals(HttpStatus.CONFLICT, controller.verifyAndRate(
        t10, woId, new AppWorkOrderV1Controller.AppVerifyRateReq(5, "too early"), "t12").getStatusCode());
    assertEquals(HttpStatus.BAD_REQUEST, controller.verifyAndRate(
        t10, woId, new AppWorkOrderV1Controller.AppVerifyRateReq(6, "invalid rating"), "t12b").getStatusCode());

    service.assignAndComplete(10L, woId, 2001L);
    var verified = controller.verifyAndRate(
        t10, woId, new AppWorkOrderV1Controller.AppVerifyRateReq(5, "师傅准时专业，已彻底修好"), "t13");
    assertEquals(HttpStatus.OK, verified.getStatusCode());
    assertEquals("CLOSED", verified.getBody().data().status());
    assertEquals(5, verified.getBody().data().rating());
    assertEquals(HttpStatus.CONFLICT, controller.verifyAndRate(
        t10, woId, new AppWorkOrderV1Controller.AppVerifyRateReq(4, "repeat"), "t14").getStatusCode());

    var summaryAfter = controller.getBillingSummary(t10, woId, "t15");
    assertNotNull(summaryAfter.getBody().data().verification());
    assertEquals(5, summaryAfter.getBody().data().verification().rating());
    assertEquals("师傅准时专业，已彻底修好", summaryAfter.getBody().data().verification().comment());
  }
}
