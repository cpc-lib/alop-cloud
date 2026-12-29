package cc.ivera.alop.tenant.domain;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import cc.ivera.alop.framework.saga.DurableSagaExecutor;
import cc.ivera.alop.framework.saga.JdbcSagaStore;
import cc.ivera.alop.framework.saga.SagaAlertSink;
import cc.ivera.alop.framework.saga.SagaInstance;
import cc.ivera.alop.framework.saga.SagaRetryPolicy;
import cc.ivera.alop.framework.saga.SagaStatus;
import cc.ivera.alop.framework.saga.SagaStepResult;
import cc.ivera.alop.tenant.api.enums.TenantRouteStatus;
import cc.ivera.alop.tenant.api.enums.TenantRouteType;
import cc.ivera.alop.tenant.application.saga.TenantMigrationSaga;
import cc.ivera.alop.tenant.domain.event.TenantRouteChangedEvent;
import cc.ivera.alop.tenant.domain.migration.TenantMigrationStatus;
import cc.ivera.alop.tenant.domain.migration.TenantMigrationTask;
import cc.ivera.alop.tenant.domain.model.TenantId;
import cc.ivera.alop.tenant.domain.route.TenantRoute;
import cc.ivera.alop.tenant.domain.route.TenantRoutePolicy;
import cc.ivera.alop.tenant.domain.route.TenantRouteResolution;
import cc.ivera.alop.tenant.domain.service.TenantRouteChangeService;
import cc.ivera.alop.tenant.domain.tenant.Tenant;
import cc.ivera.alop.tenant.domain.tenant.TenantStatus;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.Statement;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class TenantRouteAndMigrationTest {

    private static final Instant NOW = Instant.parse("2026-12-23T05:00:00Z");

    private JdbcDataSource dataSource;
    private JdbcSagaStore sagaStore;
    private List<String> alerts;
    private final AtomicLong ids = new AtomicLong(12000L);

    @BeforeEach
    void setUp() throws Exception {
        dataSource = new JdbcDataSource();
        dataSource.setURL("jdbc:h2:mem:tenant_mig_"
                + UUID.randomUUID().toString().replace("-", "") + ";MODE=MySQL;DB_CLOSE_DELAY=-1");
        try (InputStream in = getClass().getResourceAsStream("/db/extensions/V100__durable_saga_tables.sql");
             Connection conn = dataSource.getConnection();
             Statement st = conn.createStatement()) {
            for (String raw : new String(in.readAllBytes(), StandardCharsets.UTF_8).split(";")) {
                String sql = raw.strip();
                if (!sql.isEmpty()) {
                    st.execute(sql);
                }
            }
        }
        sagaStore = new JdbcSagaStore(ids::incrementAndGet, Clock.fixed(NOW, ZoneOffset.UTC));
        alerts = new ArrayList<>();
    }

    private TenantMigrationSaga newMigrationSaga() {
        SagaAlertSink sink = (saga, reason) -> alerts.add(saga.sagaKey() + ":" + reason);
        DurableSagaExecutor executor = new DurableSagaExecutor(
                sagaStore, SagaRetryPolicy.defaults(), sink, Clock.fixed(NOW, ZoneOffset.UTC));
        return new TenantMigrationSaga(new TenantRouteChangeService(), dataSource, sagaStore, executor);
    }

    @Test
    void routePolicyFailsClosedForNonActiveTenantOrNonServableRouteOrCrossTenant() {
        Tenant active = Tenant.rehydrate(1L, "req-200001", "t1", "T1", "STANDARD", 1L,
                TenantStatus.ACTIVE, 1L);
        Tenant suspended = Tenant.rehydrate(1L, "req-200001", "t1", "T1", "STANDARD", 1L,
                TenantStatus.SUSPENDED, 2L);
        TenantRoute route = new TenantRoute(TenantId.of(1L), TenantRouteType.SHARED_SCHEMA,
                "ds-shared-1", "alop_tenant", "cn-east", "s-1", "q-1",
                TenantRouteStatus.ACTIVE, 0L);

        Optional<TenantRouteResolution> resolved = TenantRoutePolicy.resolve(active, route);
        assertTrue(resolved.isPresent());
        assertEquals("ds-shared-1", resolved.get().datasourceKey());

        assertTrue(TenantRoutePolicy.resolve(suspended, route).isEmpty());

        Tenant otherTenant = Tenant.rehydrate(2L, "req-200002", "t2", "T2", "STANDARD", 1L,
                TenantStatus.ACTIVE, 1L);
        assertTrue(TenantRoutePolicy.resolve(otherTenant, route).isEmpty());

        route.beginDrain();
        assertFalse(route.isServable());
        assertTrue(TenantRoutePolicy.resolve(active, route).isEmpty());

        route.disable();
        assertThrows(IllegalStateException.class, route::activate);
    }

    @Test
    void migrationSagaHappyPathPersistsAllStepsAndEmitsAuditedRouteChangedEvent() {
        Tenant tenant = Tenant.rehydrate(1L, "req-200001", "t1", "T1", "ENTERPRISE", 1L,
                TenantStatus.ACTIVE, 1L);
        TenantRoute route = new TenantRoute(TenantId.of(1L), TenantRouteType.SHARED_SCHEMA,
                "ds-shared-1", null, "cn-east", "s-1", "q-1",
                TenantRouteStatus.ACTIVE, 0L);
        TenantMigrationTask task = new TenantMigrationTask(500L, TenantId.of(1L),
                "ds-shared-1", "ds-dedicated-1", TenantMigrationStatus.PLANNED, 0L, NOW);

        TenantMigrationSaga saga = newMigrationSaga();
        saga.startDrain(route, task, NOW);
        assertEquals(TenantRouteStatus.DRAINING, route.status());
        assertEquals(TenantMigrationStatus.DRAINING, task.status());

        saga.startCopyAndVerify(route, task, NOW.plusSeconds(10));
        assertEquals(TenantRouteStatus.MIGRATING, route.status());
        assertEquals(TenantMigrationStatus.VERIFYING, task.status());

        TenantRouteChangedEvent event = saga.switchAndComplete("evt-1", tenant, route, task,
                TenantRouteType.DEDICATED_DATASOURCE, "tenant_1_db", "cn-east",
                "s-1-ded", "q-1-ded", "Upgrade to dedicated cluster", 99L, NOW.plusSeconds(60));

        assertEquals(TenantMigrationStatus.COMPLETED, task.status());
        assertEquals(TenantRouteStatus.ACTIVE, route.status());
        assertEquals("ds-shared-1", event.previousDatasourceKey());
        assertEquals("ds-dedicated-1", event.newDatasourceKey());
        assertEquals(99L, event.operatorId());
        assertTrue(task.status().isTerminal());
        assertEquals(SagaStatus.COMPLETED, saga.findSaga(1L, 500L).orElseThrow().status());
    }

    @Test
    void migrationSagaRollbackCompensatesInReverseOrderAndUnknownCutoverParks() {
        TenantRoute route = new TenantRoute(TenantId.of(1L), TenantRouteType.SHARED_SCHEMA,
                "ds-shared-1", null, "cn-east", "s-1", "q-1",
                TenantRouteStatus.ACTIVE, 0L);
        TenantMigrationTask task = new TenantMigrationTask(501L, TenantId.of(1L),
                "ds-shared-1", "ds-dedicated-2", TenantMigrationStatus.PLANNED, 0L, NOW);

        TenantMigrationSaga saga = newMigrationSaga();
        saga.startDrain(route, task, NOW);
        saga.startCopyAndVerify(route, task, NOW.plusSeconds(5));
        SagaInstance compensated = saga.abortAndRollback(route, task, "CHECKSUM_MISMATCH", NOW.plusSeconds(15));

        assertEquals(SagaStatus.COMPENSATED, compensated.status());
        assertEquals(TenantMigrationStatus.ROLLED_BACK, task.status());
        assertEquals("CHECKSUM_MISMATCH", task.lastErrorCode());
        assertEquals(TenantRouteStatus.ACTIVE, route.status());

        // UNKNOWN cutover outcome parks in MANUAL_INTERVENTION + alert without blind retry.
        TenantRoute route2 = new TenantRoute(TenantId.of(1L), TenantRouteType.SHARED_SCHEMA,
                "ds-shared-1", null, "cn-east", "s-1", "q-1",
                TenantRouteStatus.ACTIVE, 0L);
        TenantMigrationTask task2 = new TenantMigrationTask(502L, TenantId.of(1L),
                "ds-shared-1", "ds-dedicated-3", TenantMigrationStatus.PLANNED, 0L, NOW);
        SagaInstance parked = saga.executeMigration(
                route2, task2,
                (step, ctx) -> TenantMigrationSaga.STEP_SWITCH_AND_COMPLETE.equals(step)
                        ? SagaStepResult.unknown("route switch ack timeout")
                        : SagaStepResult.completed(),
                NOW);
        assertEquals(SagaStatus.MANUAL_INTERVENTION, parked.status());
        assertEquals(1, alerts.size());
    }
}
