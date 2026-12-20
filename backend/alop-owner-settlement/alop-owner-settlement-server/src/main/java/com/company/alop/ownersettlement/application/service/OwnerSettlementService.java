package com.company.alop.ownersettlement.application.service;

import com.company.alop.framework.common.error.BusinessException;
import com.company.alop.framework.common.error.CommonErrors;
import com.company.alop.framework.mybatis.MybatisSqlSessionFactoryHelper;
import com.company.alop.ownersettlement.infrastructure.persistence.mapper.OwnerSettlementMapper;
import java.math.BigDecimal;
import java.sql.Date;
import java.sql.SQLException;
import java.time.Clock;
import java.time.LocalDate;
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
 * Lock-free, optimistic-CAS MyBatis-Plus + XML Owner Settlement service (OWN-001).
 */
public class OwnerSettlementService {

  private final SqlSessionFactory sqlSessionFactory;
  private final LongSupplier idGenerator;
  private final Clock clock;

  public record PropertyOwnerView(
      long id, long tenantId, String ownerNo, String ownerType, String ownerName,
      String taxNo, String status, int version) {}

  public record OwnerSettlementBatchView(
      long id, long tenantId, String batchNo, long ownerId, LocalDate periodStart, LocalDate periodEnd,
      BigDecimal grossEligibleAmount, BigDecimal deductionAmount, BigDecimal payableAmount,
      String currency, String status, int version) {}

  public OwnerSettlementService(DataSource dataSource, LongSupplier idGenerator, Clock clock) {
    this(MybatisSqlSessionFactoryHelper.build(
        Objects.requireNonNull(dataSource, "dataSource must not be null"),
        List.of(OwnerSettlementMapper.class),
        List.of("mapper/OwnerSettlementMapper.xml")), idGenerator, clock);
  }

  public OwnerSettlementService(SqlSessionFactory sqlSessionFactory, LongSupplier idGenerator, Clock clock) {
    this.sqlSessionFactory = Objects.requireNonNull(sqlSessionFactory, "sqlSessionFactory must not be null");
    this.idGenerator = Objects.requireNonNull(idGenerator, "idGenerator must not be null");
    this.clock = Objects.requireNonNull(clock, "clock must not be null");
  }

