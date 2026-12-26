package cc.ivera.alop.gateway.security;

import cc.ivera.alop.framework.common.tenant.TenantContext;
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
