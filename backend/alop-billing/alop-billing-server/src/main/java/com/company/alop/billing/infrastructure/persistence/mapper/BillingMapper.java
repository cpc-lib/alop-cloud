package com.company.alop.billing.infrastructure.persistence.mapper;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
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

  Map<String, Object> findBillForOutbox(
      @Param("tenantId") long tenantId,
      @Param("billId") long billId);

  String findFirstBillItemChargeType(
      @Param("tenantId") long tenantId,
      @Param("billId") long billId);

  List<Map<String, Object>> listDuePlanItems(
      @Param("cutoffDate") LocalDate cutoffDate,
      @Param("limit") int limit);

  Integer existsBillByNo(
      @Param("tenantId") long tenantId,
      @Param("billNo") String billNo);

  Long findLastAgreementCustomerId(
      @Param("tenantId") long tenantId,
      @Param("agreementId") long agreementId);

  Map<String, Object> findBill(
      @Param("tenantId") long tenantId,
      @Param("billId") long billId);

  List<Map<String, Object>> listMyBills(
      @Param("tenantId") long tenantId,
      @Param("customerId") long customerId,
      @Param("status") String status);

  Map<String, Object> findBillingPlan(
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

  int deleteBillingPlanItems(
      @Param("tenantId") long tenantId,
      @Param("billingPlanId") long billingPlanId);

  List<Map<String, Object>> listActiveBillingRules(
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

  Map<String, Object> findUtilityUsagePeriod(
      @Param("tenantId") long tenantId,
      @Param("usagePeriodId") long usagePeriodId);

  BigDecimal findFirstUtilityTariffTierPrice(
      @Param("tenantId") long tenantId,
      @Param("tariffPlanId") long tariffPlanId);

  List<Map<String, Object>> listUtilityTariffTiers(
      @Param("tenantId") long tenantId,
      @Param("tariffPlanId") long tariffPlanId);

  Map<String, Object> findBillingRule(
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
      @Param("utilityType") String utilityType,
      @Param("pricingMode") String pricingMode,
      @Param("currency") String currency,
      @Param("unitCode") String unitCode,
      @Param("versionNo") int versionNo,
      @Param("effectiveFrom") LocalDateTime effectiveFrom,
      @Param("effectiveTo") LocalDateTime effectiveTo,
      @Param("now") LocalDateTime now);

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
