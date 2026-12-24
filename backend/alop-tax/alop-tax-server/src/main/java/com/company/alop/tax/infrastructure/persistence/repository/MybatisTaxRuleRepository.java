package com.company.alop.tax.infrastructure.persistence.repository;

import com.company.alop.tax.api.enums.TaxRuleStatus;
import com.company.alop.tax.domain.repository.TaxRuleRepository;
import com.company.alop.tax.domain.specification.TaxRuleResolutionSpecification;
import com.company.alop.tax.domain.taxrule.TaxRule;
import com.company.alop.tax.infrastructure.persistence.converter.TaxRulePersistenceConverter;
import com.company.alop.tax.infrastructure.persistence.entity.TaxRuleEntity;
import com.company.alop.tax.infrastructure.persistence.mapper.TaxMapper;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import org.apache.ibatis.session.SqlSession;
import org.apache.ibatis.session.SqlSessionFactory;

/**
 * Lock-free MyBatis adapter implementing {@link TaxRuleRepository} using {@link TaxMapper}.
 */
public class MybatisTaxRuleRepository implements TaxRuleRepository {

  private final SqlSessionFactory sqlSessionFactory;
  private final Clock clock;

  public MybatisTaxRuleRepository(SqlSessionFactory sqlSessionFactory, Clock clock) {
    this.sqlSessionFactory = Objects.requireNonNull(sqlSessionFactory, "sqlSessionFactory must not be null");
    this.clock = Objects.requireNonNull(clock, "clock must not be null");
  }

  @Override
  public Optional<TaxRule> findById(long tenantId, long ruleId) {
    return listByTenant(tenantId, null, null).stream()
        .filter(rule -> rule.id() == ruleId)
        .findFirst();
  }

  @Override
  public List<TaxRule> findActiveForScope(long tenantId, String jurisdictionCode, String taxCategoryCode) {
    return listByTenant(tenantId, taxCategoryCode, TaxRuleStatus.ACTIVE).stream()
        .filter(rule -> rule.jurisdictionCode().equals(jurisdictionCode))
        .toList();
  }

  @Override
  public Optional<TaxRule> findEffectiveWithFallback(
      long tenantId, String jurisdictionCode, String taxCategoryCode, Instant businessTime) {
    List<TaxRule> candidates = new ArrayList<>(findActiveForScope(tenantId, jurisdictionCode, taxCategoryCode));
    if (tenantId != 0L) {
      candidates.addAll(findActiveForScope(0L, jurisdictionCode, taxCategoryCode));
    }
    return TaxRuleResolutionSpecification.resolveEffective(
        candidates, tenantId, jurisdictionCode, taxCategoryCode, businessTime);
  }

  @Override
  public List<TaxRule> listByTenant(long tenantId, String taxCategoryCode, TaxRuleStatus status) {
    String cleanCategory = (taxCategoryCode != null && !taxCategoryCode.isBlank()) ? taxCategoryCode.trim() : null;
    String cleanStatus = status != null ? status.name() : null;
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      return session.getMapper(TaxMapper.class).listRules(tenantId, cleanCategory, cleanStatus).stream()
          .map(TaxRulePersistenceConverter::fromRowMap)
          .toList();
    }
  }

  @Override
  public int nextVersionNo(long tenantId, String jurisdictionCode, String taxCategoryCode) {
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      return session.getMapper(TaxMapper.class)
          .nextRuleVersionNo(tenantId, jurisdictionCode, taxCategoryCode);
    }
  }

  @Override
  public void save(TaxRule rule) {
    Objects.requireNonNull(rule, "rule must not be null");
    TaxRuleEntity entity = TaxRulePersistenceConverter.toEntity(rule, clock.instant());
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      session.getMapper(TaxMapper.class).insertRule(
          entity.id(),
          entity.tenantId(),
          entity.jurisdictionCode(),
          entity.taxCategoryCode(),
          entity.taxMode(),
          entity.taxRate(),
          entity.effectiveFrom(),
          entity.effectiveTo(),
          entity.versionNo(),
          entity.status(),
          entity.createdAt());
    }
  }

  @Override
  public boolean updateStatusCas(
      long tenantId,
      long ruleId,
      int expectedVersionNo,
      TaxRuleStatus expectedStatus,
      TaxRuleStatus newStatus,
      Instant updatedAt) {
    if (expectedStatus != TaxRuleStatus.DRAFT || newStatus != TaxRuleStatus.ACTIVE) {
      throw new UnsupportedOperationException(
          "MyBatis XML mapper currently supports DRAFT -> ACTIVE CAS publish only");
    }
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      return session.getMapper(TaxMapper.class).publishDraftRuleCas(
          tenantId, ruleId, expectedVersionNo, TaxRulePersistenceConverter.toUtc(updatedAt)) == 1;
    }
  }
}
