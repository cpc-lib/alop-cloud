package cc.ivera.alop.finance.application.service;

import cc.ivera.alop.finance.domain.policy.ReconciliationPolicy;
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
import cc.ivera.alop.finance.infrastructure.persistence.mapper.ReconciliationCenterMapper;
import cc.ivera.alop.finance.infrastructure.reconciliation.ChannelStatementDownloadPort;
import cc.ivera.alop.finance.infrastructure.reconciliation.RawStatementArchivePort;
import cc.ivera.alop.framework.common.error.BusinessException;
import cc.ivera.alop.framework.common.error.CommonErrors;
import cc.ivera.alop.framework.common.error.ErrorDefinition;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.LongSupplier;
import org.apache.ibatis.session.SqlSession;
import org.apache.ibatis.session.SqlSessionFactory;

/**
 * Phase 1 Reconciliation Center service implementing zero-tolerance L1/L2 matching,
 * cross-day buffer flagging (23:55-00:05), idempotent exception creation, and
 * audited exception resolution without mutating historical financial amounts.
 */
public class ReconciliationCenterService {

  private static final ErrorDefinition RECON_NOT_FOUND =
      new ErrorDefinition("RECONCILIATION_NOT_FOUND", 404, false, "Reconciliation record not found");
  private static final ErrorDefinition RECON_ALREADY_RESOLVED =
      new ErrorDefinition("RECONCILIATION_ALREADY_RESOLVED", 409, false, "Reconciliation exception is already resolved");
  private static final Set<String> ALLOWED_RESOLUTION_TYPES = Set.of(
      "RECHECK_CHANNEL", "PENDING_NEXT_DAY", "ADJUSTMENT_REQUESTED", "REFUND_INITIATED", "MANUAL_CLOSED");
  private static final LocalTime CROSS_DAY_START = LocalTime.of(23, 55);
  private static final LocalTime CROSS_DAY_END = LocalTime.of(0, 5);

  private final SqlSessionFactory sqlSessionFactory;
  private final LongSupplier idGenerator;
  private final Clock clock;
  private final Map<String, ChannelStatementDownloadPort> statementAdapters;
  private final RawStatementArchivePort rawStatementArchivePort;

  public ReconciliationCenterService(
      SqlSessionFactory sqlSessionFactory, LongSupplier idGenerator, Clock clock) {
    this(sqlSessionFactory, idGenerator, clock, Map.of(), null);
  }

  public ReconciliationCenterService(
      SqlSessionFactory sqlSessionFactory,
      LongSupplier idGenerator,
      Clock clock,
      List<ChannelStatementDownloadPort> adapters,
      RawStatementArchivePort rawStatementArchivePort) {
    this(sqlSessionFactory, idGenerator, clock, indexAdapters(adapters), rawStatementArchivePort);
  }

  private ReconciliationCenterService(
      SqlSessionFactory sqlSessionFactory,
      LongSupplier idGenerator,
      Clock clock,
      Map<String, ChannelStatementDownloadPort> statementAdapters,
      RawStatementArchivePort rawStatementArchivePort) {
    this.sqlSessionFactory = Objects.requireNonNull(sqlSessionFactory, "sqlSessionFactory must not be null");
    this.idGenerator = Objects.requireNonNull(idGenerator, "idGenerator must not be null");
    this.clock = Objects.requireNonNull(clock, "clock must not be null");
    this.statementAdapters = statementAdapters == null ? Map.of() : statementAdapters;
    this.rawStatementArchivePort = rawStatementArchivePort;
  }

  private static Map<String, ChannelStatementDownloadPort> indexAdapters(
      List<ChannelStatementDownloadPort> adapters) {
    if (adapters == null || adapters.isEmpty()) {
      return Map.of();
    }
    Map<String, ChannelStatementDownloadPort> map = new HashMap<>();
    for (ChannelStatementDownloadPort adapter : adapters) {
      map.put(adapter.channel().toUpperCase(Locale.ROOT), adapter);
    }
    return map;
  }

  public record StatementItemInput(
      String channelTradeNo,
      String merchantOrderNo,
      String tradeType,
      BigDecimal amount,
      String currency,
      String status,
      LocalDateTime occurredAt) {}

  public record StatementImportResult(
      long statementId,
      String channel,
      LocalDate statementDate,
      int importedCount,
      int skippedCount,
      String status) {}

  public record ReconciliationOverview(
      String latestBatchStatus,
      LocalDate latestStatementDate,
      long totalChannelCount,
      long totalLocalCount,
      long matchedCount,
      double matchRatePercent,
      long openExceptionCount,
      long criticalExceptionCount) {}

  public record ReconciliationBatchSummary(
      long id,
      String batchNo,
      String channel,
      LocalDate statementDate,
      String status,
      long totalChannelCount,
      long totalLocalCount,
      long matchedCount,
      long exceptionCount,
      LocalDateTime startedAt,
      LocalDateTime finishedAt) {}

  public record ReconciliationItemView(
      long id,
      long batchId,
      String channelTradeNo,
      String paymentNo,
      BigDecimal channelAmount,
      BigDecimal localAmount,
      BigDecimal diffAmount,
      String channelStatus,
      String localStatus,
      String resultType,
      Long exceptionId) {}

  public record ReconciliationExceptionView(
      long id,
      String exceptionNo,
      String exceptionType,
      String severity,
      String businessType,
      Long businessId,
      String channelPayload,
      String localPayload,
      String status,
      Long ownerUserId,
      String resolutionType,
      String resolutionReason,
      Long resolvedBy,
      LocalDateTime resolvedAt) {}

  public record FiveLayerReconciliationReport(
      LocalDate statementDate,
      int l3CollectionAllocationMismatches,
      int l4InvoiceQuotaMismatches,
      int l5LedgerImbalances,
      boolean balanced,
      int totalExceptionsRecorded,
      List<String> exceptionNos) {}

  public record AgreementCloseReadiness(
      long tenantId,
      long agreementId,
      boolean ready,
      long openReceivableCount,
      long openCriticalReconciliationCount,
      List<String> blockers) {}

  public record StatementPullResult(
      long statementId,
      String channel,
      LocalDate statementDate,
      String sourceRef,
      String sha256Hex,
      String archiveBucket,
      String archiveObjectKey,
      int importedCount,
      int skippedCount,
      String status) {}

