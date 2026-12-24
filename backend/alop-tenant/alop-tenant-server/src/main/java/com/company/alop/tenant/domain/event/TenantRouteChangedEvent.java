package com.company.alop.tenant.domain.event;

import com.company.alop.tenant.api.enums.TenantRouteType;
import com.company.alop.tenant.api.event.TenantEventType;
import java.time.Instant;
import java.util.Objects;

/** Produced when a TenantRoute is updated in an audited change. */
public record TenantRouteChangedEvent(
        String eventId,
        long tenantId,
        TenantRouteType previousRouteType,
        String previousDatasourceKey,
        TenantRouteType newRouteType,
        String newDatasourceKey,
        String newSchemaName,
        String newRegion,
        long routeVersion,
        String reason,
        long operatorId,
        Instant occurredAt) implements TenantDomainEvent {

    public TenantRouteChangedEvent {
        if (eventId == null || eventId.isBlank() || tenantId <= 0) {
            throw new IllegalArgumentException("eventId and positive tenantId are required");
        }
        Objects.requireNonNull(newRouteType, "newRouteType");
        if (newDatasourceKey == null || newDatasourceKey.isBlank()) {
            throw new IllegalArgumentException("newDatasourceKey is required");
        }
        Objects.requireNonNull(occurredAt, "occurredAt");
    }

    @Override
    public TenantEventType eventType() {
        return TenantEventType.TENANT_ROUTE_CHANGED;
    }
}
