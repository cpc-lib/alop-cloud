package cc.ivera.alop.agreement.infrastructure.persistence.mapper;

import cc.ivera.alop.agreement.infrastructure.persistence.entity.SaleCancellationEntity;
import cc.ivera.alop.agreement.infrastructure.persistence.entity.SaleCommissionRecordEntity;
import cc.ivera.alop.agreement.infrastructure.persistence.entity.SaleContractEntity;
import cc.ivera.alop.agreement.infrastructure.persistence.entity.SaleInventoryGuardEntity;
import cc.ivera.alop.agreement.infrastructure.persistence.entity.SaleMortgageApplicationEntity;
import cc.ivera.alop.agreement.infrastructure.persistence.entity.SaleOnlineFilingEntity;
import cc.ivera.alop.agreement.infrastructure.persistence.entity.SalePaymentMilestoneEntity;
import cc.ivera.alop.agreement.infrastructure.persistence.entity.SaleSubscriptionEntity;
import cc.ivera.alop.agreement.infrastructure.persistence.entity.SaleSubscriptionItemEntity;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
public interface SalePresaleMapper {

  int insertPermit(
      @Param("id") long id,
      @Param("tenantId") long tenantId,
      @Param("assetId") long assetId,
      @Param("permitNo") String permitNo,
      @Param("authority") String authority,
      @Param("approvedArea") BigDecimal approvedArea,
      @Param("approvedUnits") int approvedUnits,
      @Param("validFrom") LocalDateTime validFrom,
      @Param("validTo") LocalDateTime validTo,
      @Param("now") LocalDateTime now);

  String findPermitStatus(
      @Param("tenantId") long tenantId,
      @Param("permitId") long permitId);

  int insertEscrowAccount(
      @Param("id") long id,
      @Param("tenantId") long tenantId,
      @Param("assetId") long assetId,
      @Param("permitId") long permitId,
      @Param("bankCode") String bankCode,
      @Param("bankName") String bankName,
      @Param("accountCiphertext") String accountCiphertext,
      @Param("accountMasked") String accountMasked,
      @Param("accountType") String accountType,
      @Param("capAmount") BigDecimal capAmount,
      @Param("now") LocalDateTime now);

  String findEscrowAccountStatus(
      @Param("tenantId") long tenantId,
      @Param("escrowAccountId") long escrowAccountId);

  Integer hasFutureActiveLease(
      @Param("tenantId") long tenantId,
      @Param("resourceUnitId") long resourceUnitId,
      @Param("after") LocalDateTime after);

  int insertSubscription(
      @Param("id") long id,
      @Param("tenantId") long tenantId,
      @Param("subscriptionNo") String subscriptionNo,
      @Param("permitId") long permitId,
      @Param("assetId") long assetId,
      @Param("customerId") long customerId,
      @Param("deliveryMode") String deliveryMode,
      @Param("agreedTotalPrice") BigDecimal agreedTotalPrice,
      @Param("depositAmount") BigDecimal depositAmount,
      @Param("depositRule") String depositRule,
      @Param("expireAt") LocalDateTime expireAt,
      @Param("orgId") Long orgId,
      @Param("teamId") Long teamId,
      @Param("ownerUserId") long ownerUserId,
      @Param("now") LocalDateTime now);

  int insertSubscriptionItem(
      @Param("id") long id,
      @Param("tenantId") long tenantId,
      @Param("subscriptionId") long subscriptionId,
      @Param("resourceUnitId") long resourceUnitId,
      @Param("estimatedArea") BigDecimal estimatedArea,
      @Param("listUnitPrice") BigDecimal listUnitPrice,
      @Param("agreedAmount") BigDecimal agreedAmount);

  int confirmSubscriptionDepositPaid(
      @Param("tenantId") long tenantId,
      @Param("subscriptionId") long subscriptionId,
      @Param("paidAmount") BigDecimal paidAmount,
      @Param("expectedVersion") int expectedVersion,
      @Param("now") LocalDateTime now);

