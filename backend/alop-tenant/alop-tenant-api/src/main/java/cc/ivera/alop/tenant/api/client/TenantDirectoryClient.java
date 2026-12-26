package cc.ivera.alop.tenant.api.client;

import cc.ivera.alop.tenant.api.dto.TenantDirectoryBatchQueryRequest;
import cc.ivera.alop.tenant.api.dto.TenantDirectoryBatchQueryResponse;

/** Internal client contract for batch tenant directory resolution. */
public interface TenantDirectoryClient {
    TenantDirectoryBatchQueryResponse queryBatch(TenantDirectoryBatchQueryRequest request);
}
