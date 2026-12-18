package com.company.alop.gateway.security;

/** Signals that live Tenant ACTIVE admission verification could not be completed safely (HTTP 503). */
public final class GatewayTenantUnavailableException extends RuntimeException {
    public GatewayTenantUnavailableException() {
        super("Tenant admission verification unavailable");
    }

    public GatewayTenantUnavailableException(Throwable cause) {
        super("Tenant admission verification unavailable", cause);
    }
}
