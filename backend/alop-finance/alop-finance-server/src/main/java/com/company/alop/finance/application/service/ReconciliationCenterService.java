package com.company.alop.finance.application.service;

import com.company.alop.finance.domain.policy.ReconciliationPolicy;
import com.company.alop.finance.infrastructure.persistence.mapper.ReconciliationCenterMapper;
import com.company.alop.finance.infrastructure.reconciliation.ChannelStatementDownloadPort;
import com.company.alop.finance.infrastructure.reconciliation.RawStatementArchivePort;
import com.company.alop.framework.common.error.BusinessException;
import com.company.alop.framework.common.error.CommonErrors;
import com.company.alop.framework.common.error.ErrorDefinition;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.Timestamp;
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
        Map<String, Object> statement = mapper.findChannelStatement(tenantId, normChannel, statementDate);
        List<Map<String, Object>> chRows = statement == null
            ? List.of()
            : mapper.listChannelStatementItems(tenantId, toLong(col(statement, "id")));

        for (Map<String, Object> ch : chRows) {
          String tradeType = normalizeUpperOrDefault(toStr(col(ch, "trade_type")), "PAYMENT");
          if (!"TRANSFER".equals(tradeType) && !"PAYOUT".equals(tradeType) && !"REFUND".equals(tradeType)) {
            continue;
          }
          String tradeNo = toStr(col(ch, "channel_trade_no"));
          String merchantOrderNo = toStr(col(ch, "merchant_order_no"));
          BigDecimal chAmt = toMoney(col(ch, "amount"));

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

        List<Map<String, Object>> l3 = mapper.findCollectionAllocationMismatches(tenantId, startAt, endAt);
        for (Map<String, Object> row : l3) {
          long collectionId = toLong(col(row, "collection_id"));
          String exNo = "REX-L3-" + statementDate + "-" + collectionId;
          ensureException(
              mapper, tenantId, exNo, "L3_COLLECTION_ALLOCATION_MISMATCH", "CRITICAL",
              "COLLECTION", collectionId,
              null,
              toJson(Map.of(
                  "collectionId", String.valueOf(collectionId),
                  "collectionNo", strOrEmpty(toStr(col(row, "collection_no"))),
                  "collectionAmount", strOrEmpty(toStr(col(row, "collection_amount"))),
                  "recordedAllocated", strOrEmpty(toStr(col(row, "recorded_allocated_amount"))),
                  "actualAllocated", strOrEmpty(toStr(col(row, "actual_allocated_amount"))),
                  "recordedUnallocated", strOrEmpty(toStr(col(row, "recorded_unallocated_amount"))))));
          recordedNos.add(exNo);
        }

        List<Map<String, Object>> l4 = mapper.findInvoiceQuotaMismatches(tenantId);
        for (Map<String, Object> row : l4) {
          long allocId = toLong(col(row, "allocation_id"));
          String exNo = "REX-L4-" + statementDate + "-" + allocId;
          ensureException(
              mapper, tenantId, exNo, "L4_INVOICE_QUOTA_MISMATCH", "CRITICAL",
              "ALLOCATION", allocId,
              null,
              toJson(Map.of(
                  "allocationId", String.valueOf(allocId),
                  "allocationStatus", strOrEmpty(toStr(col(row, "allocation_status"))),
                  "allocationAmount", strOrEmpty(toStr(col(row, "allocation_amount"))),
                  "activeReservedAmount", strOrEmpty(toStr(col(row, "active_reserved_amount"))))));
          recordedNos.add(exNo);
        }

        List<Map<String, Object>> l5 = mapper.findUnbalancedLedgerEntries(tenantId, statementDate);
        for (Map<String, Object> row : l5) {
          long entryId = toLong(col(row, "entry_id"));
          String exNo = "REX-L5-" + statementDate + "-" + entryId;
          ensureException(
              mapper, tenantId, exNo, "L5_LEDGER_IMBALANCE", "CRITICAL",
              "ACCOUNTING_ENTRY", entryId,
              null,
              toJson(Map.of(
                  "entryId", String.valueOf(entryId),
                  "entryNo", strOrEmpty(toStr(col(row, "entry_no"))),
                  "debitTotal", strOrEmpty(toStr(col(row, "debit_total"))),
                  "creditTotal", strOrEmpty(toStr(col(row, "credit_total"))))));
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
        Map<String, Object> existingStmt = mapper.findChannelStatement(tenantId, normChannel, statementDate);
        long statementId;
        if (existingStmt != null) {
          statementId = toLong(col(existingStmt, "id"));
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
        Map<String, Object> existingBatch = mapper.findReconciliationBatchByDay(tenantId, normChannel, statementDate);
        long batchId;
        String batchNo;
        LocalDateTime startedAt;
        if (existingBatch != null) {
          String curStatus = toStr(col(existingBatch, "status"));
          if ("MATCHED".equals(curStatus) || "CLOSED".equals(curStatus)) {
            session.commit();
            committed = true;
            return toBatchSummary(existingBatch);
          }
          batchId = toLong(col(existingBatch, "id"));
          batchNo = toStr(col(existingBatch, "batch_no"));
          startedAt = toLocalDateTime(col(existingBatch, "started_at"));
          if (startedAt == null) {
            startedAt = now;
          }
          mapper.deleteReconciliationItemsByBatch(tenantId, batchId);
        } else {
          batchId = idGenerator.getAsLong();
          batchNo = "REC-" + normChannel + "-" + statementDate + "-" + batchId;
          startedAt = now;
          mapper.insertReconciliationBatch(batchId, tenantId, batchNo, normChannel, statementDate, "MATCHING", startedAt);
        }

        Map<String, Object> statement = mapper.findChannelStatement(tenantId, normChannel, statementDate);
        List<Map<String, Object>> channelItems = statement == null
            ? List.of()
            : mapper.listChannelStatementItems(tenantId, toLong(col(statement, "id")));
        List<Map<String, Object>> localRows = mapper.listCollectionsForDateRange(tenantId, startAt, endAt);

        Map<String, Map<String, Object>> localByKey = new HashMap<>();
        for (Map<String, Object> row : localRows) {
          String collNo = toStr(col(row, "collection_no"));
          Object sourceIdObj = col(row, "source_id");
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

        for (Map<String, Object> ch : channelItems) {
          String tradeNo = toStr(col(ch, "channel_trade_no"));
          String merchantOrderNo = toStr(col(ch, "merchant_order_no"));
          BigDecimal chAmt = toMoney(col(ch, "amount"));
          String chStatus = toStr(col(ch, "status"));
          LocalDateTime chTime = toLocalDateTime(col(ch, "occurred_at"));

          Map<String, Object> local = findMatchingLocal(localByKey, merchantOrderNo, tradeNo);
          BigDecimal localAmt = local == null ? null : toMoney(col(local, "amount"));
          String localStatus = local == null ? null : toStr(col(local, "status"));
          String paymentNo = local == null ? merchantOrderNo : toStr(col(local, "collection_no"));
          Long localId = local == null ? null : toLong(col(local, "id"));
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

        for (Map<String, Object> local : localRows) {
          long localId = toLong(col(local, "id"));
          if (matchedLocalIds.contains(localId)) {
            continue;
          }
          String collNo = toStr(col(local, "collection_no"));
          BigDecimal localAmt = toMoney(col(local, "amount"));
          String localStatus = toStr(col(local, "status"));
          LocalDateTime collTime = toLocalDateTime(col(local, "collection_date"));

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
      List<Map<String, Object>> latest = mapper.listReconciliationBatches(tenantId, null, null, null, 1);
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
      List<Map<String, Object>> rows = session.getMapper(ReconciliationCenterMapper.class)
          .listReconciliationBatches(tenantId, normChannel, statementDate, normStatus, safeLimit);
      List<ReconciliationBatchSummary> list = new ArrayList<>(rows.size());
      for (Map<String, Object> r : rows) {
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
      List<Map<String, Object>> rows = mapper.listReconciliationItems(tenantId, batchId, normResult, safeLimit);
      List<ReconciliationItemView> list = new ArrayList<>(rows.size());
      for (Map<String, Object> r : rows) {
        BigDecimal chAmt = toMoney(col(r, "channel_amount"));
        BigDecimal lcAmt = toMoney(col(r, "local_amount"));
        BigDecimal diff = (chAmt != null && lcAmt != null)
            ? chAmt.subtract(lcAmt).setScale(2, RoundingMode.HALF_UP)
            : null;
        list.add(new ReconciliationItemView(
            toLong(col(r, "id")),
            toLong(col(r, "batch_id")),
            toStr(col(r, "channel_trade_no")),
            toStr(col(r, "payment_no")),
            chAmt,
            lcAmt,
            diff,
            toStr(col(r, "channel_status")),
            toStr(col(r, "local_status")),
            toStr(col(r, "result_type")),
            toNullableLong(col(r, "exception_id"))));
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
      List<Map<String, Object>> rows = session.getMapper(ReconciliationCenterMapper.class)
          .listReconciliationExceptions(tenantId, normStatus, normSeverity, normType, safeLimit);
      List<ReconciliationExceptionView> list = new ArrayList<>(rows.size());
      for (Map<String, Object> r : rows) {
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
        Map<String, Object> existing = mapper.findReconciliationExceptionById(tenantId, exceptionId);
        if (existing == null) {
          throw new BusinessException(RECON_NOT_FOUND);
        }
        String curStatus = toStr(col(existing, "status"));
        if (!"OPEN".equals(curStatus)) {
          throw new BusinessException(RECON_ALREADY_RESOLVED);
        }
        if (mapper.resolveReconciliationException(
                tenantId, exceptionId, normType, resolutionReason.trim(), operatorId, now) != 1) {
          throw new BusinessException(CommonErrors.OPTIMISTIC_LOCK_CONFLICT);
        }
        Map<String, Object> updated = mapper.findReconciliationExceptionById(tenantId, exceptionId);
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
    Map<String, Object> existing = mapper.findReconciliationExceptionByNo(tenantId, exceptionNo);
    if (existing != null) {
      return toLong(col(existing, "id"));
    }
    long id = idGenerator.getAsLong();
    mapper.insertReconciliationException(
        id, tenantId, exceptionNo, exceptionType, severity, businessType, businessId,
        channelPayload, localPayload, "OPEN");
    return id;
  }

  private static Map<String, Object> findMatchingLocal(
      Map<String, Map<String, Object>> localByKey, String merchantOrderNo, String tradeNo) {
    if (merchantOrderNo != null && !merchantOrderNo.isBlank()) {
      Map<String, Object> found = localByKey.get(merchantOrderNo.trim());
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

  private static ReconciliationBatchSummary toBatchSummary(Map<String, Object> r) {
    return new ReconciliationBatchSummary(
        toLong(col(r, "id")),
        toStr(col(r, "batch_no")),
        toStr(col(r, "channel")),
        toLocalDate(col(r, "statement_date")),
        toStr(col(r, "status")),
        toLong(col(r, "total_channel_count")),
        toLong(col(r, "total_local_count")),
        toLong(col(r, "matched_count")),
        toLong(col(r, "exception_count")),
        toLocalDateTime(col(r, "started_at")),
        toLocalDateTime(col(r, "finished_at")));
  }

  private static ReconciliationExceptionView toExceptionView(Map<String, Object> r) {
    return new ReconciliationExceptionView(
        toLong(col(r, "id")),
        toStr(col(r, "exception_no")),
        toStr(col(r, "exception_type")),
        toStr(col(r, "severity")),
        toStr(col(r, "business_type")),
        toNullableLong(col(r, "business_id")),
        toStr(col(r, "channel_payload")),
        toStr(col(r, "local_payload")),
        toStr(col(r, "status")),
        toNullableLong(col(r, "owner_user_id")),
        toStr(col(r, "resolution_type")),
        toStr(col(r, "resolution_reason")),
        toNullableLong(col(r, "resolved_by")),
        toLocalDateTime(col(r, "resolved_at")));
  }

  private static LocalDateTime toUtc(Instant instant) {
    return LocalDateTime.ofInstant(instant, ZoneOffset.UTC);
  }

  private static Object col(Map<String, Object> row, String name) {
    if (row.containsKey(name)) return row.get(name);
    String upper = name.toUpperCase(Locale.ROOT);
    if (row.containsKey(upper)) return row.get(upper);
    return row.get(name.toLowerCase(Locale.ROOT));
  }

  private static long toLong(Object val) {
    if (val == null) return 0L;
    return val instanceof Number n ? n.longValue() : Long.parseLong(String.valueOf(val));
  }

  private static Long toNullableLong(Object val) {
    if (val == null) return null;
    return toLong(val);
  }

  private static String toStr(Object val) {
    return val == null ? null : String.valueOf(val);
  }

  private static BigDecimal toMoney(Object val) {
    if (val == null) return null;
    BigDecimal bd = val instanceof BigDecimal b ? b : new BigDecimal(String.valueOf(val));
    return bd.setScale(2, RoundingMode.HALF_UP);
  }

  private static LocalDate toLocalDate(Object val) {
    if (val == null) return null;
    if (val instanceof LocalDate ld) return ld;
    if (val instanceof java.sql.Date d) return d.toLocalDate();
    if (val instanceof java.util.Date d) return d.toInstant().atZone(ZoneOffset.UTC).toLocalDate();
    return LocalDate.parse(String.valueOf(val));
  }

  private static LocalDateTime toLocalDateTime(Object val) {
    if (val == null) return null;
    if (val instanceof LocalDateTime ldt) return ldt;
    if (val instanceof Timestamp ts) return ts.toLocalDateTime();
    if (val instanceof java.util.Date d) return LocalDateTime.ofInstant(d.toInstant(), ZoneOffset.UTC);
    return LocalDateTime.parse(String.valueOf(val).replace(' ', 'T'));
  }
}
