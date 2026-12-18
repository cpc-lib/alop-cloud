package com.company.alop.gateway.security;

/** Signals that IAM or Gateway rejected access token authentication (HTTP 401). */
public final class GatewayMembershipAuthenticationException extends RuntimeException {
    public GatewayMembershipAuthenticationException() {
        super("Membership token authentication failed");
    }
}
