package cc.ivera.alop.tenant.api.dto;

import java.util.List;

public record TenantDirectoryBatchQueryRequest(List<Long> tenantIds) {
}
