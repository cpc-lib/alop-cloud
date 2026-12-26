package cc.ivera.alop.tenant.interfaces.rest;

import cc.ivera.alop.tenant.application.service.CreateTenantResult;
import cc.ivera.alop.tenant.domain.tenant.TenantStatus;
import java.util.Objects;

/** Accepted asynchronous provisioning response for Tenant v2 creation. */
public record CreateTenantAcceptedResponse(
        long tenantId,
        String tenantCreateRequestId,
        String status,
        long version) {
    public static CreateTenantAcceptedResponse from(CreateTenantResult result) {
        Objects.requireNonNull(result, "result");
        if (result.status() != TenantStatus.CREATING) {
            throw new IllegalStateException("Tenant create response must represent CREATING");
        }
        return new CreateTenantAcceptedResponse(
                result.tenantId(),
                result.tenantCreateRequestId(),
                result.status().name(),
                result.version());
    }
}
