package com.company.alop.finance.application.service;

import com.company.alop.finance.infrastructure.persistence.mapper.FinanceMapper;
import com.company.alop.framework.audit.AuditLogEntry;
import com.company.alop.framework.audit.JdbcAuditLogWriter;
import com.company.alop.framework.common.error.BusinessException;
import com.company.alop.framework.common.error.CommonErrors;
import com.company.alop.framework.common.error.ErrorDefinition;
import com.company.alop.framework.common.id.SnowflakeIdGenerator;
import com.company.alop.framework.common.messaging.InternalEventContext;
import com.company.alop.framework.mybatis.MybatisSqlSessionFactoryHelper;
import com.company.alop.framework.outbox.JdbcOutboxStore;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.Date;
import java.sql.SQLException;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.function.LongSupplier;
import javax.sql.DataSource;
import org.apache.ibatis.session.SqlSession;
import org.apache.ibatis.session.SqlSessionFactory;

/**
 * Lock-free, optimistic-CAS Finance Allocation & Double-Entry Ledger service (FIN-001).
 * Atomically updates collection_record + receivable via CAS and writes payment_allocation +
 * balanced accounting_entry/accounting_line (DEBIT == CREDIT) in one local transaction.
 */
public class FinanceAllocationService {

  private final SqlSessionFactory sqlSessionFactory;
  private final LongSupplier idGenerator;
  private final Clock clock;
  private final JdbcOutboxStore outboxStore;
  private final InternalEventContext.Provider internalContextProvider;
  private final JdbcAuditLogWriter auditLogWriter;

  public static final ErrorDefinition FINANCE_NOT_FOUND =
      new ErrorDefinition("FINANCE_RESOURCE_NOT_FOUND", 404, false, "Finance resource not found");

  public static final ErrorDefinition INSUFFICIENT_REFUNDABLE_AMOUNT =
      new ErrorDefinition("INSUFFICIENT_REFUNDABLE_AMOUNT", 409, false, "Refundable amount is insufficient");

  public static final ErrorDefinition INVOICE_QUOTA_EXCEEDED =
      new ErrorDefinition("INVOICE_QUOTA_EXCEEDED", 409, false, "Invoiceable quota exceeded");
  public static final ErrorDefinition INVALID_STATE_TRANSITION =
      new ErrorDefinition("FINANCE_INVALID_STATE_TRANSITION", 409, false, "Finance state transition is not allowed");
  public static final ErrorDefinition CUSTOMER_MISMATCH =
      new ErrorDefinition("FINANCE_CUSTOMER_MISMATCH", 409, false, "Collection and receivable belong to different customers");
  public static final ErrorDefinition INVALID_MONEY =
      new ErrorDefinition("FINANCE_INVALID_MONEY", 400, false, "Money amount must be positive and have at most two decimals");

  public record ReceivableView(
      long id, long tenantId, String receivableNo, long customerId, long agreementId, long billId,
      String chargeType, LocalDate dueDate, BigDecimal receivableAmount, BigDecimal allocatedAmount,
      BigDecimal outstandingAmount, String status, int version) {}

  public record PaymentTargetItemCmd(String businessType, long businessId, BigDecimal requestedAmount) {}

  public record QuotedTargetView(
      String businessType, long businessId, String businessNo, String chargeType,
      BigDecimal outstandingAmount, BigDecimal allowedPayAmount) {}

  public record PaymentTargetQuoteView(
      long customerId, String currency, BigDecimal totalAmount, String quoteVersion,
      List<QuotedTargetView> targets) {}

  public record RefundReservationTargetView(String targetType, long targetId, BigDecimal reservedAmount) {}

  public record RefundReservationView(
      String reservationNo, BigDecimal reservedAmount, String currency, String status,
      List<RefundReservationTargetView> targets) {}

  public record InvoiceEligibilityView(
      long allocationId, boolean eligible, BigDecimal allocatedAmount,
      BigDecimal reservedAmount, BigDecimal availableAmount) {}

