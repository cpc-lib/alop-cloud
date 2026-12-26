package cc.ivera.alop.tenant.application.saga;

import cc.ivera.alop.tenant.api.enums.TenantRouteType;
import cc.ivera.alop.tenant.domain.event.TenantRouteChangedEvent;
import cc.ivera.alop.tenant.domain.migration.TenantMigrationTask;
import cc.ivera.alop.tenant.domain.route.TenantRoute;
import cc.ivera.alop.tenant.domain.service.TenantRouteChangeService;
import cc.ivera.alop.tenant.domain.tenant.Tenant;
import java.time.Instant;
import java.util.Objects;

/** Coordinates zero-downtime tenant route migration with fail-closed rollback support. */
public final class TenantMigrationSaga {
    private final TenantRouteChangeService routeChangeService;

    public TenantMigrationSaga(TenantRouteChangeService routeChangeService) {
        this.routeChangeService = Objects.requireNonNull(routeChangeService, "routeChangeService");
    }

    public void startDrain(TenantRoute route, TenantMigrationTask task, Instant now) {
        Objects.requireNonNull(route, "route");
        Objects.requireNonNull(task, "task");
        route.beginDrain();
        task.beginDrain(now);
    }

    public void startCopyAndVerify(TenantRoute route, TenantMigrationTask task, Instant now) {
        Objects.requireNonNull(route, "route");
        Objects.requireNonNull(task, "task");
        route.beginMigration();
        task.beginCopy(now);
        task.beginVerify(now);
    }

    public TenantRouteChangedEvent switchAndComplete(String eventId, Tenant tenant,
            TenantRoute route, TenantMigrationTask task, TenantRouteType targetRouteType,
            String targetSchema, String targetRegion, String targetStorageNamespace,
            String targetSearchNamespace, String reason, long operatorId, Instant now) {
        Objects.requireNonNull(task, "task");
        TenantRouteChangedEvent event = routeChangeService.changeRoute(
                eventId, tenant, route, targetRouteType, task.targetDatasourceKey(),
                targetSchema, targetRegion, targetStorageNamespace, targetSearchNamespace,
                reason, operatorId, now);
        task.markSwitched(now);
        task.complete(now);
        return event;
    }

    public void abortAndRollback(TenantRoute route, TenantMigrationTask task,
            String errorCode, Instant now) {
        Objects.requireNonNull(route, "route");
        Objects.requireNonNull(task, "task");
        task.fail(errorCode, now);
        task.rollback(now);
        route.activate();
    }
}
