package com.company.alop.gateway.security;

/** Signals that live IAM membership verification could not be completed safely (HTTP 503). */
public final class GatewayIamUnavailableException extends RuntimeException {
    public GatewayIamUnavailableException() {
        super("IAM membership verification unavailable");
    }

    public GatewayIamUnavailableException(Throwable cause) {
        super("IAM membership verification unavailable", cause);
    }
}
