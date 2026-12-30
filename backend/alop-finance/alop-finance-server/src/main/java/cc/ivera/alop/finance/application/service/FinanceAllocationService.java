package cc.ivera.alop.finance.application.service;

import cc.ivera.alop.finance.infrastructure.persistence.entity.CollectionRecordRowEntity;
import cc.ivera.alop.finance.infrastructure.persistence.entity.InvoiceQuotaReservationRowEntity;
import cc.ivera.alop.finance.infrastructure.persistence.entity.PaymentAllocationRowEntity;
import cc.ivera.alop.finance.infrastructure.persistence.entity.ReceivableRowEntity;
import cc.ivera.alop.finance.infrastructure.persistence.entity.ReconciliationBatchRowEntity;
import cc.ivera.alop.finance.infrastructure.persistence.entity.RefundReservationRowEntity;
import cc.ivera.alop.finance.infrastructure.persistence.entity.RefundReservationTargetRowEntity;
import cc.ivera.alop.finance.infrastructure.persistence.entity.SecurityDepositRowEntity;
import cc.ivera.alop.finance.infrastructure.persistence.mapper.FinanceMapper;
import cc.ivera.alop.framework.audit.AuditLogEntry;
import cc.ivera.alop.framework.audit.JdbcAuditLogWriter;
import cc.ivera.alop.framework.common.error.BusinessException;
import cc.ivera.alop.framework.common.error.CommonErrors;
import cc.ivera.alop.framework.common.error.ErrorDefinition;
import cc.ivera.alop.framework.common.id.SnowflakeIdGenerator;
import cc.ivera.alop.framework.common.messaging.InternalEventContext;
import cc.ivera.alop.framework.mybatis.MybatisSqlSessionFactoryHelper;
import cc.ivera.alop.framework.outbox.JdbcOutboxStore;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.SQLException;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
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
        CollectionRecordRowEntity collection = mapper.findCollectionForAllocation(tenantId, collectionId);
        ReceivableRowEntity receivable = mapper.findReceivableForAllocation(tenantId, receivableId);
        if (collection == null || receivable == null) {
          throw new BusinessException(FINANCE_NOT_FOUND);
        }
        if (!Objects.equals(collection.getCustomerId(), receivable.getCustomerId())) {
          throw new BusinessException(CUSTOMER_MISMATCH);
        }
        if (!Objects.equals(collection.getCurrency(), currency.trim().toUpperCase(Locale.ROOT))) {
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
      List<ReceivableRowEntity> rows = session.getMapper(FinanceMapper.class)
          .listReceivables(tenantId, customerId, agreementId, normStatus);
      List<ReceivableView> list = new ArrayList<>(rows.size());
      for (ReceivableRowEntity r : rows) {
        list.add(new ReceivableView(
            r.getId(), r.getTenantId(), r.getReceivableNo(),
            r.getCustomerId(), r.getAgreementId(), r.getBillId(),
            r.getChargeType(), r.getDueDate(),
            r.getReceivableAmount(), r.getAllocatedAmount(),
            r.getOutstandingAmount(), r.getStatus(), r.getVersion() == null ? 0 : r.getVersion()));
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
        PaymentAllocationRowEntity alloc = mapper.findPaymentAllocation(tenantId, allocationId);
        if (alloc == null) {
          throw new BusinessException(FINANCE_NOT_FOUND);
        }
        long collectionId = alloc.getCollectionId();
        long receivableId = alloc.getReceivableId();
        BigDecimal amt = alloc.getAllocationAmount();
        String status = alloc.getStatus();
        if (!"POSTED".equals(status)) {
          session.rollback();
          throw new BusinessException(CommonErrors.OPTIMISTIC_LOCK_CONFLICT);
        }
        if (mapper.markPaymentAllocationReversed(tenantId, allocationId) != 1) {
          session.rollback();
          throw new BusinessException(CommonErrors.OPTIMISTIC_LOCK_CONFLICT);
        }
        mapper.insertAllocationReversal(reversalId, tenantId, allocationId, amt, reason.trim(), operatorId, nowDt);

        CollectionRecordRowEntity colRow = mapper.findCollectionForReversal(tenantId, collectionId);
        if (colRow == null) {
          throw new BusinessException(FINANCE_NOT_FOUND);
        }
        String currency = colRow.getCurrency();
        int colVer = colRow.getVersion() == null ? 0 : colRow.getVersion();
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
          ReceivableRowEntity r = mapper.findReceivableForQuote(tenantId, target.businessId(), customerId);
          if (r == null) {
            throw new BusinessException(FINANCE_NOT_FOUND);
          }
          BigDecimal outstanding = r.getOutstandingAmount();
          BigDecimal allowed = target.requestedAmount() != null
              ? outstanding.min(target.requestedAmount()).max(BigDecimal.ZERO) : outstanding;
          quoted.add(new QuotedTargetView(type, target.businessId(), r.getReceivableNo(),
              r.getChargeType(), outstanding, allowed));
          total = total.add(allowed);
        } else if ("SECURITY_DEPOSIT".equals(type)) {
          SecurityDepositRowEntity r = mapper.findDepositForQuote(tenantId, target.businessId(), customerId);
          if (r == null) {
            throw new BusinessException(FINANCE_NOT_FOUND);
          }
          currency = r.getCurrency();
          BigDecimal remaining = r.getRequiredAmount()
              .subtract(r.getReceivedAmount()).max(BigDecimal.ZERO);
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
      RefundReservationRowEntity existing = readMapper.findRefundReservationByRequestId(tenantId, normReqId);
      if (existing != null) {
        long resId = existing.getId();
        return new RefundReservationView(
            existing.getReservationNo(), existing.getReservedAmount(),
            existing.getCurrency(), existing.getStatus(),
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
          List<Long> sortedAllocIds = allocationIds.stream().filter(Objects::nonNull).distinct().sorted().toList();
          BigDecimal remainingToReserve = requestedAmount;
          for (Long allocId : sortedAllocIds) {
            if (remainingToReserve.compareTo(BigDecimal.ZERO) <= 0) break;
            PaymentAllocationRowEntity alloc = mapper.findPaymentAllocation(tenantId, allocId);
            if (alloc == null || !"POSTED".equals(alloc.getStatus())) {
              continue;
            }
            BigDecimal allocatedAmt = alloc.getAllocationAmount() == null ? BigDecimal.ZERO : alloc.getAllocationAmount();
            BigDecimal invReserved = alloc.getReservedInvoiceAmount() == null ? BigDecimal.ZERO : alloc.getReservedInvoiceAmount();
            BigDecimal refReserved = alloc.getReservedRefundAmount() == null ? BigDecimal.ZERO : alloc.getReservedRefundAmount();
            BigDecimal sumActive = mapper.sumActiveRefundReservedForAllocation(tenantId, allocId);
            if (sumActive == null) sumActive = BigDecimal.ZERO;
            BigDecimal effectiveRefReserved = refReserved.max(sumActive);
            BigDecimal avail = allocatedAmt.subtract(effectiveRefReserved).subtract(invReserved).max(BigDecimal.ZERO);
            BigDecimal take = avail.min(remainingToReserve);
            if (take.compareTo(BigDecimal.ZERO) > 0) {
              if (mapper.reserveAllocationRefundAmount(tenantId, allocId, take) != 1) {
                session.rollback();
                throw new BusinessException(INSUFFICIENT_REFUNDABLE_AMOUNT);
              }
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

        try {
          mapper.insertRefundAmountReservation(
              resId, tenantId, resNo, normReqId, paymentOrderId, originalPaymentTransactionId,
              customerId, resolvedCurrency, requestedAmount, requestedAmount, nowDt);
          for (RefundReservationTargetView t : targets) {
            mapper.insertRefundReservationTarget(
                idGenerator.getAsLong(), tenantId, resId, t.targetType(), t.targetId(), t.reservedAmount(), nowDt);
          }
        } catch (RuntimeException dupEx) {
          if (isDuplicateKey(dupEx)) {
            session.rollback();
            try (SqlSession reloadSession = sqlSessionFactory.openSession(true)) {
              FinanceMapper rm = reloadSession.getMapper(FinanceMapper.class);
              RefundReservationRowEntity raced = rm.findRefundReservationByRequestId(tenantId, normReqId);
              if (raced != null) {
                return new RefundReservationView(
                    raced.getReservationNo(), raced.getReservedAmount(),
                    raced.getCurrency(), raced.getStatus(),
                    loadRefundTargets(rm, tenantId, raced.getId()));
              }
            }
          }
          throw dupEx;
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
    return transitionRefundReservation(tenantId, reservationNo, "CONFIRMED", amount, false);
  }

  public RefundReservationView confirmFullRefundReservation(long tenantId, String reservationNo)
      throws SQLException {
    return transitionRefundReservation(tenantId, reservationNo, "CONFIRMED", null, true);
  }

  public RefundReservationView releaseRefundReservation(long tenantId, String reservationNo) throws SQLException {
    return transitionRefundReservation(tenantId, reservationNo, "RELEASED", null, true);
  }

  private RefundReservationView transitionRefundReservation(
      long tenantId, String reservationNo, String targetStatus, BigDecimal confirmedAmount,
      boolean confirmFullWhenNull) throws SQLException {
    LocalDateTime nowDt = toUtc(clock.instant());
    try (SqlSession session = sqlSessionFactory.openSession(false)) {
      FinanceMapper mapper = session.getMapper(FinanceMapper.class);
      RefundReservationRowEntity r = mapper.findRefundReservationByNo(tenantId, reservationNo);
      if (r == null) {
        throw new BusinessException(FINANCE_NOT_FOUND);
      }
      long id = r.getId();
      BigDecimal reservedAmt = r.getReservedAmount();
      String currency = r.getCurrency();
      String status = r.getStatus();
      int version = r.getVersion() == null ? 0 : r.getVersion();
      if (targetStatus.equals(status)) {
        return new RefundReservationView(reservationNo, reservedAmt, currency, status, loadRefundTargets(mapper, tenantId, id));
      }
      if (!"RESERVED".equals(status)) {
        throw new BusinessException(CommonErrors.OPTIMISTIC_LOCK_CONFLICT);
      }
      BigDecimal effectiveConfirmed = confirmedAmount != null
          ? confirmedAmount
          : (confirmFullWhenNull ? reservedAmt : null);
      if ("CONFIRMED".equals(targetStatus)
          && (effectiveConfirmed == null || effectiveConfirmed.compareTo(BigDecimal.ZERO) <= 0
              || normalizeMoney(effectiveConfirmed).compareTo(reservedAmt) > 0)) {
        throw new BusinessException(INSUFFICIENT_REFUNDABLE_AMOUNT);
      }
      int updated = "CONFIRMED".equals(targetStatus)
          ? mapper.confirmRefundReservation(
              tenantId, id, version, normalizeMoney(effectiveConfirmed), nowDt)
          : mapper.releaseRefundReservation(tenantId, id, version, nowDt);
      if (updated != 1) {
        session.rollback();
        throw new BusinessException(CommonErrors.OPTIMISTIC_LOCK_CONFLICT);
      }
      List<RefundReservationTargetView> targets = loadRefundTargets(mapper, tenantId, id);
      if ("RELEASED".equals(targetStatus)) {
        targets.stream()
            .filter(t -> "ALLOCATION".equals(t.targetType()) && t.reservedAmount() != null)
            .sorted((a, b) -> Long.compare(a.targetId(), b.targetId()))
            .forEach(t -> mapper.releaseAllocationRefundAmount(tenantId, t.targetId(), t.reservedAmount()));
      }
      RefundReservationView view = new RefundReservationView(
          reservationNo, reservedAmt, currency, targetStatus, targets);
      session.commit();
      return view;
    }
  }

  private static List<RefundReservationTargetView> loadRefundTargets(
      FinanceMapper mapper, long tenantId, long resId) {
    List<RefundReservationTargetView> list = new ArrayList<>();
    for (RefundReservationTargetRowEntity r : mapper.listRefundReservationTargets(tenantId, resId)) {
      list.add(new RefundReservationTargetView(
          r.getTargetType(), r.getTargetId(), r.getReservedAmount()));
    }
    return list;
  }

  public InvoiceEligibilityView checkInvoiceEligibility(long tenantId, long allocationId) throws SQLException {
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      FinanceMapper mapper = session.getMapper(FinanceMapper.class);
      PaymentAllocationRowEntity alloc = mapper.findPaymentAllocation(tenantId, allocationId);
      if (alloc == null) {
        throw new BusinessException(FINANCE_NOT_FOUND);
      }
      BigDecimal allocated = alloc.getAllocationAmount();
      String status = alloc.getStatus();
      BigDecimal sumQuota = mapper.sumInvoiceQuotaReserved(tenantId, allocationId);
      if (sumQuota == null) sumQuota = BigDecimal.ZERO;
      BigDecimal allocInvReserved = alloc.getReservedInvoiceAmount() == null ? BigDecimal.ZERO : alloc.getReservedInvoiceAmount();
      BigDecimal allocRefReserved = alloc.getReservedRefundAmount() == null ? BigDecimal.ZERO : alloc.getReservedRefundAmount();
      BigDecimal reserved = sumQuota.max(allocInvReserved);
      BigDecimal avail = "POSTED".equals(status)
          ? allocated.subtract(reserved).subtract(allocRefReserved).max(BigDecimal.ZERO) : BigDecimal.ZERO;
      return new InvoiceEligibilityView(allocationId, avail.compareTo(BigDecimal.ZERO) > 0, allocated, reserved, avail);
    }
  }

  public InvoiceQuotaReservationView reserveInvoiceQuota(
      long tenantId, long invoiceApplicationId, long allocationId, BigDecimal amount) throws SQLException {
    if (amount == null || amount.compareTo(BigDecimal.ZERO) <= 0) {
      throw new IllegalArgumentException("amount must be positive");
    }
    BigDecimal normAmount = normalizeMoney(amount);
    LocalDateTime nowDt = toUtc(clock.instant());
    try (SqlSession session = sqlSessionFactory.openSession(false)) {
      boolean committed = false;
      try {
        FinanceMapper mapper = session.getMapper(FinanceMapper.class);
        InvoiceQuotaReservationRowEntity existing = mapper.findInvoiceQuotaReservationByAppId(tenantId, invoiceApplicationId);
        if (existing != null) {
          session.rollback();
          return new InvoiceQuotaReservationView(
              existing.getId(), existing.getAllocationId(),
              existing.getInvoiceApplicationId(),
              existing.getReservedAmount(), existing.getStatus());
        }
        // Atomic CAS on parent payment_allocation serializes concurrent quota/refund/reversal operations lock-freely.
        if (mapper.reserveAllocationInvoiceQuota(tenantId, allocationId, normAmount) != 1) {
          PaymentAllocationRowEntity alloc = mapper.findPaymentAllocation(tenantId, allocationId);
          session.rollback();
          if (alloc == null) {
            throw new BusinessException(FINANCE_NOT_FOUND);
          }
          throw new BusinessException(INVOICE_QUOTA_EXCEEDED);
        }
        long id = idGenerator.getAsLong();
        try {
          mapper.insertInvoiceQuotaReservation(id, tenantId, allocationId, invoiceApplicationId, normAmount, nowDt);
        } catch (RuntimeException dupEx) {
          if (isDuplicateKey(dupEx)) {
            session.rollback();
            try (SqlSession reloadSession = sqlSessionFactory.openSession(true)) {
              InvoiceQuotaReservationRowEntity raced = reloadSession.getMapper(FinanceMapper.class)
                  .findInvoiceQuotaReservationByAppId(tenantId, invoiceApplicationId);
              if (raced != null) {
                return new InvoiceQuotaReservationView(
                    raced.getId(), raced.getAllocationId(),
                    raced.getInvoiceApplicationId(),
                    raced.getReservedAmount(), raced.getStatus());
              }
            }
          }
          throw dupEx;
        }
        session.commit();
        committed = true;
        return new InvoiceQuotaReservationView(id, allocationId, invoiceApplicationId, normAmount, "RESERVED");
      } finally {
        if (!committed) {
          session.rollback();
        }
      }
    }
  }

  /**
   * Compensating release for a {@code RESERVED} invoice quota row (e.g. if {@code alop-invoice}
   * rolls back local DB write after pre-reserving). Never modifies {@code COMMITTED} rows.
   */
  public InvoiceQuotaReservationView releaseInvoiceQuota(long tenantId, long invoiceApplicationId)
      throws SQLException {
    LocalDateTime nowDt = toUtc(clock.instant());
    try (SqlSession session = sqlSessionFactory.openSession(false)) {
      boolean committed = false;
      try {
        FinanceMapper mapper = session.getMapper(FinanceMapper.class);
        InvoiceQuotaReservationRowEntity existing = mapper.findInvoiceQuotaReservationByAppId(tenantId, invoiceApplicationId);
        if (existing == null) {
          session.rollback();
          return new InvoiceQuotaReservationView(0L, 0L, invoiceApplicationId, BigDecimal.ZERO, "RELEASED");
        }
        if ("RESERVED".equals(existing.getStatus())) {
          int ver = existing.getVersion() == null ? 0 : existing.getVersion();
          int updated = mapper.updateInvoiceQuotaReservationStatus(
              tenantId, invoiceApplicationId, "RESERVED", ver, "RELEASED", nowDt);
          if (updated == 1) {
            if (existing.getAllocationId() != null && existing.getReservedAmount() != null) {
              mapper.releaseAllocationInvoiceQuota(tenantId, existing.getAllocationId(), existing.getReservedAmount());
            }
            session.commit();
            committed = true;
            return new InvoiceQuotaReservationView(
                existing.getId(), existing.getAllocationId(),
                existing.getInvoiceApplicationId(), existing.getReservedAmount(), "RELEASED");
          }
          // Lost CAS (e.g. concurrently committed by invoice issue); reload and return actual state without releasing.
          InvoiceQuotaReservationRowEntity latest = mapper.findInvoiceQuotaReservationByAppId(tenantId, invoiceApplicationId);
          session.rollback();
          if (latest != null) {
            return new InvoiceQuotaReservationView(
                latest.getId(), latest.getAllocationId(),
                latest.getInvoiceApplicationId(), latest.getReservedAmount(), latest.getStatus());
          }
        }
        session.rollback();
        return new InvoiceQuotaReservationView(
            existing.getId(), existing.getAllocationId(),
            existing.getInvoiceApplicationId(), existing.getReservedAmount(), existing.getStatus());
      } finally {
        if (!committed) {
          session.rollback();
        }
      }
    }
  }

  private static boolean isDuplicateKey(Throwable ex) {
    for (Throwable t = ex; t != null; t = t.getCause()) {
      if (t instanceof SQLException sqlEx) {
        if (sqlEx.getErrorCode() == 1062 || "23505".equals(sqlEx.getSQLState())
            || "23000".equals(sqlEx.getSQLState())) {
          return true;
        }
      }
    }
    return false;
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
      ReconciliationBatchRowEntity existing = mapper.findReconciliationBatch(tenantId, normalizedChannel, statementDate);
      if (existing != null) {
        return new ReconciliationBatchView(
            existing.getId(), existing.getBatchNo(), normalizedChannel, statementDate,
            existing.getStatus(),
            existing.getMatchedCount() == null ? 0L : existing.getMatchedCount(),
            existing.getExceptionCount() == null ? 0L : existing.getExceptionCount());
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
      for (ReceivableRowEntity r : session.getMapper(FinanceMapper.class).listOverdueReceivableCandidates(todayUtc, limit)) {
        candidates.add(new Candidate(r.getTenantId(), r.getId(), r.getVersion() == null ? 0 : r.getVersion()));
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

  private static BigDecimal normalizeMoney(BigDecimal amount) {
    if (amount == null || amount.compareTo(BigDecimal.ZERO) <= 0 || amount.scale() > 2) {
      throw new BusinessException(INVALID_MONEY);
    }
    return amount.setScale(2, RoundingMode.HALF_UP);
  }
}
