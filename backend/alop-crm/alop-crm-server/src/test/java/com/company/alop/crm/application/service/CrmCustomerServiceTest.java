package com.company.alop.crm.application.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.company.alop.framework.common.error.BusinessException;
import com.company.alop.framework.datascope.DataScopeContext;
import com.company.alop.framework.datascope.DataScopeContextHolder;
import com.company.alop.framework.datascope.DataScopeTargetResolver;
import com.company.alop.framework.datascope.DataScopeType;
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
      st.execute("CREATE TABLE opportunity (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, opportunity_no VARCHAR(64) NOT NULL, customer_id BIGINT NOT NULL, opportunity_type VARCHAR(32) NOT NULL, expected_start TIMESTAMP NULL, expected_end TIMESTAMP NULL, owner_user_id BIGINT NULL, stage VARCHAR(32) NOT NULL, stage_enter_at TIMESTAMP NOT NULL, version INT NOT NULL DEFAULT 0)");
      st.execute("CREATE TABLE quotation (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, quotation_no VARCHAR(64) NOT NULL, customer_id BIGINT NOT NULL, opportunity_id BIGINT NOT NULL, current_version_no INT NOT NULL DEFAULT 1, status VARCHAR(32) NOT NULL, version INT NOT NULL DEFAULT 0)");
      st.execute("CREATE TABLE quotation_version (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, quotation_id BIGINT NOT NULL, version_no INT NOT NULL, currency CHAR(3) NOT NULL, valid_from TIMESTAMP NOT NULL, valid_until TIMESTAMP NOT NULL, subtotal_amount DECIMAL(18,2) NOT NULL, discount_amount DECIMAL(18,2) NOT NULL DEFAULT 0, total_amount DECIMAL(18,2) NOT NULL, deposit_amount DECIMAL(18,2) NOT NULL DEFAULT 0, billing_cycle_months INT NULL, status VARCHAR(32) NOT NULL, created_by BIGINT NOT NULL, created_at TIMESTAMP NOT NULL)");
      st.execute("CREATE TABLE quotation_item (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, quotation_version_id BIGINT NOT NULL, resource_unit_id BIGINT NOT NULL, offering_id BIGINT NOT NULL, start_time TIMESTAMP NOT NULL, end_time TIMESTAMP NOT NULL, quantity DECIMAL(20,6) NOT NULL DEFAULT 1, unit_price DECIMAL(20,8) NOT NULL, discount_amount DECIMAL(18,2) NOT NULL DEFAULT 0, final_amount DECIMAL(18,2) NOT NULL)");
    }

    CrmCustomerService service = new CrmCustomerService(ds, new AtomicLong(100L)::incrementAndGet, Clock.systemUTC());
    service.createLead(10L, "LEAD-001", "WEB", "Acme Inquiry", 1L);
    CrmCustomerService.CustomerRecord c = service.createCustomer(10L, "CUST-001", "ENTERPRISE", "Acme Corp", 1L);
    assertThrows(BusinessException.class, () -> service.transferCustomerOwnership(10L, c.id(), 99, 2L, "rebalance", 1L));
    service.transferCustomerOwnership(10L, c.id(), 0, 2L, "rebalance", 1L);
    assertEquals(2L, service.findCustomer(10L, c.id()).orElseThrow().ownerUserId());
    assertTrue(service.findCustomer(20L, c.id()).isEmpty());

    CrmCustomerService.OpportunityRecord opp = service.createOpportunity(
        10L, null, c.id(), "LEASE",
        Instant.parse("2026-12-20T00:00:00Z"), Instant.parse("2027-12-20T00:00:00Z"), 2L);
    assertEquals("QUALIFIED", opp.stage());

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
