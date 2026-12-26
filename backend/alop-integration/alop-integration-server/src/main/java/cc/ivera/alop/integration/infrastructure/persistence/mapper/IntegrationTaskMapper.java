package cc.ivera.alop.integration.infrastructure.persistence.mapper;

import cc.ivera.alop.integration.infrastructure.persistence.entity.AuditLogRowEntity;
import cc.ivera.alop.integration.infrastructure.persistence.entity.IntegrationTaskRowEntity;
import java.time.LocalDateTime;
import java.util.List;
import org.apache.ibatis.annotations.Param;

/** MyBatis-Plus XML mapper for integration tasks, export/import jobs, and audit logs. */
public interface IntegrationTaskMapper {

  int retryTaskCas(
      @Param("taskId") long taskId,
      @Param("tenantId") long tenantId,
      @Param("operatorId") long operatorId,
      @Param("now") LocalDateTime now);

  int markManualRequiredCas(
      @Param("taskId") long taskId,
      @Param("tenantId") long tenantId,
      @Param("errorCode") String errorCode,
      @Param("errorMessage") String errorMessage,
      @Param("now") LocalDateTime now);

  int resolveTaskCas(
      @Param("taskId") long taskId,
      @Param("tenantId") long tenantId,
      @Param("operatorId") long operatorId,
      @Param("now") LocalDateTime now);

  int cancelTaskCas(
      @Param("taskId") long taskId,
      @Param("tenantId") long tenantId,
      @Param("operatorId") long operatorId,
      @Param("now") LocalDateTime now);

  Integer existsTask(@Param("taskId") long taskId, @Param("tenantId") long tenantId);

  int insertExportTask(
      @Param("id") long id,
      @Param("tenantId") long tenantId,
      @Param("taskNo") String taskNo,
      @Param("exportType") String exportType,
      @Param("requestJson") String requestJson,
      @Param("createdBy") long createdBy,
      @Param("createdAt") LocalDateTime createdAt);

  int insertImportTask(
      @Param("id") long id,
      @Param("tenantId") long tenantId,
      @Param("taskNo") String taskNo,
      @Param("importType") String importType,
      @Param("sourceFileId") long sourceFileId,
      @Param("createdBy") long createdBy,
      @Param("createdAt") LocalDateTime createdAt);

  int insertAuditLog(
      @Param("id") long id,
      @Param("tenantId") long tenantId,
      @Param("operatorId") long operatorId,
      @Param("businessType") String businessType,
      @Param("businessId") long businessId,
      @Param("action") String action,
      @Param("reason") String reason,
      @Param("traceId") String traceId,
      @Param("createdAt") LocalDateTime createdAt);

  List<IntegrationTaskRowEntity> listTasks(
      @Param("tenantId") long tenantId,
      @Param("status") String status,
      @Param("scopeMode") String scopeMode,
      @Param("scopeOwnerId") Long scopeOwnerId);

  IntegrationTaskRowEntity findTask(
      @Param("taskId") long taskId,
      @Param("tenantId") long tenantId,
      @Param("scopeMode") String scopeMode,
      @Param("scopeOwnerId") Long scopeOwnerId);

  List<AuditLogRowEntity> listAuditTrail(
      @Param("tenantId") long tenantId,
      @Param("businessType") String businessType,
      @Param("businessId") long businessId);
}
