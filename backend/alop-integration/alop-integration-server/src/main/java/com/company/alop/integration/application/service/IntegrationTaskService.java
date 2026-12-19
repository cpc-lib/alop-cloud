package com.company.alop.integration.application.service;

import com.company.alop.framework.common.error.BusinessException;
import com.company.alop.framework.common.error.CommonErrors;
import com.company.alop.framework.datascope.DataScopeContext;
import com.company.alop.framework.datascope.DataScopeContextHolder;
import com.company.alop.framework.datascope.DataScopeSqlBuilder;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import com.company.alop.framework.common.id.SnowflakeIdGenerator;
import java.util.function.LongSupplier;
import javax.sql.DataSource;

/**
 * Lock-free (optimistic CAS state-guard) IntegrationTask, ExportTask, ImportTask, and immutable
 * AuditLog service aligned with {@code platform-integration/STATE-MACHINE.md} and {@code integration/V1__init.sql}.
 */
public class IntegrationTaskService {

  private final DataSource dataSource;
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
    this.dataSource = Objects.requireNonNull(dataSource, "dataSource must not be null");
    this.idGenerator = Objects.requireNonNull(idGenerator, "idGenerator must not be null");
    this.clock = Objects.requireNonNull(clock, "clock must not be null");
  }

  /** Transitions OPEN|WAITING_MANUAL -> RETRYING via conditional CAS + writes immutable audit_log. */
  public IntegrationTaskRecord retryTask(long tenantId, long operatorId, long taskId, String reason, String traceId)
      throws SQLException {
    Instant now = clock.instant();
    try (Connection conn = dataSource.getConnection()) {
      conn.setAutoCommit(false);
      try {
        try (PreparedStatement ps = conn.prepareStatement(
            "UPDATE integration_task SET status='RETRYING', retry_count=retry_count+1, "
                + "owner_user_id=?, manual_required=0, updated_at=? "
                + "WHERE id=? AND tenant_id=? AND status IN ('OPEN','WAITING_MANUAL')")) {
          ps.setLong(1, operatorId);
          ps.setTimestamp(2, Timestamp.from(now));
          ps.setLong(3, taskId);
          ps.setLong(4, tenantId);
          if (ps.executeUpdate() != 1) {
            throw conflictOrDenied(conn, tenantId, taskId);
          }
        }
        appendAudit(conn, tenantId, operatorId, "INTEGRATION_TASK", taskId, "RETRY", reason, traceId, now);
        conn.commit();
      } catch (SQLException | RuntimeException ex) {
        conn.rollback();
        throw ex;
      }
    }
    return findTask(tenantId, taskId);
  }

  /** Transitions RETRYING -> WAITING_MANUAL when manual intervention is needed. */
  public IntegrationTaskRecord markManualRequired(
      long tenantId, long operatorId, long taskId, String errorCode, String errorMessage, String traceId)
      throws SQLException {
    Instant now = clock.instant();
    try (Connection conn = dataSource.getConnection()) {
      conn.setAutoCommit(false);
      try {
        try (PreparedStatement ps = conn.prepareStatement(
            "UPDATE integration_task SET status='WAITING_MANUAL', manual_required=1, "
                + "last_error_code=?, last_error_message=?, updated_at=? "
                + "WHERE id=? AND tenant_id=? AND status='RETRYING'")) {
          ps.setString(1, errorCode);
          ps.setString(2, errorMessage);
          ps.setTimestamp(3, Timestamp.from(now));
          ps.setLong(4, taskId);
          ps.setLong(5, tenantId);
          if (ps.executeUpdate() != 1) {
            throw conflictOrDenied(conn, tenantId, taskId);
          }
        }
        appendAudit(conn, tenantId, operatorId, "INTEGRATION_TASK", taskId, "MANUAL_REQUIRED", errorCode, traceId, now);
        conn.commit();
      } catch (SQLException | RuntimeException ex) {
        conn.rollback();
        throw ex;
      }
    }
    return findTask(tenantId, taskId);
  }

  /** Transitions RETRYING|WAITING_MANUAL -> RESOLVED via conditional CAS + writes immutable audit_log. */
  public IntegrationTaskRecord resolveTask(long tenantId, long operatorId, long taskId, String reason, String traceId)
      throws SQLException {
    Instant now = clock.instant();
    try (Connection conn = dataSource.getConnection()) {
      conn.setAutoCommit(false);
      try {
        try (PreparedStatement ps = conn.prepareStatement(
            "UPDATE integration_task SET status='RESOLVED', manual_required=0, owner_user_id=?, updated_at=? "
                + "WHERE id=? AND tenant_id=? AND status IN ('RETRYING','WAITING_MANUAL')")) {
          ps.setLong(1, operatorId);
          ps.setTimestamp(2, Timestamp.from(now));
          ps.setLong(3, taskId);
          ps.setLong(4, tenantId);
          if (ps.executeUpdate() != 1) {
            throw conflictOrDenied(conn, tenantId, taskId);
          }
        }
        appendAudit(conn, tenantId, operatorId, "INTEGRATION_TASK", taskId, "RESOLVE", reason, traceId, now);
        conn.commit();
      } catch (SQLException | RuntimeException ex) {
        conn.rollback();
        throw ex;
      }
    }
    return findTask(tenantId, taskId);
  }

  /** Transitions OPEN|WAITING_MANUAL -> CANCELLED via conditional CAS + writes immutable audit_log. */
  public IntegrationTaskRecord cancelTask(long tenantId, long operatorId, long taskId, String reason, String traceId)
      throws SQLException {
    Instant now = clock.instant();
    try (Connection conn = dataSource.getConnection()) {
      conn.setAutoCommit(false);
      try {
        try (PreparedStatement ps = conn.prepareStatement(
            "UPDATE integration_task SET status='CANCELLED', manual_required=0, owner_user_id=?, updated_at=? "
                + "WHERE id=? AND tenant_id=? AND status IN ('OPEN','WAITING_MANUAL')")) {
          ps.setLong(1, operatorId);
          ps.setTimestamp(2, Timestamp.from(now));
          ps.setLong(3, taskId);
          ps.setLong(4, tenantId);
          if (ps.executeUpdate() != 1) {
            throw conflictOrDenied(conn, tenantId, taskId);
          }
        }
        appendAudit(conn, tenantId, operatorId, "INTEGRATION_TASK", taskId, "CANCEL", reason, traceId, now);
        conn.commit();
      } catch (SQLException | RuntimeException ex) {
        conn.rollback();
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
    Instant now = clock.instant();
    try (Connection conn = dataSource.getConnection()) {
      conn.setAutoCommit(false);
      try {
        try (PreparedStatement ps = conn.prepareStatement(
            "INSERT INTO export_task (id, tenant_id, task_no, export_type, request_json, status, created_by, created_at) "
                + "VALUES (?, ?, ?, ?, ?, 'PENDING', ?, ?)")) {
          ps.setLong(1, id);
          ps.setLong(2, tenantId);
          ps.setString(3, taskNo.trim());
          ps.setString(4, exportType.trim());
          ps.setString(5, requestJson != null && !requestJson.isBlank() ? requestJson : "{}");
          ps.setLong(6, userId);
          ps.setTimestamp(7, Timestamp.from(now));
          ps.executeUpdate();
        }
        appendAudit(conn, tenantId, userId, "EXPORT_TASK", id, "CREATE_EXPORT", exportType.trim(), traceId, now);
        conn.commit();
      } catch (SQLException | RuntimeException ex) {
        conn.rollback();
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
    Instant now = clock.instant();
    try (Connection conn = dataSource.getConnection()) {
      conn.setAutoCommit(false);
      try {
        try (PreparedStatement ps = conn.prepareStatement(
            "INSERT INTO import_task (id, tenant_id, task_no, import_type, source_file_id, status, created_by, created_at) "
                + "VALUES (?, ?, ?, ?, ?, 'PENDING', ?, ?)")) {
          ps.setLong(1, id);
          ps.setLong(2, tenantId);
          ps.setString(3, taskNo.trim());
          ps.setString(4, importType.trim());
          ps.setLong(5, sourceFileId);
          ps.setLong(6, userId);
          ps.setTimestamp(7, Timestamp.from(now));
          ps.executeUpdate();
        }
        appendAudit(conn, tenantId, userId, "IMPORT_TASK", id, "CREATE_IMPORT", importType.trim(), traceId, now);
        conn.commit();
      } catch (SQLException | RuntimeException ex) {
        conn.rollback();
        throw ex;
      }
    }
    return new ImportTaskRecord(id, tenantId, taskNo.trim(), importType.trim(), sourceFileId, "PENDING");
  }

  public List<IntegrationTaskRecord> listTasks(long tenantId, String status) throws SQLException {
    List<IntegrationTaskRecord> list = new ArrayList<>();
    boolean filterStatus = status != null && !status.isBlank();
    StringBuilder sql = new StringBuilder(
        "SELECT id, tenant_id, task_type, business_type, business_id, event_id, status, retry_count, "
            + "last_error_code, last_error_message, manual_required FROM integration_task WHERE tenant_id=?");
    List<Object> params = new ArrayList<>();
    params.add(tenantId);
    if (filterStatus) {
      sql.append(" AND status=?");
      params.add(status.trim());
    }
    appendDataScope(sql, params, tenantId, "owner_user_id");
    sql.append(" ORDER BY id DESC");
    try (Connection conn = dataSource.getConnection();
         PreparedStatement ps = conn.prepareStatement(sql.toString())) {
      for (int i = 0; i < params.size(); i++) {
        ps.setObject(i + 1, params.get(i));
      }
      try (ResultSet rs = ps.executeQuery()) {
        while (rs.next()) {
          list.add(mapTask(rs));
        }
      }
    }
    return List.copyOf(list);
  }

  public List<AuditLogRecord> listAuditTrail(long tenantId, String businessType, long businessId) throws SQLException {
    List<AuditLogRecord> list = new ArrayList<>();
    try (Connection conn = dataSource.getConnection();
         PreparedStatement ps = conn.prepareStatement(
             "SELECT id, tenant_id, operator_id, business_type, business_id, action, reason, trace_id "
                 + "FROM audit_log WHERE tenant_id=? AND business_type=? AND business_id=? ORDER BY id ASC")) {
      ps.setLong(1, tenantId);
      ps.setString(2, businessType);
      ps.setLong(3, businessId);
      try (ResultSet rs = ps.executeQuery()) {
        while (rs.next()) {
          list.add(new AuditLogRecord(
              rs.getLong("id"), rs.getLong("tenant_id"), rs.getObject("operator_id", Long.class),
              rs.getString("business_type"), rs.getLong("business_id"),
              rs.getString("action"), rs.getString("reason"), rs.getString("trace_id")));
        }
      }
    }
    return List.copyOf(list);
  }

  private void appendAudit(
      Connection conn, long tenantId, long operatorId, String businessType,
      long businessId, String action, String reason, String traceId, Instant now) throws SQLException {
    try (PreparedStatement ps = conn.prepareStatement(
        "INSERT INTO audit_log (id, tenant_id, operator_id, business_type, business_id, action, reason, trace_id, created_at) "
            + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)")) {
      ps.setLong(1, idGenerator.getAsLong());
      ps.setLong(2, tenantId);
      ps.setLong(3, operatorId);
      ps.setString(4, businessType);
      ps.setLong(5, businessId);
      ps.setString(6, action);
      ps.setString(7, reason);
      ps.setString(8, traceId);
      ps.setTimestamp(9, Timestamp.from(now));
      ps.executeUpdate();
    }
  }

  private IntegrationTaskRecord findTask(long tenantId, long taskId) throws SQLException {
    StringBuilder sql = new StringBuilder(
        "SELECT id, tenant_id, task_type, business_type, business_id, event_id, status, retry_count, "
            + "last_error_code, last_error_message, manual_required FROM integration_task WHERE id=? AND tenant_id=?");
    List<Object> params = new ArrayList<>();
    params.add(taskId);
    params.add(tenantId);
    appendDataScope(sql, params, tenantId, "owner_user_id");
    try (Connection conn = dataSource.getConnection();
         PreparedStatement ps = conn.prepareStatement(sql.toString())) {
      for (int i = 0; i < params.size(); i++) {
        ps.setObject(i + 1, params.get(i));
      }
      try (ResultSet rs = ps.executeQuery()) {
        if (!rs.next()) {
          throw new BusinessException(CommonErrors.TENANT_ACCESS_DENIED);
        }
        return mapTask(rs);
      }
    }
  }

  private static void appendDataScope(StringBuilder sql, List<Object> params, long tenantId, String ownerColumn) {
    DataScopeContext ds = DataScopeContextHolder.get().orElse(null);
    if (ds != null && ds.tenantId() == tenantId) {
      DataScopeSqlBuilder.SqlPredicate pred =
          DataScopeSqlBuilder.buildScopedPredicate(ds, null, null, ownerColumn, List.of(), List.of());
      sql.append(" AND ").append(pred.sql());
      params.addAll(pred.params());
    }
  }

  private static BusinessException conflictOrDenied(Connection conn, long tenantId, long taskId) throws SQLException {
    try (PreparedStatement ps = conn.prepareStatement("SELECT 1 FROM integration_task WHERE id=? AND tenant_id=?")) {
      ps.setLong(1, taskId);
      ps.setLong(2, tenantId);
      try (ResultSet rs = ps.executeQuery()) {
        return rs.next()
            ? new BusinessException(CommonErrors.TENANT_INVALID_STATE)
            : new BusinessException(CommonErrors.TENANT_ACCESS_DENIED);
      }
    }
  }

  private static IntegrationTaskRecord mapTask(ResultSet rs) throws SQLException {
    return new IntegrationTaskRecord(
        rs.getLong("id"), rs.getLong("tenant_id"), rs.getString("task_type"),
        rs.getString("business_type"), rs.getObject("business_id", Long.class),
        rs.getString("event_id"), rs.getString("status"), rs.getInt("retry_count"),
        rs.getString("last_error_code"), rs.getString("last_error_message"),
        rs.getInt("manual_required") == 1);
  }
}
