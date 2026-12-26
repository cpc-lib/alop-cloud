package cc.ivera.alop.infra.infrastructure.persistence.repository;

import cc.ivera.alop.infra.infrastructure.persistence.entity.AuditLogEntity;
import cc.ivera.alop.infra.infrastructure.persistence.entity.AuditLogRowEntity;
import cc.ivera.alop.infra.infrastructure.persistence.entity.IntegrationTaskEntity;
import cc.ivera.alop.infra.infrastructure.persistence.entity.IntegrationTaskRowEntity;
import cc.ivera.alop.infra.infrastructure.persistence.entity.JobMetaEntity;
import cc.ivera.alop.infra.infrastructure.persistence.entity.JobMetaRowEntity;
import java.sql.SQLException;
import java.sql.SQLIntegrityConstraintViolationException;

/** Shared typed row-entity conversion and SQL error helpers for MyBatis {@code alop-infra} repositories. */
final class InfraRowMapper {

  private InfraRowMapper() {
  }

  static AuditLogEntity toAuditLogEntity(AuditLogRowEntity row) {
    return new AuditLogEntity(
        row.getId(),
        row.getTenantId(),
        row.getActorId(),
        row.getCategory(),
        row.getAction(),
        row.getResourceType(),
        row.getResourceId(),
        row.getBeforeDigest(),
        row.getAfterDigest(),
        row.getTraceId(),
        Boolean.TRUE.equals(row.getImmutable()),
        row.getOccurredAt());
  }

  static IntegrationTaskEntity toIntegrationTaskEntity(IntegrationTaskRowEntity row) {
    return new IntegrationTaskEntity(
        row.getId(),
        row.getTenantId(),
        row.getTaskType(),
        row.getBusinessRef(),
        row.getStatus(),
        row.getRetryCount(),
        row.getMaxRetries(),
        row.getNextRetryAt(),
        row.getLastErrorCode(),
        row.getLastErrorMessage(),
        row.getOwnerId(),
        row.getResolutionNote(),
        row.getVersion(),
        row.getCreatedAt(),
        row.getUpdatedAt());
  }

  static JobMetaEntity toJobMetaEntity(JobMetaRowEntity row) {
    return new JobMetaEntity(
        row.getId(),
        row.getTenantId(),
        row.getJobName(),
        row.getCronExpression(),
        row.getOwnerService(),
        row.getStatus(),
        row.getLastRunAt(),
        row.getLastRunStatus(),
        row.getNextRunAt(),
        row.getVersion(),
        row.getUpdatedAt());
  }

  static boolean isDuplicateKey(Throwable error) {
    Throwable current = error;
    while (current != null) {
      if (current instanceof SQLIntegrityConstraintViolationException) {
        return true;
      }
      if (current instanceof SQLException sqlEx) {
        String sqlState = sqlEx.getSQLState();
        if (sqlState != null && sqlState.startsWith("23")) {
          return true;
        }
        int code = sqlEx.getErrorCode();
        if (code == 1062 || code == 23505) {
          return true;
        }
      }
      current = current.getCause();
    }
    return false;
  }
}