  public record PayoutSnapshot(
      String withdrawNo,
      String channel,
      BigDecimal amount,
      String status,
      String providerBillNo) {}

  public record PayoutReconciliationReport(
      String channel,
      LocalDate statementDate,
      int matchedCount,
      int mismatchCount,
      int channelOnlyCount,
      int localOnlyCount,
      int unknownStaleCount,
      boolean balanced,
      List<String> exceptionNos) {}

  public record SagaStatusBucket(
      String sagaType,
      String status,
      long count) {}

  public record SagaDiscrepancyItem(
      long sagaId,
      String sagaType,
      String sagaKey,
      String status,
      String discrepancyKind,
      int attemptCount,
      String lastError,
      LocalDateTime nextRetryAt,
      LocalDateTime leaseUntil,
      LocalDateTime updatedAt,
      String failedStepName,
      String failedStepStatus,
      String failedStepError) {}

  public record UnreconciledRefundReservationItem(
      long reservationId,
      String reservationNo,
      String refundRequestId,
      BigDecimal reservedAmount,
      String currency,
      LocalDateTime createdAt,
      Long sagaId,
      String sagaStatus,
      String sagaLastError,
      String discrepancyKind) {}

  public record SagaDiscrepancyReport(
      LocalDateTime evaluatedAt,
      long manualInterventionCount,
      long retryWaitCount,
      long leaseExpiredCount,
      long unknownStepCount,
      long unreconciledRefundReservationCount,
      boolean healthy,
      List<SagaStatusBucket> statusBreakdown,
      List<SagaDiscrepancyItem> sagaDiscrepancies,
      List<UnreconciledRefundReservationItem> unreconciledRefundReservations,
      List<String> recordedExceptionNos) {}

  /**
   * Read-only Saga-dimension discrepancy report inspecting durable {@code saga_instance}/{@code saga_step}
   * health and cross-checking stale {@code RESERVED} {@code refund_amount_reservation} records.
   */
  public SagaDiscrepancyReport getSagaDiscrepancyReport(
      long tenantId, int staleThresholdMinutes, int limit) {
    return evaluateSagaDiscrepancies(tenantId, staleThresholdMinutes, limit, false);
  }

  /**
   * Executes Saga-dimension discrepancy check and idempotently records CRITICAL/HIGH
   * {@code reconciliation_exception} entries for manual-intervention, stalled-lease, and
   * unreconciled refund reservation discrepancies.
   */
  public SagaDiscrepancyReport reconcileSagaDiscrepancies(
      long tenantId, int staleThresholdMinutes, int limit) {
    return evaluateSagaDiscrepancies(tenantId, staleThresholdMinutes, limit, true);
  }

  private SagaDiscrepancyReport evaluateSagaDiscrepancies(
      long tenantId, int staleThresholdMinutes, int limit, boolean persistExceptions) {
    int safeMinutes = Math.max(0, Math.min(staleThresholdMinutes, 10080));
    int safeLimit = Math.max(1, Math.min(limit, 500));
    LocalDateTime now = toUtc(clock.instant());
    LocalDateTime staleBefore = now.minusMinutes(safeMinutes);

    try (SqlSession session = sqlSessionFactory.openSession(!persistExceptions)) {
      boolean committed = false;
      try {
        ReconciliationCenterMapper mapper = session.getMapper(ReconciliationCenterMapper.class);
        List<SagaStatusCountRowEntity> countRows = mapper.countSagasByTypeAndStatus(tenantId);
        List<SagaStatusBucket> buckets = new ArrayList<>(countRows.size());
        long manualCount = 0L;
        long retryWaitCount = 0L;
        for (SagaStatusCountRowEntity row : countRows) {
          buckets.add(new SagaStatusBucket(row.getSagaType(), row.getStatus(), row.getSagaCount()));
          if ("MANUAL_INTERVENTION".equals(row.getStatus())) {
            manualCount += row.getSagaCount();
          } else if ("RETRY_WAIT".equals(row.getStatus())) {
            retryWaitCount += row.getSagaCount();
          }
        }

        List<SagaDiscrepancyRowEntity> discRows = mapper.findSagaDiscrepancies(tenantId, now, safeLimit);
        List<SagaDiscrepancyItem> sagaItems = new ArrayList<>(discRows.size());
        long leaseExpiredCount = 0L;
        long unknownStepCount = 0L;
        List<String> recordedNos = new ArrayList<>();

        for (SagaDiscrepancyRowEntity row : discRows) {
          String kind = strOrEmpty(row.getDiscrepancyKind());
          if ("LEASE_EXPIRED_STALLED".equals(kind)) {
            leaseExpiredCount++;
          }
          if ("UNKNOWN".equals(row.getFailedStepStatus()) || "STEP_UNKNOWN".equals(kind)) {
            unknownStepCount++;
          }
          sagaItems.add(new SagaDiscrepancyItem(
              row.getSagaId(),
              row.getSagaType(),
              row.getSagaKey(),
              row.getStatus(),
              kind,
              row.getAttemptCount(),
              row.getLastError(),
              row.getNextRetryAt(),
              row.getLeaseUntil(),
              row.getUpdatedAt(),
              row.getFailedStepName(),
              row.getFailedStepStatus(),
              row.getFailedStepError()));

          if (persistExceptions && ("MANUAL_INTERVENTION".equals(kind)
              || "LEASE_EXPIRED_STALLED".equals(kind)
              || "STEP_UNKNOWN".equals(kind))) {
            String exType = "MANUAL_INTERVENTION".equals(kind) || "STEP_UNKNOWN".equals(kind)
                ? "SAGA_MANUAL_INTERVENTION"
                : "SAGA_LEASE_EXPIRED_STALLED";
            String severity = "SAGA_MANUAL_INTERVENTION".equals(exType) ? "CRITICAL" : "HIGH";
            String exNo = "REX-SAGA-" + row.getSagaId() + "-" + safeKey(kind);
            ensureException(
                mapper,
                tenantId,
                exNo,
                exType,
                severity,
                "SAGA_INSTANCE",
                row.getSagaId(),
                null,
                toJson(Map.of(
                    "sagaId", String.valueOf(row.getSagaId()),
                    "sagaType", strOrEmpty(row.getSagaType()),
                    "sagaKey", strOrEmpty(row.getSagaKey()),
                    "status", strOrEmpty(row.getStatus()),
                    "discrepancyKind", kind,
                    "failedStep", strOrEmpty(row.getFailedStepName()),
                    "lastError", strOrEmpty(row.getLastError()))));
            recordedNos.add(exNo);
          }
        }

        List<UnreconciledRefundReservationRowEntity> refundRows =
            mapper.findUnreconciledRefundReservations(tenantId, staleBefore, safeLimit);
        List<UnreconciledRefundReservationItem> refundItems = new ArrayList<>(refundRows.size());
        for (UnreconciledRefundReservationRowEntity row : refundRows) {
          String kind = row.getSagaId() == null
              ? "REFUND_RESERVATION_MISSING_SAGA"
              : "MANUAL_INTERVENTION".equals(row.getSagaStatus())
                  ? "REFUND_RESERVATION_SAGA_PARKED"
                  : "REFUND_RESERVATION_SAGA_STALLED";
          BigDecimal amount = scaleMoney(row.getReservedAmount());
          refundItems.add(new UnreconciledRefundReservationItem(
              row.getReservationId(),
              row.getReservationNo(),
              row.getRefundRequestId(),
              amount,
              row.getCurrency(),
              row.getCreatedAt(),
              row.getSagaId(),
              row.getSagaStatus(),
              row.getSagaLastError(),
              kind));
          if (persistExceptions) {
            String exNo = "REX-SAGA-REFUND-" + row.getReservationId();
            ensureException(
                mapper,
                tenantId,
                exNo,
                "SAGA_REFUND_RESERVATION_UNRECONCILED",
                "CRITICAL",
                "REFUND_RESERVATION",
                row.getReservationId(),
                null,
                toJson(Map.of(
                    "reservationNo", strOrEmpty(row.getReservationNo()),
                    "refundRequestId", strOrEmpty(row.getRefundRequestId()),
                    "reservedAmount", amount == null ? "" : amount.toPlainString(),
                    "sagaStatus", strOrEmpty(row.getSagaStatus()),
                    "discrepancyKind", kind)));
            recordedNos.add(exNo);
          }
        }

        if (persistExceptions) {
          session.commit();
          committed = true;
        }
        boolean healthy = manualCount == 0L
            && leaseExpiredCount == 0L
            && unknownStepCount == 0L
            && refundItems.isEmpty();
        return new SagaDiscrepancyReport(
            now,
            manualCount,
            retryWaitCount,
            leaseExpiredCount,
            unknownStepCount,
            refundItems.size(),
            healthy,
            List.copyOf(buckets),
            List.copyOf(sagaItems),
            List.copyOf(refundItems),
            List.copyOf(recordedNos));
      } finally {
        if (persistExceptions && !committed) {
          session.rollback();
        }
      }
    }
  }

