package cc.ivera.alop.integration.application.service;

import cc.ivera.alop.framework.common.error.BusinessException;
import cc.ivera.alop.framework.common.error.CommonErrors;
import cc.ivera.alop.framework.common.id.SnowflakeIdGenerator;
import cc.ivera.alop.framework.datascope.DataScopeContext;
import cc.ivera.alop.framework.datascope.DataScopeContextHolder;
import cc.ivera.alop.framework.mybatis.MybatisSqlSessionFactoryHelper;
import cc.ivera.alop.integration.infrastructure.persistence.entity.ExportTaskRowEntity;
import cc.ivera.alop.integration.infrastructure.persistence.entity.ImportTaskRowEntity;
import cc.ivera.alop.integration.infrastructure.persistence.entity.IntegrationTaskRowEntity;
import cc.ivera.alop.integration.infrastructure.persistence.mapper.IntegrationTaskMapper;
import java.sql.Connection;
import java.sql.SQLException;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Objects;
import java.util.function.LongSupplier;
import javax.sql.DataSource;
import org.apache.ibatis.session.SqlSession;
import org.apache.ibatis.session.SqlSessionFactory;

/**
 * Lock-free (optimistic CAS state-guard) MyBatis-Plus + XML IntegrationTask, ExportTask,
 * ImportTask, and immutable AuditLog service aligned with {@code platform-integration/STATE-MACHINE.md}.
 */
public class IntegrationTaskService {

  private final SqlSessionFactory sqlSessionFactory;
  private final LongSupplier idGenerator;
  private final Clock clock;

  public record IntegrationTaskRecord(
      long id, long tenantId, String taskType, String businessType, Long businessId,
      String eventId, String status, int retryCount, String lastErrorCode, String lastErrorMessage, boolean manualRequired) {}

  public record ExportTaskRecord(
      long id, long tenantId, String taskNo, String exportType, String status, Long fileId) {}
  public record ImportTaskRecord(
      long id, long tenantId, String taskNo, String importType, long sourceFileId,
      String status, long totalRows, long successRows, long failedRows) {}
  public record AuditLogRecord(long id, long tenantId, Long operatorId, String businessType, long businessId, String action, String reason, String traceId) {}

  private static final SnowflakeIdGenerator DEFAULT_IDS = new SnowflakeIdGenerator(25);

  public IntegrationTaskService(DataSource dataSource) {
    this(dataSource, DEFAULT_IDS::nextId, Clock.systemUTC());
  }

  public IntegrationTaskService(DataSource dataSource, LongSupplier idGenerator, Clock clock) {
    this(MybatisSqlSessionFactoryHelper.build(
        Objects.requireNonNull(dataSource, "dataSource must not be null"),
        List.of(IntegrationTaskMapper.class),
        List.of("mapper/IntegrationTaskMapper.xml")), idGenerator, clock);
  }

  public IntegrationTaskService(SqlSessionFactory sqlSessionFactory, LongSupplier idGenerator, Clock clock) {
    this.sqlSessionFactory = Objects.requireNonNull(sqlSessionFactory, "sqlSessionFactory must not be null");
    this.idGenerator = Objects.requireNonNull(idGenerator, "idGenerator must not be null");
    this.clock = Objects.requireNonNull(clock, "clock must not be null");
  }

  /** Registers a new integration task in initial OPEN state + writes immutable audit_log. */
  public IntegrationTaskRecord createTask(
      long tenantId, long operatorId, String taskType, String businessType, Long businessId,
      String eventId, String lastErrorCode, String lastErrorMessage, String traceId) throws SQLException {
    if (tenantId <= 0 || taskType == null || taskType.isBlank()) {
      throw new IllegalArgumentException("taskType must not be blank");
    }
    long id = idGenerator.getAsLong();
    LocalDateTime now = toUtc(clock.instant());
    String cleanType = taskType.trim();
    String cleanBizType = (businessType != null && !businessType.isBlank()) ? businessType.trim() : null;
    inLocalTransaction(mapper -> {
      mapper.insertTask(
          id, tenantId, cleanType, cleanBizType, businessId,
          eventId != null ? eventId.trim() : null, traceId,
          lastErrorCode != null ? lastErrorCode.trim() : null,
          lastErrorMessage != null ? lastErrorMessage.trim() : null,
          operatorId, now);
      mapper.insertAuditLog(idGenerator.getAsLong(), tenantId, operatorId,
          "INTEGRATION_TASK", id, "CREATE",
          lastErrorCode != null && !lastErrorCode.isBlank() ? lastErrorCode.trim() : cleanType,
          traceId, now);
      return null;
    });
    return new IntegrationTaskRecord(
        id, tenantId, cleanType, cleanBizType, businessId,
        eventId != null ? eventId.trim() : null, "OPEN", 0,
        lastErrorCode != null ? lastErrorCode.trim() : null,
        lastErrorMessage != null ? lastErrorMessage.trim() : null, false);
  }

