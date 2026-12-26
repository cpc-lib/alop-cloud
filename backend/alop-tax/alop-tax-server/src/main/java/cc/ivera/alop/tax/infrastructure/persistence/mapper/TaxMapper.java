package cc.ivera.alop.tax.infrastructure.persistence.mapper;

import cc.ivera.alop.tax.infrastructure.persistence.entity.TaxRuleRowEntity;
import cc.ivera.alop.tax.infrastructure.persistence.entity.TaxTierBracketRowEntity;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import org.apache.ibatis.annotations.Param;

/** MyBatis-Plus XML mapper for tax rules, tiered sale tax brackets, and readiness probe. */
public interface TaxMapper {

  int insertRule(
      @Param("id") long id,
      @Param("tenantId") long tenantId,
      @Param("jurisdictionCode") String jurisdictionCode,
      @Param("taxCategoryCode") String taxCategoryCode,
      @Param("taxMode") String taxMode,
      @Param("taxRate") BigDecimal taxRate,
      @Param("effectiveFrom") LocalDateTime effectiveFrom,
      @Param("effectiveTo") LocalDateTime effectiveTo,
      @Param("versionNo") int versionNo,
      @Param("status") String status,
      @Param("now") LocalDateTime now);

  BigDecimal resolveEffectiveRate(
      @Param("tenantId") long tenantId,
      @Param("jurisdictionCode") String jurisdictionCode,
      @Param("taxCategoryCode") String taxCategoryCode,
      @Param("asOf") LocalDateTime asOf);

  List<TaxRuleRowEntity> listRules(
      @Param("tenantId") long tenantId,
      @Param("category") String category,
      @Param("status") String status);

  int nextRuleVersionNo(
      @Param("tenantId") long tenantId,
      @Param("jurisdictionCode") String jurisdictionCode,
      @Param("taxCategoryCode") String taxCategoryCode);

  TaxRuleRowEntity findRuleVersionAndStatus(
      @Param("tenantId") long tenantId,
      @Param("ruleId") long ruleId);

  int publishDraftRuleCas(
      @Param("tenantId") long tenantId,
      @Param("ruleId") long ruleId,
      @Param("expectedVersion") int expectedVersion,
      @Param("updatedAt") LocalDateTime updatedAt);

  int insertTierBracket(
      @Param("id") long id,
      @Param("tenantId") long tenantId,
      @Param("jurisdictionCode") String jurisdictionCode,
      @Param("taxType") String taxType,
      @Param("propertyType") String propertyType,
      @Param("buyerHomeOrdinal") String buyerHomeOrdinal,
      @Param("areaMinExclusive") BigDecimal areaMinExclusive,
      @Param("areaMaxInclusive") BigDecimal areaMaxInclusive,
      @Param("taxRate") BigDecimal taxRate,
      @Param("effectiveFrom") LocalDateTime effectiveFrom,
      @Param("effectiveTo") LocalDateTime effectiveTo,
      @Param("versionNo") int versionNo,
      @Param("now") LocalDateTime now);

  TaxRuleRowEntity findActiveTaxRuleWithFallback(
      @Param("tenantId") long tenantId,
      @Param("jurisdictionCode") String jurisdictionCode,
      @Param("taxCategoryCode") String taxCategoryCode,
      @Param("asOf") LocalDateTime asOf);

  TaxTierBracketRowEntity findActiveTierBracket(
      @Param("tenantId") long tenantId,
      @Param("jurisdictionCode") String jurisdictionCode,
      @Param("taxType") String taxType,
      @Param("propertyType") String propertyType,
      @Param("homeOrdinal") String homeOrdinal,
      @Param("area") BigDecimal area,
      @Param("asOf") LocalDateTime asOf);

  long countActiveTenantTaxRules(@Param("tenantId") long tenantId);
}
