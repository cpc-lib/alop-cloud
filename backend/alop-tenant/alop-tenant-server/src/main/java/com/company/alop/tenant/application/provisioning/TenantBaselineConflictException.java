package com.company.alop.tenant.application.provisioning;

/** Raised when pre-existing baseline rows conflict with the configured provisioning policy. */
public final class TenantBaselineConflictException extends RuntimeException {
    public TenantBaselineConflictException(String message) {
        super(message);
    }
}
