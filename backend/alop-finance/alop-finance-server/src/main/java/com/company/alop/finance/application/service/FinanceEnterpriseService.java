package com.company.alop.finance.application.service;

import com.company.alop.finance.infrastructure.persistence.mapper.FinanceMapper;
import com.company.alop.framework.audit.AuditLogEntry;
import com.company.alop.framework.audit.JdbcAuditLogWriter;
import com.company.alop.framework.common.error.BusinessException;
import com.company.alop.framework.common.error.CommonErrors;
import com.company.alop.framework.common.id.SnowflakeIdGenerator;
import com.company.alop.framework.common.messaging.InternalEventContext;
import com.company.alop.framework.mybatis.MybatisSqlSessionFactoryHelper;
import com.company.alop.framework.outbox.JdbcOutboxStore;
import java.math.BigDecimal;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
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
 * Lock-free, optimistic-CAS service for Security Deposits & Unidentified Collections (finance-extensions.yaml).
 */
public class FinanceEnterpriseService {

  private final SqlSessionFactory sqlSessionFactory;
  private final LongSupplier idGenerator;
  private final Clock clock;
  private final JdbcOutboxStore outboxStore;
  private final InternalEventContext.Provider internalContextProvider;
  private final JdbcAuditLogWriter auditLogWriter;

  private static final SnowflakeIdGenerator DEFAULT_IDS = new SnowflakeIdGenerator(22);

  public FinanceEnterpriseService(DataSource dataSource) {
    this(dataSource, DEFAULT_IDS::nextId, Clock.systemUTC(), null, null, null);
  }

  public FinanceEnterpriseService(DataSource dataSource, LongSupplier idGenerator, Clock clock) {
    this(dataSource, idGenerator, clock, null, null, null);
  }

  public FinanceEnterpriseService(
      DataSource dataSource,
      LongSupplier idGenerator,
      Clock clock,
      JdbcOutboxStore outboxStore,
      InternalEventContext.Provider internalContextProvider) {
    this(dataSource, idGenerator, clock, outboxStore, internalContextProvider, null);
  }

