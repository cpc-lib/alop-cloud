package com.company.alop.integration.interfaces.internal;

import com.company.alop.framework.common.tenant.TenantContext;
import com.company.alop.integration.application.assembler.IntegrationDtoAssembler;
import com.company.alop.integration.domain.repository.ExternalProviderRepository;
import com.company.alop.integration.infrastructure.integration.ProviderHealthProbeAdapter;
import java.util.List;
import java.util.Objects;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestAttribute;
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
            @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor) {
        var result = providerRepository.findAllByTenant(actor.tenantId()).stream()
                .map(healthProbeAdapter::probe)
                .map(IntegrationDtoAssembler::toDto)
                .toList();
        return ResponseEntity.ok(result);
    }

    @GetMapping("/providers/{providerCode}/health")
    public ResponseEntity<?> getProviderHealth(
            @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
            @PathVariable("providerCode") String providerCode) {
        return providerRepository.findByCode(actor.tenantId(), providerCode)
                .map(healthProbeAdapter::probe)
                .map(IntegrationDtoAssembler::toDto)
                .<ResponseEntity<?>>map(ResponseEntity::ok)
                .orElseGet(() -> ResponseEntity.notFound().build());
    }
}
