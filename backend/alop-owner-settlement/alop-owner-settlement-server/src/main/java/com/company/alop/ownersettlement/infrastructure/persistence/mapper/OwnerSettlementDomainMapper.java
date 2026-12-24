package com.company.alop.ownersettlement.infrastructure.persistence.mapper;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import org.apache.ibatis.annotations.Param;

/**
 * MyBatis-Plus XML mapper backing the domain repositories of {@code alop-owner-settlement}.
 *
 * <p>Every statement enforces {@code tenant_id = #{tenantId}}, uses optimistic CAS
 * ({@code version = #{expectedVersion}}), and never uses pessimistic row locks.
 */
public interface OwnerSettlementDomainMapper {

  // ---- property_owner ----

  int insertPropertyOwner(
      @Param("id") long id,
      @Param("tenantId") long tenantId,
      @Param("ownerNo") String ownerNo,
      @Param("ownerType") String ownerType,
      @Param("ownerName") String ownerName,
      @Param("taxNo") String taxNo,
      @Param("status") String status,
      @Param("version") int version,
      @Param("createdAt") LocalDateTime createdAt,
      @Param("updatedAt") LocalDateTime updatedAt);

  int updatePropertyOwnerCas(
      @Param("tenantId") long tenantId,
      @Param("id") long id,
      @Param("ownerName") String ownerName,
      @Param("taxNo") String taxNo,
      @Param("status") String status,
      @Param("expectedVersion") int expectedVersion,
      @Param("updatedAt") LocalDateTime updatedAt);

  Map<String, Object> findPropertyOwnerById(
      @Param("tenantId") long tenantId,
      @Param("id") long id);

  Map<String, Object> findPropertyOwnerByOwnerNo(
      @Param("tenantId") long tenantId,
      @Param("ownerNo") String ownerNo);

  List<Map<String, Object>> findPropertyOwnersByTenant(
      @Param("tenantId") long tenantId);

  // ---- owner_operating_agreement ----

  int insertOperatingAgreement(
      @Param("id") long id,
      @Param("tenantId") long tenantId,
      @Param("ownerId") long ownerId,
      @Param("assetId") long assetId,
      @Param("agreementNo") String agreementNo,
      @Param("effectiveFrom") LocalDateTime effectiveFrom,
      @Param("effectiveTo") LocalDateTime effectiveTo,
      @Param("status") String status,
      @Param("version") int version,
      @Param("createdAt") LocalDateTime createdAt,
      @Param("updatedAt") LocalDateTime updatedAt);

  int updateOperatingAgreementCas(
      @Param("tenantId") long tenantId,
      @Param("id") long id,
      @Param("status") String status,
      @Param("expectedVersion") int expectedVersion,
      @Param("updatedAt") LocalDateTime updatedAt);

  Map<String, Object> findOperatingAgreementById(
      @Param("tenantId") long tenantId,
      @Param("id") long id);

  List<Map<String, Object>> findOperatingAgreementsByOwner(
      @Param("tenantId") long tenantId,
      @Param("ownerId") long ownerId);

  List<Map<String, Object>> findOperatingAgreementsByOwnerAndAsset(
      @Param("tenantId") long tenantId,
      @Param("ownerId") long ownerId,
      @Param("assetId") long assetId);

  // ---- owner_settlement_rule ----

  int insertSettlementRule(
      @Param("id") long id,
      @Param("tenantId") long tenantId,
      @Param("agreementId") long agreementId,
      @Param("ruleType") String ruleType,
      @Param("ruleJson") String ruleJson,
      @Param("effectiveFrom") LocalDateTime effectiveFrom,
      @Param("effectiveTo") LocalDateTime effectiveTo,
      @Param("versionNo") int versionNo,
      @Param("status") String status);

  int updateSettlementRuleStatus(
      @Param("tenantId") long tenantId,
      @Param("id") long id,
      @Param("status") String status);

