package com.company.alop.integration.infrastructure.persistence.repository;

import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Map;

/** Internal helper for type-safe extraction from MyBatis LinkedHashMap rows (MySQL/H2). */
final class IntegrationRowMapper {

  private IntegrationRowMapper() {
  }

  static long asLong(Map<String, Object> row, String key) {
    Object value = get(row, key);
    if (value instanceof Number number) {
      return number.longValue();
    }
    throw new IllegalStateException("Expected numeric column '" + key + "' but got: " + value);
  }

  static int asInt(Map<String, Object> row, String key) {
    Object value = get(row, key);
    if (value instanceof Number number) {
      return number.intValue();
    }
    throw new IllegalStateException("Expected integer column '" + key + "' but got: " + value);
  }

  static boolean asBoolean(Map<String, Object> row, String key) {
    Object value = get(row, key);
    if (value instanceof Boolean b) {
      return b;
    }
    if (value instanceof Number number) {
      return number.intValue() != 0;
    }
    throw new IllegalStateException("Expected boolean/tinyint column '" + key + "' but got: " + value);
  }

  static String asString(Map<String, Object> row, String key) {
    Object value = get(row, key);
    return value == null ? null : value.toString();
  }

  static LocalDateTime toUtcDateTime(Instant instant) {
    return instant == null ? null : LocalDateTime.ofInstant(instant, ZoneOffset.UTC);
  }

  static Instant asInstant(Map<String, Object> row, String key) {
    Object value = get(row, key);
    if (value == null) {
      return null;
    }
    if (value instanceof Timestamp ts) {
      return ts.toLocalDateTime().toInstant(ZoneOffset.UTC);
    }
    if (value instanceof LocalDateTime ldt) {
      return ldt.toInstant(ZoneOffset.UTC);
    }
    if (value instanceof OffsetDateTime odt) {
      return odt.toInstant();
    }
    if (value instanceof Instant instant) {
      return instant;
    }
    throw new IllegalStateException("Expected timestamp column '" + key + "' but got: " + value.getClass());
  }

  private static Object get(Map<String, Object> row, String key) {
    if (row.containsKey(key)) {
      return row.get(key);
    }
    return row.get(key.toUpperCase());
  }
}
