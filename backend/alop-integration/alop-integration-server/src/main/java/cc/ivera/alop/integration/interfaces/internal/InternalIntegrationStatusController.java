package cc.ivera.alop.integration.interfaces.internal;

import cc.ivera.alop.framework.common.error.BusinessException;
import cc.ivera.alop.framework.common.error.CommonErrors;
import cc.ivera.alop.framework.common.tenant.TenantContext;
import cc.ivera.alop.integration.application.assembler.IntegrationDtoAssembler;
import cc.ivera.alop.integration.domain.repository.ExternalProviderRepository;
import cc.ivera.alop.integration.infrastructure.integration.ProviderHealthProbeAdapter;
import java.util.List;
import java.util.Objects;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Internal tenant-scoped status endpoint exposing provider health snapshots. */
@RestController
@RequestMapping("/internal/v1/integration")
public class InternalIntegrationStatusController {

    public static final String TENANT_CONTEXT_ATTR = "alop.tenantContext";

    private final ExternalProviderRepository providerRepository;
    private final ProviderHealthProbeAdapter healthProbeAdapter;

    public InternalIntegrationStatusController(
            ExternalProviderRepository providerRepository,
            ProviderHealthProbeAdapter healthProbeAdapter) {
        this.providerRepository = Objects.requireNonNull(providerRepository, "providerRepository");
        this.healthProbeAdapter = Objects.requireNonNull(healthProbeAdapter, "healthProbeAdapter");
    }

    @GetMapping("/providers/health")
    public ResponseEntity<List<?>> listProviderHealth(
            @RequestAttribute(value = TENANT_CONTEXT_ATTR, required = false) TenantContext actor,
            @RequestHeader(value = "X-Tenant-Id", required = false) Long headerTenantId) {
        long tenantId = resolveTenantId(actor, headerTenantId);
        var result = providerRepository.findAllByTenant(tenantId).stream()
                .map(healthProbeAdapter::probe)
                .map(IntegrationDtoAssembler::toDto)
                .toList();
        return ResponseEntity.ok(result);
    }

    @GetMapping("/providers/{providerCode}/health")
    public ResponseEntity<?> getProviderHealth(
            @RequestAttribute(value = TENANT_CONTEXT_ATTR, required = false) TenantContext actor,
            @RequestHeader(value = "X-Tenant-Id", required = false) Long headerTenantId,
            @PathVariable("providerCode") String providerCode) {
        long tenantId = resolveTenantId(actor, headerTenantId);
        return providerRepository.findByCode(tenantId, providerCode)
                .map(healthProbeAdapter::probe)
                .map(IntegrationDtoAssembler::toDto)
                .<ResponseEntity<?>>map(ResponseEntity::ok)
                .orElseGet(() -> ResponseEntity.notFound().build());
    }

    private static long resolveTenantId(TenantContext actor, Long headerTenantId) {
        if (actor != null && actor.tenantId() > 0) {
            return actor.tenantId();
        }
        if (headerTenantId != null && headerTenantId > 0) {
            return headerTenantId;
        }
        throw new BusinessException(CommonErrors.TENANT_CONTEXT_REQUIRED);
    }
}
