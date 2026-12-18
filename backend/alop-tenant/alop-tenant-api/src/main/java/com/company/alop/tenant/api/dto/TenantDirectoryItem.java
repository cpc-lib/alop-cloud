package com.company.alop.tenant.api.dto;

public record TenantDirectoryItem(
    long tenantId,
    String tenantCode,
    String tenantName,
    String status
) {
}
