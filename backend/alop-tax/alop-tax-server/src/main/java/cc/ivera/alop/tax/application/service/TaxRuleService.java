package cc.ivera.alop.tax.application.service;

import cc.ivera.alop.framework.audit.AuditLogEntry;
import cc.ivera.alop.framework.audit.JdbcAuditLogWriter;
import cc.ivera.alop.framework.common.error.BusinessException;
import cc.ivera.alop.framework.common.error.CommonErrors;
import cc.ivera.alop.framework.common.error.ErrorDefinition;
import cc.ivera.alop.framework.mybatis.MybatisSqlSessionFactoryHelper;
import cc.ivera.alop.tax.infrastructure.persistence.entity.TaxRuleRowEntity;
import cc.ivera.alop.tax.infrastructure.persistence.mapper.TaxMapper;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.SQLException;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.function.LongSupplier;
import javax.sql.DataSource;
import org.apache.ibatis.session.SqlSession;
import org.apache.ibatis.session.SqlSessionFactory;

/**
 * Lock-free MyBatis-Plus + XML Tax Rule service enforcing TAX-001 (effective-date tax rate snapshot lookup).
 */
public class TaxRuleService {

  private final SqlSessionFactory sqlSessionFactory;
  private final LongSupplier idGenerator;
  private final Clock clock;
  private final JdbcAuditLogWriter auditLogWriter;

  public static final ErrorDefinition TAX_RULE_NOT_FOUND =
      new ErrorDefinition("TAX_RULE_NOT_FOUND", 404, false, "Tax rule not found");

  public record TaxRuleRecord(
      long id, long tenantId, String jurisdictionCode, String taxCategoryCode,
      String taxMode, BigDecimal taxRate, Instant effectiveFrom, Instant effectiveTo,
      int versionNo, String status) {
  }

  public record TaxCalculationResult(
      String jurisdictionCode, String taxCategoryCode, String taxMode, BigDecimal taxRate,
      String currency, BigDecimal netAmount, BigDecimal taxAmount, BigDecimal grossAmount) {
  }

  public TaxRuleService(DataSource dataSource, LongSupplier idGenerator, Clock clock) {
    this(dataSource, idGenerator, clock, null);
  }

  public TaxRuleService(
      DataSource dataSource, LongSupplier idGenerator, Clock clock, JdbcAuditLogWriter auditLogWriter) {
    this(MybatisSqlSessionFactoryHelper.build(
        Objects.requireNonNull(dataSource, "dataSource must not be null"),
        List.of(TaxMapper.class),
        List.of("mapper/TaxMapper.xml")), idGenerator, clock, auditLogWriter);
  }

  public TaxRuleService(
      SqlSessionFactory sqlSessionFactory, LongSupplier idGenerator, Clock clock, JdbcAuditLogWriter auditLogWriter) {
    this.sqlSessionFactory = Objects.requireNonNull(sqlSessionFactory, "sqlSessionFactory must not be null");
    this.idGenerator = Objects.requireNonNull(idGenerator, "idGenerator must not be null");
    this.clock = Objects.requireNonNull(clock, "clock must not be null");
    this.auditLogWriter = auditLogWriter;
  }

  public long publishRule(
      long tenantId, String jurisdictionCode, String taxCategoryCode, String taxMode,
      BigDecimal taxRate, Instant effectiveFrom, Instant effectiveTo, int versionNo) throws SQLException {
    long id = idGenerator.getAsLong();
    Instant now = clock.instant();
    try (SqlSession session = sqlSessionFactory.openSession(false)) {
      try {
        session.getMapper(TaxMapper.class).insertRule(
            id, tenantId, jurisdictionCode, taxCategoryCode, taxMode, taxRate,
            toUtc(effectiveFrom), toUtc(effectiveTo), versionNo, "ACTIVE", toUtc(now));
        if (auditLogWriter != null) {
          auditLogWriter.append(session.getConnection(), AuditLogEntry.simple(
              tenantId, null, "TAX_RULE", id, "PUBLISH",
              null,
              "{\"jurisdiction\":\"" + escJson(jurisdictionCode)
                  + "\",\"category\":\"" + escJson(taxCategoryCode)
                  + "\",\"taxRate\":\"" + taxRate.toPlainString()
                  + "\",\"versionNo\":" + versionNo + ",\"status\":\"ACTIVE\"}",
              "tax rule published", null, now));
        }
        session.commit();
      } catch (SQLException | RuntimeException | Error ex) {
        session.rollback();
        throw ex;
      }
    }
    return id;
  }

