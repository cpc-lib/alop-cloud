package com.company.alop.infra.application.assembler;

import com.company.alop.infra.api.dto.AuditLogDto;
import com.company.alop.infra.api.dto.ConfigEntryDto;
import com.company.alop.infra.api.dto.HealthProbeDto;
import com.company.alop.infra.api.dto.IntegrationTaskDto;
import com.company.alop.infra.api.dto.JobMetaDto;
import com.company.alop.infra.api.dto.SecretRefDto;
import com.company.alop.infra.domain.audit.AuditEntry;
import com.company.alop.infra.domain.config.ConfigRecord;
import com.company.alop.infra.domain.health.HealthSnapshot;
import com.company.alop.infra.domain.integrationtask.IntegrationTask;
import com.company.alop.infra.domain.jobmeta.JobMeta;
import com.company.alop.infra.domain.secretref.SecretRef;

/** Maps {@code alop-infra} domain aggregates to {@code alop-infra-api} DTOs. */
public final class InfraDtoAssembler {

    private InfraDtoAssembler() {
    }

    public static IntegrationTaskDto toDto(IntegrationTask task) {
        return new IntegrationTaskDto(
                task.id(),
                task.tenantId(),
                task.taskType(),
                task.businessRef(),
                task.status(),
                task.retryCount(),
                task.maxRetries(),
                task.nextRetryAt(),
                task.lastErrorCode(),
                task.lastErrorMessage(),
                task.ownerId(),
                task.resolutionNote(),
                task.version(),
                task.createdAt(),
                task.updatedAt());
    }

    public static AuditLogDto toDto(AuditEntry entry) {
        return new AuditLogDto(
                entry.id(),
                entry.tenantId(),
                entry.actorId(),
                entry.category(),
                entry.action(),
                entry.resourceType(),
                entry.resourceId(),
                entry.beforeDigest(),
                entry.afterDigest(),
                entry.traceId(),
                entry.immutable(),
                entry.occurredAt());
    }

    public static ConfigEntryDto toDto(ConfigRecord config) {
        return new ConfigEntryDto(
                config.id(),
                config.tenantId(),
                config.configKey(),
                config.configValue(),
                config.valueType(),
                config.status(),
                config.version(),
                config.updatedAt());
    }

    public static SecretRefDto toDto(SecretRef secretRef) {
        return new SecretRefDto(
                secretRef.id(),
                secretRef.tenantId(),
                secretRef.secretKey(),
                secretRef.provider(),
                secretRef.vaultPath(),
                secretRef.keyVersion(),
                secretRef.maskedPreview(),
                secretRef.status(),
                secretRef.version(),
                secretRef.updatedAt());
    }

    public static JobMetaDto toDto(JobMeta jobMeta) {
        return new JobMetaDto(
                jobMeta.id(),
                jobMeta.tenantId(),
                jobMeta.jobName(),
                jobMeta.cronExpression(),
                jobMeta.ownerService(),
                jobMeta.status(),
                jobMeta.lastRunAt(),
                jobMeta.lastRunStatus(),
                jobMeta.nextRunAt(),
                jobMeta.version(),
                jobMeta.updatedAt());
    }

    public static HealthProbeDto toDto(HealthSnapshot snapshot) {
        return new HealthProbeDto(
                snapshot.status(),
                snapshot.dbReachable(),
                snapshot.dbLatencyMs(),
                snapshot.uptimeSeconds(),
                snapshot.checkedAt());
    }
}
