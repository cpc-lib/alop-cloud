package cc.ivera.alop.tenant.api.client;

import cc.ivera.alop.tenant.api.dto.TenantAdmissionResponse;

/** Internal client contract for live Tenant ACTIVE admission verification. */
public interface TenantAdmissionClient {
    TenantAdmissionResponse checkAdmission(long tenantId);
}
