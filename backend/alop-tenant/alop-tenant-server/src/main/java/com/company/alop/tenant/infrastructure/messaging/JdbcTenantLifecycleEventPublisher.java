package com.company.alop.tenant.infrastructure.messaging;

import com.company.alop.framework.common.messaging.InternalEventContext;
import com.company.alop.framework.outbox.JdbcOutboxStore;
import com.company.alop.framework.outbox.OutboxEvent;
import com.company.alop.tenant.application.port.TenantLifecycleEventPublisher;
import com.company.alop.tenant.domain.tenant.Tenant;
import com.company.alop.tenant.domain.tenant.TenantStatus;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.sql.Connection;
import java.sql.SQLException;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.function.LongSupplier;

/** JDBC Outbox adapter publishing versioned Tenant lifecycle transition events. */
public final class JdbcTenantLifecycleEventPublisher implements TenantLifecycleEventPublisher {
    private static final String EVENT_VERSION = "1.0";
    private static final String EXPECTED_SERVICE = "alop-tenant";
    private static final ObjectMapper JSON = new ObjectMapper();

    private final JdbcOutboxStore outboxStore;
    private final LongSupplier eventIdGenerator;
    private final InternalEventContext.Provider contextProvider;

    public JdbcTenantLifecycleEventPublisher(JdbcOutboxStore outboxStore,
            LongSupplier eventIdGenerator, InternalEventContext.Provider contextProvider) {
        this.outboxStore = Objects.requireNonNull(outboxStore, "outboxStore");
        this.eventIdGenerator = Objects.requireNonNull(eventIdGenerator, "eventIdGenerator");
        this.contextProvider = Objects.requireNonNull(contextProvider, "contextProvider");
    }

    @Override
    public void publish(Connection connection, Tenant tenant, TenantStatus previousStatus,
            long actorUserId, String reason, String traceId) throws SQLException {
        Objects.requireNonNull(tenant, "tenant");
        Objects.requireNonNull(previousStatus, "previousStatus");
        String eventType = resolveEventType(tenant.status());
        long eventId = eventIdGenerator.getAsLong();
        if (eventId <= 0) {
            throw new IllegalArgumentException("Event ID must be positive");
        }
        String eventIdText = Long.toString(eventId);
        String aggregateId = Long.toString(tenant.id());
        String payload = buildPayload(eventIdText, eventType, aggregateId, tenant, previousStatus,
                actorUserId, reason, traceId);
        outboxStore.enqueue(connection, contextProvider.context(), EXPECTED_SERVICE,
                new OutboxEvent(eventId, tenant.id(), eventIdText, "Tenant", aggregateId,
                        tenant.version(), eventType, EVENT_VERSION, payload));
    }

    private static String resolveEventType(TenantStatus targetStatus) {
        return switch (targetStatus) {
            case SUSPENDED -> "tenant.tenant.suspended.v1";
            case ACTIVE -> "tenant.tenant.resumed.v1";
            case TERMINATING -> "tenant.tenant.terminating.v1";
            case TERMINATED -> "tenant.tenant.terminated.v1";
            default -> throw new IllegalArgumentException("No lifecycle event registered for target status " + targetStatus);
        };
    }

    private static String buildPayload(String eventId, String eventType, String aggregateId,
            Tenant tenant, TenantStatus previousStatus, long actorUserId, String reason, String traceId) {
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("tenantId", aggregateId);
        data.put("tenantCode", tenant.tenantCode());
        data.put("previousStatus", previousStatus.name());
        data.put("currentStatus", tenant.status().name());
        data.put("actorUserId", actorUserId);
        data.put("reason", reason);

        Map<String, Object> root = new LinkedHashMap<>();
        root.put("eventId", eventId);
        root.put("eventType", eventType);
        root.put("eventVersion", EVENT_VERSION);
        root.put("aggregateType", "Tenant");
        root.put("aggregateId", aggregateId);
        root.put("aggregateVersion", tenant.version());
        root.put("tenantId", aggregateId);
        root.put("traceId", traceId);
        root.put("correlationId", traceId);
        root.put("occurredAt", Instant.now().toString());
        root.put("data", data);
        try {
            return JSON.writeValueAsString(root);
        } catch (JsonProcessingException failure) {
            throw new IllegalStateException("Tenant lifecycle event must be JSON serializable", failure);
        }
    }
}
