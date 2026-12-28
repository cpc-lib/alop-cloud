package cc.ivera.alop.agreement.application.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import cc.ivera.alop.agreement.interfaces.rest.AppAgreementV1Controller;
import cc.ivera.alop.framework.audit.JdbcAuditLogWriter;
import cc.ivera.alop.framework.common.error.BusinessException;
import cc.ivera.alop.framework.common.messaging.InternalEventContext;
import cc.ivera.alop.framework.common.tenant.TenantContext;
import cc.ivera.alop.framework.outbox.JdbcOutboxStore;
import java.lang.reflect.Method;
import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.Statement;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

public class AgreementRenewalAndHandoverServiceTest {

  private static JdbcDataSource createSchema() throws Exception {
    JdbcDataSource ds = new JdbcDataSource();
    ds.setURL("jdbc:h2:mem:agren_" + UUID.randomUUID().toString().replace("-", "") + ";MODE=MySQL;DB_CLOSE_DELAY=-1");
    try (Connection conn = ds.getConnection(); Statement st = conn.createStatement()) {
      st.execute("CREATE TABLE agreement (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, agreement_no VARCHAR(64) NOT NULL, agreement_type VARCHAR(32) NOT NULL, customer_id BIGINT NOT NULL, source_quotation_version_id BIGINT NOT NULL, source_reservation_id BIGINT NOT NULL, previous_agreement_id BIGINT NULL, sign_time TIMESTAMP NULL, start_time TIMESTAMP NOT NULL, end_time TIMESTAMP NOT NULL, currency CHAR(3) NOT NULL, total_amount DECIMAL(18,2) NOT NULL, deposit_amount DECIMAL(18,2) NOT NULL DEFAULT 0, status VARCHAR(32) NOT NULL, expiry_stage VARCHAR(16) NOT NULL DEFAULT 'NONE', version INT NOT NULL DEFAULT 0, created_at TIMESTAMP NOT NULL, updated_at TIMESTAMP NOT NULL)");
      st.execute("CREATE TABLE agreement_item (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, agreement_id BIGINT NOT NULL, resource_unit_id BIGINT NOT NULL, offering_id BIGINT NOT NULL, start_time TIMESTAMP NOT NULL, end_time TIMESTAMP NOT NULL, unit_price DECIMAL(20,8) NOT NULL DEFAULT 0, quantity DECIMAL(20,6) NOT NULL DEFAULT 1, discount_amount DECIMAL(18,2) NOT NULL DEFAULT 0, amount DECIMAL(18,2) NOT NULL DEFAULT 0, effective_from TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP, effective_to TIMESTAMP NULL, status VARCHAR(32) NOT NULL DEFAULT 'ACTIVE')");
      st.execute("CREATE TABLE handover_order (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, handover_no VARCHAR(64) NOT NULL, agreement_id BIGINT NOT NULL, handover_type VARCHAR(16) NOT NULL, planned_at TIMESTAMP NULL, completed_at TIMESTAMP NULL, status VARCHAR(32) NOT NULL, signed_file_id BIGINT NULL)");
      st.execute("CREATE TABLE handover_item (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, handover_order_id BIGINT NOT NULL, item_type VARCHAR(32) NOT NULL, item_name VARCHAR(128) NOT NULL, before_value VARCHAR(512) NULL, after_value VARCHAR(512) NULL, amount DECIMAL(18,2) NULL, evidence_file_id BIGINT NULL)");
      st.execute("CREATE TABLE renewal_priority (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, agreement_id BIGINT NOT NULL, customer_id BIGINT NOT NULL, resource_unit_id BIGINT NOT NULL, priority_start TIMESTAMP NOT NULL, priority_end TIMESTAMP NOT NULL, priority_mode VARCHAR(16) NOT NULL, status VARCHAR(32) NOT NULL, decision_at TIMESTAMP NULL, decision_by BIGINT NULL, decision_reason VARCHAR(512) NULL)");
      st.execute("CREATE TABLE prelisting_record (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, agreement_id BIGINT NOT NULL, renewal_priority_id BIGINT NULL, resource_unit_id BIGINT NOT NULL DEFAULT 0, listing_no VARCHAR(64) NOT NULL, asking_monthly_rent DECIMAL(18,2) NOT NULL, currency CHAR(3) NOT NULL DEFAULT 'CNY', available_from_date DATE NOT NULL, earliest_prelist_date DATE NOT NULL, incumbent_can_bid TINYINT NOT NULL DEFAULT 1, status VARCHAR(32) NOT NULL, winning_bid_id BIGINT NULL, published_by BIGINT NULL, published_at TIMESTAMP NOT NULL, remark VARCHAR(512) NULL, version INT NOT NULL DEFAULT 0, created_at TIMESTAMP NOT NULL, updated_at TIMESTAMP NOT NULL, UNIQUE (tenant_id, agreement_id), UNIQUE (tenant_id, listing_no))");
      st.execute("CREATE TABLE renewal_bidding_entry (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, prelisting_id BIGINT NOT NULL, agreement_id BIGINT NOT NULL, bidder_type VARCHAR(24) NOT NULL, bidder_customer_id BIGINT NOT NULL, bidder_name VARCHAR(128) NOT NULL, bid_monthly_rent DECIMAL(18,2) NOT NULL, proposed_term_months INT NOT NULL DEFAULT 12, currency CHAR(3) NOT NULL DEFAULT 'CNY', remark VARCHAR(512) NULL, status VARCHAR(24) NOT NULL, version INT NOT NULL DEFAULT 0, created_at TIMESTAMP NOT NULL, updated_at TIMESTAMP NOT NULL)");
      st.execute("CREATE ALIAS IF NOT EXISTS UTC_TIMESTAMP FOR \"cc.ivera.alop.agreement.application.service.AgreementRenewalAndHandoverServiceTest.utcNow\"");
      st.execute("CREATE TABLE mq_outbox (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, event_id VARCHAR(128) NOT NULL, aggregate_type VARCHAR(64) NOT NULL, aggregate_id VARCHAR(128) NOT NULL, aggregate_version BIGINT NOT NULL, event_type VARCHAR(128) NOT NULL, event_version VARCHAR(16) NOT NULL, payload CLOB NOT NULL, status VARCHAR(32) NOT NULL, retry_count INT NOT NULL DEFAULT 0, next_retry_at TIMESTAMP NULL, claim_token VARCHAR(128) NULL, claimed_by VARCHAR(128) NULL, claimed_at TIMESTAMP NULL, lease_until TIMESTAMP NULL, last_error VARCHAR(1024) NULL, created_at TIMESTAMP NOT NULL, updated_at TIMESTAMP NULL, UNIQUE (event_id))");
      st.execute("CREATE TABLE audit_log (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, operator_id BIGINT NULL, support_session_id BIGINT NULL, business_type VARCHAR(32) NOT NULL, business_id BIGINT NOT NULL, action VARCHAR(128) NOT NULL, before_snapshot JSON NULL, after_snapshot JSON NULL, reason VARCHAR(1024) NULL, ip VARCHAR(64) NULL, device VARCHAR(256) NULL, trace_id VARCHAR(128) NULL, created_at TIMESTAMP NOT NULL)");
      st.execute("INSERT INTO agreement VALUES (988002, 100, 'AGR-FAR', 'LEASE', 501, 1, 1, NULL, NULL, '2026-01-01 00:00:00', '2027-06-30 23:59:59', 'CNY', 120000.00, 15000.00, 'EFFECTIVE', 'NONE', 0, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)");
      st.execute("INSERT INTO agreement VALUES (988003, 100, 'AGR-SOON', 'LEASE', 501, 1, 2, NULL, NULL, '2026-01-01 00:00:00', '2027-02-10 23:59:59', 'CNY', 120000.00, 15000.00, 'EFFECTIVE', 'NONE', 0, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)");
      st.execute("INSERT INTO agreement_item (id, tenant_id, agreement_id, resource_unit_id, offering_id, start_time, end_time) VALUES (1, 100, 988003, 9001, 10, '2026-01-01 00:00:00', '2027-02-10 23:59:59')");
    }
    return ds;
  }

