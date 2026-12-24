package com.company.alop.billing.infrastructure.persistence.repository;

import com.company.alop.billing.domain.bill.Bill;
import com.company.alop.billing.domain.billitem.BillItem;
import com.company.alop.billing.domain.repository.BillRepository;
import com.company.alop.billing.infrastructure.persistence.converter.BillPersistenceConverter;
import com.company.alop.billing.infrastructure.persistence.entity.BillEntity;
import com.company.alop.billing.infrastructure.persistence.entity.BillItemEntity;
import com.company.alop.billing.infrastructure.persistence.mapper.BillingDomainMapper;
import com.company.alop.framework.mybatis.MybatisSqlSessionFactoryHelper;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import javax.sql.DataSource;
import org.apache.ibatis.session.SqlSession;
import org.apache.ibatis.session.SqlSessionFactory;

/**
 * MyBatis-backed {@link BillRepository} enforcing tenant isolation and optimistic CAS issuance.
 */
public final class MybatisBillRepository implements BillRepository {

  private final SqlSessionFactory sqlSessionFactory;
  private final Clock clock;

  public MybatisBillRepository(DataSource dataSource, Clock clock) {
    this(
        MybatisSqlSessionFactoryHelper.build(
            dataSource, List.of(BillingDomainMapper.class), List.of("mapper/BillingDomainMapper.xml")),
        clock);
  }

  public MybatisBillRepository(SqlSessionFactory sqlSessionFactory, Clock clock) {
    this.sqlSessionFactory = Objects.requireNonNull(sqlSessionFactory, "sqlSessionFactory must not be null");
    this.clock = Objects.requireNonNull(clock, "clock must not be null");
  }

  @Override
  public Optional<Bill> findById(long tenantId, long billId) {
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      BillingDomainMapper mapper = session.getMapper(BillingDomainMapper.class);
      BillEntity entity = mapper.findBillById(tenantId, billId);
      if (entity == null) {
        return Optional.empty();
      }
      List<BillItemEntity> items = mapper.listBillItemsByBillId(tenantId, entity.id());
      return Optional.of(BillPersistenceConverter.toDomain(entity, items));
    }
  }

  @Override
  public Optional<Bill> findByBillNo(long tenantId, String billNo) {
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      BillingDomainMapper mapper = session.getMapper(BillingDomainMapper.class);
      BillEntity entity = mapper.findBillByNo(tenantId, billNo);
      if (entity == null) {
        return Optional.empty();
      }
      List<BillItemEntity> items = mapper.listBillItemsByBillId(tenantId, entity.id());
      return Optional.of(BillPersistenceConverter.toDomain(entity, items));
    }
  }

  @Override
  public List<Bill> listByCustomer(long tenantId, long customerId, String status) {
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      BillingDomainMapper mapper = session.getMapper(BillingDomainMapper.class);
      List<BillEntity> entities = mapper.listBillsByCustomer(tenantId, customerId, status);
      return entities.stream()
          .map(entity -> BillPersistenceConverter.toDomain(
              entity, mapper.listBillItemsByBillId(tenantId, entity.id())))
          .toList();
    }
  }

  @Override
  public void save(Bill bill) {
    Objects.requireNonNull(bill, "bill must not be null");
    BillEntity entity = BillPersistenceConverter.toEntity(bill);
    try (SqlSession session = sqlSessionFactory.openSession(false)) {
      boolean committed = false;
      try {
        BillingDomainMapper mapper = session.getMapper(BillingDomainMapper.class);
        mapper.insertBill(
            entity.id(), entity.tenantId(), entity.billNo(), entity.agreementId(), entity.customerId(),
            entity.periodStart(), entity.periodEnd(), entity.originalAmount(), bill.adjustmentAmount(),
            entity.payableAmount(), entity.dueDate(), entity.status(), entity.version());
        for (BillItem item : bill.items()) {
          mapper.insertBillItem(BillPersistenceConverter.toItemEntity(bill.id(), item));
        }
        session.commit();
        committed = true;
      } finally {
        if (!committed) {
          session.rollback();
        }
      }
    }
  }

  @Override
  public boolean issueWithOptimisticLock(long tenantId, long billId, int expectedVersion) {
    LocalDateTime now = LocalDateTime.ofInstant(clock.instant(), ZoneOffset.UTC);
    try (SqlSession session = sqlSessionFactory.openSession(false)) {
      boolean committed = false;
      try {
        int updated = session.getMapper(BillingDomainMapper.class)
            .issueBillWithOptimisticLock(tenantId, billId, expectedVersion, now);
        session.commit();
        committed = true;
        return updated == 1;
      } finally {
        if (!committed) {
          session.rollback();
        }
      }
    }
  }
}
