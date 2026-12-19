package com.company.alop.agreement.application.service;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.company.alop.framework.datascope.DataScopeContext;
import com.company.alop.framework.datascope.DataScopeContextHolder;
import com.company.alop.framework.datascope.DataScopeType;
import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.Statement;
import java.time.Clock;
import java.time.Instant;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.Test;

class AgreementExtensionsServiceTest {

  @Test
  void managesPartiesTransfersAndParkingVehicleBindings() throws Exception {
    JdbcDataSource ds = new JdbcDataSource();
    ds.setURL("jdbc:h2:mem:agext_" + UUID.randomUUID().toString().replace("-", "") + ";MODE=MySQL;DB_CLOSE_DELAY=-1");
    try (Connection conn = ds.getConnection(); Statement st = conn.createStatement()) {
      st.execute("CREATE TABLE agreement (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, agreement_no VARCHAR(64) NOT NULL, agreement_type VARCHAR(32) NOT NULL, customer_id BIGINT NOT NULL, source_quotation_version_id BIGINT NOT NULL, source_reservation_id BIGINT NOT NULL, start_time TIMESTAMP NOT NULL, end_time TIMESTAMP NOT NULL, currency CHAR(3) NOT NULL, total_amount DECIMAL(18,2) NOT NULL, deposit_amount DECIMAL(18,2) NOT NULL DEFAULT 0, status VARCHAR(32) NOT NULL, expiry_stage VARCHAR(16) NOT NULL DEFAULT 'NONE', version INT NOT NULL DEFAULT 0, created_at TIMESTAMP NOT NULL, updated_at TIMESTAMP NOT NULL)");
      st.execute("CREATE TABLE agreement_party (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, agreement_id BIGINT NOT NULL, party_role VARCHAR(32) NOT NULL, party_type VARCHAR(32) NOT NULL, customer_id BIGINT NULL, organization_id BIGINT NULL, legal_name_snapshot VARCHAR(256) NOT NULL, tax_no_snapshot VARCHAR(128) NULL, contact_name_snapshot VARCHAR(128) NULL, email_masked_snapshot VARCHAR(256) NULL, effective_from TIMESTAMP NOT NULL, effective_to TIMESTAMP NULL, status VARCHAR(32) NOT NULL, source_type VARCHAR(32) NOT NULL, version INT NOT NULL DEFAULT 0, created_by BIGINT NULL, created_at TIMESTAMP NOT NULL, updated_by BIGINT NULL, updated_at TIMESTAMP NOT NULL)");
      st.execute("CREATE TABLE resource_transfer (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, transfer_no VARCHAR(64) NOT NULL, agreement_id BIGINT NOT NULL, customer_id BIGINT NOT NULL, from_resource_unit_id BIGINT NOT NULL, to_resource_unit_id BIGINT NOT NULL, requested_effective_at TIMESTAMP NOT NULL, reason_type VARCHAR(32) NOT NULL, reason VARCHAR(512) NULL, status VARCHAR(32) NOT NULL, version INT NOT NULL DEFAULT 0, created_by BIGINT NULL, created_at TIMESTAMP NOT NULL, updated_by BIGINT NULL, updated_at TIMESTAMP NOT NULL)");
      st.execute("CREATE TABLE parking_vehicle_binding (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, agreement_id BIGINT NOT NULL, agreement_item_id BIGINT NOT NULL, parking_resource_id BIGINT NOT NULL, vehicle_id BIGINT NOT NULL, effective_from TIMESTAMP NOT NULL, effective_to TIMESTAMP NULL, status VARCHAR(32) NOT NULL, created_by BIGINT NULL, created_at TIMESTAMP NOT NULL, updated_at TIMESTAMP NOT NULL, version INT NOT NULL DEFAULT 0)");
    }

    AgreementLifecycleService lc = new AgreementLifecycleService(ds, new AtomicLong(100L)::incrementAndGet, Clock.systemUTC());
    AgreementLifecycleService.AgreementRecord ag = lc.createDraft(
        10L, "AG-EXT-1", "LEASE", 501L, 601L, 701L,
        Instant.parse("2026-12-20T00:00:00Z"), Instant.parse("2027-12-20T00:00:00Z"),
        "CNY", new BigDecimal("50000.00"), BigDecimal.ZERO);

    AgreementExtensionsService svc = new AgreementExtensionsService(ds, new AtomicLong(1000L)::incrementAndGet, Clock.systemUTC());
    AgreementExtensionsService.AgreementPartyView party = svc.addParty(
        10L, ag.id(), "CO_LESSEE", "COMPANY", 502L, null, "Subsidiary Co", "TAX-2", "Bob",
        "bob@subsidiary.test", Instant.parse("2026-12-20T00:00:00Z"), 1L);
    assertEquals(1, svc.listParties(10L, ag.id()).size());
    assertEquals("REMOVED", svc.removeParty(10L, ag.id(), party.id(), 0, 1L).status());
    assertEquals(1, svc.listPartyChanges(10L, ag.id()).size());

    AgreementExtensionsService.ResourceTransferView tr = svc.createResourceTransfer(
        10L, ag.id(), 101L, 102L, Instant.parse("2027-01-01T00:00:00Z"), "UPGRADE", "need larger unit", 1L);
    assertEquals("SUBMITTED", svc.submitResourceTransfer(10L, tr.id(), "approved for review", 0, 1L).status());
    assertEquals(1, svc.listResourceTransfers(10L, ag.id(), "SUBMITTED").size());

    assertEquals("ACTIVE", svc.bindParkingVehicle(
        10L, ag.id(), 11L, 301L, 9001L, Instant.parse("2026-12-20T00:00:00Z"), null, 1L).status());

    // DataScope row-level isolation on created_by (TEAM fails closed without team column)
    try {
      DataScopeContextHolder.set(new DataScopeContext(10L, 2L, 1L, null, DataScopeType.SELF, "AGREEMENT", Set.of()));
      assertEquals(1, svc.listPartyChanges(10L, ag.id()).size());
      assertEquals(1, svc.listResourceTransfers(10L, ag.id(), "SUBMITTED").size());
      DataScopeContextHolder.set(new DataScopeContext(10L, 3L, 2L, null, DataScopeType.SELF, "AGREEMENT", Set.of()));
      assertEquals(0, svc.listPartyChanges(10L, ag.id()).size());
      assertEquals(0, svc.listResourceTransfers(10L, ag.id(), "SUBMITTED").size());
      DataScopeContextHolder.set(new DataScopeContext(10L, 3L, 2L, null, DataScopeType.TEAM, "AGREEMENT", Set.of()));
      assertEquals(0, svc.listPartyChanges(10L, ag.id()).size());
      assertEquals(0, svc.listResourceTransfers(10L, ag.id(), "SUBMITTED").size());
    } finally {
      DataScopeContextHolder.clear();
    }
  }
}
