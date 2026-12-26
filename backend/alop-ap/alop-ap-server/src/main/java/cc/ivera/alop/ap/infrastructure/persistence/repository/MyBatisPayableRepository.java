package cc.ivera.alop.ap.infrastructure.persistence.repository;

import cc.ivera.alop.ap.api.enums.PayableStatus;
import cc.ivera.alop.ap.domain.model.Money;
import cc.ivera.alop.ap.domain.payable.Payable;
import cc.ivera.alop.ap.domain.repository.PayableRepository;
import cc.ivera.alop.ap.infrastructure.persistence.entity.PayableRowEntity;
import cc.ivera.alop.ap.infrastructure.persistence.mapper.ApDomainMapper;
import java.time.Clock;
import java.time.LocalDateTime;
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
      PayableRowEntity row = session.getMapper(ApDomainMapper.class).findPayableById(tenantId, payableId);
      return row == null ? Optional.empty() : Optional.of(toDomain(row));
    }
  }

  @Override
  public Optional<Payable> findBySource(long tenantId, String sourceType, long sourceId) {
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      PayableRowEntity row = session.getMapper(ApDomainMapper.class)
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

  private static Payable toDomain(PayableRowEntity row) {
    String currency = row.getCurrency();
    return Payable.restore(
        row.getId(),
        row.getTenantId(),
        row.getPayableNo(),
        row.getSupplierId(),
        row.getSourceType(),
        row.getSourceId(),
        new Money(row.getOriginalAmount(), currency),
        new Money(row.getAdjustmentAmount(), currency),
        new Money(row.getPaidAmount(), currency),
        row.getDueDate(),
        PayableStatus.valueOf(row.getStatus()),
        row.getVersion() == null ? 0 : row.getVersion());
  }
}
