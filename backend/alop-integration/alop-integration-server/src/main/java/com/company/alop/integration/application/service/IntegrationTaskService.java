package com.company.alop.integration.application.service;

import com.company.alop.framework.common.error.BusinessException;
import com.company.alop.framework.common.error.CommonErrors;
import com.company.alop.framework.common.id.SnowflakeIdGenerator;
import com.company.alop.framework.datascope.DataScopeContext;
import com.company.alop.framework.datascope.DataScopeContextHolder;
import com.company.alop.framework.mybatis.MybatisSqlSessionFactoryHelper;
import com.company.alop.integration.infrastructure.persistence.mapper.IntegrationTaskMapper;
import java.sql.SQLException;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Locale;
import java.util.Map;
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

  public record ExportTaskRecord(long id, long tenantId, String taskNo, String exportType, String status) {}
  public record ImportTaskRecord(long id, long tenantId, String taskNo, String importType, long sourceFileId, String status) {}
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

  /** Transitions OPEN|WAITING_MANUAL -> RETRYING via conditional CAS + writes immutable audit_log. */
  public IntegrationTaskRecord retryTask(long tenantId, long operatorId, long taskId, String reason, String traceId)
      throws SQLException {
    LocalDateTime now = toUtc(clock.instant());
    try (SqlSession session = sqlSessionFactory.openSession(false)) {
      IntegrationTaskMapper mapper = session.getMapper(IntegrationTaskMapper.class);
      try {
        if (mapper.retryTaskCas(taskId, tenantId, operatorId, now) != 1) {
          throw conflictOrDenied(mapper, tenantId, taskId);
        }
        mapper.insertAuditLog(idGenerator.getAsLong(), tenantId, operatorId,
            "INTEGRATION_TASK", taskId, "RETRY", reason, traceId, now);
        session.commit();
      } catch (RuntimeException ex) {
        session.rollback();
        throw ex;
      }
    }
    return findTask(tenantId, taskId);
  }

  /** Transitions RETRYING -> WAITING_MANUAL when manual intervention is needed. */
  public IntegrationTaskRecord markManualRequired(
      long tenantId, long operatorId, long taskId, String errorCode, String errorMessage, String traceId)
      throws SQLException {
    LocalDateTime now = toUtc(clock.instant());
    try (SqlSession session = sqlSessionFactory.openSession(false)) {
      IntegrationTaskMapper mapper = session.getMapper(IntegrationTaskMapper.class);
      try {
        if (mapper.markManualRequiredCas(taskId, tenantId, errorCode, errorMessage, now) != 1) {
          throw conflictOrDenied(mapper, tenantId, taskId);
        }
        mapper.insertAuditLog(idGenerator.getAsLong(), tenantId, operatorId,
            "INTEGRATION_TASK", taskId, "MANUAL_REQUIRED", errorCode, traceId, now);
        session.commit();
      } catch (RuntimeException ex) {
        session.rollback();
        throw ex;
      }
    }
    return findTask(tenantId, taskId);
  }

  /** Transitions RETRYING|WAITING_MANUAL -> RESOLVED via conditional CAS + writes immutable audit_log. */
  public IntegrationTaskRecord resolveTask(long tenantId, long operatorId, long taskId, String reason, String traceId)
      throws SQLException {
    LocalDateTime now = toUtc(clock.instant());
    try (SqlSession session = sqlSessionFactory.openSession(false)) {
      IntegrationTaskMapper mapper = session.getMapper(IntegrationTaskMapper.class);
      try {
        if (mapper.resolveTaskCas(taskId, tenantId, operatorId, now) != 1) {
          throw conflictOrDenied(mapper, tenantId, taskId);
        }
        mapper.insertAuditLog(idGenerator.getAsLong(), tenantId, operatorId,
            "INTEGRATION_TASK", taskId, "RESOLVE", reason, traceId, now);
        session.commit();
      } catch (RuntimeException ex) {
        session.rollback();
        throw ex;
      }
    }
    return findTask(tenantId, taskId);
  }

  /** Transitions OPEN|WAITING_MANUAL -> CANCELLED via conditional CAS + writes immutable audit_log. */
  public IntegrationTaskRecord cancelTask(long tenantId, long operatorId, long taskId, String reason, String traceId)
      throws SQLException {
    LocalDateTime now = toUtc(clock.instant());
    try (SqlSession session = sqlSessionFactory.openSession(false)) {
      IntegrationTaskMapper mapper = session.getMapper(IntegrationTaskMapper.class);
      try {
        if (mapper.cancelTaskCas(taskId, tenantId, operatorId, now) != 1) {
          throw conflictOrDenied(mapper, tenantId, taskId);
        }
        mapper.insertAuditLog(idGenerator.getAsLong(), tenantId, operatorId,
            "INTEGRATION_TASK", taskId, "CANCEL", reason, traceId, now);
        session.commit();
      } catch (RuntimeException ex) {
        session.rollback();
        throw ex;
      }
    }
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
    try (SqlSession session = sqlSessionFactory.openSession(false)) {
      IntegrationTaskMapper mapper = session.getMapper(IntegrationTaskMapper.class);
      try {
        mapper.insertExportTask(id, tenantId, taskNo.trim(), exportType.trim(), reqJson, userId, now);
        mapper.insertAuditLog(idGenerator.getAsLong(), tenantId, userId,
            "EXPORT_TASK", id, "CREATE_EXPORT", exportType.trim(), traceId, now);
        session.commit();
      } catch (RuntimeException ex) {
        session.rollback();
        throw ex;
      }
    }
    return new ExportTaskRecord(id, tenantId, taskNo.trim(), exportType.trim(), "PENDING");
  }

  public ImportTaskRecord createImport(
      long tenantId, long userId, String taskNo, String importType, long sourceFileId, String traceId)
      throws SQLException {
    if (tenantId <= 0 || taskNo == null || taskNo.isBlank() || importType == null || importType.isBlank() || sourceFileId <= 0) {
      throw new BusinessException(CommonErrors.TENANT_CONTEXT_REQUIRED);
    }
    long id = idGenerator.getAsLong();
    LocalDateTime now = toUtc(clock.instant());
    try (SqlSession session = sqlSessionFactory.openSession(false)) {
      IntegrationTaskMapper mapper = session.getMapper(IntegrationTaskMapper.class);
      try {
        mapper.insertImportTask(id, tenantId, taskNo.trim(), importType.trim(), sourceFileId, userId, now);
        mapper.insertAuditLog(idGenerator.getAsLong(), tenantId, userId,
            "IMPORT_TASK", id, "CREATE_IMPORT", importType.trim(), traceId, now);
        session.commit();
      } catch (RuntimeException ex) {
        session.rollback();
        throw ex;
      }
    }
    return new ImportTaskRecord(id, tenantId, taskNo.trim(), importType.trim(), sourceFileId, "PENDING");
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
          .map(r -> {
            Object op = col(r, "operator_id");
            return new AuditLogRecord(
                ((Number) col(r, "id")).longValue(),
                ((Number) col(r, "tenant_id")).longValue(),
                op == null ? null : ((Number) op).longValue(),
                (String) col(r, "business_type"),
                ((Number) col(r, "business_id")).longValue(),
                (String) col(r, "action"),
                (String) col(r, "reason"),
                (String) col(r, "trace_id"));
          })
          .toList();
    }
  }

  private IntegrationTaskRecord findTask(long tenantId, long taskId) throws SQLException {
    ScopeFilter scope = resolveScope(tenantId);
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      Map<String, Object> row = session.getMapper(IntegrationTaskMapper.class)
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

  private static IntegrationTaskRecord mapTask(Map<String, Object> r) {
    Object bizId = col(r, "business_id");
    Object manual = col(r, "manual_required");
    boolean manualFlag = manual instanceof Boolean b ? b : (manual != null && ((Number) manual).intValue() == 1);
    return new IntegrationTaskRecord(
        ((Number) col(r, "id")).longValue(),
        ((Number) col(r, "tenant_id")).longValue(),
        (String) col(r, "task_type"),
        (String) col(r, "business_type"),
        bizId == null ? null : ((Number) bizId).longValue(),
        (String) col(r, "event_id"),
        (String) col(r, "status"),
        ((Number) col(r, "retry_count")).intValue(),
        (String) col(r, "last_error_code"),
        (String) col(r, "last_error_message"),
        manualFlag);
  }

  private static LocalDateTime toUtc(Instant instant) {
    return LocalDateTime.ofInstant(instant, ZoneOffset.UTC);
  }

  private static Object col(Map<String, Object> row, String key) {
    return row.containsKey(key) ? row.get(key) : row.get(key.toUpperCase(Locale.ROOT));
  }
}
