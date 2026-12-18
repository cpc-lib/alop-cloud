package com.company.alop.tenant.interfaces.rest;

import com.company.alop.framework.common.error.ErrorDefinition;
import java.util.Objects;

/** Safe external error payload for Tenant v2 endpoints. */
public record TenantCreateError(String code, String message, boolean retryable) {
    public static TenantCreateError from(ErrorDefinition error) {
        Objects.requireNonNull(error, "error");
        return new TenantCreateError(error.code(), error.message(), error.retryable());
    }
}
