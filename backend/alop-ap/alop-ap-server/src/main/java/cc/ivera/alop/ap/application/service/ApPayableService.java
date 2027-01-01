package cc.ivera.alop.ap.application.service;

import cc.ivera.alop.ap.infrastructure.persistence.entity.PayableRowEntity;
import cc.ivera.alop.ap.infrastructure.persistence.entity.PaymentRequestItemRowEntity;
import cc.ivera.alop.ap.infrastructure.persistence.entity.PaymentRequestRowEntity;
import cc.ivera.alop.ap.infrastructure.persistence.entity.SupplierRowEntity;
import cc.ivera.alop.ap.infrastructure.persistence.mapper.ApMapper;
import cc.ivera.alop.framework.audit.AuditLogEntry;
import cc.ivera.alop.framework.audit.JdbcAuditLogWriter;
import cc.ivera.alop.framework.common.error.BusinessException;
import cc.ivera.alop.framework.common.error.CommonErrors;
import cc.ivera.alop.framework.common.error.ErrorDefinition;
import cc.ivera.alop.framework.common.messaging.InternalEventContext;
import cc.ivera.alop.framework.mybatis.MybatisSqlSessionFactoryHelper;
import cc.ivera.alop.framework.outbox.JdbcOutboxStore;
import cc.ivera.alop.framework.outbox.OutboxEvent;
import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.SQLException;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;
import java.util.UUID;
import java.util.function.LongSupplier;
import javax.sql.DataSource;
import org.apache.ibatis.session.SqlSession;
import org.apache.ibatis.session.SqlSessionFactory;

/**
 * Lock-free, optimistic-CAS MyBatis-Plus + XML AP Payable service enforcing AP-001
 * (payout cannot exceed payable).
 */
public class ApPayableService {

  public static final String PAYOUT_COMPLETED_EVENT = "ap.payout.completed.v1";

  private final SqlSessionFactory sqlSessionFactory;
  private final LongSupplier idGenerator;
  private final Clock clock;
  private final JdbcAuditLogWriter auditLogWriter;
  private volatile JdbcOutboxStore outboxStore;
  private volatile InternalEventContext.Provider internalContextProvider;

  public void setOutboxSupport(
      JdbcOutboxStore outboxStore, InternalEventContext.Provider internalContextProvider) {
    this.outboxStore = outboxStore;
    this.internalContextProvider = internalContextProvider;
  }

  public static final ErrorDefinition AP_NOT_FOUND =
      new ErrorDefinition("AP_RESOURCE_NOT_FOUND", 404, false, "AP resource not found");

  public record SupplierView(
      long id, long tenantId, String supplierNo, String supplierName, String supplierType,
      String taxNo, String bankName, String status, int version) {}

  public record PayableView(
      long id, long tenantId, String payableNo, long supplierId, String sourceType, long sourceId,
      String currency, BigDecimal payableAmount, BigDecimal paidAmount, BigDecimal outstandingAmount,
      LocalDate dueDate, String status, int version) {}

  public record PaymentRequestItemCmd(long payableId, BigDecimal amount) {}

  public record PaymentRequestView(
      long id, long tenantId, String requestNo, long supplierId,
      String currency, BigDecimal requestedAmount, String status, int version) {}

  public record PayoutOrderView(
      String payoutNo, long paymentRequestId, long supplierId,
      String currency, BigDecimal amount, String status, Instant succeededAt) {}

  public record ClaimedWithdrawRequest(
      long requestId, String previousStatus, int versionAfterClaim) {}

  public ApPayableService(DataSource dataSource, LongSupplier idGenerator, Clock clock) {
    this(dataSource, idGenerator, clock, null);
  }

  public ApPayableService(
      DataSource dataSource, LongSupplier idGenerator, Clock clock, JdbcAuditLogWriter auditLogWriter) {
    this(MybatisSqlSessionFactoryHelper.build(
        Objects.requireNonNull(dataSource, "dataSource must not be null"),
        List.of(ApMapper.class),
        List.of("mapper/ApMapper.xml")), idGenerator, clock, auditLogWriter);
  }

