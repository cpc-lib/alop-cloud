package com.company.alop.tenant.api.event;

import java.time.Instant;
import java.util.Objects;

/** Wire payload for audited TenantRouteChanged domain events. */
public record TenantRouteChangedEventPayload(
        String eventId,
        long tenantId,
        String previousRouteType,
        String previousDatasourceKey,
        String newRouteType,
        String newDatasourceKey,
        String newSchemaName,
        String newRegion,
        long routeVersion,
        String reason,
        long operatorId,
        Instant occurredAt) {

    public TenantRouteChangedEventPayload {
        if (eventId == null || eventId.isBlank()) {
            throw new IllegalArgumentException("eventId is required");
        }
        if (tenantId <= 0) {
            throw new IllegalArgumentException("tenantId must be positive");
        }
        if (newRouteType == null || newRouteType.isBlank()) {
            throw new IllegalArgumentException("newRouteType is required");
        }
        if (newDatasourceKey == null || newDatasourceKey.isBlank()) {
            throw new IllegalArgumentException("newDatasourceKey is required");
        }
        if (routeVersion < 0) {
            throw new IllegalArgumentException("routeVersion must be non-negative");
        }
        Objects.requireNonNull(occurredAt, "occurredAt");
    }
}
