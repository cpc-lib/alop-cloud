package cc.ivera.alop.ownersettlement.infrastructure.persistence.repository;

import static cc.ivera.alop.ownersettlement.infrastructure.persistence.repository.OwnerSettlementPersistenceSupport.read;
import static cc.ivera.alop.ownersettlement.infrastructure.persistence.repository.OwnerSettlementPersistenceSupport.readJson;
import static cc.ivera.alop.ownersettlement.infrastructure.persistence.repository.OwnerSettlementPersistenceSupport.toJson;
import static cc.ivera.alop.ownersettlement.infrastructure.persistence.repository.OwnerSettlementPersistenceSupport.toLocalDate;
import static cc.ivera.alop.ownersettlement.infrastructure.persistence.repository.OwnerSettlementPersistenceSupport.toStartOfDay;
import static cc.ivera.alop.ownersettlement.infrastructure.persistence.repository.OwnerSettlementPersistenceSupport.unwrapJsonText;
import static cc.ivera.alop.ownersettlement.infrastructure.persistence.repository.OwnerSettlementPersistenceSupport.write;

import cc.ivera.alop.ownersettlement.infrastructure.persistence.entity.SettlementRuleRowEntity;

import cc.ivera.alop.ownersettlement.api.enums.SettlementRuleStatus;
import cc.ivera.alop.ownersettlement.api.enums.SettlementRuleType;
import cc.ivera.alop.ownersettlement.domain.model.MoneyAmount;
import cc.ivera.alop.ownersettlement.domain.repository.SettlementRuleRepository;
import cc.ivera.alop.ownersettlement.domain.settlementrule.RuleTier;
import cc.ivera.alop.ownersettlement.domain.settlementrule.SettlementRule;
import cc.ivera.alop.ownersettlement.domain.settlementrule.SettlementRuleSpec;
import com.fasterxml.jackson.databind.JsonNode;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import javax.sql.DataSource;
import org.apache.ibatis.session.SqlSessionFactory;

/** MyBatis-Plus + XML implementation of {@link SettlementRuleRepository}. */
public class MyBatisSettlementRuleRepository implements SettlementRuleRepository {

  private final SqlSessionFactory sqlSessionFactory;

  public MyBatisSettlementRuleRepository(DataSource dataSource) {
    this(OwnerSettlementPersistenceSupport.buildFactory(dataSource));
  }

  public MyBatisSettlementRuleRepository(SqlSessionFactory sqlSessionFactory) {
    this.sqlSessionFactory = Objects.requireNonNull(sqlSessionFactory, "sqlSessionFactory must not be null");
  }

  @Override
  public SettlementRule save(SettlementRule rule) {
    Objects.requireNonNull(rule, "rule must not be null");
    write(sqlSessionFactory, mapper -> {
      SettlementRuleRowEntity existing = mapper.findSettlementRuleById(rule.tenantId(), rule.id());
      if (existing == null) {
        mapper.insertSettlementRule(
            rule.id(),
            rule.tenantId(),
            rule.ownerOperatingAgreementId(),
            rule.ruleType().name(),
            encodeRuleJson(rule),
            toStartOfDay(rule.effectiveFrom()),
            toStartOfDay(rule.effectiveTo()),
            rule.versionNo(),
            rule.status().name());
      } else {
        mapper.updateSettlementRuleStatus(rule.tenantId(), rule.id(), rule.status().name());
      }
      return null;
    });
    return rule;
  }

  @Override
  public Optional<SettlementRule> findById(long tenantId, long ruleId) {
    return read(sqlSessionFactory, mapper ->
        Optional.ofNullable(mapper.findSettlementRuleById(tenantId, ruleId))
            .map(MyBatisSettlementRuleRepository::toDomain));
  }

  @Override
  public List<SettlementRule> findByAgreement(long tenantId, long agreementId) {
    return read(sqlSessionFactory, mapper ->
        mapper.findSettlementRulesByAgreement(tenantId, agreementId).stream()
            .map(MyBatisSettlementRuleRepository::toDomain)
            .toList());
  }

  @Override
  public List<SettlementRule> findByTenant(long tenantId) {
    return read(sqlSessionFactory, mapper ->
        mapper.findSettlementRulesByTenant(tenantId).stream()
            .map(MyBatisSettlementRuleRepository::toDomain)
            .toList());
  }