  public FinanceEnterpriseService(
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

  public FinanceEnterpriseService(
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

  public record SecurityDepositAccountView(
      long id, long tenantId, long agreementId, long customerId, String currency,
      BigDecimal requiredAmount, BigDecimal receivedAmount, BigDecimal deductedAmount,
      BigDecimal refundedAmount, BigDecimal availableBalance, String status, int version) {}

  public record DepositDeductionItemCmd(long receivableId, BigDecimal amount) {}

  public record UnidentifiedCollectionView(
      long id, long tenantId, String sourceType, long sourceId, String payerNameRaw,
      String currency, BigDecimal amount, Instant receivedAt, String status,
      Long claimedCustomerId, Long resultingCollectionId, int version) {}

  public SecurityDepositAccountView getSecurityDepositByAgreement(long tenantId, long agreementId) throws SQLException {
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      Map<String, Object> r = session.getMapper(FinanceMapper.class)
          .findSecurityDepositByAgreement(tenantId, agreementId);
      if (r == null) {
        throw new BusinessException(FinanceAllocationService.FINANCE_NOT_FOUND);
      }
      return mapDeposit(r);
    }
  }

  public SecurityDepositAccountView settleSecurityDeposit(
      long tenantId, long agreementId, int expectedVersion, List<DepositDeductionItemCmd> deductions,
      boolean refundRemaining, String reason, long actorUserId) throws SQLException {
    LocalDateTime nowDt = toUtc(clock.instant());
    try (SqlSession session = sqlSessionFactory.openSession(false)) {
      boolean committed = false;
      try {
        FinanceMapper mapper = session.getMapper(FinanceMapper.class);
        Map<String, Object> acctRow = mapper.findSecurityDepositByAgreement(tenantId, agreementId);
        if (acctRow == null) {
          throw new BusinessException(FinanceAllocationService.FINANCE_NOT_FOUND);
        }
        SecurityDepositAccountView account = mapDeposit(acctRow);
        BigDecimal deductionTotal = BigDecimal.ZERO;
        if (deductions != null) {
          for (DepositDeductionItemCmd item : deductions) {
            if (item.amount() == null || item.amount().compareTo(BigDecimal.ZERO) <= 0) {
              throw new IllegalArgumentException("deduction amount must be positive");
            }
            deductionTotal = deductionTotal.add(item.amount());
          }
        }
        if (account.availableBalance().compareTo(deductionTotal) < 0) {
          session.rollback();
          throw new BusinessException(CommonErrors.OPTIMISTIC_LOCK_CONFLICT);
        }
        BigDecimal remaining = account.availableBalance().subtract(deductionTotal);
        BigDecimal refundAmt = refundRemaining ? remaining : BigDecimal.ZERO;
        BigDecimal newBalance = remaining.subtract(refundAmt);
        String nextStatus = refundAmt.compareTo(BigDecimal.ZERO) > 0
            ? "REFUNDED"
            : (newBalance.compareTo(BigDecimal.ZERO) == 0
                ? "CLOSED"
                : (deductionTotal.compareTo(BigDecimal.ZERO) > 0 ? "PARTIALLY_DEDUCTED" : account.status()));

        if (mapper.settleSecurityDeposit(
            tenantId, account.id(), expectedVersion, deductionTotal, refundAmt, newBalance, nextStatus, nowDt) != 1) {
          session.rollback();
          throw new BusinessException(CommonErrors.OPTIMISTIC_LOCK_CONFLICT);
        }
        if (deductions != null) {
          for (DepositDeductionItemCmd item : deductions) {
            mapper.insertSecurityDepositTransaction(
                idGenerator.getAsLong(), tenantId, account.id(), "DEDUCTION", "RECEIVABLE",
                item.receivableId(), item.amount(), account.currency(), reason, null, actorUserId, nowDt);
          }
        }
        if (refundAmt.compareTo(BigDecimal.ZERO) > 0) {
          mapper.insertSecurityDepositTransaction(
              idGenerator.getAsLong(), tenantId, account.id(), "REFUND_SUCCESS", "AGREEMENT",
              agreementId, refundAmt, account.currency(), reason, null, actorUserId, nowDt);
        }
        Map<String, Object> updated = mapper.findSecurityDepositById(tenantId, account.id());
        if (updated == null) {
          throw new BusinessException(FinanceAllocationService.FINANCE_NOT_FOUND);
        }
        SecurityDepositAccountView view = mapDeposit(updated);
        session.commit();
        committed = true;
        return view;
      } finally {
        if (!committed) {
          session.rollback();
        }
      }
    }
  }

  public SecurityDepositAccountView deductSecurityDeposit(
      long tenantId, long depositAccountId, long receivableId, BigDecimal amount,
      String reason, int expectedVersion, long actorUserId) throws SQLException {
    return mutateDepositBalance(tenantId, depositAccountId, "DEDUCT", "RECEIVABLE", receivableId,
        amount, reason, expectedVersion, actorUserId);
  }

  public SecurityDepositAccountView refundSecurityDeposit(
      long tenantId, long depositAccountId, BigDecimal amount,
      String reason, int expectedVersion, long actorUserId) throws SQLException {
    return mutateDepositBalance(tenantId, depositAccountId, "REFUND", "MANUAL", null,
        amount, reason, expectedVersion, actorUserId);
  }

  private SecurityDepositAccountView mutateDepositBalance(
      long tenantId, long depositAccountId, String txType, String sourceType, Long sourceId,
      BigDecimal amount, String reason, int expectedVersion, long actorUserId) throws SQLException {
    if (amount == null || amount.compareTo(BigDecimal.ZERO) <= 0) {
      throw new IllegalArgumentException("amount must be positive");
    }
    Instant now = clock.instant();
    LocalDateTime nowDt = toUtc(now);
    try (SqlSession session = sqlSessionFactory.openSession(false)) {
      boolean committed = false;
      try {
        FinanceMapper mapper = session.getMapper(FinanceMapper.class);
        Map<String, Object> acctRow = mapper.findSecurityDepositById(tenantId, depositAccountId);
        if (acctRow == null) {
          throw new BusinessException(FinanceAllocationService.FINANCE_NOT_FOUND);
        }
        SecurityDepositAccountView account = mapDeposit(acctRow);
        BigDecimal newBalance = account.availableBalance().subtract(amount);
        String nextStatus = "DEDUCT".equals(txType)
            ? "PARTIALLY_DEDUCTED"
            : (newBalance.compareTo(BigDecimal.ZERO) == 0 ? "REFUNDED" : "REFUNDING");
        int updated = "DEDUCT".equals(txType)
            ? mapper.deductSecurityDeposit(tenantId, depositAccountId, expectedVersion, amount, nextStatus, nowDt)
            : mapper.refundSecurityDeposit(tenantId, depositAccountId, expectedVersion, amount, nextStatus, nowDt);
        if (updated != 1) {
          session.rollback();
          throw new BusinessException(CommonErrors.OPTIMISTIC_LOCK_CONFLICT);
        }
        mapper.insertSecurityDepositTransaction(
            idGenerator.getAsLong(), tenantId, depositAccountId,
            "DEDUCT".equals(txType) ? "DEDUCTION" : "REFUND_SUCCESS", sourceType,
            sourceId, amount, account.currency(), reason, null, actorUserId, nowDt);
        if (auditLogWriter != null) {
          BigDecimal afterBalance = account.availableBalance().subtract(amount);
          String action = "DEDUCT".equals(txType) ? "DEPOSIT_DEDUCTED" : "DEPOSIT_REFUNDED";
          auditLogWriter.append(session.getConnection(), AuditLogEntry.simple(
              tenantId, actorUserId, "SECURITY_DEPOSIT", depositAccountId, action,
              "{\"availableBalance\":\"" + account.availableBalance().toPlainString() + "\",\"version\":" + expectedVersion + "}",
              "{\"amount\":\"" + amount.toPlainString() + "\",\"availableBalance\":\"" + afterBalance.toPlainString()
                  + "\",\"sourceType\":\"" + sourceType + "\"}",
              reason, null, now));
        }
        Map<String, Object> after = mapper.findSecurityDepositById(tenantId, depositAccountId);
        if (after == null) {
          throw new BusinessException(FinanceAllocationService.FINANCE_NOT_FOUND);
        }
        SecurityDepositAccountView view = mapDeposit(after);
        session.commit();
        committed = true;
        return view;
      } finally {
        if (!committed) {
          session.rollback();
        }
      }
    }
  }

  public List<UnidentifiedCollectionView> listUnidentifiedCollections(
      long tenantId, String status, int pageNo, int pageSize) throws SQLException {
    int safePage = Math.max(1, pageNo);
    int safeSize = Math.min(200, Math.max(1, pageSize));
    int offset = (safePage - 1) * safeSize;
    String normStatus = (status != null && !status.isBlank()) ? status.trim() : null;
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      List<Map<String, Object>> rows = session.getMapper(FinanceMapper.class)
          .listUnidentifiedCollections(tenantId, normStatus, safeSize, offset);
      List<UnidentifiedCollectionView> list = new ArrayList<>(rows.size());
      for (Map<String, Object> r : rows) {
        list.add(mapUnidentified(r));
      }
      return list;
    }
  }