  public static java.sql.Timestamp utcNow(int precision) {
    return java.sql.Timestamp.from(Instant.now());
  }

  private static InternalEventContext.Provider internalProvider() throws Exception {
    Method m = InternalEventContext.class.getDeclaredMethod("provider", String.class);
    m.setAccessible(true);
    return (InternalEventContext.Provider) m.invoke(null, "alop-agreement");
  }

  @Test
  void enforces90DayWindowAllowsIncumbentBiddingAndCalculatesMeterItems() throws Exception {
    JdbcDataSource ds = createSchema();
    AtomicLong ids = new AtomicLong(1000L);
    Clock fixedClock = Clock.fixed(Instant.parse("2026-12-27T08:00:00Z"), ZoneOffset.UTC);
    AgreementRenewalAndHandoverService service = new AgreementRenewalAndHandoverService(
        ds, ids::incrementAndGet, fixedClock, new JdbcOutboxStore(),
        internalProvider(), new JdbcAuditLogWriter(ids::incrementAndGet));

    // 1. Handover meter reading auto-calc & negative delta block
    var ho = service.createMoveOutHandoverIfMissing(100L, 988003L);
    var water = service.addHandoverItem(
        100L, ho.id(), "WATER_METER", "水表抄表", "120.5", "138.5",
        new BigDecimal("4.50"), null, null);
    assertEquals(new BigDecimal("81.00"), water.amount());
    var elec = service.addHandoverItem(
        100L, ho.id(), "ELECTRIC_METER", "电表抄表", "1420", "1620",
        new BigDecimal("0.85"), null, null);
    assertEquals(new BigDecimal("170.00"), elec.amount());
    assertEquals(2, service.listHandoverItems(100L, ho.id()).size());
    BusinessException negMeter = assertThrows(BusinessException.class, () ->
        service.addHandoverItem(100L, ho.id(), "WATER_METER", "倒走测试", "150", "140",
            new BigDecimal("4.50"), null, null));
    assertEquals("INVALID_METER_READING", negMeter.error().code());

    // 2. >90 days away blocks pre-listing even after decline
    service.recordRenewalDecision(100L, 988002L, "DECLINED", "暂不续租", 501L);
    var farOverview = service.getRenewalOverview(100L, 988002L);
    assertFalse(farOverview.inPrelistWindow());
    assertEquals("BEFORE_90_DAYS_WINDOW", farOverview.prelistBlockReason());
    BusinessException tooEarly = assertThrows(BusinessException.class, () ->
        service.publishPreListing(100L, 988002L, new BigDecimal("10000.00"), "too early", 1001L));
    assertEquals("PRELIST_TOO_EARLY_BEFORE_90_DAYS", tooEarly.error().code());

    // 3. Within 90 days: must decline first before pre-listing
    BusinessException notDeclined = assertThrows(BusinessException.class, () ->
        service.publishPreListing(100L, 988003L, new BigDecimal("10500.00"), "premature", 1001L));
    assertEquals("RENEWAL_NOT_DECLINED", notDeclined.error().code());

    // 4. Decline -> Pre-list (available_from = endDate + 1, incumbent_can_bid = true, Outbox event)
    var declined = service.recordRenewalDecision(100L, 988003L, "DECLINED", "先看市场报价", 501L);
    assertEquals("DECLINED", declined.status());
    var prelist = service.publishPreListing(
        100L, 988003L, new BigDecimal("10500.00"), "提前90天公开预挂网", 1001L);
    assertTrue(prelist.incumbentCanBid());
    assertEquals(LocalDate.of(2027, 2, 11), prelist.availableFromDate());
    assertEquals(9001L, prelist.resourceUnitId());

    // Decision locked once pre-listed
    BusinessException locked = assertThrows(BusinessException.class, () ->
        service.recordRenewalDecision(100L, 988003L, "RENEW_REQUESTED", "regret", 501L));
    assertEquals("PRELIST_LOCKED_DECISION", locked.error().code());

    // 5. Incumbent retains full bidding rights alongside prospect bidder
    var prospectBid = service.submitBid(
        100L, 988003L, "PROSPECT", 808L, "新意向企业A",
        new BigDecimal("10800.00"), 12, "整租一年", 1001L);
    var incumbentBid = service.submitBid(
        100L, 988003L, "INCUMBENT", null, "原租户回标",
        new BigDecimal("11200.00"), 24, "原租户提价2年续租", 501L);
    assertEquals(501L, incumbentBid.bidderCustomerId());
    assertEquals("INCUMBENT", incumbentBid.bidderType());

    // 6. Award incumbent bid with CAS version check
    BusinessException staleAward = assertThrows(BusinessException.class, () ->
        service.awardBid(100L, 988003L, incumbentBid.id(), 9, 1001L));
    assertEquals(409, staleAward.error().httpStatus());

    var awarded = service.awardBid(100L, 988003L, incumbentBid.id(), 0, 1001L);
    assertEquals("AWARDED", awarded.status());
    assertEquals(incumbentBid.id(), awarded.winningBidId());

    List<AgreementRenewalAndHandoverService.BiddingEntryView> bids =
        service.getRenewalOverview(100L, 988003L).bids();
    assertEquals("AWARDED", bids.get(0).status());
    assertEquals(incumbentBid.id(), bids.get(0).id());
    assertEquals("OUTBID", bids.get(1).status());
    assertEquals(prospectBid.id(), bids.get(1).id());

    // Verify Outbox events persisted (published + closed on award)
    try (Connection conn = ds.getConnection();
         Statement st = conn.createStatement();
         ResultSet rs = st.executeQuery(
             "SELECT COUNT(1) FROM mq_outbox WHERE event_type = 'agreement.prelisting.published.v1'")) {
      assertTrue(rs.next());
      assertEquals(1, rs.getInt(1));
    }
    try (Connection conn = ds.getConnection();
         Statement st = conn.createStatement();
         ResultSet rs = st.executeQuery(
             "SELECT COUNT(1) FROM mq_outbox WHERE event_type = 'agreement.prelisting.closed.v1'")) {
      assertTrue(rs.next());
      assertEquals(1, rs.getInt(1));
    }

    // 6b. Generate new lease DRAFT from awarded prelisting (idempotent) + verify agreement_item linked
    var draft1 = service.createDraftFromAwardedPrelisting(100L, 988003L, 1001L);
    assertFalse(draft1.idempotentReplay());
    assertEquals("DRAFT", draft1.status());
    assertEquals("RENEWAL", draft1.agreementType());
    assertEquals(501L, draft1.customerId());
    assertEquals(9001L, draft1.resourceUnitId());
    assertEquals(new BigDecimal("268800.00"), draft1.totalAmount());
    assertEquals(new BigDecimal("22400.00"), draft1.depositAmount());

    var draft2 = service.createDraftFromAwardedPrelisting(100L, 988003L, 1001L);
    assertTrue(draft2.idempotentReplay());
    assertEquals(draft1.agreementId(), draft2.agreementId());

    try (Connection conn = ds.getConnection();
         Statement st = conn.createStatement();
         ResultSet rs = st.executeQuery(
             "SELECT resource_unit_id FROM agreement_item WHERE agreement_id = " + draft1.agreementId())) {
      assertTrue(rs.next());
      assertEquals(9001L, rs.getLong(1));
    }

    // 6c. Cancel pre-listing emits agreement.prelisting.closed.v1 (CANCELLED) and withdraws open bids
    try (Connection conn = ds.getConnection(); Statement st = conn.createStatement()) {
      st.execute("INSERT INTO agreement VALUES (988004, 100, 'AGR-CANCEL', 'LEASE', 501, 1, 3, NULL, NULL, '2026-01-01 00:00:00', '2027-02-01 23:59:59', 'CNY', 120000.00, 15000.00, 'EFFECTIVE', 'NONE', 0, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)");
    }
    service.recordRenewalDecision(100L, 988004L, "DECLINED", "test cancel", 501L);
    var pl4 = service.publishPreListing(100L, 988004L, new BigDecimal("9800.00"), "to cancel", 1001L);
    var b4 = service.submitBid(100L, 988004L, "PROSPECT", 909L, "备选租户", new BigDecimal("9900.00"), 12, "hi", 1001L);
    var cancelled = service.cancelPrelisting(100L, 988004L, pl4.version(), "业主自用", 1001L);
    assertEquals("CANCELLED", cancelled.status());
    assertEquals("WITHDRAWN", service.getRenewalOverview(100L, 988004L).bids().get(0).status());
    assertEquals(b4.id(), service.getRenewalOverview(100L, 988004L).bids().get(0).id());
    try (Connection conn = ds.getConnection();
         Statement st = conn.createStatement();
         ResultSet rs = st.executeQuery(
             "SELECT COUNT(1) FROM mq_outbox WHERE event_type = 'agreement.prelisting.closed.v1'")) {
      assertTrue(rs.next());
      assertEquals(2, rs.getInt(1));
    }

    // 7. Customer controller same-tenant IDOR isolation
    AgreementLifecycleService lifecycle = new AgreementLifecycleService(ds, ids::incrementAndGet, fixedClock);
    AppAgreementV1Controller appCtrl = new AppAgreementV1Controller(lifecycle, service);
    TenantContext owner = new TenantContext(100L, 501L, 501L);
    TenantContext attacker = new TenantContext(100L, 999L, 999L);
    assertEquals(HttpStatus.OK, appCtrl.getMyRenewalOverview(owner, 988003L, "t1").getStatusCode());
    assertEquals(HttpStatus.NOT_FOUND, appCtrl.getMyRenewalOverview(attacker, 988003L, "t2").getStatusCode());
    assertEquals(HttpStatus.NOT_FOUND, appCtrl.submitMyRenewalDecision(
        attacker, 988003L, new AppAgreementV1Controller.AppRenewalDecisionReq("DECLINED", "idor"), "t3").getStatusCode());
    assertEquals(HttpStatus.NOT_FOUND, appCtrl.submitMyCompetingBid(
        attacker, 988003L, new AppAgreementV1Controller.AppBidReq(new BigDecimal("12000"), 12, "idor"), "t4").getStatusCode());

    // 8. Customer handover confirmation (IN_PROGRESS -> COMPLETED + audit_log + IDOR 404 + duplicate 409)
    assertEquals(HttpStatus.NOT_FOUND, appCtrl.confirmMyHandover(
        attacker, ho.id(), new AppAgreementV1Controller.AppConfirmHandoverReq(777L, "idor"), "t5").getStatusCode());
    var confirmedHo = appCtrl.confirmMyHandover(
        owner, ho.id(), new AppAgreementV1Controller.AppConfirmHandoverReq(888L, "水电读数核对无误"), "t6");
    assertEquals(HttpStatus.OK, confirmedHo.getStatusCode());
    assertEquals("COMPLETED", confirmedHo.getBody().data().status());
    assertEquals(888L, confirmedHo.getBody().data().signedFileId());
    assertEquals(new BigDecimal("251.00"), confirmedHo.getBody().data().totalAmount());
    // Repeat confirm rejected with 409 HANDOVER_ALREADY_COMPLETED
    var dupConfirm = appCtrl.confirmMyHandover(
        owner, ho.id(), new AppAgreementV1Controller.AppConfirmHandoverReq(null, "repeat"), "t7");
    assertEquals(HttpStatus.CONFLICT, dupConfirm.getStatusCode());
    assertEquals("HANDOVER_ALREADY_COMPLETED", dupConfirm.getBody().code());
    // Audit log recorded in same transaction
    try (Connection conn = ds.getConnection();
         Statement st = conn.createStatement();
         ResultSet rs = st.executeQuery(
             "SELECT COUNT(1) FROM audit_log WHERE business_type = 'HANDOVER_ORDER' AND business_id = "
                 + ho.id() + " AND action = 'HANDOVER_CONFIRMED_BY_TENANT'")) {
      assertTrue(rs.next());
      assertEquals(1, rs.getInt(1));
    }
  }
}