  List<SaleSubscriptionEntity> listExpiredPendingSubscriptions(
      @Param("now") LocalDateTime now,
      @Param("limit") int limit);

  int expireSubscription(
      @Param("tenantId") long tenantId,
      @Param("subscriptionId") long subscriptionId,
      @Param("expectedVersion") int expectedVersion,
      @Param("now") LocalDateTime now);

  SaleSubscriptionEntity findSubscriptionForContract(
      @Param("tenantId") long tenantId,
      @Param("subscriptionId") long subscriptionId);

  List<SaleSubscriptionItemEntity> listSubscriptionItems(
      @Param("tenantId") long tenantId,
      @Param("subscriptionId") long subscriptionId);

  int markSubscriptionConverted(
      @Param("tenantId") long tenantId,
      @Param("subscriptionId") long subscriptionId,
      @Param("contractId") long contractId,
      @Param("expectedVersion") int expectedVersion,
      @Param("now") LocalDateTime now);

  SaleInventoryGuardEntity findInventoryGuard(
      @Param("tenantId") long tenantId,
      @Param("resourceUnitId") long resourceUnitId);

  int insertInventoryGuardReserved(
      @Param("tenantId") long tenantId,
      @Param("resourceUnitId") long resourceUnitId,
      @Param("subscriptionId") long subscriptionId,
      @Param("now") LocalDateTime now);

  int reserveInventoryGuard(
      @Param("tenantId") long tenantId,
      @Param("resourceUnitId") long resourceUnitId,
      @Param("subscriptionId") long subscriptionId,
      @Param("expectedVersion") int expectedVersion,
      @Param("now") LocalDateTime now);

  int assignContractToInventoryGuard(
      @Param("tenantId") long tenantId,
      @Param("resourceUnitId") long resourceUnitId,
      @Param("subscriptionId") long subscriptionId,
      @Param("contractId") long contractId,
      @Param("now") LocalDateTime now);

  int releaseInventoryForSubscription(
      @Param("tenantId") long tenantId,
      @Param("subscriptionId") long subscriptionId,
      @Param("now") LocalDateTime now);

  int markInventorySoldByContract(
      @Param("tenantId") long tenantId,
      @Param("contractId") long contractId,
      @Param("now") LocalDateTime now);

  int insertContract(
      @Param("id") long id,
      @Param("tenantId") long tenantId,
      @Param("contractNo") String contractNo,
      @Param("subscriptionId") long subscriptionId,
      @Param("permitId") long permitId,
      @Param("assetId") long assetId,
      @Param("customerId") long customerId,
      @Param("deliveryMode") String deliveryMode,
      @Param("paymentMethod") String paymentMethod,
      @Param("estimatedArea") BigDecimal estimatedArea,
      @Param("unitPrice") BigDecimal unitPrice,
      @Param("contractTotalAmount") BigDecimal contractTotalAmount,
      @Param("landCostDeduction") BigDecimal landCostDeduction,
      @Param("escrowAccountId") long escrowAccountId,
      @Param("plannedDeliveryDate") LocalDate plannedDeliveryDate,
      @Param("orgId") Long orgId,
      @Param("teamId") Long teamId,
      @Param("ownerUserId") long ownerUserId,
      @Param("now") LocalDateTime now);

  int insertContractItem(
      @Param("id") long id,
      @Param("tenantId") long tenantId,
      @Param("contractId") long contractId,
      @Param("resourceUnitId") long resourceUnitId,
      @Param("estimatedArea") BigDecimal estimatedArea,
      @Param("unitPrice") BigDecimal unitPrice,
      @Param("amount") BigDecimal amount);

  List<Long> listContractResourceUnitIds(
      @Param("tenantId") long tenantId,
      @Param("contractId") long contractId);

  SaleContractEntity findContractForAreaSettlement(
      @Param("tenantId") long tenantId,
      @Param("contractId") long contractId);

  SaleContractEntity findContractForTitleTransfer(
      @Param("tenantId") long tenantId,
      @Param("contractId") long contractId);

