package com.company.alop.infra.infrastructure.persistence.repository;

import com.company.alop.framework.common.error.BusinessException;
import com.company.alop.framework.common.error.CommonErrors;
import com.company.alop.infra.domain.jobmeta.JobMeta;
import com.company.alop.infra.domain.repository.JobMetaRepository;
import com.company.alop.infra.infrastructure.persistence.converter.InfraEntityConverter;
import com.company.alop.infra.infrastructure.persistence.entity.JobMetaEntity;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Thread-safe, tenant-scoped {@link JobMetaRepository} with optimistic version CAS checks.
 */
public class InMemoryJobMetaRepository implements JobMetaRepository {

    private final ConcurrentHashMap<String, JobMetaEntity> store = new ConcurrentHashMap<>();

    @Override
    public JobMeta save(JobMeta jobMeta, Integer expectedVersion) {
        Objects.requireNonNull(jobMeta, "jobMeta must not be null");
        String key = key(jobMeta.tenantId(), jobMeta.jobName());
        JobMetaEntity next = InfraEntityConverter.toEntity(jobMeta);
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
    public Optional<JobMeta> findByName(long tenantId, String jobName) {
        if (tenantId <= 0 || jobName == null || jobName.isBlank()) {
            return Optional.empty();
        }
        JobMetaEntity entity = store.get(key(tenantId, jobName.trim()));
        return entity == null ? Optional.empty() : Optional.of(InfraEntityConverter.toDomain(entity));
    }

    @Override
    public List<JobMeta> listByTenant(long tenantId) {
        if (tenantId <= 0) {
            return List.of();
        }
        return store.values().stream()
                .filter(e -> e.tenantId() == tenantId)
                .sorted(Comparator.comparing(JobMetaEntity::jobName))
                .map(InfraEntityConverter::toDomain)
                .toList();
    }

    private static String key(long tenantId, String jobName) {
        return tenantId + ":" + jobName;
    }
}
