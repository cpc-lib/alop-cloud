package com.company.alop.asset.application.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.company.alop.asset.infrastructure.persistence.repository.JdbcAssetRepository;
import com.company.alop.framework.common.error.BusinessException;
import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.Statement;
import java.time.Clock;
import java.time.Instant;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.Test;

class AssetHierarchyServiceTest {

  @Test
  void rejectsOverlappingRenovationInTheConflictScopeBeforePersisting() throws Exception {
    JdbcDataSource ds = new JdbcDataSource();
    ds.setURL("jdbc:h2:mem:asset_renovation_conflict_"
        + UUID.randomUUID().toString().replace("-", "") + ";MODE=MySQL;DB_CLOSE_DELAY=-1");
    try (Connection conn = ds.getConnection(); Statement st = conn.createStatement()) {
      st.execute("CREATE TABLE resource_unit (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, "
          + "asset_id BIGINT NOT NULL, space_id BIGINT NULL, resource_code VARCHAR(64) NOT NULL, "
          + "resource_name VARCHAR(128) NOT NULL, resource_type VARCHAR(32) NOT NULL, area DECIMAL(12,2) NULL, "
          + "capacity INT NULL, rentable TINYINT NOT NULL, sellable TINYINT NOT NULL, "
          + "physical_status VARCHAR(32) NOT NULL, sale_status VARCHAR(32) NOT NULL, version INT NOT NULL, "
          + "deleted TINYINT NOT NULL, created_at TIMESTAMP NOT NULL, updated_at TIMESTAMP NOT NULL)");
      st.execute("CREATE TABLE resource_conflict_group (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, "
          + "group_code VARCHAR(64) NOT NULL, group_type VARCHAR(32) NOT NULL, name VARCHAR(128) NOT NULL, status VARCHAR(32) NOT NULL)");
      st.execute("CREATE TABLE resource_conflict_group_member (tenant_id BIGINT NOT NULL, group_id BIGINT NOT NULL, "
          + "resource_unit_id BIGINT NOT NULL, PRIMARY KEY(tenant_id, group_id, resource_unit_id))");
      st.execute("CREATE TABLE renovation_order (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, "
          + "renovation_no VARCHAR(64) NOT NULL, resource_unit_id BIGINT NOT NULL, start_time TIMESTAMP NOT NULL, "
          + "end_time TIMESTAMP NOT NULL, status VARCHAR(32) NOT NULL, reason VARCHAR(512) NULL)");
      st.execute("INSERT INTO resource_unit VALUES (101, 10, 1, NULL, 'R-101', 'Room 101', 'ROOM', 10, 2, 1, 0, 'AVAILABLE', 'NOT_FOR_SALE', 0, 0, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)");
      st.execute("INSERT INTO resource_unit VALUES (102, 10, 1, NULL, 'R-102', 'Room 102', 'ROOM', 10, 2, 1, 0, 'AVAILABLE', 'NOT_FOR_SALE', 0, 0, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)");
      st.execute("INSERT INTO resource_conflict_group VALUES (201, 10, 'CG-1', 'MUTUAL_EXCLUSIVE', 'Rooms', 'ACTIVE')");
      st.execute("INSERT INTO resource_conflict_group_member VALUES (10, 201, 101)");
      st.execute("INSERT INTO resource_conflict_group_member VALUES (10, 201, 102)");
    }

    AssetHierarchyService service = new AssetHierarchyService(
        new JdbcAssetRepository(ds), new AtomicLong(1_000L)::incrementAndGet, Clock.systemUTC());
    Instant start = Instant.parse("2027-01-01T00:00:00Z");
    Instant end = Instant.parse("2027-01-10T00:00:00Z");
    service.scheduleRenovation(10L, "RENO-1", 101L, start, end, "HVAC");

    BusinessException conflict = assertThrows(BusinessException.class,
        () -> service.scheduleRenovation(10L, "RENO-2", 102L,
            Instant.parse("2027-01-05T00:00:00Z"), Instant.parse("2027-01-06T00:00:00Z"), "HVAC"));
    assertEquals("CONFLICT_RENOVATION_OVERLAP", conflict.error().code());
  }

