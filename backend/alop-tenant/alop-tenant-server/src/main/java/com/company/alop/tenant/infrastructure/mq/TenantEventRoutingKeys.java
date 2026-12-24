package com.company.alop.tenant.infrastructure.mq;

import com.company.alop.tenant.api.event.TenantEventType;
import java.util.Objects;

/** Frozen RabbitMQ exchange and routing key conventions for {@code alop-tenant} events. */
public final class TenantEventRoutingKeys {
    public static final String EXCHANGE = "alop.tenant.events";

    public static final String TENANT_CREATED = "tenant.created";
    public static final String TENANT_SUSPENDED = "tenant.suspended";
    public static final String TENANT_RESUMED = "tenant.resumed";
    public static final String TENANT_EXPIRED = "tenant.expired";
    public static final String TENANT_TERMINATION_REQUESTED = "tenant.termination.requested";
    public static final String TENANT_TERMINATED = "tenant.terminated";
    public static final String TENANT_ROUTE_CHANGED = "tenant.route.changed";
    public static final String TENANT_PACKAGE_CHANGED = "tenant.package.changed";

    private TenantEventRoutingKeys() {
    }

    public static String forEventType(TenantEventType eventType) {
        Objects.requireNonNull(eventType, "eventType");
        return switch (eventType) {
            case TENANT_CREATED -> TENANT_CREATED;
            case TENANT_SUSPENDED -> TENANT_SUSPENDED;
            case TENANT_RESUMED -> TENANT_RESUMED;
            case TENANT_EXPIRED -> TENANT_EXPIRED;
            case TENANT_TERMINATION_REQUESTED -> TENANT_TERMINATION_REQUESTED;
            case TENANT_TERMINATED -> TENANT_TERMINATED;
            case TENANT_ROUTE_CHANGED -> TENANT_ROUTE_CHANGED;
            case TENANT_PACKAGE_CHANGED -> TENANT_PACKAGE_CHANGED;
        };
    }
}