  /**
   * T+1 payout reconciliation comparing channel_statement_item (trade_type in TRANSFER/PAYOUT/REFUND)
   * against alop-payment withdraw_order snapshots (fetched via internal API — zero cross-DB read).
   */
  public PayoutReconciliationReport reconcilePayouts(
      long tenantId,
      String channel,
      LocalDate statementDate,
      List<PayoutSnapshot> localPayouts) {
    String normChannel = normalizeChannel(channel);
    if (statementDate == null) {
      throw new IllegalArgumentException("statementDate is required");
    }
    List<PayoutSnapshot> safeLocal = localPayouts == null ? List.of() : localPayouts;
    Map<String, PayoutSnapshot> localByNo = new HashMap<>();
    for (PayoutSnapshot p : safeLocal) {
      if (p != null && p.withdrawNo() != null && !p.withdrawNo().isBlank()) {
        localByNo.put(p.withdrawNo().trim(), p);
      }
    }

    int matched = 0;
    int mismatch = 0;
    int channelOnly = 0;
    int localOnly = 0;
    int unknownStale = 0;
    Set<String> matchedLocalNos = new HashSet<>();
    List<String> recordedNos = new ArrayList<>();

    try (SqlSession session = sqlSessionFactory.openSession(false)) {
      boolean committed = false;
      try {
        ReconciliationCenterMapper mapper = session.getMapper(ReconciliationCenterMapper.class);
        ChannelStatementEntity statement = mapper.findChannelStatement(tenantId, normChannel, statementDate);
        List<ChannelStatementItemEntity> chRows = statement == null
            ? List.of()
            : mapper.listChannelStatementItems(tenantId, statement.getId());

        for (ChannelStatementItemEntity ch : chRows) {
          String tradeType = normalizeUpperOrDefault(ch.getTradeType(), "PAYMENT");
          if (!"TRANSFER".equals(tradeType) && !"PAYOUT".equals(tradeType) && !"REFUND".equals(tradeType)) {
            continue;
          }
          String tradeNo = ch.getChannelTradeNo();
          String merchantOrderNo = ch.getMerchantOrderNo();
          BigDecimal chAmt = scaleMoney(ch.getAmount());

          PayoutSnapshot local = merchantOrderNo != null ? localByNo.get(merchantOrderNo.trim()) : null;
          if (local == null) {
            channelOnly++;
            String exNo = "REX-PAY-CH-" + statementDate + "-" + safeKey(tradeNo);
            ensureException(
                mapper, tenantId, exNo, "PAYOUT_CHANNEL_ONLY", "HIGH",
                "WITHDRAW_ORDER", null,
                toJson(Map.of(
                    "channelTradeNo", strOrEmpty(tradeNo),
                    "merchantOrderNo", strOrEmpty(merchantOrderNo),
                    "amount", chAmt != null ? chAmt.toPlainString() : "")),
                null);
            recordedNos.add(exNo);
            continue;
          }

          matchedLocalNos.add(local.withdrawNo().trim());
          BigDecimal localAmt = local.amount() == null ? null : local.amount().setScale(2, RoundingMode.HALF_UP);
          if (ReconciliationPolicy.isMismatch(chAmt, localAmt)) {
            mismatch++;
            String exNo = "REX-PAY-DIFF-" + statementDate + "-" + safeKey(local.withdrawNo());
            ensureException(
                mapper, tenantId, exNo, "PAYOUT_AMOUNT_MISMATCH", "CRITICAL",
                "WITHDRAW_ORDER", null,
                toJson(Map.of(
                    "channelTradeNo", strOrEmpty(tradeNo),
                    "amount", chAmt != null ? chAmt.toPlainString() : "")),
                toJson(Map.of(
                    "withdrawNo", local.withdrawNo(),
                    "status", strOrEmpty(local.status()),
                    "amount", localAmt != null ? localAmt.toPlainString() : "")));
            recordedNos.add(exNo);
          } else {
            matched++;
          }
        }

        for (PayoutSnapshot local : safeLocal) {
          if (local == null || local.withdrawNo() == null) continue;
          if ("UNKNOWN".equalsIgnoreCase(local.status())) {
            unknownStale++;
            String exNo = "REX-PAY-UNK-" + statementDate + "-" + safeKey(local.withdrawNo());
            ensureException(
                mapper, tenantId, exNo, "PAYOUT_UNKNOWN_STALE", "HIGH",
                "WITHDRAW_ORDER", null,
                null,
                toJson(Map.of(
                    "withdrawNo", local.withdrawNo(),
                    "status", "UNKNOWN",
                    "amount", local.amount() != null ? local.amount().toPlainString() : "")));
            recordedNos.add(exNo);
          } else if ("SUCCEEDED".equalsIgnoreCase(local.status())
              && !matchedLocalNos.contains(local.withdrawNo().trim())) {
            localOnly++;
            String exNo = "REX-PAY-LC-" + statementDate + "-" + safeKey(local.withdrawNo());
            ensureException(
                mapper, tenantId, exNo, "PAYOUT_LOCAL_ONLY", "HIGH",
                "WITHDRAW_ORDER", null,
                null,
                toJson(Map.of(
                    "withdrawNo", local.withdrawNo(),
                    "status", local.status(),
                    "amount", local.amount() != null ? local.amount().toPlainString() : "")));
            recordedNos.add(exNo);
          }
        }

        session.commit();
        committed = true;
        boolean balanced = mismatch == 0 && channelOnly == 0 && localOnly == 0 && unknownStale == 0;
        return new PayoutReconciliationReport(
            normChannel, statementDate, matched, mismatch, channelOnly, localOnly,
            unknownStale, balanced, recordedNos);
      } finally {
        if (!committed) {
          session.rollback();
        }
      }
    }
  }

