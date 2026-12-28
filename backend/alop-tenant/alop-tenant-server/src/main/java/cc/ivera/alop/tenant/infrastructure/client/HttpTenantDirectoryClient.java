package cc.ivera.alop.tenant.infrastructure.client;

import cc.ivera.alop.framework.common.error.BusinessException;
import cc.ivera.alop.framework.security.InternalTokenVerifier;
import cc.ivera.alop.tenant.api.client.TenantDirectoryClient;
import cc.ivera.alop.tenant.api.dto.TenantDirectoryBatchQueryRequest;
import cc.ivera.alop.tenant.api.dto.TenantDirectoryBatchQueryResponse;
import cc.ivera.alop.tenant.application.error.TenantLifecycleErrors;
import java.util.Objects;
import org.springframework.http.MediaType;
import org.springframework.web.client.RestClient;

/** HTTP client implementing {@link TenantDirectoryClient}. */
public final class HttpTenantDirectoryClient implements TenantDirectoryClient {
    private static final String BATCH_QUERY_PATH = "/internal/tenants/batch-query";

    private final RestClient restClient;
    private final String internalToken;

    public HttpTenantDirectoryClient(RestClient restClient) {
        this(restClient, null);
    }

    public HttpTenantDirectoryClient(RestClient restClient, String internalToken) {
        this.restClient = Objects.requireNonNull(restClient, "restClient");
        this.internalToken = internalToken == null ? "" : internalToken.trim();
    }

    @Override
    public TenantDirectoryBatchQueryResponse queryBatch(TenantDirectoryBatchQueryRequest request) {
        Objects.requireNonNull(request, "request");
        try {
            RestClient.RequestBodySpec spec = restClient.post()
                    .uri(BATCH_QUERY_PATH)
                    .contentType(MediaType.APPLICATION_JSON)
                    .accept(MediaType.APPLICATION_JSON);
            if (!internalToken.isEmpty()) {
                spec = spec.header(InternalTokenVerifier.HEADER_NAME, internalToken);
            }
            TenantDirectoryBatchQueryResponse response = spec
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
