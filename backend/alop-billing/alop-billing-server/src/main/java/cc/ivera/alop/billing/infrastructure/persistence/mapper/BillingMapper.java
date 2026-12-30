package cc.ivera.alop.billing.infrastructure.persistence.mapper;

import cc.ivera.alop.billing.infrastructure.persistence.entity.BillRowEntity;
import cc.ivera.alop.billing.infrastructure.persistence.entity.BillingPlanItemRowEntity;
import cc.ivera.alop.billing.infrastructure.persistence.entity.BillingPlanRowEntity;
import cc.ivera.alop.billing.infrastructure.persistence.entity.BillingRuleRowEntity;
import cc.ivera.alop.billing.infrastructure.persistence.entity.RentPricingRuleRowEntity;
import cc.ivera.alop.billing.infrastructure.persistence.entity.UtilityTariffPlanRowEntity;
import cc.ivera.alop.billing.infrastructure.persistence.entity.UtilityTariffTierRowEntity;
import cc.ivera.alop.billing.infrastructure.persistence.entity.UtilityUsagePeriodRowEntity;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
public interface BillingMapper {

  int insertBill(
      @Param("id") long id,
      @Param("tenantId") long tenantId,
      @Param("billNo") String billNo,
      @Param("agreementId") long agreementId,
      @Param("customerId") long customerId,
      @Param("periodStart") LocalDateTime periodStart,
      @Param("periodEnd") LocalDateTime periodEnd,
      @Param("originalAmount") BigDecimal originalAmount,
      @Param("payableAmount") BigDecimal payableAmount,
      @Param("dueDate") LocalDate dueDate);

  int insertSaleBill(
      @Param("id") long id,
      @Param("tenantId") long tenantId,
      @Param("billNo") String billNo,
      @Param("agreementId") long agreementId,
      @Param("customerId") long customerId,
      @Param("periodStart") LocalDateTime periodStart,
      @Param("periodEnd") LocalDateTime periodEnd,
      @Param("originalAmount") BigDecimal originalAmount,
      @Param("payableAmount") BigDecimal payableAmount,
      @Param("dueDate") LocalDate dueDate,
      @Param("milestoneId") long milestoneId,
      @Param("escrowAccountId") Long escrowAccountId);

  int insertBillItem(
      @Param("id") long id,
      @Param("tenantId") long tenantId,
      @Param("billId") long billId,
      @Param("chargeType") String chargeType,
      @Param("description") String description,
      @Param("quantity") BigDecimal quantity,
      @Param("unitPrice") BigDecimal unitPrice,
      @Param("originalAmount") BigDecimal originalAmount,
      @Param("discountAmount") BigDecimal discountAmount,
      @Param("finalAmount") BigDecimal finalAmount,
      @Param("sourceRuleId") long sourceRuleId,
      @Param("calculationTrace") String calculationTrace);

  int issueBill(
      @Param("tenantId") long tenantId,
      @Param("billId") long billId,
      @Param("expectedVersion") int expectedVersion,
      @Param("issuedAt") LocalDateTime issuedAt);

  BillRowEntity findBillForOutbox(
      @Param("tenantId") long tenantId,
      @Param("billId") long billId);

  String findFirstBillItemChargeType(
      @Param("tenantId") long tenantId,
      @Param("billId") long billId);

  List<BillingPlanItemRowEntity> listDuePlanItems(
      @Param("cutoffDate") LocalDate cutoffDate,
      @Param("limit") int limit);

  Integer existsBillByNo(
      @Param("tenantId") long tenantId,
      @Param("billNo") String billNo);

  Long findLastAgreementCustomerId(
      @Param("tenantId") long tenantId,
      @Param("agreementId") long agreementId);

  BillRowEntity findBill(
      @Param("tenantId") long tenantId,
      @Param("billId") long billId);

  List<BillRowEntity> listMyBills(
      @Param("tenantId") long tenantId,
      @Param("customerId") long customerId,
      @Param("status") String status);

  BillingPlanRowEntity findBillingPlan(
      @Param("tenantId") long tenantId,
      @Param("agreementId") long agreementId,
      @Param("planVersion") int planVersion);

  int countBillingPlanItems(
      @Param("tenantId") long tenantId,
      @Param("billingPlanId") long billingPlanId);

  int insertBillingPlan(
      @Param("id") long id,
      @Param("tenantId") long tenantId,
      @Param("agreementId") long agreementId,
      @Param("planVersion") int planVersion,
      @Param("generatedAt") LocalDateTime generatedAt);

  int claimBillingPlanForRebuild(
      @Param("tenantId") long tenantId,
      @Param("billingPlanId") long billingPlanId,
      @Param("generatedAt") LocalDateTime generatedAt);

  int finalizeBillingPlanActive(
      @Param("tenantId") long tenantId,
      @Param("billingPlanId") long billingPlanId,
      @Param("generatedAt") LocalDateTime generatedAt);

  int deleteBillingPlanItems(
      @Param("tenantId") long tenantId,
      @Param("billingPlanId") long billingPlanId);

  List<BillingRuleRowEntity> listActiveBillingRules(
      @Param("tenantId") long tenantId,
      @Param("agreementId") long agreementId);

