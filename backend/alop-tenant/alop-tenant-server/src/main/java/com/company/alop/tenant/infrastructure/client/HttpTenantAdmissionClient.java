package com.company.alop.tenant.infrastructure.client;

import com.company.alop.framework.common.error.BusinessException;
import com.company.alop.tenant.api.client.TenantAdmissionClient;
import com.company.alop.tenant.api.dto.TenantAdmissionResponse;
import com.company.alop.tenant.application.error.TenantLifecycleErrors;
import java.util.Objects;
import org.springframework.http.MediaType;
import org.springframework.web.client.RestClient;

/** Fail-closed HTTP client implementing {@link TenantAdmissionClient}. */
public final class HttpTenantAdmissionClient implements TenantAdmissionClient {
    private static final String ADMISSION_PATH = "/internal/tenants/{tenantId}/admission";

    private final RestClient restClient;

    public HttpTenantAdmissionClient(RestClient restClient) {
        this.restClient = Objects.requireNonNull(restClient, "restClient");
    }

    @Override
    public TenantAdmissionResponse checkAdmission(long tenantId) {
        if (tenantId <= 0) {
            throw new IllegalArgumentException("tenantId must be positive");
        }
        try {
            TenantAdmissionResponse response = restClient.get()
                    .uri(ADMISSION_PATH, tenantId)
                    .accept(MediaType.APPLICATION_JSON)
                    .retrieve()
                    .body(TenantAdmissionResponse.class);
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
