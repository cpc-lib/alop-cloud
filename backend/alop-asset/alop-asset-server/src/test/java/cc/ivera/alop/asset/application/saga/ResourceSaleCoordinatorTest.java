package cc.ivera.alop.asset.application.saga;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import cc.ivera.alop.asset.application.service.AssetHierarchyService;
import cc.ivera.alop.asset.infrastructure.persistence.repository.JdbcAssetRepository;
import cc.ivera.alop.framework.saga.DurableSagaExecutor;
import cc.ivera.alop.framework.saga.JdbcSagaStore;
import cc.ivera.alop.framework.saga.SagaAlertSink;
import cc.ivera.alop.framework.saga.SagaRecoveryJob;
import cc.ivera.alop.framework.saga.SagaRetryPolicy;
import cc.ivera.alop.framework.saga.SagaStatus;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.Statement;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.Test;

class ResourceSaleCoordinatorTest {

  private static final Instant T0 = Instant.parse("2026-12-29T12:00:00Z");

  private static JdbcDataSource newAssetDataSource() throws Exception {
    JdbcDataSource ds = new JdbcDataSource();
    ds.setURL("jdbc:h2:mem:asset_saga_" + UUID.randomUUID().toString().replace("-", "") + ";MODE=MySQL;DB_CLOSE_DELAY=-1");
    try (Connection conn = ds.getConnection();
         Statement st = conn.createStatement();
         InputStream ddlIn = ResourceSaleCoordinatorTest.class
             .getResourceAsStream("/db/extensions/V106__durable_saga_tables.sql")) {
      st.execute("CREATE TABLE asset (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, asset_code VARCHAR(64) NOT NULL, asset_name VARCHAR(128) NOT NULL, asset_type VARCHAR(32) NOT NULL, ownership_type VARCHAR(32) NOT NULL, operation_mode VARCHAR(32) NOT NULL, status VARCHAR(32) NOT NULL, management_team_id BIGINT NULL, created_by BIGINT NULL, created_at TIMESTAMP NOT NULL, updated_by BIGINT NULL, updated_at TIMESTAMP NOT NULL, version INT NOT NULL DEFAULT 0, deleted TINYINT NOT NULL DEFAULT 0)");
      st.execute("INSERT INTO asset (id, tenant_id, asset_code, asset_name, asset_type, ownership_type, operation_mode, status, created_at, updated_at, version, deleted) VALUES (1, 10, 'AST-001', 'Tower A', 'BUILDING', 'SELF_OWNED', 'SELF_OPERATED', 'ACTIVE', CURRENT_TIMESTAMP, CURRENT_TIMESTAMP, 0, 0)");
      st.execute("CREATE TABLE resource_unit (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, asset_id BIGINT NOT NULL, space_id BIGINT NULL, resource_code VARCHAR(64) NOT NULL, resource_name VARCHAR(128) NOT NULL, resource_type VARCHAR(32) NOT NULL, area DECIMAL(12,2) NULL, capacity INT NULL, rentable TINYINT NOT NULL DEFAULT 1, sellable TINYINT NOT NULL DEFAULT 0, physical_status VARCHAR(32) NOT NULL, sale_status VARCHAR(32) NOT NULL, version INT NOT NULL DEFAULT 0, deleted TINYINT NOT NULL DEFAULT 0, created_at TIMESTAMP NOT NULL, updated_at TIMESTAMP NOT NULL)");
      st.execute("INSERT INTO resource_unit (id, tenant_id, asset_id, resource_code, resource_name, resource_type, rentable, sellable, physical_status, sale_status, version, deleted, created_at, updated_at) VALUES (501, 10, 1, 'U-501', 'Unit 501', 'ROOM', 0, 1, 'AVAILABLE', 'FOR_SALE', 0, 0, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)");
      st.execute("INSERT INTO resource_unit (id, tenant_id, asset_id, resource_code, resource_name, resource_type, rentable, sellable, physical_status, sale_status, version, deleted, created_at, updated_at) VALUES (502, 10, 1, 'U-502', 'Unit 502', 'ROOM', 0, 1, 'AVAILABLE', 'FOR_SALE', 0, 0, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)");
      st.execute("INSERT INTO resource_unit (id, tenant_id, asset_id, resource_code, resource_name, resource_type, rentable, sellable, physical_status, sale_status, version, deleted, created_at, updated_at) VALUES (503, 10, 1, 'U-503', 'Unit 503', 'ROOM', 0, 1, 'AVAILABLE', 'FOR_SALE', 0, 0, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)");
      for (String raw : new String(ddlIn.readAllBytes(), StandardCharsets.UTF_8).split(";")) {
        String sql = raw.strip();
        if (!sql.isEmpty()) {
          st.execute(sql);
        }
      }
    }
    return ds;
  }

