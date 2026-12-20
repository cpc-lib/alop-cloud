package com.company.alop.ownersettlement.infrastructure.persistence.mapper;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import org.apache.ibatis.annotations.Param;

/** MyBatis-Plus XML mapper for property owners, settlement batches, and termination readiness probes. */
public interface OwnerSettlementMapper {

  int insertBatch(
      @Param("id") long id,
      @Param("tenantId") long tenantId,
      @Param("batchNo") String batchNo,
      @Param("ownerId") long ownerId,
      @Param("periodStart") LocalDate periodStart,
      @Param("periodEnd") LocalDate periodEnd,
      @Param("grossAmount") BigDecimal grossAmount,
      @Param("deductionAmount") BigDecimal deductionAmount,
      @Param("payableAmount") BigDecimal payableAmount,
      @Param("currency") String currency,
      @Param("now") LocalDateTime now);

  int approveBatchCas(
      @Param("tenantId") long tenantId,
      @Param("batchId") long batchId,
      @Param("expectedVersion") int expectedVersion,
      @Param("updatedAt") LocalDateTime updatedAt);

  String findBatchStatus(@Param("tenantId") long tenantId, @Param("batchId") long batchId);

  List<Map<String, Object>> listPropertyOwners(@Param("tenantId") long tenantId);

  int insertPropertyOwner(
      @Param("id") long id,
      @Param("tenantId") long tenantId,
      @Param("ownerNo") String ownerNo,
      @Param("ownerType") String ownerType,
      @Param("ownerName") String ownerName,
      @Param("taxNo") String taxNo,
      @Param("now") LocalDateTime now);

  List<Map<String, Object>> listSettlementBatches(
      @Param("tenantId") long tenantId,
      @Param("ownerId") Long ownerId,
      @Param("status") String status);

  long countActiveOwnerAgreements(@Param("tenantId") long tenantId);

  long countOpenSettlementBatches(@Param("tenantId") long tenantId);
}