  public UnidentifiedCollectionView claimUnidentifiedCollection(
      long tenantId, long id, long customerId, Long agreementId, String claimReason,
      Integer expectedVersion, long operatorId) throws SQLException {
    Instant now = clock.instant();
    LocalDateTime nowDt = toUtc(now);
    try (SqlSession session = sqlSessionFactory.openSession(false)) {
      boolean committed = false;
      try {
        FinanceMapper mapper = session.getMapper(FinanceMapper.class);
        Map<String, Object> existing = mapper.findUnidentifiedCollection(tenantId, id);
        if (existing == null) {
          throw new BusinessException(FinanceAllocationService.FINANCE_NOT_FOUND);
        }
        UnidentifiedCollectionView row = mapUnidentified(existing);
        if ("CLAIMED".equals(row.status())) {
          if (Objects.equals(row.claimedCustomerId(), customerId)) {
            session.rollback();
            return row;
          }
          throw new BusinessException(FinanceAllocationService.INVALID_STATE_TRANSITION);
        }
        if (!"OPEN".equals(row.status())
            && !"MATCH_CANDIDATE".equals(row.status())
            && !"CLAIM_PENDING_APPROVAL".equals(row.status())) {
          throw new BusinessException(FinanceAllocationService.INVALID_STATE_TRANSITION);
        }
        int matchVer = expectedVersion != null ? expectedVersion : row.version();
        long colId = idGenerator.getAsLong();
        mapper.insertCollectionRecord(
            colId, tenantId, "COL-UNC-" + colId, customerId, "RECEIPT",
            "UNIDENTIFIED_CLAIM", id, row.currency(), row.amount(), nowDt, "OPEN");
        if (mapper.claimUnidentifiedCollection(
            tenantId, id, matchVer, customerId, agreementId, colId, operatorId, claimReason, nowDt) != 1) {
          session.rollback();
          throw new BusinessException(CommonErrors.OPTIMISTIC_LOCK_CONFLICT);
        }
        CollectionCreatedEventPublisher.enqueueIfConfigured(
            session.getConnection(), outboxStore, internalContextProvider, idGenerator,
            tenantId, colId, "UNIDENTIFIED_CLAIM", Long.toString(id),
            customerId, row.amount(), row.currency(), now);
        Map<String, Object> after = mapper.findUnidentifiedCollection(tenantId, id);
        if (after == null) {
          throw new BusinessException(FinanceAllocationService.FINANCE_NOT_FOUND);
        }
        UnidentifiedCollectionView view = mapUnidentified(after);
        session.commit();
        committed = true;
        return view;
      } finally {
        if (!committed) {
          session.rollback();
        }
      }
    }
  }

