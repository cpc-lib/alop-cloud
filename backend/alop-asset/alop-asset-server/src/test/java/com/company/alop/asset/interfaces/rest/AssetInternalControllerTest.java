package com.company.alop.asset.interfaces.rest;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.company.alop.asset.application.service.AssetHierarchyService;
import com.company.alop.asset.infrastructure.persistence.repository.JdbcAssetRepository;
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
import org.springframework.http.HttpStatus;

class AssetInternalControllerTest {

  @Test
  void verifiesAuthTokenAuthoritativePriceConflictPeersRenovationAndTeamDataScope() throws Exception {
    JdbcDataSource ds = new JdbcDataSource();
    ds.setURL("jdbc:h2:mem:asset_int_" + UUID.randomUUID().toString().replace("-", "") + ";MODE=MySQL;DB_CLOSE_DELAY=-1");
    try (Connection conn = ds.getConnection(); Statement st = conn.createStatement()) {
      st.execute("CREATE TABLE asset (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, asset_code VARCHAR(64) NOT NULL, asset_name VARCHAR(128) NOT NULL, asset_type VARCHAR(32) NOT NULL, ownership_type VARCHAR(32) NOT NULL, operation_mode VARCHAR(32) NOT NULL, status VARCHAR(32) NOT NULL, management_team_id BIGINT NULL, created_by BIGINT NULL, created_at TIMESTAMP NOT NULL, updated_by BIGINT NULL, updated_at TIMESTAMP NOT NULL, version INT NOT NULL DEFAULT 0, deleted TINYINT NOT NULL DEFAULT 0)");
      st.execute("CREATE TABLE asset_space (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, asset_id BIGINT NOT NULL, parent_space_id BIGINT NULL, space_code VARCHAR(64) NOT NULL, space_name VARCHAR(128) NOT NULL, space_type VARCHAR(32) NOT NULL, level_no INT NULL, sort_order INT NOT NULL DEFAULT 0, status VARCHAR(32) NOT NULL, created_at TIMESTAMP NOT NULL, updated_at TIMESTAMP NOT NULL, version INT NOT NULL DEFAULT 0, deleted TINYINT NOT NULL DEFAULT 0)");
      st.execute("CREATE TABLE resource_unit (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, asset_id BIGINT NOT NULL, space_id BIGINT NULL, resource_code VARCHAR(64) NOT NULL, resource_name VARCHAR(128) NOT NULL, resource_type VARCHAR(32) NOT NULL, area DECIMAL(12,2) NULL, capacity INT NULL, rentable TINYINT NOT NULL DEFAULT 1, sellable TINYINT NOT NULL DEFAULT 0, physical_status VARCHAR(32) NOT NULL, sale_status VARCHAR(32) NOT NULL, version INT NOT NULL DEFAULT 0, deleted TINYINT NOT NULL DEFAULT 0, created_at TIMESTAMP NOT NULL, updated_at TIMESTAMP NOT NULL)");
      st.execute("CREATE TABLE resource_conflict_group (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, group_code VARCHAR(64) NOT NULL, group_type VARCHAR(32) NOT NULL, name VARCHAR(128) NOT NULL, status VARCHAR(32) NOT NULL)");
      st.execute("CREATE TABLE resource_conflict_group_member (tenant_id BIGINT NOT NULL, group_id BIGINT NOT NULL, resource_unit_id BIGINT NOT NULL, PRIMARY KEY(tenant_id,group_id,resource_unit_id))");
      st.execute("CREATE TABLE renovation_order (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, renovation_no VARCHAR(64) NOT NULL, resource_unit_id BIGINT NOT NULL, start_time TIMESTAMP NOT NULL, end_time TIMESTAMP NOT NULL, status VARCHAR(32) NOT NULL, reason VARCHAR(512) NULL)");
      st.execute("CREATE TABLE offering (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, offering_code VARCHAR(64) NOT NULL, resource_unit_id BIGINT NOT NULL, offering_type VARCHAR(32) NOT NULL, currency CHAR(3) NOT NULL, base_price DECIMAL(18,2) NULL, guidance_price DECIMAL(18,2) NULL, minimum_price DECIMAL(18,2) NULL, valid_from TIMESTAMP NOT NULL, valid_to TIMESTAMP NULL, minimum_duration_minutes BIGINT NULL, maximum_duration_minutes BIGINT NULL, status VARCHAR(32) NOT NULL)");
    }

    DataScopeTargetResolver teamResolver = ctx -> new DataScopeTargetResolver.ResolvedTargets(List.of(), List.of(77L));
    JdbcAssetRepository repo = new JdbcAssetRepository(ds, teamResolver);
    AssetHierarchyService service = new AssetHierarchyService(
        repo, new AtomicLong(500L)::incrementAndGet, Clock.systemUTC());

    var asset = service.createAsset(10L, 1L, "A1", "Asset 1", "OFFICE", "OWNED", "SELF_OPERATED", 77L);
    var otherTeamAsset = service.createAsset(10L, 1L, "A2", "Asset 2", "OFFICE", "OWNED", "SELF_OPERATED", 88L);
    var whole = service.createResourceUnit(10L, asset.id(), null, "W1", "Whole", "FLOOR", new BigDecimal("500"), 50, true, false);
    var room = service.createResourceUnit(10L, asset.id(), null, "R1", "Room", "ROOM", new BigDecimal("100"), 10, true, false);
    long cg = service.createConflictGroup(10L, "CG1", "WHOLE_VS_ROOM", "Floor CG");
    service.addConflictGroupMember(10L, cg, whole.id());
    service.addConflictGroupMember(10L, cg, room.id());

    try (Connection conn = ds.getConnection(); Statement st = conn.createStatement()) {
      st.execute("INSERT INTO offering VALUES (900, 10, 'OFF-W1', " + whole.id()
          + ", 'LEASE', 'CNY', 8000.00, 8800.00, 7500.00, TIMESTAMP '2026-01-01 00:00:00', TIMESTAMP '2028-01-01 00:00:00', 60, NULL, 'ACTIVE')");
      st.execute("INSERT INTO offering VALUES (901, 10, 'OFF-INACTIVE', " + whole.id()
          + ", 'LEASE', 'CNY', 8000.00, 8800.00, 7500.00, TIMESTAMP '2026-01-01 00:00:00', NULL, NULL, NULL, 'INACTIVE')");
    }

    Instant t1 = Instant.parse("2026-12-20T00:00:00Z");
    Instant t2 = Instant.parse("2026-12-25T00:00:00Z");
    var req = new AssetInternalController.VerifyReservationRequest(
        10L, List.of(new AssetHierarchyService.ReservationVerifyItemCmd(whole.id(), 900L, t1, t2)));

    // Fail-closed auth checks
    AssetInternalController unconfigured = new AssetInternalController(service, "");
    assertEquals(HttpStatus.SERVICE_UNAVAILABLE, unconfigured.verifyReservationItems("x", req).getStatusCode());
    AssetInternalController controller = new AssetInternalController(service, "internal-secret");
    assertEquals(HttpStatus.FORBIDDEN, controller.verifyReservationItems("wrong", req).getStatusCode());

    // Valid request returns authoritative offering price and conflict peer
    var ok = controller.verifyReservationItems("internal-secret", req);
    assertEquals(HttpStatus.OK, ok.getStatusCode());
    @SuppressWarnings("unchecked")
    List<AssetHierarchyService.VerifiedReservationItem> items =
        (List<AssetHierarchyService.VerifiedReservationItem>) ok.getBody().get("items");
    assertEquals(new BigDecimal("8800.00"), items.get(0).authoritativePrice());
    assertEquals(Set.of(room.id()), items.get(0).conflictPeerResourceIds());

    // Inactive offering rejected with 409
    var badOff = new AssetInternalController.VerifyReservationRequest(
        10L, List.of(new AssetHierarchyService.ReservationVerifyItemCmd(whole.id(), 901L, t1, t2)));
    assertEquals(HttpStatus.CONFLICT, controller.verifyReservationItems("internal-secret", badOff).getStatusCode());

    // Overlapping renovation on conflict peer blocks verification with 409
    service.scheduleRenovation(10L, "RENO-X", room.id(),
        Instant.parse("2026-12-21T00:00:00Z"), Instant.parse("2026-12-22T00:00:00Z"), "repair");
    assertEquals(HttpStatus.CONFLICT, controller.verifyReservationItems("internal-secret", req).getStatusCode());

    // TEAM DataScope via DataScopeTargetResolver allows team 77 asset and blocks team 88 asset
    DataScopeContextHolder.set(new DataScopeContext(10L, 5L, 99L, null, DataScopeType.TEAM, "ASSET", Set.of("asset:view")));
    try {
      assertTrue(repo.findAsset(10L, asset.id()).isPresent());
      assertFalse(repo.findAsset(10L, otherTeamAsset.id()).isPresent());
    } finally {
      DataScopeContextHolder.clear();
    }
  }
}
