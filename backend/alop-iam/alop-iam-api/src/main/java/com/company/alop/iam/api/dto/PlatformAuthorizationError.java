package com.company.alop.iam.api.dto;

/** Safe internal error payload for IAM platform authorization failures. */
public record PlatformAuthorizationError(String code) {
    public PlatformAuthorizationError {
        if (code == null || code.isBlank()) {
            throw new IllegalArgumentException("Error code is required");
        }
    }
}
