package com.company.alop.tenant.api.client;

import com.company.alop.tenant.api.dto.TenantDirectoryBatchQueryRequest;
import com.company.alop.tenant.api.dto.TenantDirectoryBatchQueryResponse;

/** Internal client contract for batch tenant directory resolution. */
public interface TenantDirectoryClient {
    TenantDirectoryBatchQueryResponse queryBatch(TenantDirectoryBatchQueryRequest request);
}
