package com.company.alop.finance.infrastructure.persistence.mapper;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
public interface ReconciliationCenterMapper {

  Map<String, Object> findChannelStatement(
      @Param("tenantId") long tenantId,
      @Param("channel") String channel,
      @Param("statementDate") LocalDate statementDate);

  int insertChannelStatement(
      @Param("id") long id,
      @Param("tenantId") long tenantId,
      @Param("channel") String channel,
      @Param("statementDate") LocalDate statementDate,
      @Param("fileId") Long fileId,
      @Param("status") String status);

  int updateChannelStatementStatus(
      @Param("tenantId") long tenantId,
      @Param("id") long id,
      @Param("status") String status);

  Map<String, Object> findChannelStatementItemByTradeNo(
      @Param("tenantId") long tenantId,
      @Param("statementId") long statementId,
      @Param("channelTradeNo") String channelTradeNo);

  int insertChannelStatementItem(
      @Param("id") long id,
      @Param("tenantId") long tenantId,
      @Param("statementId") long statementId,
      @Param("channelTradeNo") String channelTradeNo,
      @Param("merchantOrderNo") String merchantOrderNo,
      @Param("tradeType") String tradeType,
      @Param("amount") BigDecimal amount,
      @Param("currency") String currency,
      @Param("status") String status,
      @Param("occurredAt") LocalDateTime occurredAt);

  List<Map<String, Object>> listChannelStatementItems(
      @Param("tenantId") long tenantId,
      @Param("statementId") long statementId);

  List<Map<String, Object>> listCollectionsForDateRange(
      @Param("tenantId") long tenantId,
      @Param("startAt") LocalDateTime startAt,
      @Param("endAt") LocalDateTime endAt);

  List<Map<String, Object>> listReconciliationBatches(
      @Param("tenantId") long tenantId,
      @Param("channel") String channel,
      @Param("statementDate") LocalDate statementDate,
      @Param("status") String status,
      @Param("limit") int limit);

  Map<String, Object> findReconciliationBatchByDay(
      @Param("tenantId") long tenantId,
      @Param("channel") String channel,
      @Param("statementDate") LocalDate statementDate);

  Map<String, Object> findReconciliationBatchById(
      @Param("tenantId") long tenantId,
      @Param("batchId") long batchId);

  int insertReconciliationBatch(
      @Param("id") long id,
      @Param("tenantId") long tenantId,
      @Param("batchNo") String batchNo,
      @Param("channel") String channel,
      @Param("statementDate") LocalDate statementDate,
      @Param("status") String status,
      @Param("startedAt") LocalDateTime startedAt);

  int updateReconciliationBatchResult(
      @Param("tenantId") long tenantId,
      @Param("id") long id,
      @Param("status") String status,
      @Param("totalChannelCount") long totalChannelCount,
      @Param("totalLocalCount") long totalLocalCount,
      @Param("matchedCount") long matchedCount,
      @Param("exceptionCount") long exceptionCount,
      @Param("finishedAt") LocalDateTime finishedAt);

  int updateReconciliationBatchClosed(
      @Param("tenantId") long tenantId,
      @Param("id") long id,
      @Param("finishedAt") LocalDateTime finishedAt);

  int deleteReconciliationItemsByBatch(
      @Param("tenantId") long tenantId,
      @Param("batchId") long batchId);

  int insertReconciliationItem(
      @Param("id") long id,
      @Param("tenantId") long tenantId,
      @Param("batchId") long batchId,
      @Param("channelTradeNo") String channelTradeNo,
      @Param("paymentNo") String paymentNo,
      @Param("channelAmount") BigDecimal channelAmount,
      @Param("localAmount") BigDecimal localAmount,
      @Param("channelStatus") String channelStatus,
      @Param("localStatus") String localStatus,
      @Param("resultType") String resultType,
      @Param("exceptionId") Long exceptionId);

  List<Map<String, Object>> listReconciliationItems(
      @Param("tenantId") long tenantId,
      @Param("batchId") long batchId,
      @Param("resultType") String resultType,
      @Param("limit") int limit);

  Map<String, Object> findReconciliationExceptionByNo(
      @Param("tenantId") long tenantId,
      @Param("exceptionNo") String exceptionNo);

  Map<String, Object> findReconciliationExceptionById(
      @Param("tenantId") long tenantId,
      @Param("exceptionId") long exceptionId);

  int insertReconciliationException(
      @Param("id") long id,
      @Param("tenantId") long tenantId,
      @Param("exceptionNo") String exceptionNo,
      @Param("exceptionType") String exceptionType,
      @Param("severity") String severity,
      @Param("businessType") String businessType,
      @Param("businessId") Long businessId,
      @Param("channelPayload") String channelPayload,
      @Param("localPayload") String localPayload,
      @Param("status") String status);

  List<Map<String, Object>> listReconciliationExceptions(
      @Param("tenantId") long tenantId,
      @Param("status") String status,
      @Param("severity") String severity,
      @Param("exceptionType") String exceptionType,
      @Param("limit") int limit);

  int resolveReconciliationException(
      @Param("tenantId") long tenantId,
      @Param("exceptionId") long exceptionId,
      @Param("resolutionType") String resolutionType,
      @Param("resolutionReason") String resolutionReason,
      @Param("resolvedBy") long resolvedBy,
      @Param("resolvedAt") LocalDateTime resolvedAt);

  long countExceptionsByStatus(
      @Param("tenantId") long tenantId,
      @Param("status") String status);

  long countOpenExceptionsBySeverity(
      @Param("tenantId") long tenantId,
      @Param("severity") String severity);

  List<Map<String, Object>> findCollectionAllocationMismatches(
      @Param("tenantId") long tenantId,
      @Param("startAt") LocalDateTime startAt,
      @Param("endAt") LocalDateTime endAt);

  List<Map<String, Object>> findInvoiceQuotaMismatches(
      @Param("tenantId") long tenantId);

  List<Map<String, Object>> findUnbalancedLedgerEntries(
      @Param("tenantId") long tenantId,
      @Param("postingDate") LocalDate postingDate);

  long countOpenReceivablesByAgreement(
      @Param("tenantId") long tenantId,
      @Param("agreementId") long agreementId);

  long countOpenCriticalExceptionsForTenant(
      @Param("tenantId") long tenantId);

  List<Map<String, Object>> listChannelStatementItemsAfterId(
      @Param("tenantId") long tenantId,
      @Param("statementId") long statementId,
      @Param("afterId") long afterId,
      @Param("limit") int limit);

  List<Map<String, Object>> listCollectionsAfterId(
      @Param("tenantId") long tenantId,
      @Param("startAt") LocalDateTime startAt,
      @Param("endAt") LocalDateTime endAt,
      @Param("afterId") long afterId,
      @Param("limit") int limit);
}