  @Test
  void reserveConfirmCompensateAndOrphanedRecoveryWorkDurably() throws Exception {
    JdbcDataSource ds = newAssetDataSource();
    AtomicLong ids = new AtomicLong(3000L);
    Clock clock = Clock.fixed(T0, ZoneOffset.UTC);
    AssetHierarchyService hierarchyService =
        new AssetHierarchyService(new JdbcAssetRepository(ds), ids::incrementAndGet, clock);
    JdbcSagaStore store = new JdbcSagaStore(ids::incrementAndGet, clock);
    DurableSagaExecutor executor =
        new DurableSagaExecutor(store, new SagaRetryPolicy(10, 3), SagaAlertSink.noop(), clock);
    ResourceSaleCoordinator coordinator =
        new ResourceSaleCoordinator(hierarchyService, clock, ds, store, executor);

    // 1. Happy path: reserve -> confirmSold -> COMPLETED
    ResourceSaleSagaState reserved = coordinator.reserve("sale-1", 10L, 501L, "LST-1", 0);
    assertEquals(ResourceSaleSagaStatus.RESERVED, reserved.status());
    ResourceSaleSagaState sold = coordinator.confirmSold(reserved, 888L);
    assertEquals(ResourceSaleSagaStatus.SOLD_CONFIRMED, sold.status());
    assertEquals(SagaStatus.COMPLETED, coordinator.findSaga(10L, "sale-1").orElseThrow().status());

    // 2. Explicit reverse compensation: reserve -> compensateRelease -> COMPENSATED
    ResourceSaleSagaState reserved2 = coordinator.reserve("sale-2", 10L, 502L, "LST-2", 0);
    ResourceSaleSagaState released = coordinator.compensateRelease(reserved2, "BUYER_WITHDREW");
    assertEquals(ResourceSaleSagaStatus.COMPENSATED, released.status());
    assertEquals(SagaStatus.COMPENSATED, coordinator.findSaga(10L, "sale-2").orElseThrow().status());

    // 3. Crash after reserve -> lease mutual exclusion -> SagaRecoveryJob releases orphan -> COMPENSATED
    coordinator.reserve("sale-orphan", 10L, 503L, "LST-3", 0);
    try (Connection conn = ds.getConnection()) {
      assertEquals(1, store.claimDue(conn, "worker-a", T0, T0.plusSeconds(60), 10).size());
      assertTrue(store.claimDue(conn, "worker-b", T0.plusSeconds(10), T0.plusSeconds(70), 10).isEmpty());

      SagaRecoveryJob job = new SagaRecoveryJob(
          store,
          new DurableSagaExecutor(store, new SagaRetryPolicy(10, 3), SagaAlertSink.noop(),
              Clock.fixed(T0.plusSeconds(90), ZoneOffset.UTC)),
          SagaRecoveryJob.registry(coordinator.recoveryDefinition()),
          SagaAlertSink.noop(),
          Clock.fixed(T0.plusSeconds(90), ZoneOffset.UTC),
          60);
      SagaRecoveryJob.Outcome outcome = job.runOnce(conn, 10);
      assertEquals(1, outcome.claimed());
      assertEquals(1, outcome.driven());
      assertEquals(1, outcome.leaseExpired());
    }
    assertEquals(SagaStatus.COMPENSATED, coordinator.findSaga(10L, "sale-orphan").orElseThrow().status());
  }
}