  public long createBatch(
      long tenantId, String batchNo, long ownerId, LocalDate periodStart, LocalDate periodEnd,
      BigDecimal grossAmount, BigDecimal deductionAmount, String currency) throws SQLException {
    long id = idGenerator.getAsLong();
    LocalDateTime now = LocalDateTime.ofInstant(clock.instant(), ZoneOffset.UTC);
    BigDecimal payable = grossAmount.subtract(deductionAmount);
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      session.getMapper(OwnerSettlementMapper.class).insertBatch(
          id, tenantId, batchNo, ownerId, periodStart, periodEnd, grossAmount, deductionAmount, payable, currency, now);
    }
    return id;
  }

  public void approveBatch(long tenantId, long batchId, int expectedVersion) throws SQLException {
    LocalDateTime now = LocalDateTime.ofInstant(clock.instant(), ZoneOffset.UTC);
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      if (session.getMapper(OwnerSettlementMapper.class)
          .approveBatchCas(tenantId, batchId, expectedVersion, now) != 1) {
        throw new BusinessException(CommonErrors.OPTIMISTIC_LOCK_CONFLICT);
      }
    }
  }

  public String findBatchStatus(long tenantId, long batchId) throws SQLException {
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      return session.getMapper(OwnerSettlementMapper.class).findBatchStatus(tenantId, batchId);
    }
  }

  public List<PropertyOwnerView> listPropertyOwners(long tenantId) throws SQLException {
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      return session.getMapper(OwnerSettlementMapper.class).listPropertyOwners(tenantId).stream()
          .map(r -> new PropertyOwnerView(
              ((Number) col(r, "id")).longValue(),
              ((Number) col(r, "tenant_id")).longValue(),
              (String) col(r, "owner_no"),
              (String) col(r, "owner_type"),
              (String) col(r, "owner_name"),
              (String) col(r, "tax_no"),
              (String) col(r, "status"),
              ((Number) col(r, "version")).intValue()))
          .toList();
    }
  }

  public PropertyOwnerView createPropertyOwner(
      long tenantId, String ownerNo, String ownerType, String ownerName, String taxNo) throws SQLException {
    if (ownerType == null || ownerType.isBlank() || ownerName == null || ownerName.isBlank()) {
      throw new IllegalArgumentException("ownerType and ownerName must not be blank");
    }
    long id = idGenerator.getAsLong();
    String resolvedNo = (ownerNo == null || ownerNo.isBlank()) ? "OWN-" + id : ownerNo.trim();
    LocalDateTime now = LocalDateTime.ofInstant(clock.instant(), ZoneOffset.UTC);
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      session.getMapper(OwnerSettlementMapper.class).insertPropertyOwner(
          id, tenantId, resolvedNo, ownerType.trim(), ownerName.trim(), taxNo, now);
    }
    return new PropertyOwnerView(id, tenantId, resolvedNo, ownerType.trim(), ownerName.trim(), taxNo, "ACTIVE", 0);
  }

  public List<OwnerSettlementBatchView> listSettlementBatches(long tenantId, Long ownerId, String status)
      throws SQLException {
    String cleanStatus = (status != null && !status.isBlank()) ? status.trim() : null;
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      return session.getMapper(OwnerSettlementMapper.class)
          .listSettlementBatches(tenantId, ownerId, cleanStatus).stream()
          .map(r -> new OwnerSettlementBatchView(
              ((Number) col(r, "id")).longValue(),
              ((Number) col(r, "tenant_id")).longValue(),
              (String) col(r, "batch_no"),
              ((Number) col(r, "owner_id")).longValue(),
              toLocalDate(col(r, "period_start")),
              toLocalDate(col(r, "period_end")),
              toBigDecimal(col(r, "gross_eligible_amount")),
              toBigDecimal(col(r, "deduction_amount")),
              toBigDecimal(col(r, "payable_amount")),
              (String) col(r, "currency"),
              (String) col(r, "status"),
              ((Number) col(r, "version")).intValue()))
          .toList();
    }
  }

  public OwnerSettlementBatchView createSettlementBatch(
      long tenantId, String batchNo, long ownerId, LocalDate periodStart, LocalDate periodEnd,
      BigDecimal grossAmount, BigDecimal deductionAmount, String currency) throws SQLException {
    if (periodStart == null || periodEnd == null || currency == null || currency.isBlank()) {
      throw new IllegalArgumentException("periodStart, periodEnd, currency are required");
    }
    BigDecimal resolvedGross = grossAmount != null ? grossAmount : BigDecimal.ZERO;
    BigDecimal resolvedDeduction = deductionAmount != null ? deductionAmount : BigDecimal.ZERO;
    String resolvedCurrency = currency.trim().toUpperCase(Locale.ROOT);
    String resolvedNo = (batchNo == null || batchNo.isBlank())
        ? "OSB-" + idGenerator.getAsLong() : batchNo.trim();
    long id = createBatch(tenantId, resolvedNo, ownerId, periodStart, periodEnd,
        resolvedGross, resolvedDeduction, resolvedCurrency);
    return new OwnerSettlementBatchView(
        id, tenantId, resolvedNo, ownerId, periodStart, periodEnd,
        resolvedGross, resolvedDeduction, resolvedGross.subtract(resolvedDeduction),
        resolvedCurrency, "DRAFT", 0);
  }

  private static LocalDate toLocalDate(Object val) {
    if (val instanceof LocalDate ld) return ld;
    if (val instanceof Date d) return d.toLocalDate();
    return LocalDate.parse(val.toString());
  }

  private static BigDecimal toBigDecimal(Object val) {
    if (val instanceof BigDecimal bd) return bd;
    return val == null ? BigDecimal.ZERO : new BigDecimal(val.toString());
  }

  private static Object col(Map<String, Object> row, String key) {
    return row.containsKey(key) ? row.get(key) : row.get(key.toUpperCase(Locale.ROOT));
  }
}
