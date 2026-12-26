package cc.ivera.alop.infra.infrastructure.persistence.mapper;

import cc.ivera.alop.infra.infrastructure.persistence.entity.AuditLogRowEntity;
import cc.ivera.alop.infra.infrastructure.persistence.entity.IntegrationTaskRowEntity;
import cc.ivera.alop.infra.infrastructure.persistence.entity.JobMetaRowEntity;
import java.time.LocalDateTime;
import java.util.List;
import org.apache.ibatis.annotations.Param;

/**
 * MyBatis-Plus XML mapper for {@code alop-infra} domain aggregates:
 * append-only {@code audit_log}, {@code integration_task}, and {@code job_meta}.
 */
public interface InfraDomainMapper {

  // --- audit_log (append-only: intentionally NO update or delete statements) ---

  int insertAuditLog(
      @Param("id") long id,
      @Param("tenantId") long tenantId,
      @Param("actorId") long actorId,
      @Param("category") String category,
      @Param("action") String action,
      @Param("resourceType") String resourceType,
      @Param("resourceId") String resourceId,
      @Param("beforeDigest") String beforeDigest,
      @Param("afterDigest") String afterDigest,
      @Param("traceId") String traceId,
      @Param("immutable") int immutable,
      @Param("occurredAt") LocalDateTime occurredAt);

  AuditLogRowEntity findAuditLogById(
      @Param("tenantId") long tenantId,
      @Param("id") long id);

  List<AuditLogRowEntity> listAuditLogs(
      @Param("tenantId") long tenantId,
      @Param("category") String category);

  // --- integration_task ---

  int insertIntegrationTask(
      @Param("id") long id,
      @Param("tenantId") long tenantId,
      @Param("taskType") String taskType,
      @Param("businessRef") String businessRef,
      @Param("status") String status,
      @Param("retryCount") int retryCount,
      @Param("maxRetries") int maxRetries,
      @Param("nextRetryAt") LocalDateTime nextRetryAt,
      @Param("lastErrorCode") String lastErrorCode,
      @Param("lastErrorMessage") String lastErrorMessage,
      @Param("ownerId") Long ownerId,
      @Param("resolutionNote") String resolutionNote,
      @Param("version") int version,
      @Param("createdAt") LocalDateTime createdAt,
      @Param("updatedAt") LocalDateTime updatedAt);

  int updateIntegrationTaskCas(
      @Param("tenantId") long tenantId,
      @Param("id") long id,
      @Param("expectedVersion") int expectedVersion,
      @Param("status") String status,
      @Param("retryCount") int retryCount,
      @Param("nextRetryAt") LocalDateTime nextRetryAt,
      @Param("lastErrorCode") String lastErrorCode,
      @Param("lastErrorMessage") String lastErrorMessage,
      @Param("ownerId") Long ownerId,
      @Param("resolutionNote") String resolutionNote,
      @Param("updatedAt") LocalDateTime updatedAt);

  IntegrationTaskRowEntity findIntegrationTaskById(
      @Param("tenantId") long tenantId,
      @Param("id") long id);

  List<IntegrationTaskRowEntity> listIntegrationTasks(
      @Param("tenantId") long tenantId,
      @Param("status") String status);

  // --- job_meta ---

  int insertJobMeta(
      @Param("id") long id,
      @Param("tenantId") long tenantId,
      @Param("jobName") String jobName,
      @Param("cronExpression") String cronExpression,
      @Param("ownerService") String ownerService,
      @Param("status") String status,
      @Param("lastRunAt") LocalDateTime lastRunAt,
      @Param("lastRunStatus") String lastRunStatus,
      @Param("nextRunAt") LocalDateTime nextRunAt,
      @Param("version") int version,
      @Param("updatedAt") LocalDateTime updatedAt);

  int updateJobMetaCas(
      @Param("tenantId") long tenantId,
      @Param("jobName") String jobName,
      @Param("expectedVersion") int expectedVersion,
      @Param("cronExpression") String cronExpression,
      @Param("status") String status,
      @Param("lastRunAt") LocalDateTime lastRunAt,
      @Param("lastRunStatus") String lastRunStatus,
      @Param("nextRunAt") LocalDateTime nextRunAt,
      @Param("updatedAt") LocalDateTime updatedAt);

  JobMetaRowEntity findJobMetaByName(
      @Param("tenantId") long tenantId,
      @Param("jobName") String jobName);

  List<JobMetaRowEntity> listJobMeta(@Param("tenantId") long tenantId);
}
