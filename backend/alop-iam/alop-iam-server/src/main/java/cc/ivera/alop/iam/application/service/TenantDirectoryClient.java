package cc.ivera.alop.iam.application.service;

import cc.ivera.alop.tenant.api.dto.TenantDirectoryItem;
import java.util.List;
import java.util.Map;

public interface TenantDirectoryClient {

  Map<Long, TenantDirectoryItem> batchQuery(List<Long> tenantIds);
}
