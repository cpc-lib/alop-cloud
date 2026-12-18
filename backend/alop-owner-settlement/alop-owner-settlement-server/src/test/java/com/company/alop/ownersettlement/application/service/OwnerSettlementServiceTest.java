package com.company.alop.ownersettlement.application.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.company.alop.framework.common.error.BusinessException;
import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.Statement;
import java.time.Clock;
import java.time.LocalDate;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.Test;

class OwnerSettlementServiceTest {

  @Test
  void approvesOwnerSettlementBatchWithOptimisticCas() throws Exception {
    JdbcDataSource ds = new JdbcDataSource();
    ds.setURL("jdbc:h2:mem:own_" + UUID.randomUUID().toString().replace("-", "") + ";MODE=MySQL;DB_CLOSE_DELAY=-1");
    try (Connection conn = ds.getConnection(); Statement st = conn.createStatement()) {
      st.execute("CREATE TABLE property_owner (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, owner_no VARCHAR(64) NOT NULL, owner_type VARCHAR(32) NOT NULL, owner_name VARCHAR(256) NOT NULL, tax_no VARCHAR(128), status VARCHAR(32) NOT NULL, version INT NOT NULL DEFAULT 0, created_at TIMESTAMP NOT NULL, updated_at TIMESTAMP NOT NULL)");
      st.execute("CREATE TABLE owner_settlement_batch (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, batch_no VARCHAR(64) NOT NULL, owner_id BIGINT NOT NULL, period_start DATE NOT NULL, period_end DATE NOT NULL, gross_eligible_amount DECIMAL(18,2) NOT NULL, deduction_amount DECIMAL(18,2) NOT NULL DEFAULT 0, payable_amount DECIMAL(18,2) NOT NULL, currency CHAR(3) NOT NULL, status VARCHAR(32) NOT NULL, version INT NOT NULL DEFAULT 0, created_at TIMESTAMP NOT NULL, updated_at TIMESTAMP NOT NULL)");
    }

    OwnerSettlementService service = new OwnerSettlementService(ds, new AtomicLong(100L)::incrementAndGet, Clock.systemUTC());
    OwnerSettlementService.PropertyOwnerView owner = service.createPropertyOwner(10L, null, "COMPANY", "Landmark Properties", "TAX-OWN-1");
    assertEquals(1, service.listPropertyOwners(10L).size());

    OwnerSettlementService.OwnerSettlementBatchView batch = service.createSettlementBatch(
        10L, "OWN-202612", owner.id(), LocalDate.of(2026, 12, 1), LocalDate.of(2026, 12, 31),
        new BigDecimal("10000.00"), new BigDecimal("1500.00"), "CNY");
    assertEquals(1, service.listSettlementBatches(10L, owner.id(), "DRAFT").size());
    assertThrows(BusinessException.class, () -> service.approveBatch(10L, batch.id(), 99));
    service.approveBatch(10L, batch.id(), 0);
    assertEquals("APPROVED", service.findBatchStatus(10L, batch.id()));
  }
}
