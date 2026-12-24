package com.company.alop.infra.infrastructure.persistence.repository;

import com.company.alop.framework.common.error.BusinessException;
import com.company.alop.framework.common.error.CommonErrors;
import com.company.alop.infra.api.enums.IntegrationTaskStatus;
import com.company.alop.infra.domain.integrationtask.IntegrationTask;
import com.company.alop.infra.domain.repository.IntegrationTaskRepository;
import com.company.alop.infra.infrastructure.persistence.converter.InfraEntityConverter;
import com.company.alop.infra.infrastructure.persistence.entity.IntegrationTaskEntity;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Thread-safe, tenant-scoped {@link IntegrationTaskRepository} with optimistic version CAS checks.
 */
public class InMemoryIntegrationTaskRepository implements IntegrationTaskRepository {

    private final ConcurrentHashMap<String, IntegrationTaskEntity> store = new ConcurrentHashMap<>();

    @Override
    public IntegrationTask save(IntegrationTask task, Integer expectedVersion) {
        Objects.requireNonNull(task, "task must not be null");
        String key = key(task.tenantId(), task.id());
        IntegrationTaskEntity next = InfraEntityConverter.toEntity(task);
        store.compute(key, (k, existing) -> {
            if (expectedVersion == null) {
                if (existing != null) {
                    throw new BusinessException(CommonErrors.IDEMPOTENCY_KEY_CONFLICT);
                }
                return next;
            }
            if (existing == null || existing.version() != expectedVersion) {
                throw new BusinessException(CommonErrors.OPTIMISTIC_LOCK_CONFLICT);
            }
            return next;
        });
        return InfraEntityConverter.toDomain(next);
    }

    @Override
    public Optional<IntegrationTask> findById(long tenantId, long taskId) {
        if (tenantId <= 0) {
            return Optional.empty();
        }
        IntegrationTaskEntity entity = store.get(key(tenantId, taskId));
        return entity == null ? Optional.empty() : Optional.of(InfraEntityConverter.toDomain(entity));
    }

    @Override
    public List<IntegrationTask> listByTenant(long tenantId, IntegrationTaskStatus statusFilter) {
        if (tenantId <= 0) {
            return List.of();
        }
        return store.values().stream()
                .filter(e -> e.tenantId() == tenantId)
                .filter(e -> statusFilter == null || e.status().equals(statusFilter.name()))
                .sorted(Comparator.comparingLong(IntegrationTaskEntity::id))
                .map(InfraEntityConverter::toDomain)
                .toList();
    }

    private static String key(long tenantId, long taskId) {
        return tenantId + ":" + taskId;
    }
}
