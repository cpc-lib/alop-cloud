package com.company.alop.tenant.domain;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.company.alop.tenant.api.enums.TenantRouteStatus;
import com.company.alop.tenant.api.enums.TenantRouteType;
import com.company.alop.tenant.application.saga.TenantMigrationSaga;
import com.company.alop.tenant.domain.event.TenantRouteChangedEvent;
import com.company.alop.tenant.domain.migration.TenantMigrationStatus;
import com.company.alop.tenant.domain.migration.TenantMigrationTask;
import com.company.alop.tenant.domain.model.TenantId;
import com.company.alop.tenant.domain.route.TenantRoute;
import com.company.alop.tenant.domain.route.TenantRoutePolicy;
import com.company.alop.tenant.domain.route.TenantRouteResolution;
import com.company.alop.tenant.domain.service.TenantRouteChangeService;
import com.company.alop.tenant.domain.tenant.Tenant;
import com.company.alop.tenant.domain.tenant.TenantStatus;
import java.time.Instant;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class TenantRouteAndMigrationTest {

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
    void migrationSagaHappyPathEmitsAuditedRouteChangedEvent() {
        Instant now = Instant.parse("2026-12-23T05:00:00Z");
        Tenant tenant = Tenant.rehydrate(1L, "req-200001", "t1", "T1", "ENTERPRISE", 1L,
                TenantStatus.ACTIVE, 1L);
        TenantRoute route = new TenantRoute(TenantId.of(1L), TenantRouteType.SHARED_SCHEMA,
                "ds-shared-1", null, "cn-east", "s-1", "q-1",
                TenantRouteStatus.ACTIVE, 0L);
        TenantMigrationTask task = new TenantMigrationTask(500L, TenantId.of(1L),
                "ds-shared-1", "ds-dedicated-1", TenantMigrationStatus.PLANNED, 0L, now);

        TenantMigrationSaga saga = new TenantMigrationSaga(new TenantRouteChangeService());
        saga.startDrain(route, task, now);
        assertEquals(TenantRouteStatus.DRAINING, route.status());
        assertEquals(TenantMigrationStatus.DRAINING, task.status());

        saga.startCopyAndVerify(route, task, now.plusSeconds(10));
        assertEquals(TenantRouteStatus.MIGRATING, route.status());
        assertEquals(TenantMigrationStatus.VERIFYING, task.status());

        TenantRouteChangedEvent event = saga.switchAndComplete("evt-1", tenant, route, task,
                TenantRouteType.DEDICATED_DATASOURCE, "tenant_1_db", "cn-east",
                "s-1-ded", "q-1-ded", "Upgrade to dedicated cluster", 99L, now.plusSeconds(60));

        assertEquals(TenantMigrationStatus.COMPLETED, task.status());
        assertEquals(TenantRouteStatus.ACTIVE, route.status());
        assertEquals("ds-shared-1", event.previousDatasourceKey());
        assertEquals("ds-dedicated-1", event.newDatasourceKey());
        assertEquals(99L, event.operatorId());
        assertTrue(task.status().isTerminal());
    }

    @Test
    void migrationSagaRollbackRestoresActiveRoute() {
        Instant now = Instant.parse("2026-12-23T05:00:00Z");
        TenantRoute route = new TenantRoute(TenantId.of(1L), TenantRouteType.SHARED_SCHEMA,
                "ds-shared-1", null, "cn-east", "s-1", "q-1",
                TenantRouteStatus.ACTIVE, 0L);
        TenantMigrationTask task = new TenantMigrationTask(501L, TenantId.of(1L),
                "ds-shared-1", "ds-dedicated-2", TenantMigrationStatus.PLANNED, 0L, now);

        TenantMigrationSaga saga = new TenantMigrationSaga(new TenantRouteChangeService());
        saga.startDrain(route, task, now);
        saga.startCopyAndVerify(route, task, now.plusSeconds(5));
        saga.abortAndRollback(route, task, "CHECKSUM_MISMATCH", now.plusSeconds(15));

        assertEquals(TenantMigrationStatus.ROLLED_BACK, task.status());
        assertEquals("CHECKSUM_MISMATCH", task.lastErrorCode());
        assertEquals(TenantRouteStatus.ACTIVE, route.status());
    }
}
