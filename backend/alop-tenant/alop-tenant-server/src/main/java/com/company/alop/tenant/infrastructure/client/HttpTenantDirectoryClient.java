package com.company.alop.tenant.infrastructure.client;

import com.company.alop.framework.common.error.BusinessException;
import com.company.alop.tenant.api.client.TenantDirectoryClient;
import com.company.alop.tenant.api.dto.TenantDirectoryBatchQueryRequest;
import com.company.alop.tenant.api.dto.TenantDirectoryBatchQueryResponse;
import com.company.alop.tenant.application.error.TenantLifecycleErrors;
import java.util.Objects;
import org.springframework.http.MediaType;
import org.springframework.web.client.RestClient;

/** HTTP client implementing {@link TenantDirectoryClient}. */
public final class HttpTenantDirectoryClient implements TenantDirectoryClient {
    private static final String BATCH_QUERY_PATH = "/internal/tenants/batch-query";

    private final RestClient restClient;

    public HttpTenantDirectoryClient(RestClient restClient) {
        this.restClient = Objects.requireNonNull(restClient, "restClient");
    }

    @Override
    public TenantDirectoryBatchQueryResponse queryBatch(TenantDirectoryBatchQueryRequest request) {
        Objects.requireNonNull(request, "request");
        try {
            TenantDirectoryBatchQueryResponse response = restClient.post()
                    .uri(BATCH_QUERY_PATH)
                    .contentType(MediaType.APPLICATION_JSON)
                    .accept(MediaType.APPLICATION_JSON)
                    .body(request)
                    .retrieve()
                    .body(TenantDirectoryBatchQueryResponse.class);
            if (response == null) {
                throw new BusinessException(TenantLifecycleErrors.TENANT_UNAVAILABLE);
            }
            return response;
        } catch (BusinessException ex) {
            throw ex;
        } catch (RuntimeException ex) {
            throw new BusinessException(TenantLifecycleErrors.TENANT_UNAVAILABLE);
        }
    }
}
