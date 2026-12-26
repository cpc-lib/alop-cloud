package cc.ivera.alop.tenant.application.assembler;

import cc.ivera.alop.tenant.api.dto.TenantAdmissionResponse;
import cc.ivera.alop.tenant.api.dto.TenantDirectoryItem;
import cc.ivera.alop.tenant.api.event.TenantEventType;
import cc.ivera.alop.tenant.api.event.TenantLifecycleEventPayload;
import cc.ivera.alop.tenant.domain.tenant.Tenant;
import java.time.Instant;
import java.util.Objects;

/** Assembles API DTOs and lifecycle event payloads from {@link Tenant} aggregates. */
public final class TenantDirectoryAssembler {
    private TenantDirectoryAssembler() {
    }

    public static TenantDirectoryItem toDirectoryItem(Tenant tenant) {
        Objects.requireNonNull(tenant, "tenant");
        return new TenantDirectoryItem(
                tenant.id(),
                tenant.tenantCode(),
                tenant.tenantName(),
                tenant.status().name());
    }

    public static TenantAdmissionResponse toAdmissionResponse(Tenant tenant) {
        Objects.requireNonNull(tenant, "tenant");
        return new TenantAdmissionResponse(
                tenant.id(),
                tenant.status().name(),
                tenant.acceptsBusinessTraffic());
    }

    public static TenantLifecycleEventPayload toLifecycleEvent(String eventId, TenantEventType eventType,
            Tenant tenant, String previousStatus, String reason, long operatorId, Instant occurredAt) {
        Objects.requireNonNull(tenant, "tenant");
        return new TenantLifecycleEventPayload(
                eventId,
                eventType,
                tenant.id(),
                tenant.tenantCode(),
                previousStatus,
                tenant.status().name(),
                tenant.version(),
                reason,
                operatorId,
                occurredAt);
    }
}