  private static SettlementRule toDomain(SettlementRuleRowEntity row) {
    SettlementRuleType ruleType = SettlementRuleType.valueOf(row.getRuleType());
    JsonNode json = readJson(unwrapJsonText(row.getRuleJson()));
    String rawRuleJson = json.hasNonNull("rawRuleJson") ? json.get("rawRuleJson").asText() : json.toString();
    SettlementRuleSpec spec = decodeSpec(ruleType, json);
    return new SettlementRule(
        row.getId(),
        row.getTenantId(),
        row.getOwnerOperatingAgreementId(),
        ruleType,
        rawRuleJson,
        spec,
        toLocalDate(row.getEffectiveFrom()),
        toLocalDate(row.getEffectiveTo()),
        row.getVersionNo() == null ? 0 : row.getVersionNo(),
        SettlementRuleStatus.valueOf(row.getStatus()));
  }

  private static String encodeRuleJson(SettlementRule rule) {
    SettlementRuleSpec spec = rule.spec();
    Map<String, Object> payload = new LinkedHashMap<>();
    payload.put("rawRuleJson", rule.ruleJson());
    if (spec.commissionRate() != null) {
      payload.put("commissionRate", spec.commissionRate().toPlainString());
    }
    if (spec.fixedFee() != null) {
      payload.put("fixedFee", spec.fixedFee().value().toPlainString());
    }
    if (spec.minimumGuarantee() != null) {
      payload.put("minimumGuarantee", spec.minimumGuarantee().value().toPlainString());
    }
    if (spec.fixedOwnerRent() != null) {
      payload.put("fixedOwnerRent", spec.fixedOwnerRent().value().toPlainString());
    }
    if (spec.ownerShareRate() != null) {
      payload.put("ownerShareRate", spec.ownerShareRate().toPlainString());
    }
    if (!spec.tiers().isEmpty()) {
      List<Map<String, Object>> tiers = new ArrayList<>();
      for (RuleTier tier : spec.tiers()) {
        Map<String, Object> t = new LinkedHashMap<>();
        t.put("upToAmount", tier.upToAmount() == null ? null : tier.upToAmount().toPlainString());
        t.put("commissionRate", tier.commissionRate().toPlainString());
        tiers.add(t);
      }
      payload.put("tiers", tiers);
    }
    return toJson(payload);
  }

  private static SettlementRuleSpec decodeSpec(SettlementRuleType ruleType, JsonNode json) {
    BigDecimal commissionRate = decOrNull(json, "commissionRate");
    MoneyAmount fixedFee = moneyOrNull(json, "fixedFee");
    MoneyAmount minimumGuarantee = moneyOrNull(json, "minimumGuarantee");
    MoneyAmount fixedOwnerRent = moneyOrNull(json, "fixedOwnerRent");
    BigDecimal ownerShareRate = decOrNull(json, "ownerShareRate");
    List<RuleTier> tiers = new ArrayList<>();
    JsonNode tierNodes = json.get("tiers");
    if (tierNodes != null && tierNodes.isArray()) {
      for (JsonNode tn : tierNodes) {
        BigDecimal upTo = tn.hasNonNull("upToAmount") ? new BigDecimal(tn.get("upToAmount").asText()) : null;
        BigDecimal rate = new BigDecimal(tn.get("commissionRate").asText());
        tiers.add(new RuleTier(upTo, rate));
      }
    }
    return switch (ruleType) {
      case FIXED_PERCENTAGE -> SettlementRuleSpec.fixedPercentage(commissionRate);
      case FIXED_MANAGEMENT_FEE -> SettlementRuleSpec.fixedManagementFee(fixedFee);
      case TIERED_PERCENTAGE -> SettlementRuleSpec.tieredPercentage(tiers);
      case MINIMUM_GUARANTEE -> SettlementRuleSpec.minimumGuarantee(minimumGuarantee, commissionRate);
      case FIXED_OWNER_RENT -> SettlementRuleSpec.fixedOwnerRent(fixedOwnerRent);
      case REVENUE_SHARE -> SettlementRuleSpec.revenueShare(ownerShareRate);
      case EXPENSE_PASS_THROUGH -> SettlementRuleSpec.expensePassThrough();
    };
  }

  private static BigDecimal decOrNull(JsonNode json, String field) {
    return json.hasNonNull(field) ? new BigDecimal(json.get(field).asText()) : null;
  }

  private static MoneyAmount moneyOrNull(JsonNode json, String field) {
    return json.hasNonNull(field) ? MoneyAmount.of(json.get(field).asText()) : null;
  }
}
