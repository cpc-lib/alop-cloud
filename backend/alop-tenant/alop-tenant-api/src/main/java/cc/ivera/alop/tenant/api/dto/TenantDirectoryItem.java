package cc.ivera.alop.tenant.api.dto;

public record TenantDirectoryItem(
    long tenantId,
    String tenantCode,
    String tenantName,
    String status
) {
}