  public record InvoiceQuotaReservationView(
      long id, long allocationId, long invoiceApplicationId, BigDecimal reservedAmount, String status) {}

  public record ReconciliationBatchView(
      long id, String batchNo, String channel, LocalDate statementDate, String status,
      long matchedCount, long exceptionCount) {}

  private static final SnowflakeIdGenerator DEFAULT_IDS = new SnowflakeIdGenerator(12);

  public FinanceAllocationService(DataSource dataSource) {
    this(dataSource, DEFAULT_IDS::nextId, Clock.systemUTC());
  }

  public FinanceAllocationService(DataSource dataSource, LongSupplier idGenerator, Clock clock) {
    this(dataSource, idGenerator, clock, null, null);
  }

  public FinanceAllocationService(
      DataSource dataSource,
      LongSupplier idGenerator,
      Clock clock,
      JdbcOutboxStore outboxStore,
      InternalEventContext.Provider internalContextProvider) {
    this(dataSource, idGenerator, clock, outboxStore, internalContextProvider, null);
  }

  public FinanceAllocationService(
      DataSource dataSource,
      LongSupplier idGenerator,
      Clock clock,
      JdbcOutboxStore outboxStore,
      InternalEventContext.Provider internalContextProvider,
      JdbcAuditLogWriter auditLogWriter) {
    this(
        MybatisSqlSessionFactoryHelper.build(
            Objects.requireNonNull(dataSource, "dataSource must not be null"),
            List.of(FinanceMapper.class),
            List.of("mapper/FinanceMapper.xml")),
        idGenerator,
        clock,
        outboxStore,
        internalContextProvider,
        auditLogWriter);
  }

  public FinanceAllocationService(
      SqlSessionFactory sqlSessionFactory,
      LongSupplier idGenerator,
      Clock clock,
      JdbcOutboxStore outboxStore,
      InternalEventContext.Provider internalContextProvider,
      JdbcAuditLogWriter auditLogWriter) {
    this.sqlSessionFactory = Objects.requireNonNull(sqlSessionFactory, "sqlSessionFactory must not be null");
    this.idGenerator = Objects.requireNonNull(idGenerator, "idGenerator must not be null");
    this.clock = Objects.requireNonNull(clock, "clock must not be null");
    this.outboxStore = outboxStore;
    this.internalContextProvider = internalContextProvider;
    this.auditLogWriter = auditLogWriter;
  }

