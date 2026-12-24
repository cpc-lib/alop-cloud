package com.company.alop.tenant.infrastructure.integration;

import com.company.alop.tenant.api.event.TenantLifecycleEventPayload;
import com.company.alop.tenant.application.assembler.TenantRouteAssembler;
import com.company.alop.tenant.domain.event.TenantCreatedEvent;
import com.company.alop.tenant.domain.event.TenantDomainEvent;
import com.company.alop.tenant.domain.event.TenantResumedEvent;
import com.company.alop.tenant.domain.event.TenantRouteChangedEvent;
import com.company.alop.tenant.domain.event.TenantSuspendedEvent;
import com.company.alop.tenant.domain.event.TenantTerminatedEvent;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.Objects;

/** Bridges pure {@link TenantDomainEvent} records to serializable API event payloads. */
public final class TenantEventPublisherBridge {
    private final ObjectMapper objectMapper;

    public TenantEventPublisherBridge(ObjectMapper objectMapper) {
        this.objectMapper = Objects.requireNonNull(objectMapper, "objectMapper");
    }

    public Object toWirePayload(TenantDomainEvent event) {
        Objects.requireNonNull(event, "event");
        return switch (event) {
            case TenantCreatedEvent created -> new TenantLifecycleEventPayload(
                    created.eventId(), created.eventType(), created.tenantId(),
                    created.tenantCode(), null, "CREATING", 0L,
                    "TENANT_CREATED", 0L, created.occurredAt());
            case TenantSuspendedEvent suspended -> new TenantLifecycleEventPayload(
                    suspended.eventId(), suspended.eventType(), suspended.tenantId(),
                    suspended.tenantCode(), "ACTIVE", "SUSPENDED", suspended.version(),
                    suspended.reason(), suspended.operatorId(), suspended.occurredAt());
            case TenantResumedEvent resumed -> new TenantLifecycleEventPayload(
                    resumed.eventId(), resumed.eventType(), resumed.tenantId(),
                    resumed.tenantCode(), "SUSPENDED", "ACTIVE", resumed.version(),
                    resumed.reason(), resumed.operatorId(), resumed.occurredAt());
            case TenantTerminatedEvent terminated -> new TenantLifecycleEventPayload(
                    terminated.eventId(), terminated.eventType(), terminated.tenantId(),
                    terminated.tenantCode(), "TERMINATING", "TERMINATED", terminated.version(),
                    terminated.reason(), terminated.operatorId(), terminated.occurredAt());
            case TenantRouteChangedEvent routeChanged -> TenantRouteAssembler.toEventPayload(routeChanged);
        };
    }

    public String serialize(TenantDomainEvent event) {
        try {
            return objectMapper.writeValueAsString(toWirePayload(event));
        } catch (JsonProcessingException ex) {
            throw new IllegalStateException("Failed to serialize tenant domain event " + event.eventType(), ex);
        }
    }
}
