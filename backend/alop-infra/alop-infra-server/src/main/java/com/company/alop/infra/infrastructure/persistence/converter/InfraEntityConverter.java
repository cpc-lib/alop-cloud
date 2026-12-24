package com.company.alop.infra.infrastructure.persistence.converter;

import com.company.alop.infra.api.enums.AuditCategory;
import com.company.alop.infra.api.enums.ConfigValueType;
import com.company.alop.infra.api.enums.IntegrationTaskStatus;
import com.company.alop.infra.api.enums.JobStatus;
import com.company.alop.infra.api.enums.SecretRefStatus;
import com.company.alop.infra.domain.audit.AuditEntry;
import com.company.alop.infra.domain.config.ConfigRecord;
import com.company.alop.infra.domain.integrationtask.IntegrationTask;
import com.company.alop.infra.domain.jobmeta.JobMeta;
import com.company.alop.infra.domain.secretref.SecretRef;
import com.company.alop.infra.infrastructure.persistence.entity.AuditLogEntity;
import com.company.alop.infra.infrastructure.persistence.entity.ConfigRecordEntity;
import com.company.alop.infra.infrastructure.persistence.entity.IntegrationTaskEntity;
import com.company.alop.infra.infrastructure.persistence.entity.JobMetaEntity;
import com.company.alop.infra.infrastructure.persistence.entity.SecretRefEntity;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;

/**
 * Bidirectional converters between persistence entities and domain aggregates/records.
 * All timestamps are normalized to UTC.
 */
public final class InfraEntityConverter {

    private InfraEntityConverter() {
    }

    public static IntegrationTaskEntity toEntity(IntegrationTask task) {
        return new IntegrationTaskEntity(
                task.id(),
                task.tenantId(),
                task.taskType(),
                task.businessRef(),
                task.status().name(),
                task.retryCount(),
                task.maxRetries(),
                toUtc(task.nextRetryAt()),
                task.lastErrorCode(),
                task.lastErrorMessage(),
                task.ownerId(),
                task.resolutionNote(),
                task.version(),
                toUtc(task.createdAt()),
                toUtc(task.updatedAt()));
    }

    public static IntegrationTask toDomain(IntegrationTaskEntity entity) {
        return new IntegrationTask(
                entity.id(),
                entity.tenantId(),
                entity.taskType(),
                entity.businessRef(),
                IntegrationTaskStatus.valueOf(entity.status()),
                entity.retryCount(),
                entity.maxRetries(),
                toInstant(entity.nextRetryAt()),
                entity.lastErrorCode(),
                entity.lastErrorMessage(),
                entity.ownerId(),
                entity.resolutionNote(),
                entity.version(),
                toInstant(entity.createdAt()),
                toInstant(entity.updatedAt()));
    }

    public static AuditLogEntity toEntity(AuditEntry entry) {
        return new AuditLogEntity(
                entry.id(),
                entry.tenantId(),
                entry.actorId(),
                entry.category().name(),
                entry.action(),
                entry.resourceType(),
                entry.resourceId(),
                entry.beforeDigest(),
                entry.afterDigest(),
                entry.traceId(),
                entry.immutable(),
                toUtc(entry.occurredAt()));
    }

    public static AuditEntry toDomain(AuditLogEntity entity) {
        return AuditEntry.create(
                entity.id(),
                entity.tenantId(),
                entity.actorId(),
                AuditCategory.valueOf(entity.category()),
                entity.action(),
                entity.resourceType(),
                entity.resourceId(),
                entity.beforeDigest(),
                entity.afterDigest(),
                entity.traceId(),
                entity.immutable(),
                toInstant(entity.occurredAt()));
    }

    public static ConfigRecordEntity toEntity(ConfigRecord record) {
        return new ConfigRecordEntity(
                record.id(),
                record.tenantId(),
                record.configKey(),
                record.configValue(),
                record.valueType().name(),
                record.status(),
                record.version(),
                toUtc(record.updatedAt()));
    }

    public static ConfigRecord toDomain(ConfigRecordEntity entity) {
        return new ConfigRecord(
                entity.id(),
                entity.tenantId(),
                entity.configKey(),
                entity.configValue(),
                ConfigValueType.valueOf(entity.valueType()),
                entity.status(),
                entity.version(),
                toInstant(entity.updatedAt()));
    }

    public static SecretRefEntity toEntity(SecretRef ref) {
        return new SecretRefEntity(
                ref.id(),
                ref.tenantId(),
                ref.secretKey(),
                ref.provider(),
                ref.vaultPath(),
                ref.keyVersion(),
                ref.maskedPreview(),
                ref.status().name(),
                ref.version(),
                toUtc(ref.updatedAt()));
    }

    public static SecretRef toDomain(SecretRefEntity entity) {
        return new SecretRef(
                entity.id(),
                entity.tenantId(),
                entity.secretKey(),
                entity.provider(),
                entity.vaultPath(),
                entity.keyVersion(),
                entity.maskedPreview(),
                SecretRefStatus.valueOf(entity.status()),
                entity.version(),
                toInstant(entity.updatedAt()));
    }

    public static JobMetaEntity toEntity(JobMeta job) {
        return new JobMetaEntity(
                job.id(),
                job.tenantId(),
                job.jobName(),
                job.cronExpression(),
                job.ownerService(),
                job.status().name(),
                toUtc(job.lastRunAt()),
                job.lastRunStatus(),
                toUtc(job.nextRunAt()),
                job.version(),
                toUtc(job.updatedAt()));
    }

    public static JobMeta toDomain(JobMetaEntity entity) {
        return new JobMeta(
                entity.id(),
                entity.tenantId(),
                entity.jobName(),
                entity.cronExpression(),
                entity.ownerService(),
                JobStatus.valueOf(entity.status()),
                toInstant(entity.lastRunAt()),
                entity.lastRunStatus(),
                toInstant(entity.nextRunAt()),
                entity.version(),
                toInstant(entity.updatedAt()));
    }

    private static LocalDateTime toUtc(Instant instant) {
        return instant == null ? null : LocalDateTime.ofInstant(instant, ZoneOffset.UTC);
    }

    private static Instant toInstant(LocalDateTime dateTime) {
        return dateTime == null ? null : dateTime.toInstant(ZoneOffset.UTC);
    }
}