  /**
   * Phase 2: Executes L3 (Collection vs Allocation), L4 (Allocation vs Nuonuo Invoice Quota),
   * and L5 (Double-Entry Ledger SUM(DEBIT) == SUM(CREDIT)) zero-tolerance checks.
   * Persists idempotent CRITICAL reconciliation exceptions for any discrepancy found.
   */
  public FiveLayerReconciliationReport runFiveLayerCheck(long tenantId, LocalDate statementDate) {
    if (statementDate == null) {
      throw new IllegalArgumentException("statementDate is required");
    }
    LocalDateTime startAt = statementDate.atStartOfDay();
    LocalDateTime endAt = statementDate.plusDays(1).atStartOfDay();
    List<String> recordedNos = new ArrayList<>();

    try (SqlSession session = sqlSessionFactory.openSession(false)) {
      boolean committed = false;
      try {
        ReconciliationCenterMapper mapper = session.getMapper(ReconciliationCenterMapper.class);

        List<CollectionAllocationMismatchEntity> l3 = mapper.findCollectionAllocationMismatches(tenantId, startAt, endAt);
        for (CollectionAllocationMismatchEntity row : l3) {
          long collectionId = row.getCollectionId();
          String exNo = "REX-L3-" + statementDate + "-" + collectionId;
          ensureException(
              mapper, tenantId, exNo, "L3_COLLECTION_ALLOCATION_MISMATCH", "CRITICAL",
              "COLLECTION", collectionId,
              null,
              toJson(Map.of(
                  "collectionId", String.valueOf(collectionId),
                  "collectionNo", strOrEmpty(row.getCollectionNo()),
                  "collectionAmount", strOrEmpty(toPlainOrNull(row.getCollectionAmount())),
                  "recordedAllocated", strOrEmpty(toPlainOrNull(row.getRecordedAllocatedAmount())),
                  "actualAllocated", strOrEmpty(toPlainOrNull(row.getActualAllocatedAmount())),
                  "recordedUnallocated", strOrEmpty(toPlainOrNull(row.getRecordedUnallocatedAmount())))));
          recordedNos.add(exNo);
        }

        List<InvoiceQuotaMismatchEntity> l4 = mapper.findInvoiceQuotaMismatches(tenantId);
        for (InvoiceQuotaMismatchEntity row : l4) {
          long allocId = row.getAllocationId();
          String exNo = "REX-L4-" + statementDate + "-" + allocId;
          ensureException(
              mapper, tenantId, exNo, "L4_INVOICE_QUOTA_MISMATCH", "CRITICAL",
              "ALLOCATION", allocId,
              null,
              toJson(Map.of(
                  "allocationId", String.valueOf(allocId),
                  "allocationStatus", strOrEmpty(row.getAllocationStatus()),
                  "allocationAmount", strOrEmpty(toPlainOrNull(row.getAllocationAmount())),
                  "activeReservedAmount", strOrEmpty(toPlainOrNull(row.getActiveReservedAmount())))));
          recordedNos.add(exNo);
        }

        List<UnbalancedLedgerEntryEntity> l5 = mapper.findUnbalancedLedgerEntries(tenantId, statementDate);
        for (UnbalancedLedgerEntryEntity row : l5) {
          long entryId = row.getEntryId();
          String exNo = "REX-L5-" + statementDate + "-" + entryId;
          ensureException(
              mapper, tenantId, exNo, "L5_LEDGER_IMBALANCE", "CRITICAL",
              "ACCOUNTING_ENTRY", entryId,
              null,
              toJson(Map.of(
                  "entryId", String.valueOf(entryId),
                  "entryNo", strOrEmpty(row.getEntryNo()),
                  "debitTotal", strOrEmpty(toPlainOrNull(row.getDebitTotal())),
                  "creditTotal", strOrEmpty(toPlainOrNull(row.getCreditTotal())))));
          recordedNos.add(exNo);
        }

        session.commit();
        committed = true;
        boolean balanced = l3.isEmpty() && l4.isEmpty() && l5.isEmpty();
        return new FiveLayerReconciliationReport(
            statementDate, l3.size(), l4.size(), l5.size(), balanced, recordedNos.size(), recordedNos);
      } finally {
        if (!committed) {
          session.rollback();
        }
      }
    }
  }

