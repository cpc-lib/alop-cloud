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
  }
}
