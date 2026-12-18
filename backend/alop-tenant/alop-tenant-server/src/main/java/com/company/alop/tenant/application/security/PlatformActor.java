package com.company.alop.tenant.application.security;

/** Trusted platform operator identity resolved by IAM authorization. */
public record PlatformActor(long userId) {
    public PlatformActor {
        if (userId <= 0) {
            throw new IllegalArgumentException("Platform actor userId must be positive");
        }
    }
}
