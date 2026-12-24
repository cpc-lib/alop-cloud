package com.company.alop.tenant.application.assembler;

import com.company.alop.tenant.api.event.TenantRouteChangedEventPayload;
import com.company.alop.tenant.domain.event.TenantRouteChangedEvent;
import com.company.alop.tenant.domain.route.TenantRoute;
import com.company.alop.tenant.domain.route.TenantRouteResolution;
import java.util.Objects;

/** Assembles route resolution projections and event payloads. */
public final class TenantRouteAssembler {
    private TenantRouteAssembler() {
    }

    public static TenantRouteResolution toResolution(TenantRoute route) {
        Objects.requireNonNull(route, "route");
        return new TenantRouteResolution(
                route.tenantId().value(),
                route.routeType(),
                route.datasourceKey(),
                route.schemaName(),
                route.region(),
                route.storageNamespace(),
                route.searchNamespace(),
                route.routeVersion());
    }

    public static TenantRouteChangedEventPayload toEventPayload(TenantRouteChangedEvent event) {
        Objects.requireNonNull(event, "event");
        return new TenantRouteChangedEventPayload(
                event.eventId(),
                event.tenantId(),
                event.previousRouteType() == null ? null : event.previousRouteType().name(),
                event.previousDatasourceKey(),
                event.newRouteType().name(),
                event.newDatasourceKey(),
                event.newSchemaName(),
                event.newRegion(),
                event.routeVersion(),
                event.reason(),
                event.operatorId(),
                event.occurredAt());
    }
}
