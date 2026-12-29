package cc.ivera.alop.tenant.infrastructure.client;

import cc.ivera.alop.framework.common.error.BusinessException;
import cc.ivera.alop.framework.security.InternalTokenVerifier;
import cc.ivera.alop.tenant.api.client.TenantAdmissionClient;
import cc.ivera.alop.tenant.api.dto.TenantAdmissionResponse;
import cc.ivera.alop.tenant.application.error.TenantLifecycleErrors;
import java.util.Objects;
import org.springframework.http.MediaType;
import org.springframework.web.client.RestClient;

/** Fail-closed HTTP client implementing {@link TenantAdmissionClient}. */
public final class HttpTenantAdmissionClient implements TenantAdmissionClient {
    private static final String ADMISSION_PATH = "/internal/tenants/{tenantId}/admission";

    private final RestClient restClient;
    private final String internalToken;

    public HttpTenantAdmissionClient(RestClient restClient) {
        this(restClient, null);
    }

    public HttpTenantAdmissionClient(RestClient restClient, String internalToken) {
        this.restClient = Objects.requireNonNull(restClient, "restClient");
        this.internalToken = internalToken == null ? "" : internalToken.trim();
    }

    @Override
    public TenantAdmissionResponse checkAdmission(long tenantId) {
        if (tenantId <= 0) {
            throw new IllegalArgumentException("tenantId must be positive");
        }
        try {
            RestClient.RequestHeadersSpec<?> spec = restClient.get()
                    .uri(ADMISSION_PATH, tenantId)
                    .header("X-Tenant-Id", Long.toString(tenantId))
                    .accept(MediaType.APPLICATION_JSON);
            if (!internalToken.isEmpty()) {
                spec = spec.header(InternalTokenVerifier.HEADER_NAME, internalToken);
            }
            TenantAdmissionResponse response = spec.retrieve().body(TenantAdmissionResponse.class);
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