  int insertBillingPlanItem(
      @Param("id") long id,
      @Param("tenantId") long tenantId,
      @Param("billingPlanId") long billingPlanId,
      @Param("sourceRuleId") long sourceRuleId,
      @Param("chargeType") String chargeType,
      @Param("periodStart") LocalDateTime periodStart,
      @Param("periodEnd") LocalDateTime periodEnd,
      @Param("dueDate") LocalDate dueDate,
      @Param("plannedAmount") BigDecimal plannedAmount,
      @Param("calculationTrace") String calculationTrace);

  UtilityUsagePeriodRowEntity findUtilityUsagePeriod(
      @Param("tenantId") long tenantId,
      @Param("usagePeriodId") long usagePeriodId);

  BigDecimal findFirstUtilityTariffTierPrice(
      @Param("tenantId") long tenantId,
      @Param("tariffPlanId") long tariffPlanId);

  List<UtilityTariffTierRowEntity> listUtilityTariffTiers(
      @Param("tenantId") long tenantId,
      @Param("tariffPlanId") long tariffPlanId);

  BillingRuleRowEntity findBillingRule(
      @Param("tenantId") long tenantId,
      @Param("agreementId") long agreementId,
      @Param("ruleId") long ruleId);

  int nextUtilityTariffPlanVersion(
      @Param("tenantId") long tenantId,
      @Param("tariffCode") String tariffCode);

  int insertUtilityTariffPlan(
      @Param("id") long id,
      @Param("tenantId") long tenantId,
      @Param("tariffCode") String tariffCode,
      @Param("tariffName") String tariffName,
      @Param("utilityType") String utilityType,
      @Param("pricingMode") String pricingMode,
      @Param("currency") String currency,
      @Param("unitCode") String unitCode,
      @Param("versionNo") int versionNo,
      @Param("effectiveFrom") LocalDateTime effectiveFrom,
      @Param("effectiveTo") LocalDateTime effectiveTo,
      @Param("now") LocalDateTime now);

  UtilityTariffPlanRowEntity findUtilityTariffPlanById(
      @Param("tenantId") long tenantId,
      @Param("tariffPlanId") long tariffPlanId);

  List<UtilityTariffPlanRowEntity> listUtilityTariffPlans(
      @Param("tenantId") long tenantId,
      @Param("utilityType") String utilityType,
      @Param("status") String status);

  List<UtilityTariffTierRowEntity> listUtilityTariffTiersByPlanIds(
      @Param("tenantId") long tenantId,
      @Param("planIds") List<Long> planIds);

  int updateUtilityTariffPlanStatus(
      @Param("tenantId") long tenantId,
      @Param("tariffPlanId") long tariffPlanId,
      @Param("targetStatus") String targetStatus,
      @Param("expectedStatus") String expectedStatus,
      @Param("updatedAt") LocalDateTime updatedAt);

  int insertUtilityTariffPolicyExt(
      @Param("tariffPlanId") long tariffPlanId,
      @Param("tenantId") long tenantId,
      @Param("meterMultiplierDefault") BigDecimal meterMultiplierDefault,
      @Param("lossFactorPct") BigDecimal lossFactorPct,
      @Param("allocationMethod") String allocationMethod,
      @Param("minChargeAmount") BigDecimal minChargeAmount,
      @Param("peakHoursDesc") String peakHoursDesc,
      @Param("remark") String remark,
      @Param("updatedAt") LocalDateTime updatedAt);

  List<RentPricingRuleRowEntity> listRentPricingRules(
      @Param("tenantId") long tenantId,
      @Param("status") String status);

  RentPricingRuleRowEntity findRentPricingRuleById(
      @Param("tenantId") long tenantId,
      @Param("ruleId") long ruleId);

  int insertRentPricingRule(
      @Param("id") long id,
      @Param("tenantId") long tenantId,
      @Param("ruleCode") String ruleCode,
      @Param("ruleName") String ruleName,
      @Param("chargeMode") String chargeMode,
      @Param("unitPrice") BigDecimal unitPrice,
      @Param("currency") String currency,
      @Param("paymentCycle") String paymentCycle,
      @Param("freeRentDays") int freeRentDays,
      @Param("escalationRatePct") BigDecimal escalationRatePct,
      @Param("escalationIntervalMonths") int escalationIntervalMonths,
      @Param("lateFeeDailyRatePct") BigDecimal lateFeeDailyRatePct,
      @Param("graceDays") int graceDays,
      @Param("roundingMode") String roundingMode,
      @Param("effectiveFrom") LocalDate effectiveFrom,
      @Param("effectiveTo") LocalDate effectiveTo,
      @Param("remark") String remark,
      @Param("now") LocalDateTime now);

  int updateRentPricingRuleStatus(
      @Param("tenantId") long tenantId,
      @Param("ruleId") long ruleId,
      @Param("targetStatus") String targetStatus,
      @Param("expectedVersion") int expectedVersion,
      @Param("updatedAt") LocalDateTime updatedAt);

  int insertUtilityTariffTier(
      @Param("id") long id,
      @Param("tenantId") long tenantId,
      @Param("tariffPlanId") long tariffPlanId,
      @Param("tierNo") int tierNo,
      @Param("thresholdFrom") BigDecimal thresholdFrom,
      @Param("thresholdTo") BigDecimal thresholdTo,
      @Param("timeBucket") String timeBucket,
      @Param("unitPrice") BigDecimal unitPrice);

  long countOutboxByStatus(@Param("status") String status);

  long countOpenBills(@Param("tenantId") long tenantId);
}
