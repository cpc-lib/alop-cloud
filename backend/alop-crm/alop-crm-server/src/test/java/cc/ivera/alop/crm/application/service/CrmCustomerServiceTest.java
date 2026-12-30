package cc.ivera.alop.crm.application.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import cc.ivera.alop.framework.common.error.BusinessException;
import cc.ivera.alop.framework.datascope.DataScopeContext;
import cc.ivera.alop.framework.datascope.DataScopeContextHolder;
import cc.ivera.alop.framework.datascope.DataScopeTargetResolver;
import cc.ivera.alop.framework.datascope.DataScopeType;
import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.Statement;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.Test;

class CrmCustomerServiceTest {

  @Test
  void managesLeadsCustomersAndOptimisticCasOwnershipTransfer() throws Exception {
    JdbcDataSource ds = new JdbcDataSource();
    ds.setURL("jdbc:h2:mem:crm_" + UUID.randomUUID().toString().replace("-", "") + ";MODE=MySQL;DB_CLOSE_DELAY=-1");
    try (Connection conn = ds.getConnection(); Statement st = conn.createStatement()) {
      st.execute("CREATE TABLE crm_lead (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, lead_no VARCHAR(64) NOT NULL, source VARCHAR(32) NOT NULL, name VARCHAR(128), owner_user_id BIGINT, status VARCHAR(32) NOT NULL, version INT NOT NULL DEFAULT 0, created_at TIMESTAMP NOT NULL, updated_at TIMESTAMP NOT NULL)");
      st.execute("CREATE TABLE customer (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, customer_no VARCHAR(64) NOT NULL, customer_type VARCHAR(32) NOT NULL, customer_name VARCHAR(256) NOT NULL, owner_user_id BIGINT, owner_team_id BIGINT NULL, status VARCHAR(32) NOT NULL, version INT NOT NULL DEFAULT 0, created_at TIMESTAMP NOT NULL, updated_at TIMESTAMP NOT NULL)");
      st.execute("CREATE TABLE customer_ownership_history (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, customer_id BIGINT NOT NULL, old_owner_id BIGINT, new_owner_id BIGINT, reason VARCHAR(512), changed_by BIGINT NOT NULL, changed_at TIMESTAMP NOT NULL)");
      st.execute("CREATE TABLE opportunity (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, opportunity_no VARCHAR(64) NOT NULL, customer_id BIGINT NOT NULL, opportunity_type VARCHAR(32) NOT NULL, expected_start TIMESTAMP NULL, expected_end TIMESTAMP NULL, owner_user_id BIGINT NULL, stage VARCHAR(32) NOT NULL, stage_enter_at TIMESTAMP NOT NULL, lost_reason_code VARCHAR(64) NULL, lost_reason VARCHAR(512) NULL, version INT NOT NULL DEFAULT 0)");
      st.execute("CREATE TABLE opportunity_stage_history (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, opportunity_id BIGINT NOT NULL, from_stage VARCHAR(32) NULL, to_stage VARCHAR(32) NOT NULL, changed_by BIGINT NOT NULL, changed_at TIMESTAMP NOT NULL, duration_seconds BIGINT NULL, reason VARCHAR(512) NULL)");
      st.execute("CREATE TABLE viewing_appointment (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, viewing_no VARCHAR(64) NOT NULL, customer_id BIGINT NOT NULL, opportunity_id BIGINT NULL, appointment_time TIMESTAMP NOT NULL, advisor_id BIGINT NOT NULL, status VARCHAR(32) NOT NULL, arrived_at TIMESTAMP NULL, completed_at TIMESTAMP NULL, customer_feedback TEXT NULL, intention_level VARCHAR(32) NULL, advisor_comment TEXT NULL, next_follow_at TIMESTAMP NULL)");
      st.execute("CREATE TABLE quotation (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, quotation_no VARCHAR(64) NOT NULL, customer_id BIGINT NOT NULL, opportunity_id BIGINT NOT NULL, current_version_no INT NOT NULL DEFAULT 1, status VARCHAR(32) NOT NULL, version INT NOT NULL DEFAULT 0)");
      st.execute("CREATE TABLE quotation_version (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, quotation_id BIGINT NOT NULL, version_no INT NOT NULL, currency CHAR(3) NOT NULL, valid_from TIMESTAMP NOT NULL, valid_until TIMESTAMP NOT NULL, subtotal_amount DECIMAL(18,2) NOT NULL, discount_amount DECIMAL(18,2) NOT NULL DEFAULT 0, total_amount DECIMAL(18,2) NOT NULL, deposit_amount DECIMAL(18,2) NOT NULL DEFAULT 0, billing_cycle_months INT NULL, status VARCHAR(32) NOT NULL, created_by BIGINT NOT NULL, created_at TIMESTAMP NOT NULL)");
      st.execute("CREATE TABLE quotation_item (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, quotation_version_id BIGINT NOT NULL, resource_unit_id BIGINT NOT NULL, offering_id BIGINT NOT NULL, start_time TIMESTAMP NOT NULL, end_time TIMESTAMP NOT NULL, quantity DECIMAL(20,6) NOT NULL DEFAULT 1, unit_price DECIMAL(20,8) NOT NULL, discount_amount DECIMAL(18,2) NOT NULL DEFAULT 0, final_amount DECIMAL(18,2) NOT NULL)");
    }

    CrmCustomerService service = new CrmCustomerService(ds, new AtomicLong(100L)::incrementAndGet, Clock.systemUTC());
    long leadId = service.createLead(10L, "LEAD-001", "WEB", "Acme Inquiry", 1L);
    assertEquals(1, service.listLeads(10L, "NEW", 10).size());
    // Missing lead -> 404
    assertThrows(BusinessException.class, () -> service.convertLead(10L, 999999L, "CUST-404", "ENTERPRISE", "Ghost", 1L));
    // Atomic CAS lead conversion -> CONVERTED + customer created; second convert -> 409 conflict
    CrmCustomerService.CustomerRecord c = service.convertLead(10L, leadId, "CUST-001", "ENTERPRISE", "Acme Corp", 1L);
    assertEquals("CONVERTED", service.listLeads(10L, "CONVERTED", 10).get(0).status());
    assertThrows(BusinessException.class, () -> service.convertLead(10L, leadId, "CUST-DUP", "ENTERPRISE", "Dup", 1L));
    assertThrows(BusinessException.class, () -> service.transferCustomerOwnership(10L, c.id(), 99, 2L, "rebalance", 1L));
    service.transferCustomerOwnership(10L, c.id(), 0, 2L, "rebalance", 1L);
    assertEquals(2L, service.findCustomer(10L, c.id()).orElseThrow().ownerUserId());
    assertTrue(service.findCustomer(20L, c.id()).isEmpty());

    CrmCustomerService.OpportunityRecord opp = service.createOpportunity(
        10L, null, c.id(), "LEASE",
        Instant.parse("2026-12-20T00:00:00Z"), Instant.parse("2027-12-20T00:00:00Z"), 2L);
    assertEquals("QUALIFIED", opp.stage());
    assertEquals(1, service.listOpportunities(10L, c.id(), "QUALIFIED", 10).size());
    // Invalid skip QUALIFIED -> WON rejected
    assertThrows(BusinessException.class, () -> service.advanceOpportunityStage(10L, opp.opportunityId(), 0, "WON", "skip", null, 2L));
    // LOST requires non-blank reason
    assertThrows(BusinessException.class, () -> service.advanceOpportunityStage(10L, opp.opportunityId(), 0, "LOST", "", null, 2L));
    var oppQuote = service.advanceOpportunityStage(10L, opp.opportunityId(), 0, "QUOTATION", "Quote sent", null, 2L);
    assertEquals("QUOTATION", oppQuote.stage());
    assertEquals(1, oppQuote.version());
    var oppResv = service.advanceOpportunityStage(10L, opp.opportunityId(), 1, "RESERVATION", "Quote accepted", null, 2L);
    assertEquals("RESERVATION", oppResv.stage());
    var oppLost = service.advanceOpportunityStage(10L, opp.opportunityId(), 2, "LOST", "Budget freeze", "BUDGET", 2L);
    assertEquals("LOST", oppLost.stage());
    var oppReopened = service.advanceOpportunityStage(10L, opp.opportunityId(), 3, "QUALIFIED", "Re-engaged", null, 2L);
    assertEquals("QUALIFIED", oppReopened.stage());
    try (Connection conn = ds.getConnection(); Statement st = conn.createStatement();
         var rs = st.executeQuery("SELECT COUNT(*) FROM opportunity_stage_history WHERE opportunity_id = " + opp.opportunityId())) {
      assertTrue(rs.next());
      assertEquals(4, rs.getInt(1));
    }

    // Viewing completion CAS
    try (Connection conn = ds.getConnection(); Statement st = conn.createStatement()) {
      st.execute("INSERT INTO viewing_appointment (id, tenant_id, viewing_no, customer_id, opportunity_id, appointment_time, advisor_id, status, intention_level) VALUES (801, 10, 'VW-801', " + c.id() + ", " + opp.opportunityId() + ", CURRENT_TIMESTAMP, 2, 'BOOKED', 'MEDIUM')");
    }
    var doneViewing = service.completeViewing(10L, 801L, "Great light", "HIGH", "Follow up with quote");
    assertEquals("COMPLETED", doneViewing.status());
    assertEquals("HIGH", doneViewing.intentionLevel());
    assertThrows(BusinessException.class, () -> service.completeViewing(10L, 801L, "Again", "HIGH", "Dup"));

    CrmCustomerService.QuotationResult q = service.createQuotation(
        10L, null, c.id(), opp.opportunityId(), Instant.parse("2026-12-31T00:00:00Z"),
        "CNY", new BigDecimal("500.00"), new BigDecimal("2000.00"), 1, 2L,
        List.of(new CrmCustomerService.QuotationItemCmd(
            301L, 401L, Instant.parse("2026-12-20T00:00:00Z"), Instant.parse("2027-12-20T00:00:00Z"),
            BigDecimal.ONE, new BigDecimal("5500.00"), BigDecimal.ZERO)));
    assertEquals(new BigDecimal("5000.00"), q.totalAmount());
    assertEquals("SENT", service.sendQuotationVersion(10L, q.quotationId(), 1).status());
    assertEquals("ACCEPTED", service.acceptQuotationVersion(10L, q.quotationId(), 1).status());
    assertThrows(BusinessException.class, () -> service.sendQuotationVersion(10L, q.quotationId(), 1));

    // TEAM DataScope wired through DataScopeTargetResolver filters customer by owner_team_id
    DataScopeTargetResolver teamResolver = ctx -> new DataScopeTargetResolver.ResolvedTargets(List.of(), List.of(66L));
    CrmCustomerService scoped = new CrmCustomerService(ds, new AtomicLong(500L)::incrementAndGet, Clock.systemUTC(), teamResolver);
    try (Connection conn = ds.getConnection(); Statement st = conn.createStatement()) {
      st.execute("UPDATE customer SET owner_team_id = 66 WHERE id = " + c.id());
    }
    CrmCustomerService.CustomerRecord otherTeam = scoped.createCustomer(10L, "CUST-002", "ENTERPRISE", "Other Team Corp", 9L);
    try (Connection conn = ds.getConnection(); Statement st = conn.createStatement()) {
      st.execute("UPDATE customer SET owner_team_id = 99 WHERE id = " + otherTeam.id());
    }
    DataScopeContextHolder.set(new DataScopeContext(10L, 5L, 88L, null, DataScopeType.TEAM, "CUSTOMER", Set.of("crm:customer:view")));
    try {
      assertTrue(scoped.findCustomer(10L, c.id()).isPresent());
      assertTrue(scoped.findCustomer(10L, otherTeam.id()).isEmpty());
    } finally {
      DataScopeContextHolder.clear();
    }
  }
}
