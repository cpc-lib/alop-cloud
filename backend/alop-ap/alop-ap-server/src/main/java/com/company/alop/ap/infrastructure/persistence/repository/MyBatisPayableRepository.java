package com.company.alop.ap.infrastructure.persistence.repository;

import com.company.alop.ap.api.enums.PayableStatus;
import com.company.alop.ap.domain.model.Money;
import com.company.alop.ap.domain.payable.Payable;
import com.company.alop.ap.domain.repository.PayableRepository;
import com.company.alop.ap.infrastructure.persistence.mapper.ApDomainMapper;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import org.apache.ibatis.exceptions.PersistenceException;
import org.apache.ibatis.session.SqlSession;
import org.apache.ibatis.session.SqlSessionFactory;

/** MyBatis-Plus XML backed, tenant-isolated optimistic-CAS {@link PayableRepository}. */
public class MyBatisPayableRepository implements PayableRepository {
  private final SqlSessionFactory sqlSessionFactory;
  private final Clock clock;

  public MyBatisPayableRepository(SqlSessionFactory sqlSessionFactory) {
    this(sqlSessionFactory, Clock.systemUTC());
  }

  public MyBatisPayableRepository(SqlSessionFactory sqlSessionFactory, Clock clock) {
    this.sqlSessionFactory = Objects.requireNonNull(sqlSessionFactory, "sqlSessionFactory must not be null");
    this.clock = Objects.requireNonNull(clock, "clock must not be null");
  }

  @Override
  public Optional<Payable> findById(long tenantId, long payableId) {
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      Map<String, Object> row = session.getMapper(ApDomainMapper.class).findPayableById(tenantId, payableId);
      return row == null ? Optional.empty() : Optional.of(toDomain(row));
    }
  }

  @Override
  public Optional<Payable> findBySource(long tenantId, String sourceType, long sourceId) {
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      Map<String, Object> row = session.getMapper(ApDomainMapper.class)
          .findPayableBySource(tenantId, sourceType, sourceId);
      return row == null ? Optional.empty() : Optional.of(toDomain(row));
    }
  }

  @Override
  public boolean save(Payable payable, int expectedVersion) {
    Objects.requireNonNull(payable, "payable must not be null");
    LocalDateTime now = ApRowMapper.toUtc(clock.instant());
    try (SqlSession session = sqlSessionFactory.openSession(false)) {
      ApDomainMapper mapper = session.getMapper(ApDomainMapper.class);
      int updated = mapper.updatePayableCas(
          payable.tenantId(),
          payable.id(),
          expectedVersion,
          payable.adjustmentAmount().amount(),
          payable.payableAmount().amount(),
          payable.paidAmount().amount(),
          payable.outstandingAmount().amount(),
          payable.status().name(),
          now);
      if (updated == 1) {
        session.commit();
        return true;
      }
      if (expectedVersion != 0) {
        session.rollback();
        return false;
      }
      if (mapper.findPayableVersion(payable.tenantId(), payable.id()) != null) {
        session.rollback();
        return false;
      }
      try {
        mapper.insertPayable(
            payable.id(),
            payable.tenantId(),
            payable.payableNo(),
            payable.supplierId(),
            payable.sourceType(),
            payable.sourceId(),
            payable.originalAmount().currency(),
            payable.originalAmount().amount(),
            payable.adjustmentAmount().amount(),
            payable.payableAmount().amount(),
            payable.paidAmount().amount(),
            payable.outstandingAmount().amount(),
            payable.dueDate(),
            payable.status().name(),
            payable.version(),
            now);
        session.commit();
        return true;
      } catch (PersistenceException ex) {
        session.rollback();
        if (ApRowMapper.isUniqueConstraintViolation(ex)) {
          return false;
        }
        throw ex;
      }
    }
  }

  private static Payable toDomain(Map<String, Object> row) {
    String currency = ApRowMapper.asString(row, "currency");
    return Payable.restore(
        ApRowMapper.asLong(row, "id"),
        ApRowMapper.asLong(row, "tenant_id"),
        ApRowMapper.asString(row, "payable_no"),
        ApRowMapper.asLong(row, "supplier_id"),
        ApRowMapper.asString(row, "source_type"),
        ApRowMapper.asLong(row, "source_id"),
        new Money(ApRowMapper.asBigDecimal(row, "original_amount"), currency),
        new Money(ApRowMapper.asBigDecimal(row, "adjustment_amount"), currency),
        new Money(ApRowMapper.asBigDecimal(row, "paid_amount"), currency),
        ApRowMapper.asLocalDate(row, "due_date"),
        PayableStatus.valueOf(ApRowMapper.asString(row, "status")),
        ApRowMapper.asInt(row, "version"));
  }
}
