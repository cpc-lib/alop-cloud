package com.company.alop.billing.infrastructure.persistence.repository;

import com.company.alop.billing.domain.billingplan.BillingPlan;
import com.company.alop.billing.domain.repository.BillingPlanRepository;
import com.company.alop.billing.infrastructure.persistence.converter.BillingPlanPersistenceConverter;
import com.company.alop.billing.infrastructure.persistence.entity.BillingPlanEntity;
import com.company.alop.billing.infrastructure.persistence.mapper.BillingDomainMapper;
import com.company.alop.framework.mybatis.MybatisSqlSessionFactoryHelper;
import java.time.Clock;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import javax.sql.DataSource;
import org.apache.ibatis.session.SqlSession;
import org.apache.ibatis.session.SqlSessionFactory;

public final class MybatisBillingPlanRepository implements BillingPlanRepository {

  private final SqlSessionFactory sqlSessionFactory;
  private final Clock clock;

  public MybatisBillingPlanRepository(DataSource dataSource, Clock clock) {
    this(
        MybatisSqlSessionFactoryHelper.build(
            dataSource, List.of(BillingDomainMapper.class), List.of("mapper/BillingDomainMapper.xml")),
        clock);
  }

  public MybatisBillingPlanRepository(SqlSessionFactory sqlSessionFactory, Clock clock) {
    this.sqlSessionFactory = Objects.requireNonNull(sqlSessionFactory, "sqlSessionFactory must not be null");
    this.clock = Objects.requireNonNull(clock, "clock must not be null");
  }

  @Override
  public Optional<BillingPlan> findByAgreementAndVersion(long tenantId, long agreementId, int planVersion) {
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      BillingPlanEntity entity = session.getMapper(BillingDomainMapper.class)
          .findBillingPlanByAgreementAndVersion(tenantId, agreementId, planVersion);
      if (entity == null) {
        return Optional.empty();
      }
      return Optional.of(BillingPlanPersistenceConverter.toDomain(entity));
    }
  }

  @Override
  public void save(BillingPlan plan) {
    Objects.requireNonNull(plan, "plan must not be null");
    BillingPlanEntity entity = BillingPlanPersistenceConverter.toEntity(plan, clock.instant());
    try (SqlSession session = sqlSessionFactory.openSession(false)) {
      boolean committed = false;
      try {
        session.getMapper(BillingDomainMapper.class).insertBillingPlan(entity);
        session.commit();
        committed = true;
      } finally {
        if (!committed) {
          session.rollback();
        }
      }
    }
  }
}
