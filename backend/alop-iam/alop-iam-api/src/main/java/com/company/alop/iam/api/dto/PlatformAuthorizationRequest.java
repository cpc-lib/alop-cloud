package com.company.alop.iam.api.dto;

/** Internal request payload for POST /internal/iam/v1/platform/authorize. */
public record PlatformAuthorizationRequest(String permissionCode) {
}