  int markContractTitleTransferred(
      @Param("tenantId") long tenantId,
      @Param("contractId") long contractId,
      @Param("expectedVersion") int expectedVersion,
      @Param("now") LocalDateTime now);

  int bumpContractVersionCas(
      @Param("tenantId") long tenantId,
      @Param("contractId") long contractId,
      @Param("expectedVersion") int expectedVersion,
      @Param("now") LocalDateTime now);

  List<SaleContractEntity> listCustomerContracts(
      @Param("tenantId") long tenantId,
      @Param("customerId") long customerId);

  int insertPaymentMilestone(
      @Param("id") long id,
      @Param("tenantId") long tenantId,
      @Param("contractId") long contractId,
      @Param("milestoneSeq") int milestoneSeq,
      @Param("milestoneType") String milestoneType,
      @Param("dueDate") LocalDate dueDate,
      @Param("plannedAmount") BigDecimal plannedAmount,
      @Param("paidAmount") BigDecimal paidAmount,
      @Param("escrowRequired") int escrowRequired,
      @Param("escrowAccountId") long escrowAccountId,
      @Param("status") String status);

  int nextMilestoneSeq(
      @Param("tenantId") long tenantId,
      @Param("contractId") long contractId);

  List<SalePaymentMilestoneEntity> listPaymentMilestones(
      @Param("tenantId") long tenantId,
      @Param("contractId") long contractId);

  long countUnsettledMilestones(
      @Param("tenantId") long tenantId,
      @Param("contractId") long contractId);

  int markMilestoneSettled(
      @Param("tenantId") long tenantId,
      @Param("milestoneId") long milestoneId,
      @Param("paidAmount") BigDecimal paidAmount,
      @Param("expectedVersion") int expectedVersion);

  int insertOnlineFiling(
      @Param("id") long id,
      @Param("tenantId") long tenantId,
      @Param("contractId") long contractId,
      @Param("filingRequestNo") String filingRequestNo,
      @Param("provider") String provider,
      @Param("status") String status,
      @Param("now") LocalDateTime now);

  SaleOnlineFilingEntity findOnlineFiling(
      @Param("tenantId") long tenantId,
      @Param("filingId") long filingId);

  String findLatestFilingStatus(
      @Param("tenantId") long tenantId,
      @Param("contractId") long contractId);

  int updateOnlineFilingResult(
      @Param("tenantId") long tenantId,
      @Param("filingId") long filingId,
      @Param("expectedVersion") int expectedVersion,
      @Param("targetStatus") String targetStatus,
      @Param("govFilingNo") String govFilingNo,
      @Param("now") LocalDateTime now);

  List<SaleOnlineFilingEntity> listUnknownFilings(@Param("limit") int limit);

  int insertAreaSettlement(
      @Param("id") long id,
      @Param("tenantId") long tenantId,
      @Param("settlementNo") String settlementNo,
      @Param("contractId") long contractId,
      @Param("estimatedArea") BigDecimal estimatedArea,
      @Param("measuredArea") BigDecimal measuredArea,
      @Param("diffArea") BigDecimal diffArea,
      @Param("diffRatio") BigDecimal diffRatio,
      @Param("unitPrice") BigDecimal unitPrice,
      @Param("settlementRule") String settlementRule,
      @Param("buyerPayableDiff") BigDecimal buyerPayableDiff,
      @Param("developerAbsorbedAmount") BigDecimal developerAbsorbedAmount,
      @Param("buyerCanCancel") int buyerCanCancel,
      @Param("now") LocalDateTime now);

  long countSettledAreaSettlements(
      @Param("tenantId") long tenantId,
      @Param("contractId") long contractId);

  String findLatestAreaSettlementStatus(
      @Param("tenantId") long tenantId,
      @Param("contractId") long contractId);

