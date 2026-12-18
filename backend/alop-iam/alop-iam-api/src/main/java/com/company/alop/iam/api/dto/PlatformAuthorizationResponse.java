package com.company.alop.iam.api.dto;

/** Internal response payload for POST /internal/iam/v1/platform/authorize. */
public record PlatformAuthorizationResponse(long userId, String permissionCode) {
    public PlatformAuthorizationResponse {
        if (userId <= 0 || permissionCode == null || permissionCode.isBlank()) {
            throw new IllegalArgumentException("Platform authorization response is invalid");
        }
    }
}
