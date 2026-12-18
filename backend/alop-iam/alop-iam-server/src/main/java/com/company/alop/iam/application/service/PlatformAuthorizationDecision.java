package com.company.alop.iam.application.service;

/** Verified platform operator identity and granted permission code. */
public record PlatformAuthorizationDecision(long userId, String permissionCode) {
    public PlatformAuthorizationDecision {
        if (userId <= 0 || permissionCode == null || permissionCode.isBlank()) {
            throw new IllegalArgumentException("Platform authorization decision is invalid");
        }
    }
}
