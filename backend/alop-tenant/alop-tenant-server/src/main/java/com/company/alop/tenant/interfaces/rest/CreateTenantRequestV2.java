package com.company.alop.tenant.interfaces.rest;

/** Request payload for POST /api/platform/v2/tenants. */
public record CreateTenantRequestV2(
        String tenantCode,
        String tenantName,
        String tenantType,
        String packageCode,
        Long adminUserId,
        String tenantCreateRequestId,
        String timezone,
        String currency) {
}