  public Optional<BigDecimal> resolveEffectiveRate(
      long tenantId, String jurisdictionCode, String taxCategoryCode, Instant asOf) throws SQLException {
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      return Optional.ofNullable(session.getMapper(TaxMapper.class)
          .resolveEffectiveRate(tenantId, jurisdictionCode, taxCategoryCode, toUtc(asOf)));
    }
  }

  public List<TaxRuleRecord> listRules(long tenantId, String category, String status) throws SQLException {
    String cleanCategory = (category != null && !category.isBlank()) ? category.trim() : null;
    String cleanStatus = (status != null && !status.isBlank()) ? status.trim() : null;
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      return session.getMapper(TaxMapper.class).listRules(tenantId, cleanCategory, cleanStatus).stream()
          .map(r -> new TaxRuleRecord(
              r.getId(),
              r.getTenantId(),
              r.getJurisdictionCode(),
              r.getTaxCategoryCode(),
              r.getTaxMode(),
              r.getTaxRate() == null ? BigDecimal.ZERO : r.getTaxRate(),
              toInstant(r.getEffectiveFrom()),
              toInstant(r.getEffectiveTo()),
              r.getVersionNo() == null ? 0 : r.getVersionNo(),
              r.getStatus()))
          .toList();
    }
  }

  public TaxRuleRecord createDraftRule(
      long tenantId, String jurisdictionCode, String taxCategoryCode, String taxMode,
      BigDecimal taxRate, Instant effectiveFrom, Instant effectiveTo) throws SQLException {
    if (jurisdictionCode == null || jurisdictionCode.isBlank()
        || taxCategoryCode == null || taxCategoryCode.isBlank()
        || taxMode == null || taxMode.isBlank() || taxRate == null) {
      throw new IllegalArgumentException("Missing required tax rule fields");
    }
    Instant effFrom = effectiveFrom != null ? effectiveFrom : clock.instant();
    Instant now = clock.instant();
    String cleanJuris = jurisdictionCode.trim();
    String cleanCat = taxCategoryCode.trim();
    String cleanMode = taxMode.trim();
    for (int attempt = 0; attempt < 3; attempt++) {
      long id = idGenerator.getAsLong();
      try (SqlSession session = sqlSessionFactory.openSession(false)) {
        try {
          TaxMapper mapper = session.getMapper(TaxMapper.class);
          int nextVersion = mapper.nextRuleVersionNo(tenantId, cleanJuris, cleanCat);
          mapper.insertRule(
              id, tenantId, cleanJuris, cleanCat, cleanMode, taxRate,
              toUtc(effFrom), toUtc(effectiveTo), nextVersion, "DRAFT", toUtc(now));
          session.commit();
          return new TaxRuleRecord(
              id, tenantId, cleanJuris, cleanCat, cleanMode, taxRate, effFrom, effectiveTo, nextVersion, "DRAFT");
        } catch (RuntimeException ex) {
          session.rollback();
          if (isDuplicateKey(ex) && attempt < 2) {
            continue;
          }
          if (isDuplicateKey(ex)) {
            throw new BusinessException(CommonErrors.OPTIMISTIC_LOCK_CONFLICT);
          }
          throw ex;
        }
      }
    }
    throw new BusinessException(CommonErrors.OPTIMISTIC_LOCK_CONFLICT);
  }

  public TaxRuleRecord publishDraftRule(long tenantId, long ruleId, Integer expectedVersion) throws SQLException {
    try (SqlSession session = sqlSessionFactory.openSession(false)) {
      TaxMapper mapper = session.getMapper(TaxMapper.class);
      TaxRuleRowEntity row = mapper.findRuleVersionAndStatus(tenantId, ruleId);
      if (row == null) {
        session.rollback();
        throw new BusinessException(TAX_RULE_NOT_FOUND);
      }
      int currentVersion = row.getVersionNo() == null ? 0 : row.getVersionNo();
      String currentStatus = row.getStatus();
      if (!"DRAFT".equals(currentStatus)) {
        session.rollback();
        throw new BusinessException(CommonErrors.OPTIMISTIC_LOCK_CONFLICT);
      }
      int matchVersion = (expectedVersion != null && expectedVersion > 0) ? expectedVersion : currentVersion;
      Instant now = clock.instant();
      try {
        if (mapper.publishDraftRuleCas(tenantId, ruleId, matchVersion, toUtc(now)) != 1) {
          throw new BusinessException(CommonErrors.OPTIMISTIC_LOCK_CONFLICT);
        }
        if (auditLogWriter != null) {
          auditLogWriter.append(session.getConnection(), AuditLogEntry.simple(
              tenantId, null, "TAX_RULE", ruleId, "PUBLISH_DRAFT",
              "{\"status\":\"DRAFT\",\"versionNo\":" + matchVersion + "}",
              "{\"status\":\"ACTIVE\",\"versionNo\":" + matchVersion + "}",
              "draft tax rule published", null, now));
        }
        session.commit();
      } catch (SQLException | RuntimeException | Error ex) {
        session.rollback();
        throw ex;
      }
    }
    return listRules(tenantId, null, null).stream()
        .filter(r -> r.id() == ruleId)
        .findFirst()
        .orElseThrow(() -> new BusinessException(TAX_RULE_NOT_FOUND));
  }

  public TaxCalculationResult calculateTax(
      long tenantId, String jurisdictionCode, String taxCategoryCode, Instant businessTime,
      BigDecimal amount, String currency, String amountMode) throws SQLException {
    if (taxCategoryCode == null || taxCategoryCode.isBlank() || amount == null || currency == null || currency.isBlank()) {
      throw new IllegalArgumentException("Missing required tax calculation parameters");
    }
    String jurisdiction = (jurisdictionCode == null || jurisdictionCode.isBlank()) ? "CN" : jurisdictionCode.trim();
    Instant asOf = businessTime != null ? businessTime : clock.instant();
    BigDecimal rate = resolveEffectiveRate(tenantId, jurisdiction, taxCategoryCode.trim(), asOf)
        .orElseThrow(() -> new BusinessException(TAX_RULE_NOT_FOUND));
    boolean grossInput = "GROSS".equalsIgnoreCase(amountMode) || "TAX_INCLUSIVE".equalsIgnoreCase(amountMode);
    BigDecimal scaledAmount = amount.setScale(2, RoundingMode.HALF_UP);
    BigDecimal net;
    BigDecimal tax;
    BigDecimal gross;
    if (grossInput) {
      gross = scaledAmount;
      net = gross.divide(BigDecimal.ONE.add(rate), 2, RoundingMode.HALF_UP);
      tax = gross.subtract(net);
    } else {
      net = scaledAmount;
      tax = net.multiply(rate).setScale(2, RoundingMode.HALF_UP);
      gross = net.add(tax);
    }
    return new TaxCalculationResult(
        jurisdiction, taxCategoryCode.trim(), grossInput ? "TAX_INCLUSIVE" : "TAX_EXCLUSIVE",
        rate, currency.trim().toUpperCase(Locale.ROOT), net, tax, gross);
  }

  private static String escJson(String raw) {
    return raw == null ? "" : raw.replace("\\", "\\\\").replace("\"", "\\\"");
  }

  private static LocalDateTime toUtc(Instant instant) {
    return instant == null ? null : LocalDateTime.ofInstant(instant, ZoneOffset.UTC);
  }

  private static Instant toInstant(LocalDateTime ldt) {
    return ldt == null ? null : ldt.toInstant(ZoneOffset.UTC);
  }

  private static boolean isDuplicateKey(Throwable ex) {
    Throwable cur = ex;
    while (cur != null) {
      if (cur instanceof SQLException sqlEx) {
        String state = sqlEx.getSQLState();
        int code = sqlEx.getErrorCode();
        if ("23000".equals(state) || "23505".equals(state) || code == 1062 || code == 23505) {
          return true;
        }
      }
      String msg = cur.getMessage();
      if (msg != null && (msg.contains("Duplicate entry") || msg.contains("Unique index")
          || msg.contains("UNIQUE constraint") || msg.contains("23505"))) {
        return true;
      }
      cur = cur.getCause();
    }
    return false;
  }
}
