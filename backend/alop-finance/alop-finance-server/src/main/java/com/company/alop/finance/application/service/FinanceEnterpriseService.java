package com.company.alop.finance.application.service;

import com.company.alop.framework.audit.AuditLogEntry;
import com.company.alop.framework.audit.JdbcAuditLogWriter;
import com.company.alop.framework.common.error.BusinessException;
import com.company.alop.framework.common.error.CommonErrors;
import com.company.alop.framework.common.messaging.InternalEventContext;
import com.company.alop.framework.outbox.JdbcOutboxStore;
import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.sql.Types;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import com.company.alop.framework.common.id.SnowflakeIdGenerator;
import java.util.function.LongSupplier;
import javax.sql.DataSource;

/**
 * Lock-free, optimistic-CAS service for Security Deposits & Unidentified Collections (finance-extensions.yaml).
 */
public class FinanceEnterpriseService {

  private final DataSource dataSource;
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
    this.dataSource = Objects.requireNonNull(dataSource, "dataSource must not be null");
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
    try (Connection conn = dataSource.getConnection();
         PreparedStatement ps = conn.prepareStatement(
             "SELECT id, tenant_id, agreement_id, customer_id, currency, required_amount, received_amount, "
                 + "deducted_amount, refunded_amount, available_balance, status, version "
                 + "FROM security_deposit_account WHERE tenant_id = ? AND agreement_id = ?")) {
      ps.setLong(1, tenantId);
      ps.setLong(2, agreementId);
      try (ResultSet rs = ps.executeQuery()) {
        if (!rs.next()) {
          throw new BusinessException(FinanceAllocationService.FINANCE_NOT_FOUND);
        }
        return mapDeposit(rs);
      }
    }
  }

  public SecurityDepositAccountView settleSecurityDeposit(
      long tenantId, long agreementId, int expectedVersion, List<DepositDeductionItemCmd> deductions,
      boolean refundRemaining, String reason, long actorUserId) throws SQLException {
    Instant now = clock.instant();
    try (Connection conn = dataSource.getConnection()) {
      boolean prev = conn.getAutoCommit();
      conn.setAutoCommit(false);
      boolean committed = false;
      try {
        SecurityDepositAccountView account = queryDepositByAgreement(conn, tenantId, agreementId);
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
          conn.rollback();
          throw new BusinessException(CommonErrors.OPTIMISTIC_LOCK_CONFLICT);
        }
        BigDecimal remaining = account.availableBalance().subtract(deductionTotal);
        BigDecimal refundAmt = refundRemaining ? remaining : BigDecimal.ZERO;
        BigDecimal newBalance = remaining.subtract(refundAmt);
        String nextStatus = newBalance.compareTo(BigDecimal.ZERO) == 0 ? "SETTLED" : account.status();

        try (PreparedStatement upd = conn.prepareStatement(
            "UPDATE security_deposit_account SET deducted_amount = deducted_amount + ?, "
                + "refunded_amount = refunded_amount + ?, available_balance = ?, status = ?, "
                + "version = version + 1, updated_at = ? "
                + "WHERE tenant_id = ? AND id = ? AND version = ?")) {
          upd.setBigDecimal(1, deductionTotal);
          upd.setBigDecimal(2, refundAmt);
          upd.setBigDecimal(3, newBalance);
          upd.setString(4, nextStatus);
          upd.setTimestamp(5, Timestamp.from(now));
          upd.setLong(6, tenantId);
          upd.setLong(7, account.id());
          upd.setInt(8, expectedVersion);
          if (upd.executeUpdate() != 1) {
            conn.rollback();
            throw new BusinessException(CommonErrors.OPTIMISTIC_LOCK_CONFLICT);
          }
        }
        if (deductions != null) {
          for (DepositDeductionItemCmd item : deductions) {
            insertDepositTx(conn, tenantId, account.id(), "DEDUCT", "RECEIVABLE", item.receivableId(),
                item.amount(), account.currency(), reason, actorUserId, now);
          }
        }
        if (refundAmt.compareTo(BigDecimal.ZERO) > 0) {
          insertDepositTx(conn, tenantId, account.id(), "REFUND", "AGREEMENT", agreementId,
              refundAmt, account.currency(), reason, actorUserId, now);
        }
        conn.commit();
        committed = true;
        return queryDepositById(conn, tenantId, account.id());
      } catch (SQLException | RuntimeException | Error ex) {
        try { conn.rollback(); } catch (SQLException ignored) {}
        throw ex;
      } finally {
        if (committed) conn.setAutoCommit(prev);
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
    try (Connection conn = dataSource.getConnection()) {
      boolean prev = conn.getAutoCommit();
      conn.setAutoCommit(false);
      boolean committed = false;
      try {
        SecurityDepositAccountView account = queryDepositById(conn, tenantId, depositAccountId);
        String col = "DEDUCT".equals(txType) ? "deducted_amount" : "refunded_amount";
        try (PreparedStatement upd = conn.prepareStatement(
            "UPDATE security_deposit_account SET " + col + " = " + col + " + ?, "
                + "available_balance = available_balance - ?, version = version + 1, updated_at = ? "
                + "WHERE tenant_id = ? AND id = ? AND version = ? AND available_balance >= ?")) {
          upd.setBigDecimal(1, amount);
          upd.setBigDecimal(2, amount);
          upd.setTimestamp(3, Timestamp.from(now));
          upd.setLong(4, tenantId);
          upd.setLong(5, depositAccountId);
          upd.setInt(6, expectedVersion);
          upd.setBigDecimal(7, amount);
          if (upd.executeUpdate() != 1) {
            conn.rollback();
            throw new BusinessException(CommonErrors.OPTIMISTIC_LOCK_CONFLICT);
          }
        }
        insertDepositTx(conn, tenantId, depositAccountId, txType, sourceType, sourceId,
            amount, account.currency(), reason, actorUserId, now);
        if (auditLogWriter != null) {
          BigDecimal afterBalance = account.availableBalance().subtract(amount);
          String action = "DEDUCT".equals(txType) ? "DEPOSIT_DEDUCTED" : "DEPOSIT_REFUNDED";
          auditLogWriter.append(conn, AuditLogEntry.simple(
              tenantId, actorUserId, "SECURITY_DEPOSIT", depositAccountId, action,
              "{\"availableBalance\":\"" + account.availableBalance().toPlainString() + "\",\"version\":" + expectedVersion + "}",
              "{\"amount\":\"" + amount.toPlainString() + "\",\"availableBalance\":\"" + afterBalance.toPlainString()
                  + "\",\"sourceType\":\"" + sourceType + "\"}",
              reason, null, now));
        }
        conn.commit();
        committed = true;
        return queryDepositById(conn, tenantId, depositAccountId);
      } catch (SQLException | RuntimeException | Error ex) {
        try { conn.rollback(); } catch (SQLException ignored) {}
        throw ex;
      } finally {
        if (committed) conn.setAutoCommit(prev);
      }
    }
  }

  public List<UnidentifiedCollectionView> listUnidentifiedCollections(
      long tenantId, String status, int pageNo, int pageSize) throws SQLException {
    int safePage = Math.max(1, pageNo);
    int safeSize = Math.min(200, Math.max(1, pageSize));
    int offset = (safePage - 1) * safeSize;
    StringBuilder sql = new StringBuilder(
        "SELECT id, tenant_id, source_type, source_id, payer_name_raw, currency, amount, received_at, "
            + "status, claimed_customer_id, resulting_collection_id, version FROM unidentified_collection "
            + "WHERE tenant_id = ?");
    List<Object> params = new ArrayList<>();
    params.add(tenantId);
    if (status != null && !status.isBlank()) {
      sql.append(" AND status = ?");
      params.add(status.trim());
    }
    sql.append(" ORDER BY id DESC LIMIT ? OFFSET ?");
    List<UnidentifiedCollectionView> list = new ArrayList<>();
    try (Connection conn = dataSource.getConnection();
         PreparedStatement ps = conn.prepareStatement(sql.toString())) {
      int idx = 1;
      for (Object p : params) ps.setObject(idx++, p);
      ps.setInt(idx++, safeSize);
      ps.setInt(idx, offset);
      try (ResultSet rs = ps.executeQuery()) {
        while (rs.next()) list.add(mapUnidentified(rs));
      }
    }
    return list;
  }

  public UnidentifiedCollectionView claimUnidentifiedCollection(
      long tenantId, long id, long customerId, Long agreementId, String claimReason,
      Integer expectedVersion, long operatorId) throws SQLException {
    Instant now = clock.instant();
    try (Connection conn = dataSource.getConnection()) {
      boolean prev = conn.getAutoCommit();
      conn.setAutoCommit(false);
      boolean committed = false;
      boolean rolledBack = false;
      try {
        UnidentifiedCollectionView row = queryUnidentified(conn, tenantId, id);
        int matchVer = expectedVersion != null ? expectedVersion : row.version();
        long colId = idGenerator.getAsLong();
        try (PreparedStatement colPs = conn.prepareStatement(
            "INSERT INTO collection_record (id, tenant_id, collection_no, customer_id, collection_type, "
                + "source_type, source_id, currency, amount, allocated_amount, unallocated_amount, "
                + "collection_date, status, version) "
                + "VALUES (?, ?, ?, ?, 'RECEIPT', 'UNIDENTIFIED_CLAIM', ?, ?, ?, 0, ?, ?, 'OPEN', 0)")) {
          colPs.setLong(1, colId);
          colPs.setLong(2, tenantId);
          colPs.setString(3, "COL-UNC-" + colId);
          colPs.setLong(4, customerId);
          colPs.setLong(5, id);
          colPs.setString(6, row.currency());
          colPs.setBigDecimal(7, row.amount());
          colPs.setBigDecimal(8, row.amount());
          colPs.setTimestamp(9, Timestamp.from(now));
          colPs.executeUpdate();
        }
        try (PreparedStatement upd = conn.prepareStatement(
            "UPDATE unidentified_collection SET status = 'CLAIMED', claimed_customer_id = ?, "
                + "claimed_agreement_id = ?, resulting_collection_id = ?, claimed_by = ?, claimed_at = ?, "
                + "claim_reason = ?, version = version + 1, updated_at = ? "
                + "WHERE tenant_id = ? AND id = ? AND status IN ('PENDING', 'UNIDENTIFIED') AND version = ?")) {
          upd.setLong(1, customerId);
          if (agreementId == null) upd.setNull(2, Types.BIGINT); else upd.setLong(2, agreementId);
          upd.setLong(3, colId);
          upd.setLong(4, operatorId);
          upd.setTimestamp(5, Timestamp.from(now));
          upd.setString(6, claimReason);
          upd.setTimestamp(7, Timestamp.from(now));
          upd.setLong(8, tenantId);
          upd.setLong(9, id);
          upd.setInt(10, matchVer);
          if (upd.executeUpdate() != 1) {
            conn.rollback();
            rolledBack = true;
            throw new BusinessException(CommonErrors.OPTIMISTIC_LOCK_CONFLICT);
          }
        }
        CollectionCreatedEventPublisher.enqueueIfConfigured(
            conn, outboxStore, internalContextProvider, idGenerator,
            tenantId, colId, "UNIDENTIFIED_CLAIM", Long.toString(id),
            customerId, row.amount(), row.currency(), now);
        conn.commit();
        committed = true;
        return queryUnidentified(conn, tenantId, id);
      } catch (SQLException | RuntimeException | Error ex) {
        if (!rolledBack) {
          try { conn.rollback(); rolledBack = true; } catch (SQLException rbEx) { ex.addSuppressed(rbEx); }
        }
        throw ex;
      } finally {
        if (committed || rolledBack) {
          try { conn.setAutoCommit(prev); } catch (SQLException ignored) {}
        }
      }
    }
  }

  public UnidentifiedCollectionView refundUnidentifiedCollection(
      long tenantId, long id, BigDecimal amount, String reason, int expectedVersion) throws SQLException {
    if (amount == null || amount.compareTo(BigDecimal.ZERO) <= 0) {
      throw new IllegalArgumentException("amount must be positive");
    }
    Instant now = clock.instant();
    try (Connection conn = dataSource.getConnection()) {
      UnidentifiedCollectionView row = queryUnidentified(conn, tenantId, id);
      if (amount.compareTo(row.amount()) > 0) {
        throw new BusinessException(FinanceAllocationService.INSUFFICIENT_REFUNDABLE_AMOUNT);
      }
      try (PreparedStatement upd = conn.prepareStatement(
          "UPDATE unidentified_collection SET status = 'REFUNDED', claim_reason = ?, "
              + "version = version + 1, updated_at = ? "
              + "WHERE tenant_id = ? AND id = ? AND status IN ('PENDING', 'UNIDENTIFIED') AND version = ?")) {
        upd.setString(1, reason);
        upd.setTimestamp(2, Timestamp.from(now));
        upd.setLong(3, tenantId);
        upd.setLong(4, id);
        upd.setInt(5, expectedVersion);
        if (upd.executeUpdate() != 1) {
          throw new BusinessException(CommonErrors.OPTIMISTIC_LOCK_CONFLICT);
        }
      }
      return queryUnidentified(conn, tenantId, id);
    }
  }

  public UnidentifiedCollectionView reopenUnidentifiedCollection(
      long tenantId, long id, String reason, int expectedVersion) throws SQLException {
    Instant now = clock.instant();
    try (Connection conn = dataSource.getConnection()) {
      try (PreparedStatement upd = conn.prepareStatement(
          "UPDATE unidentified_collection SET status = 'PENDING', claim_reason = ?, "
              + "version = version + 1, updated_at = ? "
              + "WHERE tenant_id = ? AND id = ? AND status IN ('CLAIMED', 'REFUNDED') AND version = ?")) {
        upd.setString(1, reason);
        upd.setTimestamp(2, Timestamp.from(now));
        upd.setLong(3, tenantId);
        upd.setLong(4, id);
        upd.setInt(5, expectedVersion);
        if (upd.executeUpdate() != 1) {
          throw new BusinessException(CommonErrors.OPTIMISTIC_LOCK_CONFLICT);
        }
      }
      return queryUnidentified(conn, tenantId, id);
    }
  }

  private void insertDepositTx(
      Connection conn, long tenantId, long depositAccountId, String txType, String sourceType,
      Long sourceId, BigDecimal amount, String currency, String reason, long createdBy, Instant now)
      throws SQLException {
    try (PreparedStatement ps = conn.prepareStatement(
        "INSERT INTO security_deposit_transaction (id, tenant_id, deposit_account_id, transaction_type, "
            + "source_type, source_id, amount, currency, occurred_at, reason, created_by, created_at) "
            + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)")) {
      ps.setLong(1, idGenerator.getAsLong());
      ps.setLong(2, tenantId);
      ps.setLong(3, depositAccountId);
      ps.setString(4, txType);
      ps.setString(5, sourceType);
      if (sourceId == null) ps.setNull(6, Types.BIGINT); else ps.setLong(6, sourceId);
      ps.setBigDecimal(7, amount);
      ps.setString(8, currency);
      ps.setTimestamp(9, Timestamp.from(now));
      ps.setString(10, reason);
      ps.setLong(11, createdBy);
      ps.setTimestamp(12, Timestamp.from(now));
      ps.executeUpdate();
    }
  }

  private static SecurityDepositAccountView queryDepositByAgreement(Connection conn, long tenantId, long agreementId)
      throws SQLException {
    try (PreparedStatement ps = conn.prepareStatement(
        "SELECT id, tenant_id, agreement_id, customer_id, currency, required_amount, received_amount, "
            + "deducted_amount, refunded_amount, available_balance, status, version "
            + "FROM security_deposit_account WHERE tenant_id = ? AND agreement_id = ?")) {
      ps.setLong(1, tenantId);
      ps.setLong(2, agreementId);
      try (ResultSet rs = ps.executeQuery()) {
        if (!rs.next()) throw new BusinessException(FinanceAllocationService.FINANCE_NOT_FOUND);
        return mapDeposit(rs);
      }
    }
  }

  private static SecurityDepositAccountView queryDepositById(Connection conn, long tenantId, long id)
      throws SQLException {
    try (PreparedStatement ps = conn.prepareStatement(
        "SELECT id, tenant_id, agreement_id, customer_id, currency, required_amount, received_amount, "
            + "deducted_amount, refunded_amount, available_balance, status, version "
            + "FROM security_deposit_account WHERE tenant_id = ? AND id = ?")) {
      ps.setLong(1, tenantId);
      ps.setLong(2, id);
      try (ResultSet rs = ps.executeQuery()) {
        if (!rs.next()) throw new BusinessException(FinanceAllocationService.FINANCE_NOT_FOUND);
        return mapDeposit(rs);
      }
    }
  }

  private static SecurityDepositAccountView mapDeposit(ResultSet rs) throws SQLException {
    return new SecurityDepositAccountView(
        rs.getLong("id"), rs.getLong("tenant_id"), rs.getLong("agreement_id"),
        rs.getLong("customer_id"), rs.getString("currency"),
        rs.getBigDecimal("required_amount"), rs.getBigDecimal("received_amount"),
        rs.getBigDecimal("deducted_amount"), rs.getBigDecimal("refunded_amount"),
        rs.getBigDecimal("available_balance"), rs.getString("status"), rs.getInt("version"));
  }

  private static UnidentifiedCollectionView queryUnidentified(Connection conn, long tenantId, long id)
      throws SQLException {
    try (PreparedStatement ps = conn.prepareStatement(
        "SELECT id, tenant_id, source_type, source_id, payer_name_raw, currency, amount, received_at, "
            + "status, claimed_customer_id, resulting_collection_id, version "
            + "FROM unidentified_collection WHERE tenant_id = ? AND id = ?")) {
      ps.setLong(1, tenantId);
      ps.setLong(2, id);
      try (ResultSet rs = ps.executeQuery()) {
        if (!rs.next()) throw new BusinessException(FinanceAllocationService.FINANCE_NOT_FOUND);
        return mapUnidentified(rs);
      }
    }
  }

  private static UnidentifiedCollectionView mapUnidentified(ResultSet rs) throws SQLException {
    long cc = rs.getLong("claimed_customer_id");
    Long claimedCustomerId = rs.wasNull() ? null : cc;
    long rc = rs.getLong("resulting_collection_id");
    Long resultingColId = rs.wasNull() ? null : rc;
    return new UnidentifiedCollectionView(
        rs.getLong("id"), rs.getLong("tenant_id"), rs.getString("source_type"), rs.getLong("source_id"),
        rs.getString("payer_name_raw"), rs.getString("currency"), rs.getBigDecimal("amount"),
        rs.getTimestamp("received_at").toInstant(), rs.getString("status"),
        claimedCustomerId, resultingColId, rs.getInt("version"));
  }
}