  @Test
  void managesHierarchyOptimisticSubmitAndConflictGroupAvailability() throws Exception {
    JdbcDataSource ds = new JdbcDataSource();
    ds.setURL("jdbc:h2:mem:asset_core_" + UUID.randomUUID().toString().replace("-", "") + ";MODE=MySQL;DB_CLOSE_DELAY=-1");
    try (Connection conn = ds.getConnection(); Statement st = conn.createStatement()) {
      st.execute("CREATE TABLE asset (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, asset_code VARCHAR(64) NOT NULL, asset_name VARCHAR(128) NOT NULL, asset_type VARCHAR(32) NOT NULL, ownership_type VARCHAR(32) NOT NULL, operation_mode VARCHAR(32) NOT NULL, status VARCHAR(32) NOT NULL, management_team_id BIGINT NULL, created_by BIGINT NULL, created_at TIMESTAMP NOT NULL, updated_by BIGINT NULL, updated_at TIMESTAMP NOT NULL, version INT NOT NULL DEFAULT 0, deleted TINYINT NOT NULL DEFAULT 0)");
      st.execute("CREATE TABLE asset_space (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, asset_id BIGINT NOT NULL, parent_space_id BIGINT NULL, space_code VARCHAR(64) NOT NULL, space_name VARCHAR(128) NOT NULL, space_type VARCHAR(32) NOT NULL, level_no INT NULL, sort_order INT NOT NULL DEFAULT 0, status VARCHAR(32) NOT NULL, created_at TIMESTAMP NOT NULL, updated_at TIMESTAMP NOT NULL, version INT NOT NULL DEFAULT 0, deleted TINYINT NOT NULL DEFAULT 0)");
      st.execute("CREATE TABLE resource_unit (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, asset_id BIGINT NOT NULL, space_id BIGINT NULL, resource_code VARCHAR(64) NOT NULL, resource_name VARCHAR(128) NOT NULL, resource_type VARCHAR(32) NOT NULL, area DECIMAL(12,2) NULL, capacity INT NULL, rentable TINYINT NOT NULL DEFAULT 1, sellable TINYINT NOT NULL DEFAULT 0, physical_status VARCHAR(32) NOT NULL, sale_status VARCHAR(32) NOT NULL, version INT NOT NULL DEFAULT 0, deleted TINYINT NOT NULL DEFAULT 0, created_at TIMESTAMP NOT NULL, updated_at TIMESTAMP NOT NULL)");
      st.execute("CREATE TABLE resource_conflict_group (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, group_code VARCHAR(64) NOT NULL, group_type VARCHAR(32) NOT NULL, name VARCHAR(128) NOT NULL, status VARCHAR(32) NOT NULL)");
      st.execute("CREATE TABLE resource_conflict_group_member (tenant_id BIGINT NOT NULL, group_id BIGINT NOT NULL, resource_unit_id BIGINT NOT NULL, PRIMARY KEY(tenant_id,group_id,resource_unit_id))");
      st.execute("CREATE TABLE renovation_order (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, renovation_no VARCHAR(64) NOT NULL, resource_unit_id BIGINT NOT NULL, start_time TIMESTAMP NOT NULL, end_time TIMESTAMP NOT NULL, status VARCHAR(32) NOT NULL, reason VARCHAR(512) NULL)");
    }

    AtomicLong ids = new AtomicLong(500L);
    AssetHierarchyService service = new AssetHierarchyService(
        new JdbcAssetRepository(ds), ids::incrementAndGet, Clock.systemUTC());

    // 1. Asset -> Floor Space -> Whole Floor & Room ResourceUnits
    JdbcAssetRepository.AssetRecord asset = service.createAsset(
        10L, 1L, "BLDG-A", "Tower A", "OFFICE", "OWNED", "SELF_OPERATED", 99L);
    assertEquals("DRAFT", asset.status());
    assertThrows(BusinessException.class, () -> service.submitAsset(10L, asset.id(), 99, 1L));
    service.submitAsset(10L, asset.id(), 0, 1L);

    JdbcAssetRepository.SpaceRecord floor1 = service.createSpace(10L, asset.id(), null, "F1", "Floor 1", "FLOOR");
    JdbcAssetRepository.ResourceUnitRecord wholeFloor = service.createResourceUnit(
        10L, asset.id(), floor1.id(), "F1-ALL", "Floor 1 Whole", "OFFICE_FLOOR",
        new BigDecimal("1000.00"), 100, true, false);
    JdbcAssetRepository.ResourceUnitRecord room101 = service.createResourceUnit(
        10L, asset.id(), floor1.id(), "F1-101", "Room 101", "OFFICE_ROOM",
        new BigDecimal("120.00"), 12, true, false);

    // 2. Link wholeFloor and room101 in a conflict group
    long groupId = service.createConflictGroup(10L, "CG-F1", "WHOLE_VS_ROOM", "Floor 1 Conflict Group");
    service.addConflictGroupMember(10L, groupId, wholeFloor.id());
    service.addConflictGroupMember(10L, groupId, room101.id());

    Instant t1 = Instant.parse("2026-12-20T00:00:00Z");
    Instant t2 = Instant.parse("2026-12-25T00:00:00Z");
    assertTrue(service.checkAvailability(10L, wholeFloor.id(), t1, t2).available());

    // 3. Renovating room101 blocks wholeFloor availability due to conflict group
    service.scheduleRenovation(10L, "RENO-001", room101.id(),
        Instant.parse("2026-12-22T00:00:00Z"), Instant.parse("2026-12-23T00:00:00Z"), "HVAC");
    AssetHierarchyService.AvailabilityResult blocked = service.checkAvailability(10L, wholeFloor.id(), t1, t2);
    assertFalse(blocked.available());
    assertEquals("CONFLICT_RENOVATION_OVERLAP", blocked.reason());

    // 4. Non-overlapping window remains available; cross-tenant access denied
    assertTrue(service.checkAvailability(10L, wholeFloor.id(),
        Instant.parse("2026-12-26T00:00:00Z"), Instant.parse("2026-12-28T00:00:00Z")).available());
    assertThrows(BusinessException.class, () -> service.checkAvailability(20L, wholeFloor.id(), t1, t2));

    // 5. markResourceSold rejects non-sellable unit, updates sellable unit via CAS, and enqueues asset.resource.sold.v1
    try (Connection conn = ds.getConnection(); Statement st = conn.createStatement()) {
      st.execute("CREATE ALIAS IF NOT EXISTS UTC_TIMESTAMP AS 'java.sql.Timestamp utcTs(int scale) { return new java.sql.Timestamp(System.currentTimeMillis()); }'");
      st.execute("CREATE TABLE mq_outbox (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, event_id VARCHAR(64) NOT NULL, aggregate_type VARCHAR(64) NOT NULL, aggregate_id VARCHAR(64) NOT NULL, aggregate_version BIGINT NOT NULL, event_type VARCHAR(128) NOT NULL, event_version VARCHAR(16) NOT NULL, payload VARCHAR(4096) NOT NULL, status VARCHAR(16) NOT NULL, retry_count INT NOT NULL DEFAULT 0, next_retry_at TIMESTAMP NULL, claim_token VARCHAR(128) NULL, created_at TIMESTAMP NOT NULL, published_at TIMESTAMP NULL)");
    }
    var factory = com.company.alop.framework.common.messaging.InternalEventContext.class.getDeclaredMethod("provider", String.class);
    factory.setAccessible(true);
    var provider = (com.company.alop.framework.common.messaging.InternalEventContext.Provider) factory.invoke(null, "alop-asset");
    AssetHierarchyService outboxSvc = new AssetHierarchyService(
        new JdbcAssetRepository(ds), ids::incrementAndGet, Clock.systemUTC(),
        new com.company.alop.framework.outbox.JdbcOutboxStore(), provider);

    assertThrows(BusinessException.class, () -> outboxSvc.markResourceSold(10L, room101.id(), 0, "LST-NO", 901L));
    JdbcAssetRepository.ResourceUnitRecord sellableUnit = outboxSvc.createResourceUnit(
        10L, asset.id(), floor1.id(), "F1-S1", "Suite S1", "OFFICE_ROOM",
        new BigDecimal("200.00"), 20, false, true);
    assertThrows(BusinessException.class, () -> outboxSvc.markResourceSold(10L, sellableUnit.id(), 99, "LST-S1", 901L));
    var sold = outboxSvc.markResourceSold(10L, sellableUnit.id(), 0, "LST-S1", 901L);
    assertEquals(1, sold.newVersion());
    assertThrows(BusinessException.class, () -> outboxSvc.markResourceSold(10L, sellableUnit.id(), 1, "LST-S1", 901L));

    try (Connection conn = ds.getConnection();
         Statement st = conn.createStatement();
         java.sql.ResultSet rs = st.executeQuery("SELECT event_type, payload FROM mq_outbox WHERE tenant_id = 10")) {
      assertTrue(rs.next());
      assertEquals("asset.resource.sold.v1", rs.getString(1));
      String p = rs.getString(2);
      assertTrue(p.contains("\"assetCode\":\"BLDG-A\""));
      assertTrue(p.contains("\"listingNo\":\"LST-S1\""));
      assertTrue(p.contains("\"buyerCustomerId\":901"));
      assertFalse(rs.next());
    }
  }
}
