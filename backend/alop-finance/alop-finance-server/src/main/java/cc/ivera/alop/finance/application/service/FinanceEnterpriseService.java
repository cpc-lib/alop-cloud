package cc.ivera.alop.finance.application.service;

import cc.ivera.alop.finance.infrastructure.persistence.entity.InvoiceableAllocationRowEntity;
import cc.ivera.alop.finance.infrastructure.persistence.entity.SecurityDepositRowEntity;
import cc.ivera.alop.finance.infrastructure.persistence.entity.SecurityDepositTransactionRowEntity;
import cc.ivera.alop.finance.infrastructure.persistence.entity.UnidentifiedCollectionRowEntity;
import cc.ivera.alop.finance.infrastructure.persistence.mapper.FinanceMapper;
import cc.ivera.alop.framework.audit.AuditLogEntry;
import cc.ivera.alop.framework.audit.JdbcAuditLogWriter;
import cc.ivera.alop.framework.common.error.BusinessException;
import cc.ivera.alop.framework.common.error.CommonErrors;
import cc.ivera.alop.framework.common.error.ErrorDefinition;
import cc.ivera.alop.framework.common.id.SnowflakeIdGenerator;
import cc.ivera.alop.framework.common.workflow.WorkflowApprovalPort;
import cc.ivera.alop.framework.common.messaging.InternalEventContext;
import cc.ivera.alop.framework.mybatis.MybatisSqlSessionFactoryHelper;
import cc.ivera.alop.framework.outbox.JdbcOutboxStore;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.Connection;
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

  public record SecurityDepositTransactionView(
      long id, long depositAccountId, String transactionType, String sourceType, Long sourceId,
      BigDecimal amount, String currency, Instant occurredAt, String reason, Long createdBy) {}

  public record DepositDeductionItemCmd(long receivableId, BigDecimal amount) {}

  public record UnidentifiedCollectionView(
      long id, long tenantId, String sourceType, long sourceId, String payerNameRaw,
      String currency, BigDecimal amount, Instant receivedAt, String status,
      Long claimedCustomerId, Long resultingCollectionId, int version) {}

  public SecurityDepositAccountView getSecurityDepositByAgreement(long tenantId, long agreementId) throws SQLException {
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      SecurityDepositRowEntity r = session.getMapper(FinanceMapper.class)
          .findSecurityDepositByAgreement(tenantId, agreementId);
      if (r == null) {
        throw new BusinessException(FinanceAllocationService.FINANCE_NOT_FOUND);
      }
      return mapDeposit(r);
    }
  }

  public List<SecurityDepositTransactionView> listSecurityDepositTransactionsByAgreement(
      long tenantId, long agreementId) throws SQLException {
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      FinanceMapper mapper = session.getMapper(FinanceMapper.class);
      SecurityDepositRowEntity acct = mapper.findSecurityDepositByAgreement(tenantId, agreementId);
      if (acct == null) {
        return List.of();
      }
      return mapper.listSecurityDepositTransactions(tenantId, acct.getId()).stream()
          .map(tx -> new SecurityDepositTransactionView(
              tx.getId(), tx.getDepositAccountId(), tx.getTransactionType(),
              tx.getSourceType(), tx.getSourceId(), tx.getAmount(), tx.getCurrency(),
              toInstant(tx.getOccurredAt()), tx.getReason(), tx.getCreatedBy()))
          .toList();
    }
  }

  public static final ErrorDefinition INSUFFICIENT_DEPOSIT_BALANCE = new ErrorDefinition(
      "INSUFFICIENT_DEPOSIT_BALANCE", 409, false,
      "Deduction total exceeds available security deposit balance");

  public static final ErrorDefinition LEASE_SETTLEMENT_APPROVAL_REQUIRED = new ErrorDefinition(
      "LEASE_SETTLEMENT_APPROVAL_REQUIRED", 409, false,
      "Lease deposit settlement requires APPROVED lease-settlement-approval workflow");

  public static final ErrorDefinition DEPOSIT_REFUND_AMOUNT_ZERO = new ErrorDefinition(
      "DEPOSIT_REFUND_AMOUNT_ZERO", 409, false,
      "No refundable or available security deposit balance exists for this agreement");

  public static final ErrorDefinition DEPOSIT_CUSTOMER_MISMATCH = new ErrorDefinition(
      "DEPOSIT_CUSTOMER_MISMATCH", 409, false,
      "Source and target deposit accounts must belong to the same customer");

  public static final ErrorDefinition PAYMENT_WITHDRAW_BRIDGE_NOT_CONFIGURED = new ErrorDefinition(
      "PAYMENT_WITHDRAW_BRIDGE_NOT_CONFIGURED", 503, false,
      "alop-payment withdraw bridge is not configured");

  private WorkflowApprovalPort workflowApprovalPort = WorkflowApprovalPort.disabled();
  private volatile FinancePaymentWithdrawPort paymentWithdrawPort;

  public void setWorkflowApprovalPort(WorkflowApprovalPort port) {
    this.workflowApprovalPort = port == null ? WorkflowApprovalPort.disabled() : port;
  }

  public void setPaymentWithdrawPort(FinancePaymentWithdrawPort paymentWithdrawPort) {
    this.paymentWithdrawPort = paymentWithdrawPort;
  }

  public record DepositWithdrawOrderResult(
      String withdrawNo,
      long agreementId,
      long depositAccountId,
      BigDecimal amount,
      String currency,
      String channel,
      String status,
      String providerBillNo) {}

  public record RenewalDepositCarryoverResult(
      String scenario,
      long sourceAgreementId,
      long targetAgreementId,
      SecurityDepositAccountView sourceAccount,
      SecurityDepositAccountView targetAccount,
      BigDecimal carryoverAmount,
      BigDecimal shortfallAmount,
      BigDecimal excessRefundableAmount,
      String topUpReceivableNo,
      Long topUpReceivableId,
      boolean idempotentReplay) {}

  public record DepositTopUpReceiptResult(
      SecurityDepositAccountView account,
      BigDecimal receivedNow,
      BigDecimal remainingShortfall,
      boolean idempotentReplay) {}

  /**
   * Atomically carries over held deposit from an expiring lease to its renewal agreement.
   * Handles all three renewal deposit scenarios:
   * - INCREASED_TOP_UP: target deposit > carried balance -> marks target TOP_UP_REQUIRED and optionally creates DEPOSIT_TOP_UP receivable.
   * - UNCHANGED: exact transfer -> source CARRIED_OVER, target HELD.
   * - DECREASED_REFUNDABLE: transfers required amount only -> excess stays refundable on source account.
   */
  public RenewalDepositCarryoverResult carryoverDepositForRenewal(
      long tenantId,
      long sourceAgreementId,
      long targetAgreementId,
      BigDecimal newRequiredAmount,
      BigDecimal carryoverAmountOverride,
      boolean createTopUpReceivable,
      LocalDate topUpDueDate,
      String reason,
      long actorUserId) throws SQLException {
    if (sourceAgreementId <= 0 || targetAgreementId <= 0 || sourceAgreementId == targetAgreementId) {
      throw new IllegalArgumentException("sourceAgreementId and targetAgreementId must be distinct positive IDs");
    }
    if (newRequiredAmount == null || newRequiredAmount.compareTo(BigDecimal.ZERO) < 0) {
      throw new IllegalArgumentException("newRequiredAmount must be non-negative");
    }
    BigDecimal reqAmt = newRequiredAmount.setScale(2, RoundingMode.HALF_UP);
    String outKey = "CO-OUT-" + sourceAgreementId + "-" + targetAgreementId;
    String inKey = "CO-IN-" + sourceAgreementId + "-" + targetAgreementId;
    String topUpRecvNo = "AR-DEP-TOPUP-" + targetAgreementId;
    LocalDate dueDate = topUpDueDate != null ? topUpDueDate : LocalDate.now(clock).plusDays(7);
    Instant now = clock.instant();
    LocalDateTime nowDt = toUtc(now);
    String note = (reason != null && !reason.isBlank())
        ? reason.trim()
        : "续租合同 #" + targetAgreementId + " 押金结转（原合同 #" + sourceAgreementId + "）";

    return inLocalTransaction((mapper, conn) -> {
      SecurityDepositRowEntity srcRow = mapper.findSecurityDepositByAgreement(tenantId, sourceAgreementId);
      if (srcRow == null) {
        throw new BusinessException(FinanceAllocationService.FINANCE_NOT_FOUND);
      }
      SecurityDepositRowEntity tgtExisting = mapper.findSecurityDepositByAgreement(tenantId, targetAgreementId);
      // Idempotent replay guard
      if (mapper.findSecurityDepositTransactionByIdempotencyKey(tenantId, srcRow.getId(), outKey) != null) {
        if (tgtExisting == null) {
          throw new BusinessException(FinanceAllocationService.FINANCE_NOT_FOUND);
        }
        var existingRecv = mapper.findReceivableByNo(tenantId, topUpRecvNo);
        BigDecimal srcAvail = defaultZero(srcRow.getAvailableBalance());
        BigDecimal tgtAvail = defaultZero(tgtExisting.getAvailableBalance());
        BigDecimal shortfall = tgtExisting.getRequiredAmount().subtract(tgtAvail).max(BigDecimal.ZERO).setScale(2, RoundingMode.HALF_UP);
        String scenario = shortfall.signum() > 0
            ? "INCREASED_TOP_UP" : (srcAvail.signum() > 0 ? "DECREASED_REFUNDABLE" : "UNCHANGED");
        return new RenewalDepositCarryoverResult(
            scenario, sourceAgreementId, targetAgreementId, mapDeposit(srcRow), mapDeposit(tgtExisting),
            tgtAvail, shortfall, srcAvail,
            existingRecv != null ? existingRecv.getReceivableNo() : null,
            existingRecv != null ? existingRecv.getId() : null,
            true);
      }

      if (tgtExisting != null && !Objects.equals(tgtExisting.getCustomerId(), srcRow.getCustomerId())) {
        throw new BusinessException(DEPOSIT_CUSTOMER_MISMATCH);
      }
      BigDecimal srcAvail = defaultZero(srcRow.getAvailableBalance()).setScale(2, RoundingMode.HALF_UP);
      if (srcAvail.signum() <= 0) {
        throw new BusinessException(DEPOSIT_REFUND_AMOUNT_ZERO);
      }
      BigDecimal carryover = (carryoverAmountOverride != null
          ? carryoverAmountOverride
          : srcAvail.min(reqAmt)).setScale(2, RoundingMode.HALF_UP);
      if (carryover.signum() <= 0) {
        throw new IllegalArgumentException("carryoverAmount must be positive");
      }
      if (carryover.compareTo(srcAvail) > 0) {
        throw new BusinessException(INSUFFICIENT_DEPOSIT_BALANCE);
      }

      BigDecimal srcRemaining = srcAvail.subtract(carryover).setScale(2, RoundingMode.HALF_UP);
      String srcNextStatus = srcRemaining.signum() == 0 ? "CARRIED_OVER" : "PARTIALLY_DEDUCTED";
      int srcVer = srcRow.getVersion() == null ? 0 : srcRow.getVersion();
      if (mapper.transferOutSecurityDeposit(tenantId, srcRow.getId(), srcVer, carryover, srcNextStatus, nowDt) != 1) {
        throw new BusinessException(CommonErrors.OPTIMISTIC_LOCK_CONFLICT);
      }
      mapper.insertSecurityDepositTransaction(
          idGenerator.getAsLong(), tenantId, srcRow.getId(), "CARRYOVER_OUT", "AGREEMENT",
          targetAgreementId, carryover, srcRow.getCurrency(),
          note + "（转出至续租合同 #" + targetAgreementId + "）", outKey, actorUserId, nowDt);

      long tgtId;
      BigDecimal tgtNewRequired;
      BigDecimal tgtNewAvail;
      if (tgtExisting == null) {
        tgtId = idGenerator.getAsLong();
        tgtNewRequired = reqAmt;
        tgtNewAvail = carryover;
        String tgtStatus = tgtNewAvail.compareTo(tgtNewRequired) < 0 ? "TOP_UP_REQUIRED" : "HELD";
        mapper.insertSecurityDepositAccount(
            tgtId, tenantId, targetAgreementId, srcRow.getCustomerId(), srcRow.getCurrency(),
            tgtNewRequired, carryover, tgtNewAvail, tgtStatus, nowDt);
      } else {
        tgtId = tgtExisting.getId();
        tgtNewRequired = reqAmt.max(defaultZero(tgtExisting.getRequiredAmount())).setScale(2, RoundingMode.HALF_UP);
        tgtNewAvail = defaultZero(tgtExisting.getAvailableBalance()).add(carryover).setScale(2, RoundingMode.HALF_UP);
        String tgtStatus = tgtNewAvail.compareTo(tgtNewRequired) < 0 ? "TOP_UP_REQUIRED" : "HELD";
        int tgtVer = tgtExisting.getVersion() == null ? 0 : tgtExisting.getVersion();
        if (mapper.creditSecurityDeposit(tenantId, tgtId, tgtVer, tgtNewRequired, carryover, tgtStatus, nowDt) != 1) {
          throw new BusinessException(CommonErrors.OPTIMISTIC_LOCK_CONFLICT);
        }
      }

      BigDecimal shortfall = tgtNewRequired.subtract(tgtNewAvail).max(BigDecimal.ZERO).setScale(2, RoundingMode.HALF_UP);
      String scenario = shortfall.signum() > 0
          ? "INCREASED_TOP_UP" : (srcRemaining.signum() > 0 ? "DECREASED_REFUNDABLE" : "UNCHANGED");
      String inReason = note + "（从原合同 #" + sourceAgreementId + " 结转"
          + (shortfall.signum() > 0 ? "，待补交差额 ¥" + shortfall.toPlainString() : "，已足额") + "）";
      mapper.insertSecurityDepositTransaction(
          idGenerator.getAsLong(), tenantId, tgtId, "CARRYOVER_IN", "AGREEMENT",
          sourceAgreementId, carryover, srcRow.getCurrency(), inReason, inKey, actorUserId, nowDt);

      Long recvId = null;
      String recvNo = null;
      if (createTopUpReceivable && shortfall.signum() > 0) {
        var existingRecv = mapper.findReceivableByNo(tenantId, topUpRecvNo);
        if (existingRecv != null) {
          recvId = existingRecv.getId();
          recvNo = existingRecv.getReceivableNo();
        } else {
          recvId = idGenerator.getAsLong();
          recvNo = topUpRecvNo;
          // Use -targetAgreementId as sentinel bill_id to prevent collision with positive periodic Bill IDs
          // while satisfying frozen uk_recv_bill_charge(tenant_id, bill_id, charge_type).
          mapper.insertReceivable(
              recvId, tenantId, recvNo, srcRow.getCustomerId(), targetAgreementId, -targetAgreementId,
              "DEPOSIT_TOP_UP", dueDate, shortfall, nowDt);
        }
      }

      if (auditLogWriter != null) {
        auditLogWriter.append(conn, AuditLogEntry.simple(
            tenantId, actorUserId, "SECURITY_DEPOSIT", tgtId, "DEPOSIT_RENEWAL_CARRIED_OVER",
            "{\"sourceAgreementId\":" + sourceAgreementId + ",\"sourceBalance\":\"" + srcAvail.toPlainString() + "\"}",
            "{\"scenario\":\"" + scenario + "\",\"carryoverAmount\":\"" + carryover.toPlainString()
                + "\",\"newRequired\":\"" + tgtNewRequired.toPlainString()
                + "\",\"shortfall\":\"" + shortfall.toPlainString()
                + "\",\"excessRefundable\":\"" + srcRemaining.toPlainString()
                + "\",\"topUpReceivableNo\":\"" + (recvNo == null ? "" : recvNo) + "\"}",
            inReason, null, now));
      }

      SecurityDepositRowEntity srcAfter = mapper.findSecurityDepositById(tenantId, srcRow.getId());
      SecurityDepositRowEntity tgtAfter = mapper.findSecurityDepositById(tenantId, tgtId);
      return new RenewalDepositCarryoverResult(
          scenario, sourceAgreementId, targetAgreementId,
          mapDeposit(srcAfter), mapDeposit(tgtAfter),
          carryover, shortfall, srcRemaining, recvNo, recvId, false);
    });
  }

  /**
   * Records a top-up deposit receipt when a renewed lease's required deposit exceeds the carried-over amount.
   * Transitions status from TOP_UP_REQUIRED to HELD automatically once available balance meets requiredAmount.
   */
  public DepositTopUpReceiptResult recordDepositTopUpReceipt(
      long tenantId,
      long agreementId,
      int expectedVersion,
      BigDecimal amount,
      String paymentRef,
      String reason,
      long actorUserId) throws SQLException {
    if (amount == null || amount.compareTo(BigDecimal.ZERO) <= 0) {
      throw new IllegalArgumentException("top-up receipt amount must be positive");
    }
    BigDecimal normAmt = amount.setScale(2, RoundingMode.HALF_UP);
    String safeRef = (paymentRef == null || paymentRef.isBlank())
        ? "MAN-" + idGenerator.getAsLong() : paymentRef.trim();
    String rawKey = "TOPUP-" + agreementId + "-" + safeRef;
    String idemKey = rawKey.length() <= 128 ? rawKey : rawKey.substring(0, 128);
    Instant now = clock.instant();
    LocalDateTime nowDt = toUtc(now);
    String note = (reason != null && !reason.isBlank())
        ? reason.trim() : "续租押金补差实收入账（凭证 " + safeRef + "）";

    return inLocalTransaction((mapper, conn) -> {
      SecurityDepositRowEntity acct = mapper.findSecurityDepositByAgreement(tenantId, agreementId);
      if (acct == null) {
        throw new BusinessException(FinanceAllocationService.FINANCE_NOT_FOUND);
      }
      if (mapper.findSecurityDepositTransactionByIdempotencyKey(tenantId, acct.getId(), idemKey) != null) {
        BigDecimal rem = defaultZero(acct.getRequiredAmount())
            .subtract(defaultZero(acct.getAvailableBalance())).max(BigDecimal.ZERO).setScale(2, RoundingMode.HALF_UP);
        return new DepositTopUpReceiptResult(mapDeposit(acct), BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP), rem, true);
      }
      int actualVer = acct.getVersion() == null ? 0 : acct.getVersion();
      if (actualVer != expectedVersion) {
        throw new BusinessException(CommonErrors.OPTIMISTIC_LOCK_CONFLICT);
      }
      BigDecimal required = defaultZero(acct.getRequiredAmount()).setScale(2, RoundingMode.HALF_UP);
      BigDecimal newAvail = defaultZero(acct.getAvailableBalance()).add(normAmt).setScale(2, RoundingMode.HALF_UP);
      BigDecimal remShortfall = required.subtract(newAvail).max(BigDecimal.ZERO).setScale(2, RoundingMode.HALF_UP);
      String nextStatus = remShortfall.signum() == 0 ? "HELD" : "TOP_UP_REQUIRED";
      if (mapper.creditSecurityDeposit(tenantId, acct.getId(), expectedVersion, required, normAmt, nextStatus, nowDt) != 1) {
        throw new BusinessException(CommonErrors.OPTIMISTIC_LOCK_CONFLICT);
      }
      mapper.insertSecurityDepositTransaction(
          idGenerator.getAsLong(), tenantId, acct.getId(), "TOP_UP_RECEIPT", "PAYMENT_REF",
          null, normAmt, acct.getCurrency(), note, idemKey, actorUserId, nowDt);
      if (auditLogWriter != null) {
        auditLogWriter.append(conn, AuditLogEntry.simple(
            tenantId, actorUserId, "SECURITY_DEPOSIT", acct.getId(), "DEPOSIT_TOP_UP_RECEIVED",
            "{\"availableBalance\":\"" + defaultZero(acct.getAvailableBalance()).toPlainString() + "\",\"version\":" + expectedVersion + "}",
            "{\"receivedNow\":\"" + normAmt.toPlainString() + "\",\"newAvailable\":\"" + newAvail.toPlainString()
                + "\",\"remainingShortfall\":\"" + remShortfall.toPlainString() + "\",\"status\":\"" + nextStatus + "\"}",
            note, null, now));
      }
      SecurityDepositRowEntity after = mapper.findSecurityDepositById(tenantId, acct.getId());
      return new DepositTopUpReceiptResult(mapDeposit(after), normAmt, remShortfall, false);
    });
  }

  private static BigDecimal defaultZero(BigDecimal value) {
    return value == null ? BigDecimal.ZERO : value;
  }

  public record WithdrawStatusSyncResult(
      long depositAccountId,
      String withdrawNo,
      String depositStatus,
      String recordedTxType,
      boolean idempotentReplay) {}

  public WithdrawStatusSyncResult applyDepositWithdrawStatus(
      long tenantId,
      long depositAccountId,
      long withdrawId,
      String withdrawNo,
      String paymentStatus,
      BigDecimal amount,
      String currency,
      String providerBillNo,
      String failReason,
      Long reviewerId) throws SQLException {
    if (withdrawNo == null || withdrawNo.isBlank() || paymentStatus == null || paymentStatus.isBlank()) {
      throw new IllegalArgumentException("withdrawNo and status are required");
    }
    String normStatus = paymentStatus.trim().toUpperCase(Locale.ROOT);
    BigDecimal normAmount = (amount == null ? BigDecimal.ZERO : amount).setScale(2, RoundingMode.HALF_UP);
    if (normAmount.compareTo(BigDecimal.ZERO) < 0) {
      throw new IllegalArgumentException("amount must be non-negative");
    }
    String rawKey = "WD-CB-" + withdrawNo.trim() + "-" + normStatus;
    String idemKey = rawKey.length() <= 128 ? rawKey : rawKey.substring(0, 128);
    Instant now = clock.instant();
    LocalDateTime nowDt = toUtc(now);
    long actorId = reviewerId == null ? 0L : reviewerId;

    return inLocalTransaction((mapper, conn) -> {
      SecurityDepositRowEntity acct = mapper.findSecurityDepositById(tenantId, depositAccountId);
      if (acct == null) {
        throw new BusinessException(FinanceAllocationService.FINANCE_NOT_FOUND);
      }
      var existing = mapper.findSecurityDepositTransactionByIdempotencyKey(
          tenantId, depositAccountId, idemKey);
      if (existing != null) {
        return new WithdrawStatusSyncResult(
            depositAccountId, withdrawNo.trim(), acct.getStatus(), "DUPLICATE", true);
      }
      int expectedVer = acct.getVersion() == null ? 0 : acct.getVersion();
      BigDecimal available = defaultZero(acct.getAvailableBalance());
      BigDecimal reserved = defaultZero(acct.getReservedRefundAmount());
      BigDecimal received = defaultZero(acct.getReceivedAmount());
      BigDecimal deducted = defaultZero(acct.getDeductedAmount());
      BigDecimal refunded = defaultZero(acct.getRefundedAmount());
      // True when reservation was carved out of available_balance (received - deducted - refunded - available > 0).
      boolean reservedFromAvailable = received.subtract(deducted).subtract(refunded).subtract(available)
          .compareTo(BigDecimal.ZERO) > 0;
      String txType;
      String nextStatus;
      String auditAction;
      String reason;

      if ("CLOSED".equals(acct.getStatus())) {
        return new WithdrawStatusSyncResult(
            depositAccountId, withdrawNo.trim(), "CLOSED", "ALREADY_CLOSED", true);
      }

      switch (normStatus) {
        case "SUCCEEDED" -> {
          txType = "REFUND_CONFIRMED";
          auditAction = "DEPOSIT_WITHDRAW_SUCCEEDED";
          reason = "出款单 " + withdrawNo + " 已出款成功"
              + (providerBillNo != null && !providerBillNo.isBlank() ? "（渠道单号 " + providerBillNo + "）" : "");
          boolean deductReserved = reserved.compareTo(BigDecimal.ZERO) > 0;
          boolean creditRefunded = deductReserved && reservedFromAvailable;
          boolean deductAvailable = !deductReserved && normAmount.compareTo(BigDecimal.ZERO) > 0
              && available.compareTo(normAmount) >= 0;
          if (deductAvailable) {
            creditRefunded = true;
          }
          BigDecimal remainingAvail = deductAvailable ? available.subtract(normAmount) : available;
          BigDecimal remainingRes = deductReserved ? reserved.subtract(normAmount).max(BigDecimal.ZERO) : reserved;
          nextStatus = (remainingAvail.compareTo(BigDecimal.ZERO) == 0 && remainingRes.compareTo(BigDecimal.ZERO) == 0)
              ? "CLOSED" : "REFUNDING";
          if (mapper.applyDepositWithdrawSucceeded(
              tenantId, depositAccountId, expectedVer, normAmount,
              creditRefunded, deductReserved, deductAvailable, nextStatus, nowDt) != 1) {
            throw new BusinessException(CommonErrors.OPTIMISTIC_LOCK_CONFLICT);
          }
        }
        case "FAILED" -> {
          txType = "REFUND_FAILED";
          auditAction = "DEPOSIT_WITHDRAW_FAILED";
          nextStatus = "REFUND_FAILED";
          reason = "出款单 " + withdrawNo + " 出款失败"
              + (failReason != null && !failReason.isBlank() ? "：" + failReason : "");
          if (mapper.applyDepositWithdrawFailed(
              tenantId, depositAccountId, expectedVer, normAmount, reservedFromAvailable, nowDt) != 1) {
            throw new BusinessException(CommonErrors.OPTIMISTIC_LOCK_CONFLICT);
          }
        }
        default -> {
          txType = "UNKNOWN".equals(normStatus) ? "REFUND_UNKNOWN" : "REFUND_PROCESSING";
          auditAction = "DEPOSIT_WITHDRAW_" + normStatus;
          nextStatus = "REFUNDING";
          reason = "出款单 " + withdrawNo + " 状态更新为 " + normStatus
              + (failReason != null && !failReason.isBlank() ? "：" + failReason : "");
          if (!nextStatus.equals(acct.getStatus())) {
            if (mapper.updateSecurityDepositStatus(tenantId, depositAccountId, expectedVer, nextStatus, nowDt) != 1) {
              throw new BusinessException(CommonErrors.OPTIMISTIC_LOCK_CONFLICT);
            }
          }
        }
      }

      String curr = (currency == null || currency.isBlank()) ? acct.getCurrency() : currency.trim().toUpperCase(Locale.ROOT);
      mapper.insertSecurityDepositTransaction(
          idGenerator.getAsLong(), tenantId, depositAccountId, txType, "WITHDRAW_ORDER",
          withdrawId, normAmount, curr, reason, idemKey, actorId, nowDt);
      if (auditLogWriter != null) {
        auditLogWriter.append(conn, AuditLogEntry.simple(
            tenantId, actorId, "SECURITY_DEPOSIT", depositAccountId, auditAction,
            "{\"status\":\"" + acct.getStatus() + "\",\"version\":" + expectedVer + "}",
            "{\"withdrawNo\":\"" + withdrawNo + "\",\"paymentStatus\":\"" + normStatus
                + "\",\"depositStatus\":\"" + nextStatus + "\",\"amount\":\"" + normAmount.toPlainString() + "\"}",
            reason, null, now));
      }
      return new WithdrawStatusSyncResult(depositAccountId, withdrawNo.trim(), nextStatus, txType, false);
    });
  }

  public DepositWithdrawOrderResult createDepositWithdrawOrder(
      long tenantId,
      long agreementId,
      BigDecimal amountOverride,
      String channel,
      String payeeName,
      String payeeAccount,
      String payeeBankName,
      String credentialRef,
      String reason,
      long actorUserId) throws SQLException {
    FinancePaymentWithdrawPort port = this.paymentWithdrawPort;
    if (port == null) {
      throw new BusinessException(PAYMENT_WITHDRAW_BRIDGE_NOT_CONFIGURED);
    }
    String normChannel = (channel == null || channel.isBlank())
        ? "BANK_FALLBACK" : channel.trim().toUpperCase(Locale.ROOT);
    String normCredentialRef = (credentialRef == null || credentialRef.isBlank())
        ? "tenant-" + tenantId + "-default" : credentialRef.trim();
    boolean requiresRealName = "BANK_FALLBACK".equals(normChannel)
        || "WECHAT_TRANSFER".equals(normChannel)
        || "ALIPAY_TRANSFER".equals(normChannel);
    if (requiresRealName && (payeeName == null || payeeName.isBlank())) {
      throw new IllegalArgumentException("payeeName is required for channel " + normChannel);
    }
    if ("BANK_FALLBACK".equals(normChannel) && (payeeAccount == null || payeeAccount.isBlank())) {
      throw new IllegalArgumentException("payeeAccount is required for BANK_FALLBACK");
    }

    Instant reserveNow = clock.instant();
    LocalDateTime reserveNowDt = toUtc(reserveNow);
    record ReservedDepositCtx(
        SecurityDepositAccountView account, BigDecimal amount, boolean fromAvailable, String prevStatus) {}

    ReservedDepositCtx reservedCtx = inLocalTransaction((mapper, conn) -> {
      SecurityDepositRowEntity acctRow = mapper.findSecurityDepositByAgreement(tenantId, agreementId);
      if (acctRow == null) {
        throw new BusinessException(FinanceAllocationService.FINANCE_NOT_FOUND);
      }
      SecurityDepositAccountView account = mapDeposit(acctRow);
      BigDecimal available = defaultZero(account.availableBalance());
      BigDecimal refunded = defaultZero(account.refundedAmount());
      BigDecimal alreadyReserved = defaultZero(acctRow.getReservedRefundAmount());
      boolean fromAvailable = available.compareTo(BigDecimal.ZERO) > 0;
      BigDecimal maxAllowed = fromAvailable
          ? available
          : ("REFUNDED".equals(account.status()) ? refunded.subtract(alreadyReserved).max(BigDecimal.ZERO) : BigDecimal.ZERO);
      if (maxAllowed.compareTo(BigDecimal.ZERO) <= 0) {
        throw new BusinessException(DEPOSIT_REFUND_AMOUNT_ZERO);
      }
      BigDecimal amount = (amountOverride != null ? amountOverride : maxAllowed).setScale(2, RoundingMode.HALF_UP);
      if (amount.compareTo(BigDecimal.ZERO) <= 0) {
        throw new IllegalArgumentException("withdraw amount must be positive");
      }
      if (amount.compareTo(maxAllowed) > 0) {
        throw new BusinessException(INSUFFICIENT_DEPOSIT_BALANCE);
      }
      int updated = fromAvailable
          ? mapper.reserveDepositWithdrawFromAvailable(tenantId, account.id(), account.version(), amount, reserveNowDt)
          : mapper.reserveDepositWithdrawFromRefunded(tenantId, account.id(), account.version(), amount, reserveNowDt);
      if (updated != 1) {
        throw new BusinessException(CommonErrors.OPTIMISTIC_LOCK_CONFLICT);
      }
      return new ReservedDepositCtx(account, amount, fromAvailable, account.status());
    });

    SecurityDepositAccountView account = reservedCtx.account();
    BigDecimal amount = reservedCtx.amount();
    String withdrawNo = "WD-DEP-" + agreementId + "-V" + account.version();
    FinancePaymentWithdrawPort.CreateDepositWithdrawRes bridgeRes;
    try {
      bridgeRes = port.createWithdrawOrder(
          new FinancePaymentWithdrawPort.CreateDepositWithdrawReq(
              tenantId,
              actorUserId,
              withdrawNo,
              account.id(),
              normChannel,
              "TENANT_DIRECT",
              normCredentialRef,
              amount,
              account.currency(),
              payeeName,
              payeeAccount,
              payeeBankName,
              null));
    } catch (RuntimeException ex) {
      // Compensate local deposit reservation when downstream clearly rejected creation (never leave funds stuck).
      try {
        LocalDateTime compDt = toUtc(clock.instant());
        inLocalTransaction((mapper, conn) -> {
          mapper.releaseDepositWithdrawReservation(
              tenantId, account.id(), amount, reservedCtx.fromAvailable(), reservedCtx.prevStatus(), compDt);
          return null;
        });
      } catch (SQLException | RuntimeException compEx) {
        ex.addSuppressed(compEx);
      }
      throw ex;
    }

    if (auditLogWriter != null) {
      Instant now = clock.instant();
      inLocalTransaction((mapper, conn) -> {
        auditLogWriter.append(conn, AuditLogEntry.simple(
            tenantId, actorUserId, "SECURITY_DEPOSIT", account.id(), "DEPOSIT_WITHDRAW_CREATED",
            "{\"version\":" + account.version() + ",\"status\":\"" + account.status() + "\"}",
            "{\"withdrawNo\":\"" + withdrawNo + "\",\"amount\":\"" + amount.toPlainString()
                + "\",\"channel\":\"" + normChannel + "\",\"paymentStatus\":\"" + bridgeRes.status() + "\"}",
            reason != null && !reason.isBlank() ? reason : "押金结算生成待复核出款单",
            null, now));
        return null;
      });
    }
    return new DepositWithdrawOrderResult(
        bridgeRes.withdrawNo(),
        agreementId,
        account.id(),
        amount,
        account.currency(),
        normChannel,
        bridgeRes.status(),
        bridgeRes.providerBillNo());
  }

  public SecurityDepositAccountView settleSecurityDeposit(
      long tenantId, long agreementId, int expectedVersion, List<DepositDeductionItemCmd> deductions,
      boolean refundRemaining, String reason, long actorUserId) throws SQLException {
    if (workflowApprovalPort.isEnabled()) {
      var approval = workflowApprovalPort.findApproval(tenantId, "LEASE_SETTLEMENT", agreementId);
      if (approval.isEmpty() || !approval.get().isApproved()) {
        throw new BusinessException(LEASE_SETTLEMENT_APPROVAL_REQUIRED);
      }
    }
    Instant now = clock.instant();
    LocalDateTime nowDt = toUtc(now);
    return inLocalTransaction((mapper, conn) -> {
      SecurityDepositRowEntity acctRow = mapper.findSecurityDepositByAgreement(tenantId, agreementId);
      if (acctRow == null) {
        throw new BusinessException(FinanceAllocationService.FINANCE_NOT_FOUND);
      }
      SecurityDepositAccountView account = mapDeposit(acctRow);
      if (account.version() != expectedVersion) {
        throw new BusinessException(CommonErrors.OPTIMISTIC_LOCK_CONFLICT);
      }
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
        throw new BusinessException(INSUFFICIENT_DEPOSIT_BALANCE);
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
      if (auditLogWriter != null) {
        auditLogWriter.append(conn, AuditLogEntry.simple(
            tenantId, actorUserId, "SECURITY_DEPOSIT", account.id(), "DEPOSIT_SETTLED",
            "{\"availableBalance\":\"" + account.availableBalance().toPlainString() + "\",\"version\":" + expectedVersion + "}",
            "{\"deductionTotal\":\"" + deductionTotal.toPlainString() + "\",\"refundAmount\":\"" + refundAmt.toPlainString()
                + "\",\"availableBalance\":\"" + newBalance.toPlainString() + "\",\"status\":\"" + nextStatus + "\"}",
            reason, null, now));
      }
      SecurityDepositRowEntity updated = mapper.findSecurityDepositById(tenantId, account.id());
      if (updated == null) {
        throw new BusinessException(FinanceAllocationService.FINANCE_NOT_FOUND);
      }
      return mapDeposit(updated);
    });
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
    return inLocalTransaction((mapper, conn) -> {
      SecurityDepositRowEntity acctRow = mapper.findSecurityDepositById(tenantId, depositAccountId);
      if (acctRow == null) {
        throw new BusinessException(FinanceAllocationService.FINANCE_NOT_FOUND);
      }
      SecurityDepositAccountView account = mapDeposit(acctRow);
      if (account.version() != expectedVersion) {
        throw new BusinessException(CommonErrors.OPTIMISTIC_LOCK_CONFLICT);
      }
      BigDecimal newBalance = account.availableBalance().subtract(amount);
      String nextStatus = "DEDUCT".equals(txType)
          ? "PARTIALLY_DEDUCTED"
          : (newBalance.compareTo(BigDecimal.ZERO) == 0 ? "REFUNDED" : "REFUNDING");
      int updated = "DEDUCT".equals(txType)
          ? mapper.deductSecurityDeposit(tenantId, depositAccountId, expectedVersion, amount, nextStatus, nowDt)
          : mapper.refundSecurityDeposit(tenantId, depositAccountId, expectedVersion, amount, nextStatus, nowDt);
      if (updated != 1) {
        throw new BusinessException(CommonErrors.OPTIMISTIC_LOCK_CONFLICT);
      }
      mapper.insertSecurityDepositTransaction(
          idGenerator.getAsLong(), tenantId, depositAccountId,
          "DEDUCT".equals(txType) ? "DEDUCTION" : "REFUND_SUCCESS", sourceType,
          sourceId, amount, account.currency(), reason, null, actorUserId, nowDt);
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
      SecurityDepositRowEntity after = mapper.findSecurityDepositById(tenantId, depositAccountId);
      if (after == null) {
        throw new BusinessException(FinanceAllocationService.FINANCE_NOT_FOUND);
      }
      return mapDeposit(after);
    });
  }

  @FunctionalInterface
  private interface TxWork<T> {
    T apply(FinanceMapper mapper, Connection conn) throws SQLException;
  }

  private <T> T inLocalTransaction(TxWork<T> work) throws SQLException {
    try (SqlSession session = sqlSessionFactory.openSession(false)) {
      FinanceMapper mapper = session.getMapper(FinanceMapper.class);
      Connection conn = session.getConnection();
      boolean manageAutoCommit = false;
      try {
        if (conn.getAutoCommit()) {
          conn.setAutoCommit(false);
          manageAutoCommit = true;
        }
        T result = work.apply(mapper, conn);
        if (manageAutoCommit) {
          conn.commit();
        } else {
          session.commit();
        }
        return result;
      } catch (SQLException | RuntimeException ex) {
        try {
          if (manageAutoCommit) conn.rollback(); else session.rollback();
        } catch (SQLException ignored) {
          // Preserve original exception
        }
        throw ex;
      } finally {
        if (manageAutoCommit) {
          try {
            conn.setAutoCommit(true);
          } catch (SQLException ignored) {
            // Reset by pool
          }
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
      List<UnidentifiedCollectionRowEntity> rows = session.getMapper(FinanceMapper.class)
          .listUnidentifiedCollections(tenantId, normStatus, safeSize, offset);
      List<UnidentifiedCollectionView> list = new ArrayList<>(rows.size());
      for (UnidentifiedCollectionRowEntity r : rows) {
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
        UnidentifiedCollectionRowEntity existing = mapper.findUnidentifiedCollection(tenantId, id);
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
        UnidentifiedCollectionRowEntity after = mapper.findUnidentifiedCollection(tenantId, id);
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
      UnidentifiedCollectionRowEntity existing = mapper.findUnidentifiedCollection(tenantId, id);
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
      UnidentifiedCollectionRowEntity after = mapper.findUnidentifiedCollection(tenantId, id);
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
      UnidentifiedCollectionRowEntity after = mapper.findUnidentifiedCollection(tenantId, id);
      if (after == null) {
        throw new BusinessException(FinanceAllocationService.FINANCE_NOT_FOUND);
      }
      return mapUnidentified(after);
    }
  }

  public record InvoiceableAllocationView(
      long allocationId,
      long collectionId,
      String collectionNo,
      long receivableId,
      String receivableNo,
      long agreementId,
      long billId,
      String chargeType,
      LocalDate dueDate,
      String currency,
      BigDecimal allocatedAmount,
      BigDecimal invoicedAmount,
      BigDecimal remainingInvoiceableAmount,
      Instant allocatedAt) {}

  public List<InvoiceableAllocationView> listCustomerInvoiceableAllocations(
      long tenantId, long customerId, int limit) {
    int safeLimit = Math.max(1, Math.min(limit, 100));
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      List<InvoiceableAllocationRowEntity> rows =
          session.getMapper(FinanceMapper.class)
              .listCustomerInvoiceableAllocations(tenantId, customerId, safeLimit);
      return rows.stream()
          .map(r -> {
            BigDecimal allocated = r.getAllocationAmount() == null ? BigDecimal.ZERO : r.getAllocationAmount();
            BigDecimal reversed = r.getReversedAmount() == null ? BigDecimal.ZERO : r.getReversedAmount();
            BigDecimal invoiced = r.getReservedInvoiceAmount() == null ? BigDecimal.ZERO : r.getReservedInvoiceAmount();
            BigDecimal remaining = allocated.subtract(reversed).subtract(invoiced)
                .setScale(2, RoundingMode.HALF_UP);
            return new InvoiceableAllocationView(
                r.getAllocationId(),
                r.getCollectionId() == null ? 0L : r.getCollectionId(),
                r.getCollectionNo(),
                r.getReceivableId() == null ? 0L : r.getReceivableId(),
                r.getReceivableNo(),
                r.getAgreementId() == null ? 0L : r.getAgreementId(),
                r.getBillId() == null ? 0L : r.getBillId(),
                r.getChargeType(),
                r.getDueDate(),
                r.getCurrency() == null ? "CNY" : r.getCurrency(),
                allocated.setScale(2, RoundingMode.HALF_UP),
                invoiced.setScale(2, RoundingMode.HALF_UP),
                remaining,
                toInstant(r.getAllocatedAt()));
          })
          .filter(v -> v.remainingInvoiceableAmount().compareTo(BigDecimal.ZERO) > 0)
          .toList();
    }
  }

  private static SecurityDepositAccountView mapDeposit(SecurityDepositRowEntity r) {
    return new SecurityDepositAccountView(
        r.getId(), r.getTenantId(), r.getAgreementId(),
        r.getCustomerId(), r.getCurrency(),
        r.getRequiredAmount(), r.getReceivedAmount(),
        r.getDeductedAmount(), r.getRefundedAmount(),
        r.getAvailableBalance(), r.getStatus(), r.getVersion() == null ? 0 : r.getVersion());
  }

  private static UnidentifiedCollectionView mapUnidentified(UnidentifiedCollectionRowEntity r) {
    return new UnidentifiedCollectionView(
        r.getId(), r.getTenantId(), r.getSourceType(),
        r.getSourceId(), r.getPayerNameRaw(), r.getCurrency(),
        r.getAmount(), toInstant(r.getReceivedAt()), r.getStatus(),
        r.getClaimedCustomerId(), r.getResultingCollectionId(),
        r.getVersion() == null ? 0 : r.getVersion());
  }

  private static LocalDateTime toUtc(Instant instant) {
    return LocalDateTime.ofInstant(instant, ZoneOffset.UTC);
  }

  private static Instant toInstant(LocalDateTime ldt) {
    return ldt == null ? null : ldt.toInstant(ZoneOffset.UTC);
  }
}
