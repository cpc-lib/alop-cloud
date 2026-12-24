package com.company.alop.infra.infrastructure.persistence.repository;

import com.company.alop.infra.api.enums.AuditCategory;
import com.company.alop.infra.domain.audit.AuditEntry;
import com.company.alop.infra.domain.repository.AuditLogRepository;
import com.company.alop.infra.infrastructure.persistence.converter.InfraEntityConverter;
import com.company.alop.infra.infrastructure.persistence.entity.AuditLogEntity;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Append-only, tenant-scoped {@link AuditLogRepository}.
 * Entries are stored as immutable entity snapshots and can never be overwritten or removed.
 */
public class InMemoryAuditLogRepository implements AuditLogRepository {

    private final ConcurrentHashMap<String, AuditLogEntity> store = new ConcurrentHashMap<>();

    @Override
    public AuditEntry append(AuditEntry entry) {
        Objects.requireNonNull(entry, "entry must not be null");
        String key = key(entry.tenantId(), entry.id());
        AuditLogEntity entity = InfraEntityConverter.toEntity(entry);
        AuditLogEntity previous = store.putIfAbsent(key, entity);
        if (previous != null) {
            previous.category(); // existing immutable entry preserved
            return InfraEntityConverter.toDomain(previous);
        }
        return InfraEntityConverter.toDomain(entity);
    }

    @Override
    public Optional<AuditEntry> findById(long tenantId, long auditId) {
        if (tenantId <= 0) {
            return Optional.empty();
        }
        AuditLogEntity entity = store.get(key(tenantId, auditId));
        return entity == null ? Optional.empty() : Optional.of(InfraEntityConverter.toDomain(entity));
    }

    @Override
    public List<AuditEntry> listByTenant(long tenantId, AuditCategory categoryFilter) {
        if (tenantId <= 0) {
            return List.of();
        }
        return store.values().stream()
                .filter(e -> e.tenantId() == tenantId)
                .filter(e -> categoryFilter == null || e.category().equals(categoryFilter.name()))
                .sorted(Comparator.comparing(AuditLogEntity::occurredAt).thenComparingLong(AuditLogEntity::id))
                .map(InfraEntityConverter::toDomain)
                .toList();
    }

    private static String key(long tenantId, long auditId) {
        return tenantId + ":" + auditId;
    }
}
