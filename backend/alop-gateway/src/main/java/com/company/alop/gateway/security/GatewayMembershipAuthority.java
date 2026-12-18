package com.company.alop.gateway.security;

import com.company.alop.framework.common.tenant.TenantContext;
import org.springframework.security.oauth2.jwt.Jwt;
import reactor.core.publisher.Mono;

/**
 * Gateway SPI for verifying that a decoded JWT still corresponds to an ACTIVE
 * user and tenant membership in IAM.
 */
@FunctionalInterface
public interface GatewayMembershipAuthority {
    Mono<TenantContext> verify(Jwt jwt, long selectedTenantId);
}