  /**
   * Agreement CLOSED gate check: blocks closing when the agreement still has open receivables
   * or when the tenant has unresolved CRITICAL reconciliation exceptions.
   */
  public AgreementCloseReadiness checkAgreementCloseReadiness(long tenantId, long agreementId) {
    if (agreementId <= 0) {
      throw new IllegalArgumentException("agreementId must be positive");
    }
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      ReconciliationCenterMapper mapper = session.getMapper(ReconciliationCenterMapper.class);
      long openReceivables = mapper.countOpenReceivablesByAgreement(tenantId, agreementId);
      long openCritical = mapper.countOpenCriticalExceptionsForTenant(tenantId);
      List<String> blockers = new ArrayList<>();
      if (openReceivables > 0) {
        blockers.add("OPEN_RECEIVABLES");
      }
      if (openCritical > 0) {
        blockers.add("OPEN_CRITICAL_RECONCILIATION_EXCEPTIONS");
      }
      return new AgreementCloseReadiness(
          tenantId, agreementId, blockers.isEmpty(), openReceivables, openCritical, blockers);
    }
  }

  /**
   * Phase 3: Downloads official channel statement using TENANT_DIRECT credential_ref isolation,
   * archives raw CSV to MinIO with SHA-256 hash, and imports statement rows idempotently.
   */
  public StatementPullResult pullAndArchiveStatement(
      long tenantId,
      String channel,
      String merchantMode,
      String merchantId,
      String credentialRef,
      LocalDate statementDate) {
    String normChannel = normalizeChannel(channel);
    ChannelStatementDownloadPort adapter = statementAdapters.get(normChannel);
    if (adapter == null) {
      throw new BusinessException(new ErrorDefinition(
          "STATEMENT_CHANNEL_NOT_SUPPORTED", 400, false,
          "Unsupported statement download channel: " + normChannel));
    }
    ChannelStatementDownloadPort.ChannelCredentialBinding binding =
        new ChannelStatementDownloadPort.ChannelCredentialBinding(
            tenantId, normChannel,
            normalizeUpperOrDefault(merchantMode, "TENANT_DIRECT"),
            merchantId,
            credentialRef);
    ChannelStatementDownloadPort.DownloadedStatement downloaded = adapter.download(binding, statementDate);

    String archiveBucket = null;
    String archiveObjectKey = null;
    if (rawStatementArchivePort != null) {
      RawStatementArchivePort.ArchivedStatementFile archived = rawStatementArchivePort.archive(
          tenantId, normChannel, statementDate, downloaded.rawCsvContent(), downloaded.sha256Hex());
      archiveBucket = archived.bucket();
      archiveObjectKey = archived.objectKey();
    }

    StatementImportResult imported = importChannelStatement(
        tenantId, normChannel, statementDate, null, downloaded.items());
    return new StatementPullResult(
        imported.statementId(),
        normChannel,
        statementDate,
        downloaded.sourceRef(),
        downloaded.sha256Hex(),
        archiveBucket,
        archiveObjectKey,
        imported.importedCount(),
        imported.skippedCount(),
        imported.status());
  }

  public StatementImportResult importChannelStatement(
      long tenantId,
      String channel,
      LocalDate statementDate,
      Long fileId,
      List<StatementItemInput> items) {
    String normChannel = normalizeChannel(channel);
    if (statementDate == null) {
      throw new IllegalArgumentException("statementDate is required");
    }
    List<StatementItemInput> safeItems = items == null ? List.of() : items;

    try (SqlSession session = sqlSessionFactory.openSession(false)) {
      boolean committed = false;
      try {
        ReconciliationCenterMapper mapper = session.getMapper(ReconciliationCenterMapper.class);
        ChannelStatementEntity existingStmt = mapper.findChannelStatement(tenantId, normChannel, statementDate);
        long statementId;
        if (existingStmt != null) {
          statementId = existingStmt.getId();
        } else {
          statementId = idGenerator.getAsLong();
          mapper.insertChannelStatement(statementId, tenantId, normChannel, statementDate, fileId, "IMPORTED");
        }

        int imported = 0;
        int skipped = 0;
        for (StatementItemInput item : safeItems) {
          if (item == null || item.channelTradeNo() == null || item.channelTradeNo().isBlank()) {
            throw new IllegalArgumentException("channelTradeNo is required for every statement item");
          }
          if (item.amount() == null || item.amount().compareTo(BigDecimal.ZERO) < 0) {
            throw new IllegalArgumentException("amount must be non-negative");
          }
          String tradeNo = item.channelTradeNo().trim();
          if (mapper.findChannelStatementItemByTradeNo(tenantId, statementId, tradeNo) != null) {
            skipped++;
            continue;
          }
          String tradeType = normalizeUpperOrDefault(item.tradeType(), "PAYMENT");
          String currency = normalizeUpperOrDefault(item.currency(), "CNY");
          String status = normalizeUpperOrDefault(item.status(), "SUCCEEDED");
          LocalDateTime occurredAt = item.occurredAt() != null
              ? item.occurredAt()
              : statementDate.atStartOfDay().plusHours(12);
          mapper.insertChannelStatementItem(
              idGenerator.getAsLong(),
              tenantId,
              statementId,
              tradeNo,
              trimOrNull(item.merchantOrderNo()),
              tradeType,
              item.amount().setScale(2, RoundingMode.HALF_UP),
              currency,
              status,
              occurredAt);
          imported++;
        }

        mapper.updateChannelStatementStatus(tenantId, statementId, "IMPORTED");
        session.commit();
        committed = true;
        return new StatementImportResult(statementId, normChannel, statementDate, imported, skipped, "IMPORTED");
      } finally {
        if (!committed) {
          session.rollback();
        }
      }
    }
  }

  public ReconciliationBatchSummary executeReconciliationBatch(
      long tenantId, String channel, LocalDate statementDate) {
    String normChannel = normalizeChannel(channel);
    if (statementDate == null) {
      throw new IllegalArgumentException("statementDate is required");
    }
    LocalDateTime now = toUtc(clock.instant());
    LocalDateTime startAt = statementDate.atStartOfDay();
    LocalDateTime endAt = statementDate.plusDays(1).atStartOfDay();

    try (SqlSession session = sqlSessionFactory.openSession(false)) {
      boolean committed = false;
      try {
        ReconciliationCenterMapper mapper = session.getMapper(ReconciliationCenterMapper.class);
        ReconciliationBatchRowEntity existingBatch = mapper.findReconciliationBatchByDay(tenantId, normChannel, statementDate);
        long batchId;
        String batchNo;
        LocalDateTime startedAt;
        if (existingBatch != null) {
          String curStatus = existingBatch.getStatus();
          if ("MATCHED".equals(curStatus) || "CLOSED".equals(curStatus)) {
            session.commit();
            committed = true;
            return toBatchSummary(existingBatch);
          }
          batchId = existingBatch.getId();
          batchNo = existingBatch.getBatchNo();
          startedAt = existingBatch.getStartedAt();
          if (startedAt == null) {
            startedAt = now;
          }
          if (mapper.claimReconciliationBatchForRerun(tenantId, batchId, startedAt) != 1) {
            session.rollback();
            throw new BusinessException(CommonErrors.OPTIMISTIC_LOCK_CONFLICT);
          }
          mapper.deleteReconciliationItemsByBatch(tenantId, batchId);
        } else {
          batchId = idGenerator.getAsLong();
          batchNo = "REC-" + normChannel + "-" + statementDate + "-" + batchId;
          startedAt = now;
          mapper.insertReconciliationBatch(batchId, tenantId, batchNo, normChannel, statementDate, "MATCHING", startedAt);
        }

        ChannelStatementEntity statement = mapper.findChannelStatement(tenantId, normChannel, statementDate);
        List<ChannelStatementItemEntity> channelItems = statement == null
            ? List.of()
            : mapper.listChannelStatementItems(tenantId, statement.getId());
        List<CollectionRecordRowEntity> localRows = mapper.listCollectionsForDateRange(tenantId, startAt, endAt);

        Map<String, CollectionRecordRowEntity> localByKey = new HashMap<>();
        for (CollectionRecordRowEntity row : localRows) {
          String collNo = row.getCollectionNo();
          Long sourceIdObj = row.getSourceId();
          if (collNo != null && !collNo.isBlank()) {
            localByKey.put(collNo.trim(), row);
          }
          if (sourceIdObj != null) {
            localByKey.put(String.valueOf(sourceIdObj).trim(), row);
          }
        }

        Set<Long> matchedLocalIds = new HashSet<>();
        long matchedCount = 0L;
        long exceptionCount = 0L;

        for (ChannelStatementItemEntity ch : channelItems) {
          String tradeNo = ch.getChannelTradeNo();
          String merchantOrderNo = ch.getMerchantOrderNo();
          BigDecimal chAmt = scaleMoney(ch.getAmount());
          String chStatus = ch.getStatus();
          LocalDateTime chTime = ch.getOccurredAt();

          CollectionRecordRowEntity local = findMatchingLocal(localByKey, merchantOrderNo, tradeNo);
          BigDecimal localAmt = local == null ? null : scaleMoney(local.getAmount());
          String localStatus = local == null ? null : local.getStatus();
          String paymentNo = local == null ? merchantOrderNo : local.getCollectionNo();
          Long localId = local == null ? null : local.getId();
          if (localId != null) {
            matchedLocalIds.add(localId);
          }

          String baseResult = ReconciliationPolicy.classify(chAmt, localAmt);
          String resultType = baseResult;
          if ("CHANNEL_ONLY".equals(baseResult) && isCrossDayWindow(chTime)) {
            resultType = "PENDING_NEXT_DAY";
          }

          Long exceptionId = null;
          if ("MATCHED".equals(resultType)) {
            matchedCount++;
          } else {
            exceptionCount++;
            String severity = severityFor(resultType);
            String exNo = "REX-" + batchId + "-CH-" + safeKey(tradeNo);
            exceptionId = ensureException(
                mapper,
                tenantId,
                exNo,
                resultType,
                severity,
                "COLLECTION",
                localId,
                toJson(Map.of(
                    "channelTradeNo", strOrEmpty(tradeNo),
                    "merchantOrderNo", strOrEmpty(merchantOrderNo),
                    "amount", chAmt != null ? chAmt.toPlainString() : "",
                    "status", strOrEmpty(chStatus),
                    "occurredAt", chTime != null ? chTime.toString() : "")),
                local == null
                    ? null
                    : toJson(Map.of(
                        "collectionId", String.valueOf(localId),
                        "collectionNo", strOrEmpty(paymentNo),
                        "amount", localAmt != null ? localAmt.toPlainString() : "",
                        "status", strOrEmpty(localStatus))));
          }

          mapper.insertReconciliationItem(
              idGenerator.getAsLong(),
              tenantId,
              batchId,
              tradeNo,
              paymentNo,
              chAmt,
              localAmt,
              chStatus,
              localStatus,
              resultType,
              exceptionId);
        }

        for (CollectionRecordRowEntity local : localRows) {
          long localId = local.getId();
          if (matchedLocalIds.contains(localId)) {
            continue;
          }
          String collNo = local.getCollectionNo();
          BigDecimal localAmt = scaleMoney(local.getAmount());
          String localStatus = local.getStatus();
          LocalDateTime collTime = local.getCollectionDate();

          String resultType = isCrossDayWindow(collTime) ? "PENDING_NEXT_DAY" : "LOCAL_ONLY";
          String severity = severityFor(resultType);
          exceptionCount++;
          String exNo = "REX-" + batchId + "-LC-" + localId;
          Long exceptionId = ensureException(
              mapper,
              tenantId,
              exNo,
              resultType,
              severity,
              "COLLECTION",
              localId,
              null,
              toJson(Map.of(
                  "collectionId", String.valueOf(localId),
                  "collectionNo", strOrEmpty(collNo),
                  "amount", localAmt != null ? localAmt.toPlainString() : "",
                  "status", strOrEmpty(localStatus),
                  "collectionDate", collTime != null ? collTime.toString() : "")));

          mapper.insertReconciliationItem(
              idGenerator.getAsLong(),
              tenantId,
              batchId,
              null,
              collNo,
              null,
              localAmt,
              null,
              localStatus,
              resultType,
              exceptionId);
        }

        String finalStatus = exceptionCount == 0 ? "MATCHED" : "EXCEPTION";
        LocalDateTime finishedAt = toUtc(clock.instant());
        mapper.updateReconciliationBatchResult(
            tenantId,
            batchId,
            finalStatus,
            channelItems.size(),
            localRows.size(),
            matchedCount,
            exceptionCount,
            finishedAt);
        session.commit();
        committed = true;
        return new ReconciliationBatchSummary(
            batchId,
            batchNo,
            normChannel,
            statementDate,
            finalStatus,
            channelItems.size(),
            localRows.size(),
            matchedCount,
            exceptionCount,
            startedAt,
            finishedAt);
      } finally {
        if (!committed) {
          session.rollback();
        }
      }
    }
  }

  public ReconciliationOverview getOverview(long tenantId) {
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      ReconciliationCenterMapper mapper = session.getMapper(ReconciliationCenterMapper.class);
      List<ReconciliationBatchRowEntity> latest = mapper.listReconciliationBatches(tenantId, null, null, null, 1);
      long openCount = mapper.countExceptionsByStatus(tenantId, "OPEN");
      long criticalCount = mapper.countOpenExceptionsBySeverity(tenantId, "CRITICAL");
      if (latest.isEmpty()) {
        return new ReconciliationOverview("PENDING", null, 0L, 0L, 0L, 100.0, openCount, criticalCount);
      }
      ReconciliationBatchSummary batch = toBatchSummary(latest.get(0));
      long totalCompared = Math.max(batch.totalChannelCount(), batch.totalLocalCount());
      double rate = totalCompared == 0
          ? 100.0
          : BigDecimal.valueOf(batch.matchedCount() * 100.0 / totalCompared)
              .setScale(2, RoundingMode.HALF_UP)
              .doubleValue();
      return new ReconciliationOverview(
          batch.status(),
          batch.statementDate(),
          batch.totalChannelCount(),
          batch.totalLocalCount(),
          batch.matchedCount(),
          rate,
          openCount,
          criticalCount);
    }
  }

  public List<ReconciliationBatchSummary> listBatches(
      long tenantId, String channel, LocalDate statementDate, String status, int limit) {
    String normChannel = blankToNullUpper(channel);
    String normStatus = blankToNullUpper(status);
    int safeLimit = Math.max(1, Math.min(limit, 200));
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      List<ReconciliationBatchRowEntity> rows = session.getMapper(ReconciliationCenterMapper.class)
          .listReconciliationBatches(tenantId, normChannel, statementDate, normStatus, safeLimit);
      List<ReconciliationBatchSummary> list = new ArrayList<>(rows.size());
      for (ReconciliationBatchRowEntity r : rows) {
        list.add(toBatchSummary(r));
      }
      return list;
    }
  }

  public List<ReconciliationItemView> listBatchItems(
      long tenantId, long batchId, String resultType, int limit) {
    String normResult = blankToNullUpper(resultType);
    int safeLimit = Math.max(1, Math.min(limit, 500));
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      ReconciliationCenterMapper mapper = session.getMapper(ReconciliationCenterMapper.class);
      if (mapper.findReconciliationBatchById(tenantId, batchId) == null) {
        throw new BusinessException(RECON_NOT_FOUND);
      }
      List<ReconciliationItemEntity> rows = mapper.listReconciliationItems(tenantId, batchId, normResult, safeLimit);
      List<ReconciliationItemView> list = new ArrayList<>(rows.size());
      for (ReconciliationItemEntity r : rows) {
        BigDecimal chAmt = scaleMoney(r.getChannelAmount());
        BigDecimal lcAmt = scaleMoney(r.getLocalAmount());
        BigDecimal diff = (chAmt != null && lcAmt != null)
            ? chAmt.subtract(lcAmt).setScale(2, RoundingMode.HALF_UP)
            : null;
        list.add(new ReconciliationItemView(
            r.getId(),
            r.getBatchId(),
            r.getChannelTradeNo(),
            r.getPaymentNo(),
            chAmt,
            lcAmt,
            diff,
            r.getChannelStatus(),
            r.getLocalStatus(),
            r.getResultType(),
            r.getExceptionId()));
      }
      return list;
    }
  }

  public List<ReconciliationExceptionView> listExceptions(
      long tenantId, String status, String severity, String exceptionType, int limit) {
    String normStatus = blankToNullUpper(status);
    String normSeverity = blankToNullUpper(severity);
    String normType = blankToNullUpper(exceptionType);
    int safeLimit = Math.max(1, Math.min(limit, 200));
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      List<ReconciliationExceptionEntity> rows = session.getMapper(ReconciliationCenterMapper.class)
          .listReconciliationExceptions(tenantId, normStatus, normSeverity, normType, safeLimit);
      List<ReconciliationExceptionView> list = new ArrayList<>(rows.size());
      for (ReconciliationExceptionEntity r : rows) {
        list.add(toExceptionView(r));
      }
      return list;
    }
  }

  public ReconciliationExceptionView resolveException(
      long tenantId,
      long exceptionId,
      String resolutionType,
      String resolutionReason,
      long operatorId) {
    String normType = normalizeUpperOrDefault(resolutionType, "");
    if (!ALLOWED_RESOLUTION_TYPES.contains(normType)) {
      throw new IllegalArgumentException(
          "resolutionType must be one of " + ALLOWED_RESOLUTION_TYPES);
    }
    if (resolutionReason == null || resolutionReason.isBlank()) {
      throw new IllegalArgumentException("resolutionReason is required for audit trail");
    }
    LocalDateTime now = toUtc(clock.instant());

    try (SqlSession session = sqlSessionFactory.openSession(false)) {
      boolean committed = false;
      try {
        ReconciliationCenterMapper mapper = session.getMapper(ReconciliationCenterMapper.class);
        ReconciliationExceptionEntity existing = mapper.findReconciliationExceptionById(tenantId, exceptionId);
        if (existing == null) {
          throw new BusinessException(RECON_NOT_FOUND);
        }
        String curStatus = existing.getStatus();
        if (!"OPEN".equals(curStatus)) {
          throw new BusinessException(RECON_ALREADY_RESOLVED);
        }
        if (mapper.resolveReconciliationException(
                tenantId, exceptionId, normType, resolutionReason.trim(), operatorId, now) != 1) {
          throw new BusinessException(CommonErrors.OPTIMISTIC_LOCK_CONFLICT);
        }
        ReconciliationExceptionEntity updated = mapper.findReconciliationExceptionById(tenantId, exceptionId);
        session.commit();
        committed = true;
        return toExceptionView(updated);
      } finally {
        if (!committed) {
          session.rollback();
        }
      }
    }
  }

  private long ensureException(
      ReconciliationCenterMapper mapper,
      long tenantId,
      String exceptionNo,
      String exceptionType,
      String severity,
      String businessType,
      Long businessId,
      String channelPayload,
      String localPayload) {
    ReconciliationExceptionEntity existing = mapper.findReconciliationExceptionByNo(tenantId, exceptionNo);
    if (existing != null) {
      return existing.getId();
    }
    long id = idGenerator.getAsLong();
    try {
      mapper.insertReconciliationException(
          id, tenantId, exceptionNo, exceptionType, severity, businessType, businessId,
          channelPayload, localPayload, "OPEN");
      return id;
    } catch (RuntimeException ex) {
      if (isDuplicateKey(ex)) {
        ReconciliationExceptionEntity raced = mapper.findReconciliationExceptionByNo(tenantId, exceptionNo);
        if (raced != null) {
          return raced.getId();
        }
      }
      throw ex;
    }
  }

  private static boolean isDuplicateKey(Throwable ex) {
    for (Throwable t = ex; t != null; t = t.getCause()) {
      if (t instanceof java.sql.SQLException sqlEx) {
        if (sqlEx.getErrorCode() == 1062 || "23505".equals(sqlEx.getSQLState())
            || "23000".equals(sqlEx.getSQLState())) {
          return true;
        }
      }
    }
    return false;
  }

  private static CollectionRecordRowEntity findMatchingLocal(
      Map<String, CollectionRecordRowEntity> localByKey, String merchantOrderNo, String tradeNo) {
    if (merchantOrderNo != null && !merchantOrderNo.isBlank()) {
      CollectionRecordRowEntity found = localByKey.get(merchantOrderNo.trim());
      if (found != null) {
        return found;
      }
    }
    if (tradeNo != null && !tradeNo.isBlank()) {
      return localByKey.get(tradeNo.trim());
    }
    return null;
  }

  private static boolean isCrossDayWindow(LocalDateTime dt) {
    if (dt == null) {
      return false;
    }
    LocalTime t = dt.toLocalTime();
    return !t.isBefore(CROSS_DAY_START) || !t.isAfter(CROSS_DAY_END);
  }

  private static String severityFor(String resultType) {
    return switch (resultType) {
      case "AMOUNT_MISMATCH" -> "CRITICAL";
      case "CHANNEL_ONLY", "LOCAL_ONLY" -> "HIGH";
      case "PENDING_NEXT_DAY" -> "LOW";
      default -> "MEDIUM";
    };
  }

  private static String safeKey(String raw) {
    if (raw == null || raw.isBlank()) {
      return "UNKNOWN";
    }
    String cleaned = raw.trim().replaceAll("[^A-Za-z0-9_-]", "");
    return cleaned.length() > 32 ? cleaned.substring(0, 32) : cleaned;
  }

  private static String toJson(Map<String, String> map) {
    StringBuilder sb = new StringBuilder("{");
    boolean first = true;
    for (Map.Entry<String, String> e : map.entrySet()) {
      if (!first) sb.append(',');
      first = false;
      sb.append('"').append(escapeJson(e.getKey())).append("\":\"")
          .append(escapeJson(e.getValue() == null ? "" : e.getValue())).append('"');
    }
    return sb.append('}').toString();
  }

  private static String escapeJson(String s) {
    return s.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n").replace("\r", "\\r");
  }

  private static String normalizeChannel(String channel) {
    if (channel == null || channel.isBlank()) {
      throw new IllegalArgumentException("channel is required");
    }
    return channel.trim().toUpperCase(Locale.ROOT);
  }

  private static String normalizeUpperOrDefault(String val, String fallback) {
    return (val == null || val.isBlank()) ? fallback : val.trim().toUpperCase(Locale.ROOT);
  }

  private static String blankToNullUpper(String val) {
    return (val == null || val.isBlank()) ? null : val.trim().toUpperCase(Locale.ROOT);
  }

  private static String trimOrNull(String val) {
    return (val == null || val.isBlank()) ? null : val.trim();
  }

  private static String strOrEmpty(String val) {
    return val == null ? "" : val;
  }

  private static ReconciliationBatchSummary toBatchSummary(ReconciliationBatchRowEntity r) {
    return new ReconciliationBatchSummary(
        r.getId(),
        r.getBatchNo(),
        r.getChannel(),
        r.getStatementDate(),
        r.getStatus(),
        r.getTotalChannelCount() == null ? 0L : r.getTotalChannelCount(),
        r.getTotalLocalCount() == null ? 0L : r.getTotalLocalCount(),
        r.getMatchedCount() == null ? 0L : r.getMatchedCount(),
        r.getExceptionCount() == null ? 0L : r.getExceptionCount(),
        r.getStartedAt(),
        r.getFinishedAt());
  }

  private static ReconciliationExceptionView toExceptionView(ReconciliationExceptionEntity r) {
    return new ReconciliationExceptionView(
        r.getId(),
        r.getExceptionNo(),
        r.getExceptionType(),
        r.getSeverity(),
        r.getBusinessType(),
        r.getBusinessId(),
        r.getChannelPayload(),
        r.getLocalPayload(),
        r.getStatus(),
        r.getOwnerUserId(),
        r.getResolutionType(),
        r.getResolutionReason(),
        r.getResolvedBy(),
        r.getResolvedAt());
  }

  private static LocalDateTime toUtc(Instant instant) {
    return LocalDateTime.ofInstant(instant, ZoneOffset.UTC);
  }

  private static BigDecimal scaleMoney(BigDecimal val) {
    return val == null ? null : val.setScale(2, RoundingMode.HALF_UP);
  }

  private static String toPlainOrNull(BigDecimal val) {
    return val == null ? null : val.toPlainString();
  }
}