  int insertMortgageApplication(
      @Param("id") long id,
      @Param("tenantId") long tenantId,
      @Param("mortgageNo") String mortgageNo,
      @Param("contractId") long contractId,
      @Param("bankCode") String bankCode,
      @Param("bankName") String bankName,
      @Param("loanAmount") BigDecimal loanAmount,
      @Param("loanTermMonths") int loanTermMonths,
      @Param("escrowAccountId") long escrowAccountId,
      @Param("disbursedAmount") BigDecimal disbursedAmount,
      @Param("status") String status,
      @Param("now") LocalDateTime now);

  long countDisbursedMortgages(
      @Param("tenantId") long tenantId,
      @Param("contractId") long contractId);

  List<SaleMortgageApplicationEntity> listUnknownMortgages(@Param("limit") int limit);

  int resolveUnknownMortgage(
      @Param("tenantId") long tenantId,
      @Param("mortgageId") long mortgageId,
      @Param("expectedVersion") int expectedVersion,
      @Param("status") String status,
      @Param("disbursedAmount") BigDecimal disbursedAmount,
      @Param("providerRef") String providerRef,
      @Param("now") LocalDateTime now);

  int insertTitleTransfer(
      @Param("id") long id,
      @Param("tenantId") long tenantId,
      @Param("transferNo") String transferNo,
      @Param("contractId") long contractId,
      @Param("handoverDate") LocalDate handoverDate,
      @Param("deedTaxCleared") int deedTaxCleared,
      @Param("maintenanceFundCleared") int maintenanceFundCleared,
      @Param("mortgageRegistered") int mortgageRegistered,
      @Param("certNo") String certNo,
      @Param("completedAt") LocalDateTime completedAt);

  int insertCancellation(
      @Param("id") long id,
      @Param("tenantId") long tenantId,
      @Param("cancelNo") String cancelNo,
      @Param("sourceType") String sourceType,
      @Param("sourceId") long sourceId,
      @Param("reasonCode") String reasonCode,
      @Param("applicantId") long applicantId,
      @Param("refundableAmount") BigDecimal refundableAmount,
      @Param("forfeitedDeposit") BigDecimal forfeitedDeposit,
      @Param("penaltyAmount") BigDecimal penaltyAmount,
      @Param("now") LocalDateTime now);

  SaleCancellationEntity findCancellation(
      @Param("tenantId") long tenantId,
      @Param("cancelId") long cancelId);

  int approveCancellation(
      @Param("tenantId") long tenantId,
      @Param("cancelId") long cancelId,
      @Param("approverId") long approverId,
      @Param("expectedVersion") int expectedVersion,
      @Param("now") LocalDateTime now);

  int markCommissionsClawbackPending(
      @Param("tenantId") long tenantId,
      @Param("contractId") long contractId);

  int insertCommission(
      @Param("id") long id,
      @Param("tenantId") long tenantId,
      @Param("commissionNo") String commissionNo,
      @Param("contractId") long contractId,
      @Param("channelType") String channelType,
      @Param("beneficiarySupplierId") long beneficiarySupplierId,
      @Param("commissionBaseAmount") BigDecimal commissionBaseAmount,
      @Param("commissionRate") BigDecimal commissionRate,
      @Param("grossCommission") BigDecimal grossCommission,
      @Param("triggerStage") String triggerStage,
      @Param("status") String status);

  SaleCommissionRecordEntity findAccruedCommission(
      @Param("tenantId") long tenantId,
      @Param("commissionId") long commissionId);

  int markCommissionEligible(
      @Param("tenantId") long tenantId,
      @Param("commissionId") long commissionId,
      @Param("expectedVersion") int expectedVersion);

  int insertContractSnapshot(
      @Param("id") long id,
      @Param("tenantId") long tenantId,
      @Param("contractId") long contractId,
      @Param("snapshotVersion") int snapshotVersion,
      @Param("snapshotType") String snapshotType,
      @Param("payload") String payload,
      @Param("createdAt") LocalDateTime createdAt);

  int nextSnapshotVersion(
      @Param("tenantId") long tenantId,
      @Param("contractId") long contractId,
      @Param("snapshotType") String snapshotType);
}
