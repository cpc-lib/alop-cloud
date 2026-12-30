package cc.ivera.alop.finance.infrastructure.persistence.mapper;

import cc.ivera.alop.finance.infrastructure.persistence.entity.ChannelStatementEntity;
import cc.ivera.alop.finance.infrastructure.persistence.entity.ChannelStatementItemEntity;
import cc.ivera.alop.finance.infrastructure.persistence.entity.CollectionAllocationMismatchEntity;
import cc.ivera.alop.finance.infrastructure.persistence.entity.CollectionRecordRowEntity;
import cc.ivera.alop.finance.infrastructure.persistence.entity.InvoiceQuotaMismatchEntity;
import cc.ivera.alop.finance.infrastructure.persistence.entity.ReconciliationBatchRowEntity;
import cc.ivera.alop.finance.infrastructure.persistence.entity.ReconciliationExceptionEntity;
import cc.ivera.alop.finance.infrastructure.persistence.entity.ReconciliationItemEntity;
import cc.ivera.alop.finance.infrastructure.persistence.entity.SagaDiscrepancyRowEntity;
import cc.ivera.alop.finance.infrastructure.persistence.entity.SagaStatusCountRowEntity;
import cc.ivera.alop.finance.infrastructure.persistence.entity.UnbalancedLedgerEntryEntity;
import cc.ivera.alop.finance.infrastructure.persistence.entity.UnreconciledRefundReservationRowEntity;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
public interface ReconciliationCenterMapper {

  ChannelStatementEntity findChannelStatement(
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

  ChannelStatementItemEntity findChannelStatementItemByTradeNo(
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

  List<ChannelStatementItemEntity> listChannelStatementItems(
      @Param("tenantId") long tenantId,
      @Param("statementId") long statementId);

  List<CollectionRecordRowEntity> listCollectionsForDateRange(
      @Param("tenantId") long tenantId,
      @Param("startAt") LocalDateTime startAt,
      @Param("endAt") LocalDateTime endAt);

  List<ReconciliationBatchRowEntity> listReconciliationBatches(
      @Param("tenantId") long tenantId,
      @Param("channel") String channel,
      @Param("statementDate") LocalDate statementDate,
      @Param("status") String status,
      @Param("limit") int limit);

  ReconciliationBatchRowEntity findReconciliationBatchByDay(
      @Param("tenantId") long tenantId,
      @Param("channel") String channel,
      @Param("statementDate") LocalDate statementDate);

  ReconciliationBatchRowEntity findReconciliationBatchById(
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

  int claimReconciliationBatchForRerun(
      @Param("tenantId") long tenantId,
      @Param("id") long id,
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

  List<ReconciliationItemEntity> listReconciliationItems(
      @Param("tenantId") long tenantId,
      @Param("batchId") long batchId,
      @Param("resultType") String resultType,
      @Param("limit") int limit);

  ReconciliationExceptionEntity findReconciliationExceptionByNo(
      @Param("tenantId") long tenantId,
      @Param("exceptionNo") String exceptionNo);

  ReconciliationExceptionEntity findReconciliationExceptionById(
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

  List<ReconciliationExceptionEntity> listReconciliationExceptions(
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

  List<CollectionAllocationMismatchEntity> findCollectionAllocationMismatches(
      @Param("tenantId") long tenantId,
      @Param("startAt") LocalDateTime startAt,
      @Param("endAt") LocalDateTime endAt);

  List<InvoiceQuotaMismatchEntity> findInvoiceQuotaMismatches(
      @Param("tenantId") long tenantId);

  List<UnbalancedLedgerEntryEntity> findUnbalancedLedgerEntries(
      @Param("tenantId") long tenantId,
      @Param("postingDate") LocalDate postingDate);

  long countOpenReceivablesByAgreement(
      @Param("tenantId") long tenantId,
      @Param("agreementId") long agreementId);

  long countOpenCriticalExceptionsForTenant(
      @Param("tenantId") long tenantId);

  List<ChannelStatementItemEntity> listChannelStatementItemsAfterId(
      @Param("tenantId") long tenantId,
      @Param("statementId") long statementId,
      @Param("afterId") long afterId,
      @Param("limit") int limit);

  List<CollectionRecordRowEntity> listCollectionsAfterId(
      @Param("tenantId") long tenantId,
      @Param("startAt") LocalDateTime startAt,
      @Param("endAt") LocalDateTime endAt,
      @Param("afterId") long afterId,
      @Param("limit") int limit);

  List<SagaStatusCountRowEntity> countSagasByTypeAndStatus(
      @Param("tenantId") long tenantId);

  List<SagaDiscrepancyRowEntity> findSagaDiscrepancies(
      @Param("tenantId") long tenantId,
      @Param("now") LocalDateTime now,
      @Param("limit") int limit);

  List<UnreconciledRefundReservationRowEntity> findUnreconciledRefundReservations(
      @Param("tenantId") long tenantId,
      @Param("staleBefore") LocalDateTime staleBefore,
      @Param("limit") int limit);

  long countAllSagasByStatus(@Param("status") String status);

  long countAllLeaseExpiredSagas(@Param("now") LocalDateTime now);

  long countAllUnknownSagaSteps();

  long countAllUnreconciledRefundReservations(@Param("staleBefore") LocalDateTime staleBefore);
}
