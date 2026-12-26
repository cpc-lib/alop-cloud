package cc.ivera.alop.tenant.application.query;

import cc.ivera.alop.framework.common.error.BusinessException;
import cc.ivera.alop.tenant.api.dto.TenantDirectoryItem;
import cc.ivera.alop.tenant.application.assembler.TenantDirectoryAssembler;
import cc.ivera.alop.tenant.application.error.TenantLifecycleErrors;
import cc.ivera.alop.tenant.application.port.TenantDirectoryRepository;
import cc.ivera.alop.tenant.domain.policy.TenantIsolationPolicy;
import cc.ivera.alop.tenant.domain.tenant.Tenant;
import java.sql.SQLException;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.function.LongFunction;

/** Query handler enforcing strict Tenant A/B isolation on single-tenant lookups. */
public final class TenantQueryService {
    private final LongFunction<Optional<Tenant>> tenantLoader;
    private final TenantDirectoryRepository directoryRepository;

    public TenantQueryService(LongFunction<Optional<Tenant>> tenantLoader,
            TenantDirectoryRepository directoryRepository) {
        this.tenantLoader = Objects.requireNonNull(tenantLoader, "tenantLoader");
        this.directoryRepository = Objects.requireNonNull(directoryRepository, "directoryRepository");
    }

    public Optional<TenantDirectoryItem> getTenant(GetTenantQuery query) {
        Objects.requireNonNull(query, "query");
        TenantIsolationPolicy.assertSameTenant(query.actorTenantId(), query.targetTenantId());
        return tenantLoader.apply(query.targetTenantId())
                .map(TenantDirectoryAssembler::toDirectoryItem);
    }

    public List<TenantDirectoryItem> listTenants(ListTenantsQuery query) {
        Objects.requireNonNull(query, "query");
        if (query.tenantIds().isEmpty()) {
            return List.of();
        }
        try {
            return directoryRepository.findByIds(query.tenantIds());
        } catch (SQLException ex) {
            throw new BusinessException(TenantLifecycleErrors.TENANT_UNAVAILABLE);
        }
    }

    public Optional<Tenant> loadIsolatedTenant(long actorTenantId, long targetTenantId) {
        TenantIsolationPolicy.assertSameTenant(actorTenantId, targetTenantId);
        return tenantLoader.apply(targetTenantId);
    }
}
