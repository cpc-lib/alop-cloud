package cc.ivera.alop.operations.application.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import cc.ivera.alop.framework.common.error.BusinessException;
import cc.ivera.alop.framework.mybatis.MybatisSqlSessionFactoryHelper;
import cc.ivera.alop.operations.infrastructure.persistence.mapper.WorkOrderBillingDispatchMapper;
import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.Statement;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;
import org.apache.ibatis.session.SqlSessionFactory;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.Test;

class WorkOrderBillingDispatchServiceTest {

  private static JdbcDataSource createDs() throws Exception {
    JdbcDataSource ds = new JdbcDataSource();
    ds.setURL("jdbc:h2:mem:wo_ext_" + UUID.randomUUID().toString().replace("-", "") + ";MODE=MySQL;DB_CLOSE_DELAY=-1");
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
  void supportsFreeAndPaidChargeModesWithQuoteConfirmation() throws Exception {
    JdbcDataSource ds = createDs();
    SqlSessionFactory factory = MybatisSqlSessionFactoryHelper.build(
        ds, List.of(WorkOrderBillingDispatchMapper.class), List.of("mapper/WorkOrderBillingDispatchMapper.xml"));
    Clock clock = Clock.fixed(Instant.parse("2026-12-23T10:00:00Z"), ZoneOffset.UTC);
    WorkOrderBillingDispatchService service = new WorkOrderBillingDispatchService(
        factory, new AtomicLong(1000L)::incrementAndGet, clock);

    // FREE mode forces totalAmount=0 and NOT_REQUIRED
    WorkOrderBillingDispatchService.ChargeView free = service.upsertCharge(
        100L, 501L, null, "FREE", "OWNER", "质保期内自然损耗",
        new BigDecimal("50.00"), new BigDecimal("80.00"), new BigDecimal("80.00"), "CNY");
    assertEquals("FREE", free.chargeMode());
    assertEquals(new BigDecimal("0.00"), free.totalAmount());
    assertEquals("NOT_REQUIRED", free.paymentStatus());

    // Switch to PAID mode with optimistic lock CAS
    WorkOrderBillingDispatchService.ChargeView paid = service.upsertCharge(
        100L, 501L, free.version(), "PAID", "TENANT", "人为损坏玻璃门",
        new BigDecimal("200.00"), new BigDecimal("120.00"), new BigDecimal("100.00"), "CNY");
    assertEquals("PAID", paid.chargeMode());
    assertEquals(new BigDecimal("320.00"), paid.totalAmount());
    assertEquals("QUOTED", paid.paymentStatus());

    // Stale version update rejected
    assertThrows(BusinessException.class, () ->
        service.upsertCharge(100L, 501L, 0, "FREE", "PLATFORM", "stale", BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, "CNY"));

    // User rejects initial quote -> QUOTE_REJECTED (CAS version++)
    WorkOrderBillingDispatchService.ChargeView rejected = service.rejectQuote(
        100L, 501L, paid.version(), "材料费报价偏高，请复核");
    assertEquals("QUOTE_REJECTED", rejected.paymentStatus());
    assertEquals(paid.version() + 1, rejected.version());
    assertTrue(rejected.responsibilityReason().contains("材料费报价偏高"));

    // Stale reject / confirm rejected
    assertThrows(BusinessException.class, () -> service.rejectQuote(100L, 501L, paid.version(), "stale"));

    // Manager revises quote -> back to QUOTED, then user confirms -> BILLED
    WorkOrderBillingDispatchService.ChargeView revised = service.upsertCharge(
        100L, 501L, rejected.version(), "PAID", "TENANT", "人为损坏玻璃门（调整优惠价）",
        new BigDecimal("150.00"), new BigDecimal("100.00"), new BigDecimal("90.00"), "CNY");
    assertEquals("QUOTED", revised.paymentStatus());
    assertEquals(new BigDecimal("250.00"), revised.totalAmount());

    WorkOrderBillingDispatchService.ChargeView confirmed = service.confirmQuote(100L, 501L, revised.version());
    assertEquals("BILLED", confirmed.paymentStatus());
    assertEquals(revised.version() + 1, confirmed.version());

    // Tenant isolation
    assertThrows(BusinessException.class, () -> service.getCharge(200L, 501L));
  }

  @Test
  void poolClaimUsesOptimisticLockAndFlagsExternalSettlementOnComplete() throws Exception {
    JdbcDataSource ds = createDs();
    SqlSessionFactory factory = MybatisSqlSessionFactoryHelper.build(
        ds, List.of(WorkOrderBillingDispatchMapper.class), List.of("mapper/WorkOrderBillingDispatchMapper.xml"));
    Clock clock = Clock.fixed(Instant.parse("2026-12-23T10:00:00Z"), ZoneOffset.UTC);
    WorkOrderBillingDispatchService service = new WorkOrderBillingDispatchService(
        factory, new AtomicLong(2000L)::incrementAndGet, clock);

    // Create POOL dispatch for external freelancers
    WorkOrderBillingDispatchService.DispatchView offered = service.createDispatch(
        100L, 601L, "POOL", "EXTERNAL_FREELANCER", null, null,
        LocalDateTime.of(2026, 12, 23, 12, 0), 30);
    assertEquals("OFFERED", offered.status());
    assertEquals(1, service.listOpenPoolSummaries(100L, 20).size());
    assertEquals(0, service.listOpenPoolSummaries(200L, 20).size());

    // First freelancer claims successfully with version 0
    WorkOrderBillingDispatchService.DispatchView claimed = service.claimPoolDispatch(
        100L, offered.id(), 0, "EXTERNAL_FREELANCER", 9001L, 777L);
    assertEquals("ACCEPTED", claimed.status());
    assertEquals(9001L, claimed.assigneeId());

    // Second freelancer racing with stale version 0 gets 409 conflict
    assertThrows(BusinessException.class, () -> service.claimPoolDispatch(
        100L, offered.id(), 0, "VENDOR_COMPANY", 9002L, 888L));

    // Check-in with GPS and before photos
    WorkOrderBillingDispatchService.DispatchView arrived = service.checkinDispatch(
        100L, offered.id(), claimed.version(),
        new BigDecimal("39.9968000"), new BigDecimal("116.4806000"), "101,102");
    assertEquals("ARRIVED", arrived.status());
    assertEquals("101,102", arrived.beforeFileIds());

    // Complete with after photos -> requires AP settlement for external freelancer
    WorkOrderBillingDispatchService.CompleteDispatchResult completed = service.completeDispatch(
        100L, offered.id(), arrived.version(), "201,202");
    assertEquals("COMPLETED", completed.dispatch().status());
    assertEquals("201,202", completed.dispatch().afterFileIds());
    assertTrue(completed.externalSettlementRequired());

    // Internal staff dispatch does NOT require external AP settlement
    WorkOrderBillingDispatchService.DispatchView internal = service.createDispatch(
        100L, 602L, "DIRECT", "INTERNAL_STAFF", 3001L, null, null, 30);
    WorkOrderBillingDispatchService.CompleteDispatchResult internalDone = service.completeDispatch(
        100L, internal.id(), internal.version(), "301");
    assertFalse(internalDone.externalSettlementRequired());
  }
}