  public UnidentifiedCollectionView refundUnidentifiedCollection(
      long tenantId, long id, BigDecimal amount, String reason, int expectedVersion) throws SQLException {
    if (amount == null || amount.compareTo(BigDecimal.ZERO) <= 0) {
      throw new IllegalArgumentException("amount must be positive");
    }
    LocalDateTime nowDt = toUtc(clock.instant());
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      FinanceMapper mapper = session.getMapper(FinanceMapper.class);
      Map<String, Object> existing = mapper.findUnidentifiedCollection(tenantId, id);
      if (existing == null) {
        throw new BusinessException(FinanceAllocationService.FINANCE_NOT_FOUND);
      }
      UnidentifiedCollectionView row = mapUnidentified(existing);
      if (!"OPEN".equals(row.status())
          && !"MATCH_CANDIDATE".equals(row.status())
          && !"CLAIM_PENDING_APPROVAL".equals(row.status())
          && !"REFUND_PENDING".equals(row.status())) {
        throw new BusinessException(FinanceAllocationService.INVALID_STATE_TRANSITION);
      }
      if (amount.compareTo(row.amount()) > 0) {
        throw new BusinessException(FinanceAllocationService.INSUFFICIENT_REFUNDABLE_AMOUNT);
      }
      if (mapper.refundUnidentifiedCollection(tenantId, id, expectedVersion, reason, nowDt) != 1) {
        throw new BusinessException(CommonErrors.OPTIMISTIC_LOCK_CONFLICT);
      }
      Map<String, Object> after = mapper.findUnidentifiedCollection(tenantId, id);
      if (after == null) {
        throw new BusinessException(FinanceAllocationService.FINANCE_NOT_FOUND);
      }
      return mapUnidentified(after);
    }
  }

  public UnidentifiedCollectionView reopenUnidentifiedCollection(
      long tenantId, long id, String reason, int expectedVersion) throws SQLException {
    LocalDateTime nowDt = toUtc(clock.instant());
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      FinanceMapper mapper = session.getMapper(FinanceMapper.class);
      if (mapper.reopenUnidentifiedCollection(tenantId, id, expectedVersion, reason, nowDt) != 1) {
        throw new BusinessException(CommonErrors.OPTIMISTIC_LOCK_CONFLICT);
      }
      Map<String, Object> after = mapper.findUnidentifiedCollection(tenantId, id);
      if (after == null) {
        throw new BusinessException(FinanceAllocationService.FINANCE_NOT_FOUND);
      }
      return mapUnidentified(after);
    }
  }

  private static SecurityDepositAccountView mapDeposit(Map<String, Object> r) {
    return new SecurityDepositAccountView(
        toLong(col(r, "id")), toLong(col(r, "tenant_id")), toLong(col(r, "agreement_id")),
        toLong(col(r, "customer_id")), toStr(col(r, "currency")),
        toDecimal(col(r, "required_amount")), toDecimal(col(r, "received_amount")),
        toDecimal(col(r, "deducted_amount")), toDecimal(col(r, "refunded_amount")),
        toDecimal(col(r, "available_balance")), toStr(col(r, "status")), toInt(col(r, "version")));
  }

  private static UnidentifiedCollectionView mapUnidentified(Map<String, Object> r) {
    return new UnidentifiedCollectionView(
        toLong(col(r, "id")), toLong(col(r, "tenant_id")), toStr(col(r, "source_type")),
        toLong(col(r, "source_id")), toStr(col(r, "payer_name_raw")), toStr(col(r, "currency")),
        toDecimal(col(r, "amount")), toInstant(col(r, "received_at")), toStr(col(r, "status")),
        toLongObj(col(r, "claimed_customer_id")), toLongObj(col(r, "resulting_collection_id")),
        toInt(col(r, "version")));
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

  private static Long toLongObj(Object val) {
    if (val == null) return null;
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

  private static Instant toInstant(Object val) {
    if (val == null) return null;
    if (val instanceof Instant i) return i;
    if (val instanceof Timestamp ts) return ts.toInstant();
    if (val instanceof LocalDateTime ldt) return ldt.toInstant(ZoneOffset.UTC);
    return Instant.parse(String.valueOf(val));
  }
}
