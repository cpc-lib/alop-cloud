package com.company.alop.ap.infrastructure.persistence.repository;

import java.math.BigDecimal;
import java.sql.Date;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.Map;
import org.apache.ibatis.exceptions.PersistenceException;

/** Case-insensitive JDBC/MyBatis row readers and constraint helpers for AP domain repositories. */
final class ApRowMapper {
  private ApRowMapper() {}

  static Object get(Map<String, Object> row, String lowerKey) {
    if (row.containsKey(lowerKey)) {
      return row.get(lowerKey);
    }
    String upperKey = lowerKey.toUpperCase(java.util.Locale.ROOT);
    if (row.containsKey(upperKey)) {
      return row.get(upperKey);
    }
    for (Map.Entry<String, Object> entry : row.entrySet()) {
      if (entry.getKey() != null && entry.getKey().equalsIgnoreCase(lowerKey)) {
        return entry.getValue();
      }
    }
    return null;
  }

  static long asLong(Map<String, Object> row, String key) {
    Object v = get(row, key);
    if (v instanceof Number n) {
      return n.longValue();
    }
    return Long.parseLong(String.valueOf(v));
  }

  static int asInt(Map<String, Object> row, String key) {
    Object v = get(row, key);
    if (v instanceof Number n) {
      return n.intValue();
    }
    return Integer.parseInt(String.valueOf(v));
  }

  static boolean asBoolean(Map<String, Object> row, String key) {
    Object v = get(row, key);
    if (v instanceof Boolean b) {
      return b;
    }
    if (v instanceof Number n) {
      return n.intValue() != 0;
    }
    return Boolean.parseBoolean(String.valueOf(v));
  }

  static String asString(Map<String, Object> row, String key) {
    Object v = get(row, key);
    return v == null ? null : String.valueOf(v).trim();
  }

  static BigDecimal asBigDecimal(Map<String, Object> row, String key) {
    Object v = get(row, key);
    if (v instanceof BigDecimal bd) {
      return bd;
    }
    return new BigDecimal(String.valueOf(v));
  }

  static LocalDate asLocalDate(Map<String, Object> row, String key) {
    Object v = get(row, key);
    if (v instanceof LocalDate ld) {
      return ld;
    }
    if (v instanceof Date d) {
      return d.toLocalDate();
    }
    if (v instanceof LocalDateTime ldt) {
      return ldt.toLocalDate();
    }
    return LocalDate.parse(String.valueOf(v));
  }

  static Instant asInstant(Map<String, Object> row, String key) {
    Object v = get(row, key);
    if (v == null) {
      return null;
    }
    if (v instanceof Instant instant) {
      return instant;
    }
    if (v instanceof Timestamp ts) {
      return ts.toLocalDateTime().toInstant(ZoneOffset.UTC);
    }
    if (v instanceof LocalDateTime ldt) {
      return ldt.toInstant(ZoneOffset.UTC);
    }
    return Instant.parse(String.valueOf(v));
  }

  static LocalDateTime toUtc(Instant instant) {
    return instant == null ? null : LocalDateTime.ofInstant(instant, ZoneOffset.UTC);
  }

  static boolean isUniqueConstraintViolation(PersistenceException ex) {
    Throwable cause = ex;
    while (cause != null) {
      if (cause instanceof SQLException sqlEx) {
        String state = sqlEx.getSQLState();
        if (state != null && state.startsWith("23")) {
          return true;
        }
      }
      cause = cause.getCause();
    }
    return false;
  }
}