  /** Transitions OPEN|WAITING_MANUAL -> RETRYING via conditional CAS + writes immutable audit_log. */
  public IntegrationTaskRecord retryTask(long tenantId, long operatorId, long taskId, String reason, String traceId)
      throws SQLException {
    LocalDateTime now = toUtc(clock.instant());
    inLocalTransaction(mapper -> {
      if (mapper.retryTaskCas(taskId, tenantId, operatorId, now) != 1) {
        throw conflictOrDenied(mapper, tenantId, taskId);
      }
      mapper.insertAuditLog(idGenerator.getAsLong(), tenantId, operatorId,
          "INTEGRATION_TASK", taskId, "RETRY", reason, traceId, now);
      return null;
    });
    return findTask(tenantId, taskId);
  }

  /** Transitions RETRYING -> WAITING_MANUAL when manual intervention is needed. */
  public IntegrationTaskRecord markManualRequired(
      long tenantId, long operatorId, long taskId, String errorCode, String errorMessage, String traceId)
      throws SQLException {
    LocalDateTime now = toUtc(clock.instant());
    inLocalTransaction(mapper -> {
      if (mapper.markManualRequiredCas(taskId, tenantId, errorCode, errorMessage, now) != 1) {
        throw conflictOrDenied(mapper, tenantId, taskId);
      }
      mapper.insertAuditLog(idGenerator.getAsLong(), tenantId, operatorId,
          "INTEGRATION_TASK", taskId, "MANUAL_REQUIRED", errorCode, traceId, now);
      return null;
    });
    return findTask(tenantId, taskId);
  }

  /** Transitions RETRYING|WAITING_MANUAL -> RESOLVED via conditional CAS + writes immutable audit_log. */
  public IntegrationTaskRecord resolveTask(long tenantId, long operatorId, long taskId, String reason, String traceId)
      throws SQLException {
    LocalDateTime now = toUtc(clock.instant());
    inLocalTransaction(mapper -> {
      if (mapper.resolveTaskCas(taskId, tenantId, operatorId, now) != 1) {
        throw conflictOrDenied(mapper, tenantId, taskId);
      }
      mapper.insertAuditLog(idGenerator.getAsLong(), tenantId, operatorId,
          "INTEGRATION_TASK", taskId, "RESOLVE", reason, traceId, now);
      return null;
    });
    return findTask(tenantId, taskId);
  }

  /** Transitions OPEN|WAITING_MANUAL -> CANCELLED via conditional CAS + writes immutable audit_log. */
  public IntegrationTaskRecord cancelTask(long tenantId, long operatorId, long taskId, String reason, String traceId)
      throws SQLException {
    LocalDateTime now = toUtc(clock.instant());
    inLocalTransaction(mapper -> {
      if (mapper.cancelTaskCas(taskId, tenantId, operatorId, now) != 1) {
        throw conflictOrDenied(mapper, tenantId, taskId);
      }
      mapper.insertAuditLog(idGenerator.getAsLong(), tenantId, operatorId,
          "INTEGRATION_TASK", taskId, "CANCEL", reason, traceId, now);
      return null;
    });
    return findTask(tenantId, taskId);
  }

  public ExportTaskRecord createExport(
      long tenantId, long userId, String taskNo, String exportType, String requestJson, String traceId)
      throws SQLException {
    if (tenantId <= 0 || taskNo == null || taskNo.isBlank() || exportType == null || exportType.isBlank()) {
      throw new BusinessException(CommonErrors.TENANT_CONTEXT_REQUIRED);
    }
    long id = idGenerator.getAsLong();
    LocalDateTime now = toUtc(clock.instant());
    String reqJson = (requestJson != null && !requestJson.isBlank()) ? requestJson : "{}";
    inLocalTransaction(mapper -> {
      mapper.insertExportTask(id, tenantId, taskNo.trim(), exportType.trim(), reqJson, userId, now);
      mapper.insertAuditLog(idGenerator.getAsLong(), tenantId, userId,
          "EXPORT_TASK", id, "CREATE_EXPORT", exportType.trim(), traceId, now);
      return null;
    });
    return new ExportTaskRecord(id, tenantId, taskNo.trim(), exportType.trim(), "PENDING", null);
  }

