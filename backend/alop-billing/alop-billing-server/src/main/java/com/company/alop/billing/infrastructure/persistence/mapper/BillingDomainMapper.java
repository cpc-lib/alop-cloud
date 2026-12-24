package com.company.alop.billing.infrastructure.persistence.mapper;

import com.company.alop.billing.domain.tariff.TariffTier;
import com.company.alop.billing.infrastructure.persistence.entity.BillEntity;
import com.company.alop.billing.infrastructure.persistence.entity.BillItemEntity;
import com.company.alop.billing.infrastructure.persistence.entity.BillingPlanEntity;
import com.company.alop.billing.infrastructure.persistence.entity.UtilityTariffPlanEntity;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

/**
 * XML-backed MyBatis-Plus mapper for {@code alop-billing} domain repositories.
 * Enforces tenant isolation and optimistic CAS versioning on all state updates.
 */
@Mapper
public interface BillingDomainMapper {

  // --- Bill & BillItem ---

  int insertBill(
      @Param("id") long id,
      @Param("tenantId") long tenantId,
      @Param("billNo") String billNo,
      @Param("agreementId") long agreementId,
      @Param("customerId") long customerId,
      @Param("periodStart") LocalDateTime periodStart,
      @Param("periodEnd") LocalDateTime periodEnd,
      @Param("originalAmount") BigDecimal originalAmount,
      @Param("adjustmentAmount") BigDecimal adjustmentAmount,
      @Param("payableAmount") BigDecimal payableAmount,
      @Param("dueDate") LocalDate dueDate,
      @Param("status") String status,
      @Param("version") int version);

  int insertBillItem(BillItemEntity item);

  BillEntity findBillById(@Param("tenantId") long tenantId, @Param("billId") long billId);

  BillEntity findBillByNo(@Param("tenantId") long tenantId, @Param("billNo") String billNo);

  List<BillEntity> listBillsByCustomer(
      @Param("tenantId") long tenantId,
      @Param("customerId") long customerId,
      @Param("status") String status);

  List<BillItemEntity> listBillItemsByBillId(
      @Param("tenantId") long tenantId,
      @Param("billId") long billId);

  int issueBillWithOptimisticLock(
      @Param("tenantId") long tenantId,
      @Param("billId") long billId,
      @Param("expectedVersion") int expectedVersion,
      @Param("issuedAt") LocalDateTime issuedAt);

  // --- BillingPlan ---

  int insertBillingPlan(BillingPlanEntity plan);

  BillingPlanEntity findBillingPlanByAgreementAndVersion(
      @Param("tenantId") long tenantId,
      @Param("agreementId") long agreementId,
      @Param("planVersion") int planVersion);

  // --- UtilityTariffPlan & TariffTier ---

  int nextUtilityTariffPlanVersion(
      @Param("tenantId") long tenantId,
      @Param("tariffCode") String tariffCode);

  int insertUtilityTariffPlan(
      @Param("plan") UtilityTariffPlanEntity plan,
      @Param("tariffName") String tariffName,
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

  UtilityTariffPlanEntity findUtilityTariffPlanById(
      @Param("tenantId") long tenantId,
      @Param("tariffPlanId") long tariffPlanId);

  List<TariffTier> listUtilityTariffTiers(
      @Param("tenantId") long tenantId,
      @Param("tariffPlanId") long tariffPlanId);
}
