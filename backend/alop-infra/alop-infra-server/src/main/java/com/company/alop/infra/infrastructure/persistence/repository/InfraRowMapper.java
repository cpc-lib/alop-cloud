package com.company.alop.infra.infrastructure.persistence.repository;

import com.company.alop.infra.infrastructure.persistence.entity.AuditLogEntity;
import com.company.alop.infra.infrastructure.persistence.entity.IntegrationTaskEntity;
import com.company.alop.infra.infrastructure.persistence.entity.JobMetaEntity;
import java.sql.SQLException;
import java.sql.SQLIntegrityConstraintViolationException;
import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.util.Locale;
import java.util.Map;

/** Shared row-mapping and SQL error helpers for MyBatis {@code alop-infra} repositories. */
final class InfraRowMapper {

  private InfraRowMapper() {
  }

  static AuditLogEntity toAuditLogEntity(Map<String, Object> row) {
    return new AuditLogEntity(
        asLong(col(row, "id")),
        asLong(col(row, "tenant_id")),
        asLong(col(row, "actor_id")),
        asString(col(row, "category")),
        asString(col(row, "action")),
        asString(col(row, "resource_type")),
        asString(col(row, "resource_id")),
        asString(col(row, "before_digest")),
        asString(col(row, "after_digest")),
        asString(col(row, "trace_id")),
        asBoolean(col(row, "immutable")),
        asLocalDateTime(col(row, "occurred_at")));
  }

  static IntegrationTaskEntity toIntegrationTaskEntity(Map<String, Object> row) {
    return new IntegrationTaskEntity(
        asLong(col(row, "id")),
        asLong(col(row, "tenant_id")),
        asString(col(row, "task_type")),
        asString(col(row, "business_ref")),
        asString(col(row, "status")),
        asInt(col(row, "retry_count")),
        asInt(col(row, "max_retries")),
        asLocalDateTime(col(row, "next_retry_at")),
        asString(col(row, "last_error_code")),
        asString(col(row, "last_error_message")),
        asNullableLong(col(row, "owner_id")),
        asString(col(row, "resolution_note")),
        asInt(col(row, "version")),
        asLocalDateTime(col(row, "created_at")),
        asLocalDateTime(col(row, "updated_at")));
  }

  static JobMetaEntity toJobMetaEntity(Map<String, Object> row) {
    return new JobMetaEntity(
        asLong(col(row, "id")),
        asLong(col(row, "tenant_id")),
        asString(col(row, "job_name")),
        asString(col(row, "cron_expression")),
        asString(col(row, "owner_service")),
        asString(col(row, "status")),
        asLocalDateTime(col(row, "last_run_at")),
        asString(col(row, "last_run_status")),
        asLocalDateTime(col(row, "next_run_at")),
        asInt(col(row, "version")),
        asLocalDateTime(col(row, "updated_at")));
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

  private static Object col(Map<String, Object> row, String key) {
    return row.containsKey(key) ? row.get(key) : row.get(key.toUpperCase(Locale.ROOT));
  }

  private static long asLong(Object value) {
    return ((Number) value).longValue();
  }

  private static Long asNullableLong(Object value) {
    return value == null ? null : ((Number) value).longValue();
  }

  private static int asInt(Object value) {
    return ((Number) value).intValue();
  }

  private static String asString(Object value) {
    return value == null ? null : value.toString();
  }

  private static boolean asBoolean(Object value) {
    if (value instanceof Boolean b) {
      return b;
    }
    if (value instanceof Number n) {
      return n.intValue() != 0;
    }
    return Boolean.parseBoolean(String.valueOf(value));
  }

  private static LocalDateTime asLocalDateTime(Object value) {
    if (value == null) {
      return null;
    }
    if (value instanceof LocalDateTime ldt) {
      return ldt;
    }
    if (value instanceof Timestamp ts) {
      return ts.toLocalDateTime();
    }
    throw new IllegalStateException("Unexpected timestamp value type: " + value.getClass().getName());
  }
}