  public List<ExportTaskRecord> listExports(long tenantId, String status, int limit) throws SQLException {
    int safeLimit = Math.max(1, Math.min(limit, 100));
    String cleanStatus = (status != null && !status.isBlank()) ? status.trim() : null;
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      return session.getMapper(IntegrationTaskMapper.class).listExports(tenantId, cleanStatus, safeLimit).stream()
          .map(IntegrationTaskService::mapExport)
          .toList();
    }
  }

  public ExportTaskRecord completeExport(
      long tenantId, long operatorId, long exportId, Long fileId, String traceId) throws SQLException {
    if (fileId == null || fileId <= 0) {
      throw new IllegalArgumentException("fileId must be positive");
    }
    LocalDateTime now = toUtc(clock.instant());
    return inLocalTransaction(mapper -> {
      ExportTaskRowEntity existing = mapper.findExport(exportId, tenantId);
      if (existing == null) {
        throw new BusinessException(CommonErrors.TENANT_ACCESS_DENIED);
      }
      if (mapper.completeExportCas(exportId, tenantId, fileId, now) != 1) {
        throw new BusinessException(CommonErrors.TENANT_INVALID_STATE);
      }
      mapper.insertAuditLog(idGenerator.getAsLong(), tenantId, operatorId,
          "EXPORT_TASK", exportId, "COMPLETE_EXPORT", "fileId=" + fileId, traceId, now);
      return mapExport(mapper.findExport(exportId, tenantId));
    });
  }

  public ImportTaskRecord createImport(
      long tenantId, long userId, String taskNo, String importType, long sourceFileId, String traceId)
      throws SQLException {
    if (tenantId <= 0 || taskNo == null || taskNo.isBlank() || importType == null || importType.isBlank() || sourceFileId <= 0) {
      throw new BusinessException(CommonErrors.TENANT_CONTEXT_REQUIRED);
    }
    long id = idGenerator.getAsLong();
    LocalDateTime now = toUtc(clock.instant());
    inLocalTransaction(mapper -> {
      mapper.insertImportTask(id, tenantId, taskNo.trim(), importType.trim(), sourceFileId, userId, now);
      mapper.insertAuditLog(idGenerator.getAsLong(), tenantId, userId,
          "IMPORT_TASK", id, "CREATE_IMPORT", importType.trim(), traceId, now);
      return null;
    });
    return new ImportTaskRecord(id, tenantId, taskNo.trim(), importType.trim(), sourceFileId, "PENDING", 0L, 0L, 0L);
  }

  public List<ImportTaskRecord> listImports(long tenantId, String status, int limit) throws SQLException {
    int safeLimit = Math.max(1, Math.min(limit, 100));
    String cleanStatus = (status != null && !status.isBlank()) ? status.trim() : null;
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      return session.getMapper(IntegrationTaskMapper.class).listImports(tenantId, cleanStatus, safeLimit).stream()
          .map(IntegrationTaskService::mapImport)
          .toList();
    }
  }

  public ImportTaskRecord completeImport(
      long tenantId, long operatorId, long importId, long totalRows, long successRows, long failedRows, String traceId)
      throws SQLException {
    if (totalRows < 0 || successRows < 0 || failedRows < 0 || successRows + failedRows > totalRows) {
      throw new IllegalArgumentException("Invalid import row counts");
    }
    String targetStatus = failedRows == 0
        ? "COMPLETED"
        : (successRows > 0 ? "PARTIAL_SUCCESS" : "FAILED");
    LocalDateTime now = toUtc(clock.instant());
    return inLocalTransaction(mapper -> {
      ImportTaskRowEntity existing = mapper.findImport(importId, tenantId);
      if (existing == null) {
        throw new BusinessException(CommonErrors.TENANT_ACCESS_DENIED);
      }
      if (mapper.completeImportCas(importId, tenantId, targetStatus, totalRows, successRows, failedRows) != 1) {
        throw new BusinessException(CommonErrors.TENANT_INVALID_STATE);
      }
      mapper.insertAuditLog(idGenerator.getAsLong(), tenantId, operatorId,
          "IMPORT_TASK", importId, "COMPLETE_IMPORT",
          "total=" + totalRows + ",ok=" + successRows + ",failed=" + failedRows, traceId, now);
      return mapImport(mapper.findImport(importId, tenantId));
    });
  }

  public List<IntegrationTaskRecord> listTasks(long tenantId, String status) throws SQLException {
    String cleanStatus = (status != null && !status.isBlank()) ? status.trim() : null;
    ScopeFilter scope = resolveScope(tenantId);
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      return session.getMapper(IntegrationTaskMapper.class)
          .listTasks(tenantId, cleanStatus, scope.mode(), scope.ownerId()).stream()
          .map(IntegrationTaskService::mapTask)
          .toList();
    }
  }

  public List<AuditLogRecord> listAuditTrail(long tenantId, String businessType, long businessId) throws SQLException {
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      return session.getMapper(IntegrationTaskMapper.class)
          .listAuditTrail(tenantId, businessType, businessId).stream()
          .map(r -> new AuditLogRecord(
              r.getId(),
              r.getTenantId(),
              r.getOperatorId(),
              r.getBusinessType(),
              r.getBusinessId(),
              r.getAction(),
              r.getReason(),
              r.getTraceId()))
          .toList();
    }
  }

  private IntegrationTaskRecord findTask(long tenantId, long taskId) throws SQLException {
    ScopeFilter scope = resolveScope(tenantId);
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      IntegrationTaskRowEntity row = session.getMapper(IntegrationTaskMapper.class)
          .findTask(taskId, tenantId, scope.mode(), scope.ownerId());
      if (row == null) {
        throw new BusinessException(CommonErrors.TENANT_ACCESS_DENIED);
      }
      return mapTask(row);
    }
  }

  private record ScopeFilter(String mode, Long ownerId) {}

  private static ScopeFilter resolveScope(long tenantId) {
    DataScopeContext ds = DataScopeContextHolder.get().orElse(null);
    if (ds == null || ds.tenantId() != tenantId) {
      return new ScopeFilter("ALL", null);
    }
    return switch (ds.scopeType()) {
      case ALL -> new ScopeFilter("ALL", null);
      case SELF -> new ScopeFilter("SELF", ds.userId());
      case ORG_ONLY, ORG_AND_SUB, TEAM -> new ScopeFilter("DENY", null);
    };
  }

  private static BusinessException conflictOrDenied(IntegrationTaskMapper mapper, long tenantId, long taskId) {
    return mapper.existsTask(taskId, tenantId) != null
        ? new BusinessException(CommonErrors.TENANT_INVALID_STATE)
        : new BusinessException(CommonErrors.TENANT_ACCESS_DENIED);
  }

  private static IntegrationTaskRecord mapTask(IntegrationTaskRowEntity r) {
    return new IntegrationTaskRecord(
        r.getId(),
        r.getTenantId(),
        r.getTaskType(),
        r.getBusinessType(),
        r.getBusinessId(),
        r.getEventId(),
        r.getStatus(),
        r.getRetryCount(),
        r.getLastErrorCode(),
        r.getLastErrorMessage(),
        Boolean.TRUE.equals(r.getManualRequired()));
  }

  private static ExportTaskRecord mapExport(ExportTaskRowEntity r) {
    return new ExportTaskRecord(
        r.getId(), r.getTenantId(), r.getTaskNo(), r.getExportType(), r.getStatus(), r.getFileId());
  }

  private static ImportTaskRecord mapImport(ImportTaskRowEntity r) {
    return new ImportTaskRecord(
        r.getId(), r.getTenantId(), r.getTaskNo(), r.getImportType(),
        r.getSourceFileId() == null ? 0L : r.getSourceFileId(),
        r.getStatus(),
        r.getTotalRows() == null ? 0L : r.getTotalRows(),
        r.getSuccessRows() == null ? 0L : r.getSuccessRows(),
        r.getFailedRows() == null ? 0L : r.getFailedRows());
  }

  @FunctionalInterface
  private interface TxMapperAction<T> { T run(IntegrationTaskMapper mapper) throws SQLException; }

  private <T> T inLocalTransaction(TxMapperAction<T> action) throws SQLException {
    try (SqlSession session = sqlSessionFactory.openSession(false)) {
      Connection conn = session.getConnection();
      boolean switchedAutoCommit = false;
      if (conn.getAutoCommit()) {
        conn.setAutoCommit(false);
        switchedAutoCommit = true;
      }
      try {
        T result = action.run(session.getMapper(IntegrationTaskMapper.class));
        if (switchedAutoCommit) {
          conn.commit();
        } else {
          session.commit();
        }
        return result;
      } catch (SQLException | RuntimeException | Error ex) {
        try {
          if (switchedAutoCommit) {
            conn.rollback();
          } else {
            session.rollback();
          }
        } catch (SQLException | RuntimeException rbEx) {
          ex.addSuppressed(rbEx);
        }
        throw ex;
      } finally {
        if (switchedAutoCommit) {
          try { conn.setAutoCommit(true); } catch (SQLException ignored) {}
        }
      }
    }
  }

  private static LocalDateTime toUtc(Instant instant) {
    return LocalDateTime.ofInstant(instant, ZoneOffset.UTC);
  }
}
