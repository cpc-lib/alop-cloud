package cc.ivera.alop.ownersettlement.infrastructure.persistence.repository;

import cc.ivera.alop.framework.mybatis.MybatisSqlSessionFactoryHelper;
import cc.ivera.alop.ownersettlement.domain.model.MoneyAmount;
import cc.ivera.alop.ownersettlement.domain.model.SourceReference;
import cc.ivera.alop.ownersettlement.infrastructure.persistence.mapper.OwnerSettlementDomainMapper;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Objects;
import java.util.function.Function;
import javax.sql.DataSource;
import org.apache.ibatis.session.SqlSession;
import org.apache.ibatis.session.SqlSessionFactory;

/** Shared MyBatis-Plus session, type conversion, and JSON helpers for owner-settlement repositories. */
final class OwnerSettlementPersistenceSupport {

  static final String XML_PATH = "mapper/OwnerSettlementDomainMapper.xml";
  static final String STATEMENT_MARKER_SOURCE_TYPE = "OWNER_STATEMENT";
  static final String BATCH_META_SOURCE_TYPE = "_BATCH_META";
  static final ObjectMapper JSON = new ObjectMapper();

  private OwnerSettlementPersistenceSupport() {}

  static SqlSessionFactory buildFactory(DataSource dataSource) {
    return MybatisSqlSessionFactoryHelper.build(
        Objects.requireNonNull(dataSource, "dataSource must not be null"),
        List.of(OwnerSettlementDomainMapper.class),
        List.of(XML_PATH));
  }

  static <T> T read(SqlSessionFactory factory, Function<OwnerSettlementDomainMapper, T> fn) {
    try (SqlSession session = factory.openSession(true)) {
      return fn.apply(session.getMapper(OwnerSettlementDomainMapper.class));
    }
  }

  static <T> T write(SqlSessionFactory factory, Function<OwnerSettlementDomainMapper, T> fn) {
    try (SqlSession session = factory.openSession(false)) {
      try {
        T result = fn.apply(session.getMapper(OwnerSettlementDomainMapper.class));
        session.commit();
        return result;
      } catch (RuntimeException | Error ex) {
        session.rollback();
        throw ex;
      }
    }
  }

  static MoneyAmount asMoney(BigDecimal val) {
    return val == null ? MoneyAmount.ZERO : MoneyAmount.of(val);
  }

  static LocalDate toLocalDate(LocalDateTime ldt) {
    return ldt == null ? null : ldt.toLocalDate();
  }

  static Instant toInstant(LocalDateTime ldt) {
    return ldt == null ? null : ldt.toInstant(ZoneOffset.UTC);
  }

  static LocalDateTime toDateTime(Instant instant) {
    return instant == null ? null : LocalDateTime.ofInstant(instant, ZoneOffset.UTC);
  }

  static LocalDateTime toStartOfDay(LocalDate date) {
    return date == null ? null : date.atStartOfDay();
  }

  static String unwrapJsonText(String raw) {
    if (raw == null) {
      return "{}";
    }
    String trimmed = raw.trim();
    if (trimmed.isEmpty()) {
      return "{}";
    }
    // H2 MySQL-mode may return a JSON string literal wrapped in outer quotes when bound as VARCHAR.
    if (trimmed.startsWith("\"") && trimmed.endsWith("\"")) {
      try {
        JsonNode unwrapped = JSON.readTree(trimmed);
        if (unwrapped.isTextual()) {
          return unwrapped.asText();
        }
      } catch (JsonProcessingException ignored) {
        // return raw trimmed value
      }
    }
    return trimmed;
  }

  static String toJson(Object value) {
    try {
      return JSON.writeValueAsString(value);
    } catch (JsonProcessingException ex) {
      throw new IllegalStateException("Failed to serialize JSON payload", ex);
    }
  }

  static JsonNode readJson(String json) {
    try {
      return JSON.readTree(json == null || json.isBlank() ? "{}" : json);
    } catch (JsonProcessingException ex) {
      throw new IllegalStateException("Failed to parse JSON payload: " + json, ex);
    }
  }

  static long toNumericSourceId(SourceReference ref) {
    String raw = ref.sourceId();
    try {
      long parsed = Long.parseLong(raw);
      if (parsed > 0) {
        return parsed;
      }
    } catch (NumberFormatException ignored) {
      // fall through to deterministic positive FNV-1a hash
    }
    long hash = 1469598103934665603L;
    String key = ref.canonicalKey();
    for (int i = 0; i < key.length(); i++) {
      hash ^= key.charAt(i);
      hash *= 1099511628211L;
    }
    long positive = hash & Long.MAX_VALUE;
    return positive == 0 ? 1L : positive;
  }
}
