package com.company.alop.finance.application.service;

import com.company.alop.finance.infrastructure.persistence.mapper.FinanceMapper;
import com.company.alop.framework.common.error.BusinessException;
import com.company.alop.framework.common.error.CommonErrors;
import com.company.alop.framework.common.error.ErrorDefinition;
import com.company.alop.framework.mybatis.MybatisSqlSessionFactoryHelper;
import java.math.BigDecimal;
import java.sql.SQLException;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.function.LongSupplier;
import javax.sql.DataSource;
import org.apache.ibatis.session.SqlSession;
import org.apache.ibatis.session.SqlSessionFactory;

/**
 * Lock-free optimistic-CAS ledger service for offline escrow bank-wire instructions
 * (bank mortgage disbursements, area-diff refunds, cancellation refunds).
 * Never blind-retries instructions in {@code UNKNOWN} state.
 */
public class EscrowBankInstructionService {

  public static final ErrorDefinition ESCROW_UNKNOWN_BLOCKED =
      new ErrorDefinition("ESCROW_UNKNOWN_BLOCKED", 409, false, "监管银行指令处于 UNKNOWN 状态，须先查单核实");

  private final SqlSessionFactory sqlSessionFactory;
  private final LongSupplier idGenerator;
  private final Clock clock;

  public EscrowBankInstructionService(DataSource dataSource, LongSupplier idGenerator, Clock clock) {
    this(
        MybatisSqlSessionFactoryHelper.build(
            Objects.requireNonNull(dataSource, "dataSource must not be null"),
            List.of(FinanceMapper.class),
            List.of("mapper/FinanceMapper.xml")),
        idGenerator,
        clock);
  }

  public EscrowBankInstructionService(
      SqlSessionFactory sqlSessionFactory, LongSupplier idGenerator, Clock clock) {
    this.sqlSessionFactory = Objects.requireNonNull(sqlSessionFactory, "sqlSessionFactory must not be null");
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
    String normSourceType = sourceType.trim().toUpperCase();
    LocalDateTime now = LocalDateTime.ofInstant(clock.instant(), ZoneOffset.UTC);
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      session.getMapper(FinanceMapper.class).insertEscrowBankInstruction(
          id, tenantId, no, escrowAccountId, dir, normSourceType, sourceId, amount, curr, status, now);
    }
    return new InstructionView(id, no, escrowAccountId, dir, normSourceType, sourceId, amount, status, null, 0);
  }

  public void confirmInstructionResult(
      long tenantId, long instructionId, int expectedVersion, String targetStatus, String bankRef)
      throws SQLException {
    String norm = targetStatus.trim().toUpperCase();
    if (!"SETTLED".equals(norm) && !"FAILED".equals(norm)) {
      throw new IllegalArgumentException("targetStatus must be SETTLED or FAILED");
    }
    LocalDateTime now = LocalDateTime.ofInstant(clock.instant(), ZoneOffset.UTC);
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      if (session.getMapper(FinanceMapper.class).confirmEscrowBankInstructionResult(
          tenantId, instructionId, expectedVersion, norm, bankRef, now) != 1) {
        throw new BusinessException(CommonErrors.OPTIMISTIC_LOCK_CONFLICT);
      }
    }
  }

  public BigDecimal calculateSettledBalance(long tenantId, long escrowAccountId) throws SQLException {
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      BigDecimal bal = session.getMapper(FinanceMapper.class)
          .calculateEscrowSettledBalance(tenantId, escrowAccountId);
      return bal != null ? bal : BigDecimal.ZERO;
    }
  }
}