  Map<String, Object> findSettlementRuleById(
      @Param("tenantId") long tenantId,
      @Param("id") long id);

  List<Map<String, Object>> findSettlementRulesByAgreement(
      @Param("tenantId") long tenantId,
      @Param("agreementId") long agreementId);

  List<Map<String, Object>> findSettlementRulesByTenant(
      @Param("tenantId") long tenantId);

  // ---- owner_settlement_batch ----

  int insertBatch(
      @Param("id") long id,
      @Param("tenantId") long tenantId,
      @Param("batchNo") String batchNo,
      @Param("ownerId") long ownerId,
      @Param("periodStart") LocalDate periodStart,
      @Param("periodEnd") LocalDate periodEnd,
      @Param("grossEligibleAmount") BigDecimal grossEligibleAmount,
      @Param("deductionAmount") BigDecimal deductionAmount,
      @Param("payableAmount") BigDecimal payableAmount,
      @Param("currency") String currency,
      @Param("status") String status,
      @Param("version") int version,
      @Param("createdAt") LocalDateTime createdAt,
      @Param("updatedAt") LocalDateTime updatedAt);

  int updateBatchCas(
      @Param("tenantId") long tenantId,
      @Param("id") long id,
      @Param("grossEligibleAmount") BigDecimal grossEligibleAmount,
      @Param("deductionAmount") BigDecimal deductionAmount,
      @Param("payableAmount") BigDecimal payableAmount,
      @Param("status") String status,
      @Param("expectedVersion") int expectedVersion,
      @Param("updatedAt") LocalDateTime updatedAt);

  Map<String, Object> findBatchById(
      @Param("tenantId") long tenantId,
      @Param("id") long id);

  Map<String, Object> findBatchByBatchNo(
      @Param("tenantId") long tenantId,
      @Param("batchNo") String batchNo);

  List<Map<String, Object>> findBatchesByTenant(
      @Param("tenantId") long tenantId,
      @Param("ownerId") Long ownerId,
      @Param("status") String status);

  // ---- owner_settlement_item ----

  int insertBatchItem(
      @Param("id") long id,
      @Param("tenantId") long tenantId,
      @Param("batchId") long batchId,
      @Param("sourceType") String sourceType,
      @Param("sourceId") long sourceId,
      @Param("grossAmount") BigDecimal grossAmount,
      @Param("deductionAmount") BigDecimal deductionAmount,
      @Param("settlementAmount") BigDecimal settlementAmount,
      @Param("calculationTraceJson") String calculationTraceJson);

  int updateBatchItemTrace(
      @Param("tenantId") long tenantId,
      @Param("batchId") long batchId,
      @Param("sourceType") String sourceType,
      @Param("sourceId") long sourceId,
      @Param("calculationTraceJson") String calculationTraceJson);

  int deleteBatchItems(
      @Param("tenantId") long tenantId,
      @Param("batchId") long batchId);

  List<Map<String, Object>> findItemsByBatchId(
      @Param("tenantId") long tenantId,
      @Param("batchId") long batchId);

  // ---- owner_statement (persisted over owner_settlement_batch + OWNER_STATEMENT marker item) ----

  int updateStatementCas(
      @Param("tenantId") long tenantId,
      @Param("id") long id,
      @Param("status") String status,
      @Param("expectedVersion") int expectedVersion,
      @Param("updatedAt") LocalDateTime updatedAt);

  int updateStatementTimestampCas(
      @Param("tenantId") long tenantId,
      @Param("id") long id,
      @Param("expectedVersion") int expectedVersion,
      @Param("updatedAt") LocalDateTime updatedAt);

  Map<String, Object> findStatementById(
      @Param("tenantId") long tenantId,
      @Param("id") long id);

  List<Map<String, Object>> findStatementsByOwner(
      @Param("tenantId") long tenantId,
      @Param("ownerId") long ownerId);
}
