package com.company.alop.tenant.interfaces.rest;

import com.company.alop.framework.common.error.ErrorDefinition;
import com.company.alop.tenant.application.service.TenantLifecycleResult;
import com.fasterxml.jackson.annotation.JsonInclude;

/** Frozen V1 ApiResponse envelope for Tenant lifecycle operations. */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record TenantLifecycleApiResponse(String code, String message, String traceId, Data data) {
    public record Data(long tenantId, String status, long version) {
    }

    public static TenantLifecycleApiResponse ok(String traceId, TenantLifecycleResult result) {
        return new TenantLifecycleApiResponse(
                "OK",
                "success",
                traceId,
                new Data(result.tenantId(), result.status().name(), result.version()));
    }

    public static TenantLifecycleApiResponse error(String traceId, ErrorDefinition error) {
        return new TenantLifecycleApiResponse(error.code(), error.message(), traceId, null);
    }
}
