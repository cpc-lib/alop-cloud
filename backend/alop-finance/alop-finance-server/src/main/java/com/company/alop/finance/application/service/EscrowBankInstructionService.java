package com.company.alop.finance.application.service;

import com.company.alop.framework.common.error.BusinessException;
import com.company.alop.framework.common.error.CommonErrors;
import com.company.alop.framework.common.error.ErrorDefinition;
import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;
import java.util.function.LongSupplier;
import javax.sql.DataSource;

/**
 * Lock-free optimistic-CAS ledger service for offline escrow bank-wire instructions
 * (bank mortgage disbursements, area-diff refunds, cancellation refunds).
 * Never blind-retries instructions in {@code UNKNOWN} state.
 */
public class EscrowBankInstructionService {

  public static final ErrorDefinition ESCROW_UNKNOWN_BLOCKED =
      new ErrorDefinition("ESCROW_UNKNOWN_BLOCKED", 409, false, "监管银行指令处于 UNKNOWN 状态，须先查单核实");

  private final DataSource dataSource;
  private final LongSupplier idGenerator;
  private final Clock clock;

  public EscrowBankInstructionService(DataSource dataSource, LongSupplier idGenerator, Clock clock) {
    this.dataSource = Objects.requireNonNull(dataSource, "dataSource must not be null");
    this.idGenerator = Objects.requireNonNull(idGenerator, "idGenerator must not be null");
    this.clock = Objects.requireNonNull(clock, "clock must not be null");
  }

  public record InstructionView(
      long id, String instructionNo, long escrowAccountId, String direction,
      String sourceType, long sourceId, BigDecimal amount, String status, String bankRef, int version) {}

  public InstructionView createInstruction(
      long tenantId, long escrowAccountId, String direction, String sourceType, long sourceId,
      BigDecimal amount, String currency, boolean bankTimeoutUnknown) throws SQLException {
    String dir = direction.trim().toUpperCase();
    if (!"INBOUND".equals(dir) && !"OUTBOUND".equals(dir)) {
      throw new IllegalArgumentException("direction must be INBOUND or OUTBOUND");
    }
    if (amount == null || amount.compareTo(BigDecimal.ZERO) <= 0) {
      throw new IllegalArgumentException("amount must be positive");
    }
    long id = idGenerator.getAsLong();
    String no = "EBI-" + UUID.randomUUID().toString().replace("-", "").substring(0, 14).toUpperCase();
    String status = bankTimeoutUnknown ? "UNKNOWN" : "PENDING";
    String curr = (currency == null || currency.isBlank()) ? "CNY" : currency.trim().toUpperCase();
    Instant now = clock.instant();
    try (Connection conn = dataSource.getConnection();
         PreparedStatement ps = conn.prepareStatement(
             "INSERT INTO escrow_bank_instruction (id, tenant_id, instruction_no, escrow_account_id, "
                 + "direction, source_type, source_id, amount, currency, status, version, created_at, updated_at) "
                 + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 0, ?, ?)")) {
      ps.setLong(1, id);
      ps.setLong(2, tenantId);
      ps.setString(3, no);
      ps.setLong(4, escrowAccountId);
      ps.setString(5, dir);
      ps.setString(6, sourceType.trim().toUpperCase());
      ps.setLong(7, sourceId);
      ps.setBigDecimal(8, amount);
      ps.setString(9, curr);
      ps.setString(10, status);
      ps.setTimestamp(11, Timestamp.from(now));
      ps.setTimestamp(12, Timestamp.from(now));
      ps.executeUpdate();
    }
    return new InstructionView(id, no, escrowAccountId, dir, sourceType.trim().toUpperCase(),
        sourceId, amount, status, null, 0);
  }

  public void confirmInstructionResult(
      long tenantId, long instructionId, int expectedVersion, String targetStatus, String bankRef)
      throws SQLException {
    String norm = targetStatus.trim().toUpperCase();
    if (!"SETTLED".equals(norm) && !"FAILED".equals(norm)) {
      throw new IllegalArgumentException("targetStatus must be SETTLED or FAILED");
    }
    Instant now = clock.instant();
    try (Connection conn = dataSource.getConnection();
         PreparedStatement ps = conn.prepareStatement(
             "UPDATE escrow_bank_instruction SET status = ?, bank_ref = COALESCE(?, bank_ref), "
                 + "version = version + 1, updated_at = ? "
                 + "WHERE tenant_id = ? AND id = ? AND status IN ('PENDING', 'UNKNOWN') AND version = ?")) {
      ps.setString(1, norm);
      ps.setString(2, bankRef);
      ps.setTimestamp(3, Timestamp.from(now));
      ps.setLong(4, tenantId);
      ps.setLong(5, instructionId);
      ps.setInt(6, expectedVersion);
      if (ps.executeUpdate() != 1) {
        throw new BusinessException(CommonErrors.OPTIMISTIC_LOCK_CONFLICT);
      }
    }
  }

  public BigDecimal calculateSettledBalance(long tenantId, long escrowAccountId) throws SQLException {
    try (Connection conn = dataSource.getConnection();
         PreparedStatement ps = conn.prepareStatement(
             "SELECT COALESCE(SUM(CASE WHEN direction = 'INBOUND' THEN amount ELSE -amount END), 0) "
                 + "FROM escrow_bank_instruction WHERE tenant_id = ? AND escrow_account_id = ? AND status = 'SETTLED'")) {
      ps.setLong(1, tenantId);
      ps.setLong(2, escrowAccountId);
      try (ResultSet rs = ps.executeQuery()) {
        return rs.next() ? rs.getBigDecimal(1) : BigDecimal.ZERO;
      }
    }
  }
}