  public long createReceivable(
      long tenantId, String receivableNo, long customerId, long agreementId, long billId,
      String chargeType, LocalDate dueDate, BigDecimal amount) throws SQLException {
    amount = normalizeMoney(amount);
    long id = idGenerator.getAsLong();
    LocalDateTime now = toUtc(clock.instant());
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      session.getMapper(FinanceMapper.class).insertReceivable(
          id, tenantId, receivableNo, customerId, agreementId, billId, chargeType, dueDate, amount, now);
    }
    return id;
  }

  public long createCollection(
      long tenantId, String collectionNo, long customerId, String sourceType, long sourceId,
      String currency, BigDecimal amount) throws SQLException {
    amount = normalizeMoney(amount);
    long id = idGenerator.getAsLong();
    Instant now = clock.instant();
    LocalDateTime nowDt = toUtc(now);
    try (SqlSession session = sqlSessionFactory.openSession(false)) {
      boolean committed = false;
      try {
        session.getMapper(FinanceMapper.class).insertCollectionRecord(
            id, tenantId, collectionNo, customerId, "RECEIPT", sourceType, sourceId,
            currency, amount, nowDt, "OPEN");
        CollectionCreatedEventPublisher.enqueueIfConfigured(
            session.getConnection(), outboxStore, internalContextProvider, idGenerator,
            tenantId, id, sourceType, Long.toString(sourceId), customerId, amount, currency, now);
        session.commit();
        committed = true;
      } finally {
        if (!committed) {
          session.rollback();
        }
      }
    }
    return id;
  }

  public long allocateAndPostLedger(
      long tenantId, long collectionId, int collectionVersion,
      long receivableId, int receivableVersion,
      BigDecimal amount, String currency, long operatorId) throws SQLException {
    if (amount == null || amount.compareTo(BigDecimal.ZERO) <= 0) {
      throw new BusinessException(INVALID_MONEY);
    }
    amount = normalizeMoney(amount);
    Instant now = clock.instant();
    LocalDateTime nowDt = toUtc(now);
    LocalDate postingDate = now.atOffset(ZoneOffset.UTC).toLocalDate();
    long allocationId = idGenerator.getAsLong();
    long entryId = idGenerator.getAsLong();

    try (SqlSession session = sqlSessionFactory.openSession(false)) {
      boolean committed = false;
      try {
        FinanceMapper mapper = session.getMapper(FinanceMapper.class);
        Map<String, Object> collection = mapper.findCollectionForAllocation(tenantId, collectionId);
        Map<String, Object> receivable = mapper.findReceivableForAllocation(tenantId, receivableId);
        if (collection == null || receivable == null) {
          throw new BusinessException(FINANCE_NOT_FOUND);
        }
        if (toLong(col(collection, "customer_id")) != toLong(col(receivable, "customer_id"))) {
          throw new BusinessException(CUSTOMER_MISMATCH);
        }
        if (!Objects.equals(toStr(col(collection, "currency")), currency.trim().toUpperCase(Locale.ROOT))) {
          throw new BusinessException(INVALID_MONEY);
        }
        if (mapper.allocateCollectionRecord(tenantId, collectionId, collectionVersion, amount) != 1) {
          session.rollback();
          throw new BusinessException(CommonErrors.OPTIMISTIC_LOCK_CONFLICT);
        }
        if (mapper.allocateReceivable(tenantId, receivableId, receivableVersion, amount, nowDt) != 1) {
          session.rollback();
          throw new BusinessException(CommonErrors.OPTIMISTIC_LOCK_CONFLICT);
        }
        mapper.insertPaymentAllocation(allocationId, tenantId, collectionId, receivableId, amount, operatorId, nowDt);
        mapper.insertAccountingEntry(
            entryId, tenantId, "JE-" + entryId, allocationId, "POST", nowDt, postingDate, "Payment allocation");
        mapper.insertAccountingLine(idGenerator.getAsLong(), tenantId, entryId, "1002_BANK", "DEBIT", amount, currency);
        mapper.insertAccountingLine(idGenerator.getAsLong(), tenantId, entryId, "1122_AR", "CREDIT", amount, currency);
        session.commit();
        committed = true;
        return allocationId;
      } finally {
        if (!committed) {
          session.rollback();
        }
      }
    }
  }

  public BigDecimal findReceivableOutstanding(long tenantId, long receivableId) throws SQLException {
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      return session.getMapper(FinanceMapper.class).findReceivableOutstanding(tenantId, receivableId);
    }
  }

  public List<ReceivableView> listReceivables(long tenantId, Long customerId, Long agreementId, String status)
      throws SQLException {
    String normStatus = (status != null && !status.isBlank()) ? status.trim() : null;
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      List<Map<String, Object>> rows = session.getMapper(FinanceMapper.class)
          .listReceivables(tenantId, customerId, agreementId, normStatus);
      List<ReceivableView> list = new ArrayList<>(rows.size());
      for (Map<String, Object> r : rows) {
        list.add(new ReceivableView(
            toLong(col(r, "id")), toLong(col(r, "tenant_id")), toStr(col(r, "receivable_no")),
            toLong(col(r, "customer_id")), toLong(col(r, "agreement_id")), toLong(col(r, "bill_id")),
            toStr(col(r, "charge_type")), toLocalDate(col(r, "due_date")),
            toDecimal(col(r, "receivable_amount")), toDecimal(col(r, "allocated_amount")),
            toDecimal(col(r, "outstanding_amount")), toStr(col(r, "status")), toInt(col(r, "version"))));
      }
      return list;
    }
  }

  public long reverseAllocation(long tenantId, long allocationId, String reason, long operatorId) throws SQLException {
    if (reason == null || reason.isBlank()) {
      throw new IllegalArgumentException("reason must not be blank");
    }
    Instant now = clock.instant();
    LocalDateTime nowDt = toUtc(now);
    LocalDate postingDate = now.atOffset(ZoneOffset.UTC).toLocalDate();
    long reversalId = idGenerator.getAsLong();
    long entryId = idGenerator.getAsLong();
    try (SqlSession session = sqlSessionFactory.openSession(false)) {
      boolean committed = false;
      try {
        FinanceMapper mapper = session.getMapper(FinanceMapper.class);
        Map<String, Object> alloc = mapper.findPaymentAllocation(tenantId, allocationId);
        if (alloc == null) {
          throw new BusinessException(FINANCE_NOT_FOUND);
        }
        long collectionId = toLong(col(alloc, "collection_id"));
        long receivableId = toLong(col(alloc, "receivable_id"));
        BigDecimal amt = toDecimal(col(alloc, "allocation_amount"));
        String status = toStr(col(alloc, "status"));
        if (!"POSTED".equals(status)) {
          session.rollback();
          throw new BusinessException(CommonErrors.OPTIMISTIC_LOCK_CONFLICT);
        }
        if (mapper.markPaymentAllocationReversed(tenantId, allocationId) != 1) {
          session.rollback();
          throw new BusinessException(CommonErrors.OPTIMISTIC_LOCK_CONFLICT);
        }
        mapper.insertAllocationReversal(reversalId, tenantId, allocationId, amt, reason.trim(), operatorId, nowDt);

        Map<String, Object> colRow = mapper.findCollectionForReversal(tenantId, collectionId);
        if (colRow == null) {
          throw new BusinessException(FINANCE_NOT_FOUND);
        }
        String currency = toStr(col(colRow, "currency"));
        int colVer = toInt(col(colRow, "version"));
        if (mapper.reverseCollectionRecord(tenantId, collectionId, colVer, amt) != 1) {
          session.rollback();
          throw new BusinessException(CommonErrors.OPTIMISTIC_LOCK_CONFLICT);
        }

        Integer recvVer = mapper.findReceivableVersion(tenantId, receivableId);
        if (recvVer == null) {
          throw new BusinessException(FINANCE_NOT_FOUND);
        }
        if (mapper.reverseReceivable(tenantId, receivableId, recvVer, amt, nowDt) != 1) {
          session.rollback();
          throw new BusinessException(CommonErrors.OPTIMISTIC_LOCK_CONFLICT);
        }

        mapper.insertAccountingEntry(
            entryId, tenantId, "JER-" + entryId, allocationId, "REVERSE", nowDt, postingDate,
            "Allocation reversal: " + reason.trim());
        mapper.insertAccountingLine(idGenerator.getAsLong(), tenantId, entryId, "1122_AR", "DEBIT", amt, currency);
        mapper.insertAccountingLine(idGenerator.getAsLong(), tenantId, entryId, "1002_BANK", "CREDIT", amt, currency);
        if (auditLogWriter != null) {
          auditLogWriter.append(session.getConnection(), AuditLogEntry.simple(
              tenantId, operatorId, "ALLOCATION", allocationId, "ALLOCATION_REVERSED",
              "{\"status\":\"POSTED\"}",
              "{\"status\":\"REVERSED\",\"reversalId\":" + reversalId + ",\"amount\":\"" + amt.toPlainString() + "\"}",
              reason.trim(), null, now));
        }
        session.commit();
        committed = true;
        return reversalId;
      } finally {
        if (!committed) {
          session.rollback();
        }
      }
    }
  }

  public PaymentTargetQuoteView quotePaymentTargets(
      long tenantId, long customerId, List<PaymentTargetItemCmd> targets) throws SQLException {
    if (targets == null || targets.isEmpty()) {
      throw new IllegalArgumentException("targets must not be empty");
    }
    List<QuotedTargetView> quoted = new ArrayList<>();
    BigDecimal total = BigDecimal.ZERO;
    String currency = "CNY";
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      FinanceMapper mapper = session.getMapper(FinanceMapper.class);
      for (PaymentTargetItemCmd target : targets) {
        String type = target.businessType().trim().toUpperCase();
        if ("RECEIVABLE".equals(type)) {
          Map<String, Object> r = mapper.findReceivableForQuote(tenantId, target.businessId(), customerId);
          if (r == null) {
            throw new BusinessException(FINANCE_NOT_FOUND);
          }
          BigDecimal outstanding = toDecimal(col(r, "outstanding_amount"));
          BigDecimal allowed = target.requestedAmount() != null
              ? outstanding.min(target.requestedAmount()).max(BigDecimal.ZERO) : outstanding;
          quoted.add(new QuotedTargetView(type, target.businessId(), toStr(col(r, "receivable_no")),
              toStr(col(r, "charge_type")), outstanding, allowed));
          total = total.add(allowed);
        } else if ("SECURITY_DEPOSIT".equals(type)) {
          Map<String, Object> r = mapper.findDepositForQuote(tenantId, target.businessId(), customerId);
          if (r == null) {
            throw new BusinessException(FINANCE_NOT_FOUND);
          }
          currency = toStr(col(r, "currency"));
          BigDecimal remaining = toDecimal(col(r, "required_amount"))
              .subtract(toDecimal(col(r, "received_amount"))).max(BigDecimal.ZERO);
          BigDecimal allowed = target.requestedAmount() != null
              ? remaining.min(target.requestedAmount()).max(BigDecimal.ZERO) : remaining;
          quoted.add(new QuotedTargetView(type, target.businessId(), "DEP-" + target.businessId(),
              "SECURITY_DEPOSIT", remaining, allowed));
          total = total.add(allowed);
        } else {
          BigDecimal allowed = target.requestedAmount() != null
              ? target.requestedAmount().max(BigDecimal.ZERO) : BigDecimal.ZERO;
          quoted.add(new QuotedTargetView(type, target.businessId(), type + "-" + target.businessId(),
              type, allowed, allowed));
          total = total.add(allowed);
        }
      }
    }
    return new PaymentTargetQuoteView(customerId, currency, total, "qv-" + clock.instant().toEpochMilli(), quoted);
  }

  public RefundReservationView reserveRefundAmount(
      long tenantId, String refundRequestId, long paymentOrderId, long originalPaymentTransactionId,
      long customerId, BigDecimal requestedAmount, String currency, List<Long> allocationIds) throws SQLException {
    if (refundRequestId == null || refundRequestId.isBlank() || requestedAmount == null
        || requestedAmount.compareTo(BigDecimal.ZERO) <= 0) {
      throw new IllegalArgumentException("Invalid refund reservation request");
    }
    requestedAmount = normalizeMoney(requestedAmount);
    LocalDateTime nowDt = toUtc(clock.instant());
    String resolvedCurrency = (currency == null || currency.isBlank()) ? "CNY" : currency.trim().toUpperCase();
    String normReqId = refundRequestId.trim();

    try (SqlSession readSession = sqlSessionFactory.openSession(true)) {
      FinanceMapper readMapper = readSession.getMapper(FinanceMapper.class);
      Map<String, Object> existing = readMapper.findRefundReservationByRequestId(tenantId, normReqId);
      if (existing != null) {
        long resId = toLong(col(existing, "id"));
        return new RefundReservationView(
            toStr(col(existing, "reservation_no")), toDecimal(col(existing, "reserved_amount")),
            toStr(col(existing, "currency")), toStr(col(existing, "status")),
            loadRefundTargets(readMapper, tenantId, resId));
      }
    }

    try (SqlSession session = sqlSessionFactory.openSession(false)) {
      boolean committed = false;
      try {
        FinanceMapper mapper = session.getMapper(FinanceMapper.class);
        long resId = idGenerator.getAsLong();
        String resNo = "RR-" + resId;
        List<RefundReservationTargetView> targets = new ArrayList<>();
        if (allocationIds != null && !allocationIds.isEmpty()) {
          BigDecimal remainingToReserve = requestedAmount;
          for (Long allocId : allocationIds) {
            if (remainingToReserve.compareTo(BigDecimal.ZERO) <= 0) break;
            BigDecimal allocatedAmt = mapper.findPostedAllocationAmount(tenantId, allocId);
            if (allocatedAmt == null) allocatedAmt = BigDecimal.ZERO;
            BigDecimal alreadyReserved = mapper.sumActiveRefundReservedForAllocation(tenantId, allocId);
            if (alreadyReserved == null) alreadyReserved = BigDecimal.ZERO;
            BigDecimal avail = allocatedAmt.subtract(alreadyReserved).max(BigDecimal.ZERO);
            BigDecimal take = avail.min(remainingToReserve);
            if (take.compareTo(BigDecimal.ZERO) > 0) {
              targets.add(new RefundReservationTargetView("ALLOCATION", allocId, take));
              remainingToReserve = remainingToReserve.subtract(take);
            }
          }
          if (remainingToReserve.compareTo(BigDecimal.ZERO) > 0) {
            session.rollback();
            throw new BusinessException(INSUFFICIENT_REFUNDABLE_AMOUNT);
          }
        } else {
          targets.add(new RefundReservationTargetView("CUSTOMER_ADVANCE", paymentOrderId, requestedAmount));
        }

        mapper.insertRefundAmountReservation(
            resId, tenantId, resNo, normReqId, paymentOrderId, originalPaymentTransactionId,
            customerId, resolvedCurrency, requestedAmount, requestedAmount, nowDt);
        for (RefundReservationTargetView t : targets) {
          mapper.insertRefundReservationTarget(
              idGenerator.getAsLong(), tenantId, resId, t.targetType(), t.targetId(), t.reservedAmount(), nowDt);
        }
        session.commit();
        committed = true;
        return new RefundReservationView(resNo, requestedAmount, resolvedCurrency, "RESERVED", targets);
      } finally {
        if (!committed) {
          session.rollback();
        }
      }
    }
  }

  public RefundReservationView confirmRefundReservation(long tenantId, String reservationNo, BigDecimal amount)
      throws SQLException {
    return transitionRefundReservation(tenantId, reservationNo, "CONFIRMED", amount);
  }

  public RefundReservationView releaseRefundReservation(long tenantId, String reservationNo) throws SQLException {
    return transitionRefundReservation(tenantId, reservationNo, "RELEASED", null);
  }

  private RefundReservationView transitionRefundReservation(
      long tenantId, String reservationNo, String targetStatus, BigDecimal confirmedAmount) throws SQLException {
    LocalDateTime nowDt = toUtc(clock.instant());
    try (SqlSession session = sqlSessionFactory.openSession(false)) {
      FinanceMapper mapper = session.getMapper(FinanceMapper.class);
      Map<String, Object> r = mapper.findRefundReservationByNo(tenantId, reservationNo);
      if (r == null) {
        throw new BusinessException(FINANCE_NOT_FOUND);
      }
      long id = toLong(col(r, "id"));
      BigDecimal reservedAmt = toDecimal(col(r, "reserved_amount"));
      String currency = toStr(col(r, "currency"));
      String status = toStr(col(r, "status"));
      int version = toInt(col(r, "version"));
      if (targetStatus.equals(status)) {
        return new RefundReservationView(reservationNo, reservedAmt, currency, status, loadRefundTargets(mapper, tenantId, id));
      }
      if (!"RESERVED".equals(status)) {
        throw new BusinessException(CommonErrors.OPTIMISTIC_LOCK_CONFLICT);
      }
      if ("CONFIRMED".equals(targetStatus)
          && (confirmedAmount == null || confirmedAmount.compareTo(BigDecimal.ZERO) <= 0
              || normalizeMoney(confirmedAmount).compareTo(reservedAmt) > 0)) {
        throw new BusinessException(INSUFFICIENT_REFUNDABLE_AMOUNT);
      }
      int updated = "CONFIRMED".equals(targetStatus)
          ? mapper.confirmRefundReservation(
              tenantId, id, version, confirmedAmount != null ? confirmedAmount : reservedAmt, nowDt)
          : mapper.releaseRefundReservation(tenantId, id, version, nowDt);
      if (updated != 1) {
        throw new BusinessException(CommonErrors.OPTIMISTIC_LOCK_CONFLICT);
      }
      RefundReservationView view = new RefundReservationView(
          reservationNo, reservedAmt, currency, targetStatus, loadRefundTargets(mapper, tenantId, id));
      session.commit();
      return view;
    }
  }

  private static List<RefundReservationTargetView> loadRefundTargets(
      FinanceMapper mapper, long tenantId, long resId) {
    List<RefundReservationTargetView> list = new ArrayList<>();
    for (Map<String, Object> r : mapper.listRefundReservationTargets(tenantId, resId)) {
      list.add(new RefundReservationTargetView(
          toStr(col(r, "target_type")), toLong(col(r, "target_id")), toDecimal(col(r, "reserved_amount"))));
    }
    return list;
  }

  public InvoiceEligibilityView checkInvoiceEligibility(long tenantId, long allocationId) throws SQLException {
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      FinanceMapper mapper = session.getMapper(FinanceMapper.class);
      Map<String, Object> alloc = mapper.findPaymentAllocation(tenantId, allocationId);
      if (alloc == null) {
        throw new BusinessException(FINANCE_NOT_FOUND);
      }
      BigDecimal allocated = toDecimal(col(alloc, "allocation_amount"));
      String status = toStr(col(alloc, "status"));
      BigDecimal reserved = mapper.sumInvoiceQuotaReserved(tenantId, allocationId);
      if (reserved == null) reserved = BigDecimal.ZERO;
      BigDecimal avail = "POSTED".equals(status) ? allocated.subtract(reserved).max(BigDecimal.ZERO) : BigDecimal.ZERO;
      return new InvoiceEligibilityView(allocationId, avail.compareTo(BigDecimal.ZERO) > 0, allocated, reserved, avail);
    }
  }

  public InvoiceQuotaReservationView reserveInvoiceQuota(
      long tenantId, long invoiceApplicationId, long allocationId, BigDecimal amount) throws SQLException {
    if (amount == null || amount.compareTo(BigDecimal.ZERO) <= 0) {
      throw new IllegalArgumentException("amount must be positive");
    }
    LocalDateTime nowDt = toUtc(clock.instant());
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      FinanceMapper mapper = session.getMapper(FinanceMapper.class);
      Map<String, Object> existing = mapper.findInvoiceQuotaReservationByAppId(tenantId, invoiceApplicationId);
      if (existing != null) {
        return new InvoiceQuotaReservationView(
            toLong(col(existing, "id")), toLong(col(existing, "allocation_id")),
            toLong(col(existing, "invoice_application_id")),
            toDecimal(col(existing, "reserved_amount")), toStr(col(existing, "status")));
      }
      InvoiceEligibilityView elig = checkInvoiceEligibility(tenantId, allocationId);
      if (elig.availableAmount().compareTo(amount) < 0) {
        throw new BusinessException(INVOICE_QUOTA_EXCEEDED);
      }
      long id = idGenerator.getAsLong();
      mapper.insertInvoiceQuotaReservation(id, tenantId, allocationId, invoiceApplicationId, amount, nowDt);
      return new InvoiceQuotaReservationView(id, allocationId, invoiceApplicationId, amount, "RESERVED");
    }
  }

  public ReconciliationBatchView runReconciliationBatch(long tenantId, String channel, LocalDate statementDate)
      throws SQLException {
    if (channel == null || channel.isBlank() || statementDate == null) {
      throw new IllegalArgumentException("channel and statementDate are required");
    }
    String normalizedChannel = channel.trim().toUpperCase();
    LocalDateTime nowDt = toUtc(clock.instant());
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      FinanceMapper mapper = session.getMapper(FinanceMapper.class);
      Map<String, Object> existing = mapper.findReconciliationBatch(tenantId, normalizedChannel, statementDate);
      if (existing != null) {
        return new ReconciliationBatchView(
            toLong(col(existing, "id")), toStr(col(existing, "batch_no")), normalizedChannel, statementDate,
            toStr(col(existing, "status")), toLong(col(existing, "matched_count")),
            toLong(col(existing, "exception_count")));
      }
      long batchId = idGenerator.getAsLong();
      String batchNo = "REC-" + normalizedChannel + "-" + statementDate + "-" + batchId;
      mapper.insertReconciliationBatch(batchId, tenantId, batchNo, normalizedChannel, statementDate, nowDt);
      return new ReconciliationBatchView(batchId, batchNo, normalizedChannel, statementDate, "COMPLETED", 0L, 0L);
    }
  }

  /**
   * Lock-free optimistic-CAS batch transition marking past-due {@code OPEN}/{@code PARTIAL}
   * receivables with positive balance as {@code OVERDUE}.
   */
  public int markOverdueReceivables(int batchSize) throws SQLException {
    int limit = Math.max(1, Math.min(batchSize, 500));
    Instant now = clock.instant();
    LocalDate todayUtc = now.atOffset(ZoneOffset.UTC).toLocalDate();
    LocalDateTime nowDt = toUtc(now);
    record Candidate(long tenantId, long id, int version) {}
    List<Candidate> candidates = new ArrayList<>();
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      for (Map<String, Object> r : session.getMapper(FinanceMapper.class).listOverdueReceivableCandidates(todayUtc, limit)) {
        candidates.add(new Candidate(toLong(col(r, "tenant_id")), toLong(col(r, "id")), toInt(col(r, "version"))));
      }
    }
    int updated = 0;
    for (Candidate c : candidates) {
      try (SqlSession session = sqlSessionFactory.openSession(true)) {
        if (session.getMapper(FinanceMapper.class).markReceivableOverdue(c.tenantId(), c.id(), c.version(), todayUtc, nowDt) == 1) {
          updated++;
        }
      }
    }
    return updated;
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
    return val instanceof Number n ? n.longValue() : Long.parseLong(String.valueOf(val));
  }

  private static int toInt(Object val) {
    return val instanceof Number n ? n.intValue() : Integer.parseInt(String.valueOf(val));
  }

  private static String toStr(Object val) {
    return val == null ? null : String.valueOf(val);
  }

  private static BigDecimal toDecimal(Object val) {
    if (val == null) return null;
    if (val instanceof BigDecimal bd) return bd;
    return new BigDecimal(String.valueOf(val));
  }

  private static BigDecimal normalizeMoney(BigDecimal amount) {
    if (amount == null || amount.compareTo(BigDecimal.ZERO) <= 0 || amount.scale() > 2) {
      throw new BusinessException(INVALID_MONEY);
    }
    return amount.setScale(2, RoundingMode.HALF_UP);
  }

  private static LocalDate toLocalDate(Object val) {
    if (val == null) return null;
    if (val instanceof LocalDate ld) return ld;
    if (val instanceof Date d) return d.toLocalDate();
    if (val instanceof java.util.Date d) return d.toInstant().atZone(ZoneOffset.UTC).toLocalDate();
    return LocalDate.parse(String.valueOf(val));
  }
}
