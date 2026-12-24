package com.company.alop.billing.infrastructure.persistence.repository;

import com.company.alop.billing.domain.repository.UtilityTariffPlanRepository;
import com.company.alop.billing.domain.tariff.TariffTier;
import com.company.alop.billing.domain.tariff.UtilityTariffPlan;
import com.company.alop.billing.infrastructure.persistence.converter.UtilityPersistenceConverter;
import com.company.alop.billing.infrastructure.persistence.entity.UtilityTariffPlanEntity;
import com.company.alop.billing.infrastructure.persistence.mapper.BillingDomainMapper;
import com.company.alop.framework.mybatis.MybatisSqlSessionFactoryHelper;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.function.LongSupplier;
import javax.sql.DataSource;
import org.apache.ibatis.session.SqlSession;
import org.apache.ibatis.session.SqlSessionFactory;

public final class MybatisUtilityTariffPlanRepository implements UtilityTariffPlanRepository {

  private final SqlSessionFactory sqlSessionFactory;
  private final LongSupplier idGenerator;
  private final Clock clock;

  public MybatisUtilityTariffPlanRepository(
      DataSource dataSource, LongSupplier idGenerator, Clock clock) {
    this(
        MybatisSqlSessionFactoryHelper.build(
            dataSource, List.of(BillingDomainMapper.class), List.of("mapper/BillingDomainMapper.xml")),
        idGenerator,
        clock);
  }

  public MybatisUtilityTariffPlanRepository(
      SqlSessionFactory sqlSessionFactory, LongSupplier idGenerator, Clock clock) {
    this.sqlSessionFactory = Objects.requireNonNull(sqlSessionFactory, "sqlSessionFactory must not be null");
    this.idGenerator = Objects.requireNonNull(idGenerator, "idGenerator must not be null");
    this.clock = Objects.requireNonNull(clock, "clock must not be null");
  }

  @Override
  public Optional<UtilityTariffPlan> findById(long tenantId, long tariffPlanId) {
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      BillingDomainMapper mapper = session.getMapper(BillingDomainMapper.class);
      UtilityTariffPlanEntity entity = mapper.findUtilityTariffPlanById(tenantId, tariffPlanId);
      if (entity == null) {
        return Optional.empty();
      }
      List<TariffTier> tiers = mapper.listUtilityTariffTiers(tenantId, tariffPlanId);
      if (tiers.isEmpty()) {
        return Optional.empty();
      }
      return Optional.of(UtilityPersistenceConverter.toDomain(entity, tiers));
    }
  }

  @Override
  public int nextVersionNo(long tenantId, String tariffCode) {
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      return session.getMapper(BillingDomainMapper.class).nextUtilityTariffPlanVersion(tenantId, tariffCode);
    }
  }

  @Override
  public void save(UtilityTariffPlan plan, String utilityType) {
    Objects.requireNonNull(plan, "plan must not be null");
    UtilityTariffPlanEntity raw = UtilityPersistenceConverter.toEntity(plan, utilityType, "ACTIVE");
    UtilityTariffPlanEntity entity = raw.unitCode() == null
        ? new UtilityTariffPlanEntity(
            raw.id(), raw.tenantId(), raw.tariffCode(), raw.utilityType(), raw.pricingMode(),
            raw.currency(), "", raw.versionNo(), raw.effectiveFrom(), raw.effectiveTo(), raw.status())
        : raw;
    LocalDateTime now = LocalDateTime.ofInstant(clock.instant(), ZoneOffset.UTC);
    try (SqlSession session = sqlSessionFactory.openSession(false)) {
      boolean committed = false;
      try {
        BillingDomainMapper mapper = session.getMapper(BillingDomainMapper.class);
        mapper.insertUtilityTariffPlan(entity, entity.tariffCode(), now);
        int tierNo = 1;
        BigDecimal prev = BigDecimal.ZERO;
        for (TariffTier tier : plan.tiers()) {
          mapper.insertUtilityTariffTier(
              idGenerator.getAsLong(), entity.tenantId(), entity.id(), tierNo++,
              prev, tier.upperBound(), tier.tierCode(), tier.unitPrice());
          if (tier.upperBound() != null) {
            prev = tier.upperBound();
          }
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
}
