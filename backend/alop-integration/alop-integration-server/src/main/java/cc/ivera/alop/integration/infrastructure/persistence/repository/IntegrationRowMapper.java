package cc.ivera.alop.integration.infrastructure.persistence.repository;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;

/** Internal helper for UTC timestamp conversion in MyBatis repositories. */
final class IntegrationRowMapper {

  private IntegrationRowMapper() {
  }

  static LocalDateTime toUtcDateTime(Instant instant) {
    return instant == null ? null : LocalDateTime.ofInstant(instant, ZoneOffset.UTC);
  }

  static Instant toInstant(LocalDateTime value) {
    return value == null ? null : value.toInstant(ZoneOffset.UTC);
  }
}
