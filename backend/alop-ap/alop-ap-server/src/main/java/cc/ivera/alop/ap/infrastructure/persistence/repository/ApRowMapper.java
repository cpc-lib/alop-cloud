package cc.ivera.alop.ap.infrastructure.persistence.repository;

import java.sql.SQLException;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import org.apache.ibatis.exceptions.PersistenceException;

/** Timestamp conversion and SQL constraint helpers for AP domain repositories. */
final class ApRowMapper {
  private ApRowMapper() {}

  static Instant toInstant(LocalDateTime ldt) {
    return ldt == null ? null : ldt.toInstant(ZoneOffset.UTC);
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
