package com.company.alop.crm.application.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.company.alop.framework.common.error.BusinessException;
import java.sql.Connection;
import java.sql.Statement;
import java.time.Clock;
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
      st.execute("CREATE TABLE customer (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, customer_no VARCHAR(64) NOT NULL, customer_type VARCHAR(32) NOT NULL, customer_name VARCHAR(256) NOT NULL, owner_user_id BIGINT, status VARCHAR(32) NOT NULL, version INT NOT NULL DEFAULT 0, created_at TIMESTAMP NOT NULL, updated_at TIMESTAMP NOT NULL)");
      st.execute("CREATE TABLE customer_ownership_history (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, customer_id BIGINT NOT NULL, old_owner_id BIGINT, new_owner_id BIGINT, reason VARCHAR(512), changed_by BIGINT NOT NULL, changed_at TIMESTAMP NOT NULL)");
    }

    CrmCustomerService service = new CrmCustomerService(ds, new AtomicLong(100L)::incrementAndGet, Clock.systemUTC());
    service.createLead(10L, "LEAD-001", "WEB", "Acme Inquiry", 1L);
    CrmCustomerService.CustomerRecord c = service.createCustomer(10L, "CUST-001", "ENTERPRISE", "Acme Corp", 1L);
    assertThrows(BusinessException.class, () -> service.transferCustomerOwnership(10L, c.id(), 99, 2L, "rebalance", 1L));
    service.transferCustomerOwnership(10L, c.id(), 0, 2L, "rebalance", 1L);
    assertEquals(2L, service.findCustomer(10L, c.id()).orElseThrow().ownerUserId());
    assertTrue(service.findCustomer(20L, c.id()).isEmpty());
  }
}
