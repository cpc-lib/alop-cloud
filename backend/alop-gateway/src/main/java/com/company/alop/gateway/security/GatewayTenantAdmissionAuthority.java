package com.company.alop.gateway.security;

import reactor.core.publisher.Mono;

/**
 * Gateway SPI for verifying that a selected Tenant is currently ACTIVE in alop-tenant
 * and permitted to accept business traffic.
 */
@FunctionalInterface
public interface GatewayTenantAdmissionAuthority {
    Mono<Void> verifyActive(long selectedTenantId);
}