  public ApPayableService(
      SqlSessionFactory sqlSessionFactory, LongSupplier idGenerator, Clock clock, JdbcAuditLogWriter auditLogWriter) {
    this.sqlSessionFactory = Objects.requireNonNull(sqlSessionFactory, "sqlSessionFactory must not be null");
    this.idGenerator = Objects.requireNonNull(idGenerator, "idGenerator must not be null");
    this.clock = Objects.requireNonNull(clock, "clock must not be null");
    this.auditLogWriter = auditLogWriter;
  }

  public long createPayable(
      long tenantId, String payableNo, long supplierId, String sourceType, long sourceId,
      String currency, BigDecimal amount, LocalDate dueDate) throws SQLException {
    long id = idGenerator.getAsLong();
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      session.getMapper(ApMapper.class).insertPayable(
          id, tenantId, payableNo, supplierId, sourceType, sourceId, currency, amount, dueDate, toUtc(clock.instant()));
    }
    return id;
  }

  public void recordPayout(long tenantId, long payableId, int expectedVersion, BigDecimal payoutAmount)
      throws SQLException {
    if (payoutAmount == null || payoutAmount.compareTo(BigDecimal.ZERO) <= 0) {
      throw new BusinessException(CommonErrors.TENANT_CONTEXT_REQUIRED);
    }
    Instant now = clock.instant();
    try (SqlSession session = sqlSessionFactory.openSession(false)) {
      try {
        if (session.getMapper(ApMapper.class)
            .recordPayoutCas(tenantId, payableId, expectedVersion, payoutAmount, toUtc(now)) != 1) {
          throw new BusinessException(CommonErrors.OPTIMISTIC_LOCK_CONFLICT);
        }
        if (auditLogWriter != null) {
          auditLogWriter.append(session.getConnection(), AuditLogEntry.simple(
              tenantId, null, "AP_PAYABLE", payableId, "PAYOUT",
              "{\"version\":" + expectedVersion + "}",
              "{\"payoutAmount\":\"" + payoutAmount.toPlainString() + "\",\"version\":" + (expectedVersion + 1) + "}",
              "payable payout recorded", null, now));
        }
        session.commit();
      } catch (SQLException | RuntimeException | Error ex) {
        session.rollback();
        throw ex;
      }
    }
  }

  public BigDecimal findOutstanding(long tenantId, long payableId) throws SQLException {
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      return session.getMapper(ApMapper.class).findOutstanding(tenantId, payableId);
    }
  }

  public List<SupplierView> listSuppliers(long tenantId) throws SQLException {
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      return session.getMapper(ApMapper.class).listSuppliers(tenantId).stream()
          .map(r -> new SupplierView(
              r.getId(), r.getTenantId(), r.getSupplierNo(), r.getSupplierName(),
              r.getSupplierType(), r.getTaxNo(), r.getBankName(), r.getStatus(),
              r.getVersion() == null ? 0 : r.getVersion()))
          .toList();
    }
  }

  public SupplierView createSupplier(
      long tenantId, String supplierNo, String supplierName, String supplierType,
      String taxNo, String bankName, String bankAccountToken) throws SQLException {
    if (supplierName == null || supplierName.isBlank() || supplierType == null || supplierType.isBlank()) {
      throw new IllegalArgumentException("supplierName and supplierType must not be blank");
    }
    long id = idGenerator.getAsLong();
    String resolvedNo = (supplierNo == null || supplierNo.isBlank()) ? "SUP-" + id : supplierNo.trim();
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      session.getMapper(ApMapper.class).insertSupplier(
          id, tenantId, resolvedNo, supplierName.trim(), supplierType.trim(),
          taxNo, bankName, bankAccountToken, toUtc(clock.instant()));
    }
    return new SupplierView(id, tenantId, resolvedNo, supplierName.trim(), supplierType.trim(),
        taxNo, bankName, "ACTIVE", 0);
  }

  public List<PayableView> listPayables(long tenantId, Long supplierId, String status) throws SQLException {
    String cleanStatus = (status != null && !status.isBlank()) ? status.trim() : null;
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      return session.getMapper(ApMapper.class).listPayables(tenantId, supplierId, cleanStatus).stream()
          .map(r -> new PayableView(
              r.getId(), r.getTenantId(), r.getPayableNo(), r.getSupplierId(),
              r.getSourceType(), r.getSourceId(), r.getCurrency(),
              r.getPayableAmount(), r.getPaidAmount(), r.getOutstandingAmount(),
              r.getDueDate(), r.getStatus(), r.getVersion() == null ? 0 : r.getVersion()))
          .toList();
    }
  }

  public PaymentRequestView createPaymentRequest(
      long tenantId, String currency, List<PaymentRequestItemCmd> items) throws SQLException {
    if (currency == null || currency.isBlank() || items == null || items.isEmpty()) {
      throw new IllegalArgumentException("currency and items must not be empty");
    }
    String resolvedCurrency = currency.trim().toUpperCase(Locale.ROOT);
    // Sort and merge by payableId asc so multi-payable requests acquire row locks in canonical order.
    Map<Long, BigDecimal> mergedItems = new TreeMap<>();
    for (PaymentRequestItemCmd item : items) {
      if (item == null || item.amount() == null || item.amount().compareTo(BigDecimal.ZERO) <= 0) {
        throw new IllegalArgumentException("payment item amount must be positive");
      }
      mergedItems.merge(item.payableId(), item.amount(), BigDecimal::add);
    }

    // Read expected payable versions BEFORE opening the write TX so our first UPDATE inside
    // openSession(false) acquires InnoDB X-locks before MySQL RR establishes its MVCC ReadView.
    Map<Long, Integer> expectedVersions = new HashMap<>();
    try (SqlSession readSession = sqlSessionFactory.openSession(true)) {
      ApMapper readMapper = readSession.getMapper(ApMapper.class);
      for (Long payableId : mergedItems.keySet()) {
        PayableRowEntity pre = readMapper.findPayableById(tenantId, payableId);
        if (pre == null) {
          throw new BusinessException(AP_NOT_FOUND);
        }
        if (!"OPEN".equals(pre.getStatus()) && !"PARTIAL".equals(pre.getStatus())) {
          throw new BusinessException(CommonErrors.OPTIMISTIC_LOCK_CONFLICT);
        }
        expectedVersions.put(payableId, pre.getVersion() == null ? 0 : pre.getVersion());
      }
    }

    LocalDateTime now = toUtc(clock.instant());
    long requestId = idGenerator.getAsLong();
    String requestNo = "APR-" + requestId;

    try (SqlSession session = sqlSessionFactory.openSession(false)) {
      ApMapper mapper = session.getMapper(ApMapper.class);
      try {
        // 1. Serialize concurrent requests per payable via optimistic version CAS FIRST in the TX.
        for (Long payableId : mergedItems.keySet()) {
          int expectedVersion = expectedVersions.get(payableId);
          if (mapper.bumpPayableVersionCas(tenantId, payableId, expectedVersion, now) != 1) {
            throw new BusinessException(CommonErrors.OPTIMISTIC_LOCK_CONFLICT);
          }
        }
        // 2. Re-read fresh outstanding and active requested sum under serialized parent row version.
        Long supplierId = null;
        BigDecimal total = BigDecimal.ZERO;
        for (Map.Entry<Long, BigDecimal> entry : mergedItems.entrySet()) {
          long payableId = entry.getKey();
          BigDecimal reqAmount = entry.getValue();
          PayableRowEntity row = mapper.findPayableSupplierAndOutstanding(tenantId, payableId);
          if (row == null) {
            throw new BusinessException(AP_NOT_FOUND);
          }
          long rowSupplier = row.getSupplierId();
          if (supplierId == null) {
            supplierId = rowSupplier;
          } else if (supplierId != rowSupplier) {
            throw new IllegalArgumentException("All payables in a payment request must share the same supplier");
          }
          BigDecimal outstanding = row.getOutstandingAmount() == null ? BigDecimal.ZERO : row.getOutstandingAmount();
          BigDecimal alreadyRequested = mapper.sumActiveRequestedAmountForPayable(tenantId, payableId);
          if (alreadyRequested == null) {
            alreadyRequested = BigDecimal.ZERO;
          }
          if (outstanding.subtract(alreadyRequested).compareTo(reqAmount) < 0) {
            throw new BusinessException(CommonErrors.OPTIMISTIC_LOCK_CONFLICT);
          }
          total = total.add(reqAmount);
        }
        mapper.insertPaymentRequest(requestId, tenantId, requestNo, supplierId, resolvedCurrency, total, now);
        for (Map.Entry<Long, BigDecimal> entry : mergedItems.entrySet()) {
          mapper.insertPaymentRequestItem(
              idGenerator.getAsLong(), tenantId, requestId, entry.getKey(), entry.getValue());
        }
        session.commit();
        return new PaymentRequestView(requestId, tenantId, requestNo, supplierId, resolvedCurrency, total, "SUBMITTED", 0);
      } catch (RuntimeException | Error ex) {
        session.rollback();
        throw ex;
      }
    }
  }

  /**
   * Optimistically claims a {@code SUBMITTED}/{@code APPROVED} payment request into {@code PROCESSING}
   * before bridging to {@code alop-payment} withdraw creation so concurrent clicks cannot double-bridge.
   */
  public ClaimedWithdrawRequest claimPaymentRequestForWithdraw(long tenantId, long paymentRequestId)
      throws SQLException {
    LocalDateTime now = toUtc(clock.instant());
    try (SqlSession session = sqlSessionFactory.openSession(false)) {
      ApMapper mapper = session.getMapper(ApMapper.class);
      try {
        PaymentRequestRowEntity req = mapper.findPaymentRequest(tenantId, paymentRequestId);
        if (req == null) {
          throw new BusinessException(AP_NOT_FOUND);
        }
        String status = req.getStatus();
        int version = req.getVersion() == null ? 0 : req.getVersion();
        if (!"SUBMITTED".equals(status) && !"APPROVED".equals(status)) {
          throw new BusinessException(CommonErrors.OPTIMISTIC_LOCK_CONFLICT);
        }
        if (mapper.claimPaymentRequestForWithdrawCas(tenantId, paymentRequestId, version, now) != 1) {
          throw new BusinessException(CommonErrors.OPTIMISTIC_LOCK_CONFLICT);
        }
        session.commit();
        return new ClaimedWithdrawRequest(paymentRequestId, status, version + 1);
      } catch (RuntimeException | Error ex) {
        session.rollback();
        throw ex;
      }
    }
  }

  /** Best-effort revert when downstream bridge rejects fail-closed (503/400) before creating a withdraw order. */
  public void revertPaymentRequestFromProcessing(
      long tenantId, long paymentRequestId, String targetStatus, int expectedVersion) {
    LocalDateTime now = toUtc(clock.instant());
    try (SqlSession session = sqlSessionFactory.openSession(false)) {
      try {
        session.getMapper(ApMapper.class).revertPaymentRequestFromProcessingCas(
            tenantId, paymentRequestId, targetStatus, expectedVersion, now);
        session.commit();
      } catch (RuntimeException ex) {
        session.rollback();
      }
    }
  }

  public PayoutOrderView executePaymentRequest(long tenantId, long paymentRequestId) throws SQLException {
    Instant now = clock.instant();
    LocalDateTime nowUtc = toUtc(now);
    try (SqlSession session = sqlSessionFactory.openSession(false)) {
      Connection conn = session.getConnection();
      boolean switchedAutoCommit = false;
      boolean committed = false;
      ApMapper mapper = session.getMapper(ApMapper.class);
      try {
        if (conn.getAutoCommit()) {
          conn.setAutoCommit(false);
          switchedAutoCommit = true;
        }
        PaymentRequestRowEntity row = mapper.findPaymentRequest(tenantId, paymentRequestId);
        if (row == null) {
          throw new BusinessException(AP_NOT_FOUND);
        }
        long supplierId = row.getSupplierId();
        String currency = row.getCurrency();
        BigDecimal requestedAmount = row.getRequestedAmount() == null ? BigDecimal.ZERO : row.getRequestedAmount();
        String status = row.getStatus();
        int version = row.getVersion() == null ? 0 : row.getVersion();

        if ("EXECUTED".equals(status)) {
          return new PayoutOrderView(
              "PAYOUT-" + paymentRequestId, paymentRequestId, supplierId, currency, requestedAmount, "SUCCESS", now);
        }
        if (!"SUBMITTED".equals(status) && !"APPROVED".equals(status)) {
          throw new BusinessException(CommonErrors.OPTIMISTIC_LOCK_CONFLICT);
        }
        if (mapper.executePaymentRequestCas(tenantId, paymentRequestId, version, nowUtc) != 1) {
          throw new BusinessException(CommonErrors.OPTIMISTIC_LOCK_CONFLICT);
        }
        List<PaymentRequestItemRowEntity> sortedItems = mapper.listPaymentRequestItems(tenantId, paymentRequestId).stream()
            .sorted(Comparator.comparingLong(PaymentRequestItemRowEntity::getPayableId))
            .toList();
        for (PaymentRequestItemRowEntity itemRow : sortedItems) {
          long payableId = itemRow.getPayableId();
          BigDecimal amount = itemRow.getAmount() == null ? BigDecimal.ZERO : itemRow.getAmount();
          PayableRowEntity payableBefore = mapper.findPayableById(tenantId, payableId);
          if (payableBefore == null) {
            throw new BusinessException(AP_NOT_FOUND);
          }
          int payableVersion = payableBefore.getVersion() == null ? 0 : payableBefore.getVersion();
          if (mapper.recordPayoutCas(tenantId, payableId, payableVersion, amount, nowUtc) != 1) {
            throw new BusinessException(CommonErrors.OPTIMISTIC_LOCK_CONFLICT);
          }
          BigDecimal remaining = payableBefore.getOutstandingAmount() == null
              ? BigDecimal.ZERO : payableBefore.getOutstandingAmount().subtract(amount);
          if ("OWNER_SETTLEMENT".equals(payableBefore.getSourceType())
              && remaining.compareTo(BigDecimal.ZERO) == 0) {
            enqueuePayoutCompleted(
                conn, tenantId, payableBefore.getSourceType(), payableBefore.getSourceId(),
                payableId, paymentRequestId, "PAYOUT-" + paymentRequestId, "PAYOUT-" + paymentRequestId,
                amount, currency, payableVersion + 1L, now);
          }
        }
        if (auditLogWriter != null) {
          auditLogWriter.append(conn, AuditLogEntry.simple(
              tenantId, null, "AP_PAYMENT_REQUEST", paymentRequestId, "EXECUTE",
              "{\"status\":\"" + status + "\",\"version\":" + version + "}",
              "{\"status\":\"EXECUTED\",\"amount\":\"" + requestedAmount.toPlainString()
                  + "\",\"currency\":\"" + currency + "\",\"version\":" + (version + 1) + "}",
              "payment request executed", null, now));
        }
        if (switchedAutoCommit) {
          conn.commit();
        } else {
          session.commit();
        }
        committed = true;
        return new PayoutOrderView(
            "PAYOUT-" + paymentRequestId, paymentRequestId, supplierId, currency, requestedAmount, "SUCCESS", now);
      } finally {
        if (!committed) {
          try {
            if (switchedAutoCommit) {
              conn.rollback();
            } else {
              session.rollback();
            }
          } catch (SQLException ignored) {
          }
        }
        if (switchedAutoCommit) {
          try {
            conn.setAutoCommit(true);
          } catch (SQLException ignored) {
          }
        }
      }
    }
  }

  /** Reconciles {@code UNKNOWN} AP payment requests outside DB TX; never blind-retries or fabricates {@code EXECUTED}. */
  public int reconcileUnknownPayouts(ApPayoutQueryPort port, int batchSize) throws SQLException {
    Objects.requireNonNull(port, "port must not be null");
    int limit = Math.max(1, Math.min(batchSize, 200));
    List<PaymentRequestRowEntity> rows;
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      rows = session.getMapper(ApMapper.class).listUnknownPaymentRequests(limit);
    }
    int resolved = 0;
    Instant now = clock.instant();
    LocalDateTime nowUtc = toUtc(now);
    for (PaymentRequestRowEntity r : rows) {
      long tenantId = r.getTenantId();
      long reqId = r.getId();
      String reqNo = r.getRequestNo();
      int version = r.getVersion() == null ? 0 : r.getVersion();
      ApPayoutQueryPort.PayoutQueryOutcome outcome = port.queryPayout(tenantId, reqNo);
      if (outcome == null || outcome.status() == null) {
        continue;
      }
      String norm = outcome.status().trim().toUpperCase(Locale.ROOT);
      boolean succeeded = "EXECUTED".equals(norm) || "SUCCEEDED".equals(norm);
      if (!succeeded && !"FAILED".equals(norm) && !"REJECTED".equals(norm)) {
        continue;
      }
      String targetStatus = succeeded ? "EXECUTED" : norm;
      try (SqlSession session = sqlSessionFactory.openSession(false)) {
        ApMapper mapper = session.getMapper(ApMapper.class);
        try {
          int updated = mapper.resolveUnknownPaymentRequestCas(tenantId, reqId, targetStatus, version, nowUtc);
          if (updated == 1 && succeeded) {
            List<PaymentRequestItemRowEntity> sortedItems = mapper.listPaymentRequestItems(tenantId, reqId).stream()
                .sorted(Comparator.comparingLong(PaymentRequestItemRowEntity::getPayableId))
                .toList();
            for (PaymentRequestItemRowEntity itemRow : sortedItems) {
              long payableId = itemRow.getPayableId();
              BigDecimal amount = itemRow.getAmount() == null ? BigDecimal.ZERO : itemRow.getAmount();
              if (mapper.recordPayoutWithoutVersion(tenantId, payableId, amount, nowUtc) != 1) {
                throw new BusinessException(CommonErrors.OPTIMISTIC_LOCK_CONFLICT);
              }
            }
          }
          if (updated == 1) {
            if (auditLogWriter != null) {
              auditLogWriter.append(session.getConnection(), AuditLogEntry.simple(
                  tenantId, null, "AP_PAYMENT_REQUEST", reqId, "RECONCILE_UNKNOWN",
                  "{\"status\":\"UNKNOWN\",\"version\":" + version + "}",
                  "{\"status\":\"" + targetStatus + "\",\"version\":" + (version + 1) + "}",
                  "unknown payout reconciled via provider query", null, now));
            }
            session.commit();
            resolved++;
          } else {
            session.rollback();
          }
        } catch (SQLException | RuntimeException | Error ex) {
          session.rollback();
          throw ex;
        }
      }
    }
    return resolved;
  }

  public List<PaymentRequestView> listPaymentRequests(long tenantId, String status) throws SQLException {
    String cleanStatus = (status != null && !status.isBlank()) ? status.trim().toUpperCase(Locale.ROOT) : null;
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      return session.getMapper(ApMapper.class).listPaymentRequests(tenantId, cleanStatus).stream()
          .map(r -> new PaymentRequestView(
              r.getId(), r.getTenantId(), r.getRequestNo(), r.getSupplierId(),
              r.getCurrency(), r.getRequestedAmount(), r.getStatus(),
              r.getVersion() == null ? 0 : r.getVersion()))
          .toList();
    }
  }

  /**
   * Settles a {@code payment_request} and all its batched {@code payable} items inside the caller's
   * transaction when {@code alop-payment} emits {@code payment.withdraw.succeeded.v1}.
   * Records a {@code payout_order} receipt row and enqueues {@code ap.payout.completed.v1}
   * for any fully settled {@code OWNER_SETTLEMENT} payable so {@code alop-owner-settlement}
   * transitions {@code APPROVED -> SETTLED}.
   */
  public boolean settlePaymentRequestFromWithdraw(
      Connection txConn,
      long tenantId,
      long paymentRequestId,
      String withdrawNo,
      String channel,
      String providerBillNo,
      BigDecimal settledAmount,
      String currency) throws SQLException {
    // Do NOT close txSession because DefaultSqlSession.close() closes the caller-owned txConn.
    SqlSession txSession = sqlSessionFactory.openSession(txConn);
    try {
      return settlePaymentRequestFromWithdraw(
          txConn, txSession.getMapper(ApMapper.class), tenantId, paymentRequestId,
          withdrawNo, channel, providerBillNo, settledAmount, currency);
    } finally {
      txSession.clearCache();
    }
  }

  public boolean settlePaymentRequestFromWithdraw(
      Connection txConn,
      ApMapper mapper,
      long tenantId,
      long paymentRequestId,
      String withdrawNo,
      String channel,
      String providerBillNo,
      BigDecimal settledAmount,
      String currency) throws SQLException {
    Objects.requireNonNull(txConn, "txConn must not be null");
    Objects.requireNonNull(mapper, "mapper must not be null");
    Instant now = clock.instant();
    LocalDateTime nowUtc = toUtc(now);
    PaymentRequestRowEntity req = mapper.findPaymentRequest(tenantId, paymentRequestId);
    if (req == null) {
      return false;
    }
    String currentStatus = req.getStatus();
    int reqVersion = req.getVersion() == null ? 0 : req.getVersion();
    if ("EXECUTED".equals(currentStatus)) {
      return false;
    }
    if (!"SUBMITTED".equals(currentStatus)
        && !"APPROVED".equals(currentStatus)
        && !"PROCESSING".equals(currentStatus)) {
      return false;
    }
    if (mapper.executePaymentRequestCas(tenantId, paymentRequestId, reqVersion, nowUtc) != 1) {
      throw new BusinessException(CommonErrors.OPTIMISTIC_LOCK_CONFLICT);
    }
    String cleanWithdrawNo = (withdrawNo == null || withdrawNo.isBlank())
        ? "AP-WD-" + paymentRequestId : withdrawNo.trim();
    String cleanProviderNo = (providerBillNo == null || providerBillNo.isBlank())
        ? cleanWithdrawNo : providerBillNo.trim();
    String cleanChannel = (channel == null || channel.isBlank()) ? "BANK_FALLBACK" : channel.trim().toUpperCase(Locale.ROOT);
    String cleanCurrency = (currency == null || currency.isBlank()) ? req.getCurrency() : currency.trim().toUpperCase(Locale.ROOT);
    BigDecimal receiptAmt = settledAmount != null && settledAmount.compareTo(BigDecimal.ZERO) > 0
        ? settledAmount : req.getRequestedAmount();

    if (mapper.existsPayoutOrderByNo(tenantId, cleanWithdrawNo) == null) {
      mapper.insertPayoutOrderReceipt(
          idGenerator.getAsLong(), tenantId, cleanWithdrawNo, paymentRequestId,
          cleanChannel, cleanProviderNo, receiptAmt, cleanCurrency, nowUtc);
    }

    for (PaymentRequestItemRowEntity itemRow : mapper.listPaymentRequestItems(tenantId, paymentRequestId)) {
      long payableId = itemRow.getPayableId();
      BigDecimal amount = itemRow.getAmount() == null ? BigDecimal.ZERO : itemRow.getAmount();
      PayableRowEntity payableBefore = mapper.findPayableById(tenantId, payableId);
      if (payableBefore == null) {
        throw new BusinessException(AP_NOT_FOUND);
      }
      int payableVersion = payableBefore.getVersion() == null ? 0 : payableBefore.getVersion();
      if (mapper.recordPayoutCas(tenantId, payableId, payableVersion, amount, nowUtc) != 1) {
        throw new BusinessException(CommonErrors.OPTIMISTIC_LOCK_CONFLICT);
      }
      BigDecimal remaining = payableBefore.getOutstandingAmount() == null
          ? BigDecimal.ZERO : payableBefore.getOutstandingAmount().subtract(amount);
      if ("OWNER_SETTLEMENT".equals(payableBefore.getSourceType())
          && remaining.compareTo(BigDecimal.ZERO) == 0) {
        enqueuePayoutCompleted(
            txConn, tenantId, payableBefore.getSourceType(), payableBefore.getSourceId(),
            payableId, paymentRequestId, cleanWithdrawNo, cleanProviderNo,
            amount, cleanCurrency, payableVersion + 1L, now);
      }
    }
    if (auditLogWriter != null) {
      auditLogWriter.append(txConn, AuditLogEntry.simple(
          tenantId, null, "AP_PAYMENT_REQUEST", paymentRequestId, "WITHDRAW_RECEIPT_SETTLED",
          "{\"status\":\"" + currentStatus + "\",\"version\":" + reqVersion + "}",
          "{\"status\":\"EXECUTED\",\"withdrawNo\":\"" + escapeJson(cleanWithdrawNo)
              + "\",\"providerBillNo\":\"" + escapeJson(cleanProviderNo)
              + "\",\"version\":" + (reqVersion + 1) + "}",
          "settled via payment.withdraw.succeeded.v1 receipt", null, now));
    }
    return true;
  }

  private void enqueuePayoutCompleted(
      Connection conn,
      long tenantId,
      String sourceType,
      long sourceId,
      long payableId,
      long paymentRequestId,
      String withdrawNo,
      String providerBillNo,
      BigDecimal amount,
      String currency,
      long aggregateVersion,
      Instant occurredAt) throws SQLException {
    JdbcOutboxStore store = this.outboxStore;
    InternalEventContext.Provider ctxProvider = this.internalContextProvider;
    if (store == null || ctxProvider == null) {
      return;
    }
    String eventId = "evt-" + UUID.randomUUID();
    String payload = "{\"eventId\":\"" + eventId
        + "\",\"eventType\":\"" + PAYOUT_COMPLETED_EVENT + "\",\"eventVersion\":\"1.0\""
        + ",\"aggregateType\":\"ApPayable\",\"aggregateId\":\"" + payableId
        + "\",\"aggregateVersion\":" + aggregateVersion
        + ",\"tenantId\":\"" + tenantId + "\",\"traceId\":\"" + eventId
        + "\",\"occurredAt\":\"" + occurredAt
        + "\",\"data\":{\"sourceType\":\"" + escapeJson(sourceType)
        + "\",\"sourceId\":" + sourceId
        + ",\"payableId\":" + payableId
        + ",\"paymentRequestId\":" + paymentRequestId
        + ",\"withdrawNo\":\"" + escapeJson(withdrawNo)
        + "\",\"providerBillNo\":\"" + escapeJson(providerBillNo)
        + "\",\"amount\":\"" + (amount == null ? "0.00" : amount.toPlainString())
        + "\",\"currency\":\"" + escapeJson(currency) + "\"}}";
    OutboxEvent evt = new OutboxEvent(
        idGenerator.getAsLong(), tenantId, eventId, "ApPayable",
        Long.toString(payableId), aggregateVersion, PAYOUT_COMPLETED_EVENT, "1.0", payload);
    store.enqueue(conn, ctxProvider.context(), "alop-ap", evt);
  }

  private static String escapeJson(String raw) {
    return raw == null ? "" : raw.replace("\\", "\\\\").replace("\"", "\\\"");
  }

  private static LocalDateTime toUtc(Instant instant) {
    return LocalDateTime.ofInstant(instant, ZoneOffset.UTC);
  }
}
