package cc.ivera.alop.payment.application.service;

import cc.ivera.alop.framework.common.error.BusinessException;
import cc.ivera.alop.framework.common.error.CommonErrors;
import cc.ivera.alop.framework.common.error.ErrorDefinition;
import cc.ivera.alop.framework.common.messaging.InternalEventContext;
import cc.ivera.alop.framework.common.workflow.WorkflowApprovalPort;
import cc.ivera.alop.framework.outbox.JdbcOutboxStore;
import cc.ivera.alop.framework.outbox.OutboxEvent;
import cc.ivera.alop.payment.infrastructure.payout.PayoutChannelPort;
import cc.ivera.alop.payment.infrastructure.persistence.entity.WithdrawOrderEntity;
import cc.ivera.alop.payment.infrastructure.persistence.mapper.WithdrawOrderMapper;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.SQLException;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.function.LongSupplier;
import org.apache.ibatis.session.SqlSession;
import org.apache.ibatis.session.SqlSessionFactory;

/**
 * Real-world withdraw & deposit-refund state machine:
 * - Idempotent on (tenant_id, withdraw_no)
 * - Risk gate: amount >= 5000 RMB or BANK_FALLBACK forces PENDING_REVIEW (dual review)
 * - Strictly isolated by TENANT_DIRECT credential_ref
 * - UNKNOWN outcome blocks blind retry — must recover via queryStatus (reconcileUnknown)
 * - Supports WeChat V3 WAIT_USER_CONFIRM flow
 */
public class WithdrawOrderService {

  public static final BigDecimal DUAL_REVIEW_THRESHOLD = new BigDecimal("5000.00");

  private static final ErrorDefinition NOT_FOUND =
      new ErrorDefinition("WITHDRAW_NOT_FOUND", 404, false, "Withdraw order not found");
  private static final ErrorDefinition UNKNOWN_REQUIRES_QUERY =
      new ErrorDefinition("WITHDRAW_UNKNOWN_REQUIRES_QUERY", 409, false,
          "Withdraw order is UNKNOWN; blind retry is forbidden — query provider status instead");
  private static final ErrorDefinition INVALID_STATE =
      new ErrorDefinition("WITHDRAW_INVALID_STATE", 409, false, "Withdraw order state transition is not allowed");
  private static final ErrorDefinition CHANNEL_UNSUPPORTED =
      new ErrorDefinition("WITHDRAW_CHANNEL_UNSUPPORTED", 400, false, "Unsupported payout channel");
  public static final ErrorDefinition WITHDRAW_SELF_APPROVAL_FORBIDDEN =
      new ErrorDefinition("WITHDRAW_SELF_APPROVAL_FORBIDDEN", 403, false,
          "Dual approval required: applicant cannot approve their own high-value withdraw order");
  public static final ErrorDefinition WITHDRAW_APPROVAL_PENDING =
      new ErrorDefinition("WITHDRAW_APPROVAL_PENDING", 409, false,
          "High-value withdraw order requires APPROVED withdraw-dual-approval workflow before dispatch");

  private static final Set<String> SOURCE_TYPES = Set.of(
      "DEPOSIT_REFUND", "OVERPAYMENT_REFUND", "TECHNICIAN_COMMISSION", "OWNER_SETTLEMENT");
  private static final Set<String> CHANNELS = Set.of(
      "WECHAT_REFUND", "ALIPAY_REFUND", "WECHAT_TRANSFER", "ALIPAY_TRANSFER", "BANK_FALLBACK");

  public static final String WITHDRAW_SUCCEEDED_EVENT = "payment.withdraw.succeeded.v1";

  private final SqlSessionFactory sqlSessionFactory;
  private final LongSupplier idGenerator;
  private final Clock clock;
  private final Map<String, PayoutChannelPort> adapters;
  private WorkflowApprovalPort workflowApprovalPort = WorkflowApprovalPort.disabled();
  private BigDecimal dualApprovalThreshold = DUAL_REVIEW_THRESHOLD;
  private volatile DepositWithdrawSyncPort depositWithdrawSyncPort;
  private volatile JdbcOutboxStore outboxStore;
  private volatile InternalEventContext.Provider internalContextProvider;

  public void setDepositWithdrawSyncPort(DepositWithdrawSyncPort depositWithdrawSyncPort) {
    this.depositWithdrawSyncPort = depositWithdrawSyncPort;
  }

  public void setOutboxSupport(
      JdbcOutboxStore outboxStore, InternalEventContext.Provider internalContextProvider) {
    this.outboxStore = outboxStore;
    this.internalContextProvider = internalContextProvider;
  }

  public void setWorkflowApprovalGate(WorkflowApprovalPort port, BigDecimal threshold) {
    this.workflowApprovalPort = port == null ? WorkflowApprovalPort.disabled() : port;
    this.dualApprovalThreshold = (threshold == null || threshold.compareTo(BigDecimal.ZERO) <= 0)
        ? DUAL_REVIEW_THRESHOLD : threshold;
  }

  public WithdrawOrderService(
      SqlSessionFactory sqlSessionFactory,
      LongSupplier idGenerator,
      Clock clock,
      List<PayoutChannelPort> ports) {
    this.sqlSessionFactory = Objects.requireNonNull(sqlSessionFactory, "sqlSessionFactory must not be null");
    this.idGenerator = Objects.requireNonNull(idGenerator, "idGenerator must not be null");
    this.clock = Objects.requireNonNull(clock, "clock must not be null");
    Map<String, PayoutChannelPort> map = new HashMap<>();
    if (ports != null) {
      for (PayoutChannelPort port : ports) {
        map.put(port.channel().toUpperCase(Locale.ROOT), port);
      }
    }
    this.adapters = map;
  }

  public record WithdrawOrderView(
      long id,
      String withdrawNo,
      long applicantUserId,
      String sourceType,
      long sourceId,
      String channel,
      String merchantMode,
      String credentialRef,
      BigDecimal amount,
      String currency,
      String payeeName,
      String payeeAccountMasked,
      String payeeBankName,
      String originalPaymentNo,
      String status,
      String providerBillNo,
      String failReason,
      Long reviewedBy,
      LocalDateTime reviewedAt,
      LocalDateTime finishedAt,
      int version,
      LocalDateTime createdAt,
      LocalDateTime updatedAt) {}

  public record CreateWithdrawCmd(
      String withdrawNo,
      String sourceType,
      long sourceId,
      String channel,
      String merchantMode,
      String credentialRef,
      BigDecimal amount,
      String currency,
      String payeeName,
      String payeeAccount,
      String payeeBankName,
      String originalPaymentNo) {}

  public WithdrawOrderView createWithdrawRequest(
      long tenantId, long applicantUserId, CreateWithdrawCmd cmd) {
    Objects.requireNonNull(cmd, "cmd must not be null");
    if (cmd.withdrawNo() == null || cmd.withdrawNo().isBlank()) {
      throw new IllegalArgumentException("withdrawNo is required");
    }
    String sourceType = normalizeEnum(cmd.sourceType(), SOURCE_TYPES, "sourceType");
    String channel = normalizeEnum(cmd.channel(), CHANNELS, "channel");
    if (cmd.amount() == null || cmd.amount().compareTo(BigDecimal.ZERO) <= 0) {
      throw new IllegalArgumentException("amount must be positive");
    }
    BigDecimal amount = cmd.amount().setScale(2, RoundingMode.HALF_UP);
    String currency = (cmd.currency() == null || cmd.currency().isBlank())
        ? "CNY" : cmd.currency().trim().toUpperCase(Locale.ROOT);
    String merchantMode = (cmd.merchantMode() == null || cmd.merchantMode().isBlank())
        ? "TENANT_DIRECT" : cmd.merchantMode().trim().toUpperCase(Locale.ROOT);

    boolean requiresRealName = "BANK_FALLBACK".equals(channel)
        || "WECHAT_TRANSFER".equals(channel)
        || "ALIPAY_TRANSFER".equals(channel);
    if (requiresRealName && (cmd.payeeName() == null || cmd.payeeName().isBlank())) {
      throw new IllegalArgumentException("payeeName is required for real-name payout channel " + channel);
    }
    if ("BANK_FALLBACK".equals(channel)
        && (cmd.payeeAccount() == null || cmd.payeeAccount().isBlank())) {
      throw new IllegalArgumentException("payeeAccount is required for BANK_FALLBACK");
    }

    String maskedAccount = maskAccount(cmd.payeeAccount());
    String initialStatus = (amount.compareTo(DUAL_REVIEW_THRESHOLD) >= 0 || "BANK_FALLBACK".equals(channel))
        ? "PENDING_REVIEW"
        : "FROZEN";
    LocalDateTime now = toUtc(clock.instant());
    String withdrawNo = cmd.withdrawNo().trim();

    try (SqlSession session = sqlSessionFactory.openSession(false)) {
      boolean committed = false;
      try {
        WithdrawOrderMapper mapper = session.getMapper(WithdrawOrderMapper.class);
        WithdrawOrderEntity existing = mapper.findByWithdrawNo(tenantId, withdrawNo);
        if (existing != null) {
          session.commit();
          committed = true;
          return toView(existing);
        }
        long id = idGenerator.getAsLong();
        try {
          mapper.insert(
              id, tenantId, withdrawNo, applicantUserId, sourceType, cmd.sourceId(),
              channel, merchantMode, trimOrNull(cmd.credentialRef()), amount, currency,
              trimOrNull(cmd.payeeName()), maskedAccount, trimOrNull(cmd.payeeBankName()),
              trimOrNull(cmd.originalPaymentNo()), initialStatus, now);
        } catch (RuntimeException dupEx) {
          if (isDuplicateKey(dupEx)) {
            session.rollback();
            try (SqlSession reload = sqlSessionFactory.openSession(true)) {
              WithdrawOrderEntity raced = reload.getMapper(WithdrawOrderMapper.class)
                  .findByWithdrawNo(tenantId, withdrawNo);
              if (raced != null) {
                return toView(raced);
              }
            }
          }
          throw dupEx;
        }
        WithdrawOrderView view = toView(mapper.findById(tenantId, id));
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

  public List<WithdrawOrderView> listMyWithdraws(long tenantId, long applicantUserId, int limit) {
    int safeLimit = Math.max(1, Math.min(limit, 100));
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      List<WithdrawOrderEntity> rows = session.getMapper(WithdrawOrderMapper.class)
          .listByApplicant(tenantId, applicantUserId, safeLimit);
      List<WithdrawOrderView> list = new ArrayList<>(rows.size());
      for (WithdrawOrderEntity r : rows) {
        list.add(toView(r));
      }
      return list;
    }
  }

  public List<WithdrawOrderView> listAllWithdraws(long tenantId, String status, int limit) {
    String normStatus = (status == null || status.isBlank()) ? null : status.trim().toUpperCase(Locale.ROOT);
    int safeLimit = Math.max(1, Math.min(limit, 100));
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      List<WithdrawOrderEntity> rows = session.getMapper(WithdrawOrderMapper.class)
          .listAll(tenantId, normStatus, safeLimit);
      List<WithdrawOrderView> list = new ArrayList<>(rows.size());
      for (WithdrawOrderEntity r : rows) {
        list.add(toView(r));
      }
      return list;
    }
  }

  /**
   * Approves and dispatches a FROZEN / PENDING_REVIEW withdraw order via the configured real payout adapter.
   * Forbids blind retry if current status is UNKNOWN.
   */
  public WithdrawOrderView approveAndDispatch(
      long tenantId, long withdrawId, int expectedVersion, long reviewerId, String rawPayeeAccount) {
    LocalDateTime now = toUtc(clock.instant());
    WithdrawOrderView order = getOrderOrThrow(tenantId, withdrawId);
    if ("UNKNOWN".equals(order.status())) {
      throw new BusinessException(UNKNOWN_REQUIRES_QUERY);
    }
    if (!"FROZEN".equals(order.status()) && !"PENDING_REVIEW".equals(order.status())) {
      throw new BusinessException(INVALID_STATE);
    }
    if (order.amount() != null && order.amount().compareTo(dualApprovalThreshold) >= 0) {
      if (reviewerId == order.applicantUserId()) {
        throw new BusinessException(WITHDRAW_SELF_APPROVAL_FORBIDDEN);
      }
      if (workflowApprovalPort.isEnabled()) {
        var approval = workflowApprovalPort.findApproval(tenantId, "WITHDRAW_ORDER", withdrawId);
        if (approval.isEmpty()) {
          workflowApprovalPort.startApproval(new WorkflowApprovalPort.StartApprovalRequest(
              tenantId, reviewerId, "withdraw-dual-approval", 1, "WITHDRAW_ORDER", withdrawId,
              "HIGH", null, null));
          throw new BusinessException(WITHDRAW_APPROVAL_PENDING);
        }
        if (!approval.get().isApproved()) {
          throw new BusinessException(WITHDRAW_APPROVAL_PENDING);
        }
      }
    }
    PayoutChannelPort adapter = adapters.get(order.channel());
    if (adapter == null) {
      throw new BusinessException(CHANNEL_UNSUPPORTED);
    }

    String previousStatus = order.status();
    // Advance to SUBMITTED via optimistic CAS first (with allowedFromStatuses guard) to prevent double-payout race
    transition(tenantId, withdrawId, expectedVersion, List.of("FROZEN", "PENDING_REVIEW"),
        "SUBMITTED", null, null, reviewerId, now, null, now);

    PayoutChannelPort.PayoutResult result;
    try {
      result = adapter.submit(new PayoutChannelPort.PayoutRequest(
          tenantId,
          order.withdrawNo(),
          order.merchantMode(),
          order.credentialRef(),
          order.amount(),
          order.currency(),
          order.payeeName(),
          rawPayeeAccount != null && !rawPayeeAccount.isBlank() ? rawPayeeAccount : order.payeeAccountMasked(),
          order.payeeBankName(),
          order.originalPaymentNo(),
          order.sourceType() + "#" + order.sourceId()));
    } catch (BusinessException ex) {
      // Fail-closed 503 means provider/cert is not configured and no payout request left the service.
      if (ex.error().httpStatus() == 503) {
        transition(
            tenantId, withdrawId, expectedVersion + 1, List.of("SUBMITTED"), previousStatus,
            null, ex.getMessage(), null, null, null, toUtc(clock.instant()));
      } else {
        // Provider transport/protocol ambiguity: park in UNKNOWN so WithdrawUnknownQueryJobScheduler reconciles truth.
        transition(
            tenantId, withdrawId, expectedVersion + 1, List.of("SUBMITTED"), "UNKNOWN",
            null, ex.getMessage(), null, null, null, toUtc(clock.instant()));
      }
      throw ex;
    } catch (IllegalArgumentException ex) {
      // Local validation failure before any network call: safely revert out of SUBMITTED.
      transition(
          tenantId, withdrawId, expectedVersion + 1, List.of("SUBMITTED"), previousStatus,
          null, ex.getMessage(), null, null, null, toUtc(clock.instant()));
      throw ex;
    } catch (RuntimeException ex) {
      // Unexpected timeout / I/O exception: never leave order stranded in SUBMITTED; park in UNKNOWN for reconciliation.
      try {
        transition(
            tenantId, withdrawId, expectedVersion + 1, List.of("SUBMITTED"), "UNKNOWN",
            null, ex.getMessage(), null, null, null, toUtc(clock.instant()));
      } catch (RuntimeException transitionEx) {
        ex.addSuppressed(transitionEx);
      }
      throw ex;
    }

    String outcome = normalizeOutcome(result.outcome());
    Instant doneInstant = clock.instant();
    LocalDateTime finishedAt = ("SUCCEEDED".equals(outcome) || "FAILED".equals(outcome)) ? toUtc(doneInstant) : null;
    transition(
        tenantId, withdrawId, expectedVersion + 1, List.of("SUBMITTED"), outcome,
        result.providerBillNo(), result.failReason(), null, null, finishedAt, toUtc(doneInstant),
        order, reviewerId, doneInstant);
    WithdrawOrderView updated = getOrderOrThrow(tenantId, withdrawId);
    notifyFinanceIfDepositRefund(tenantId, updated, reviewerId);
    return updated;
  }

  /**
   * Completes a {@code FROZEN} or {@code PENDING_REVIEW} withdraw order with a verified offline bank
   * transfer receipt (used for {@code BANK_FALLBACK} corporate transfers when bank-direct integration
   * is not configured). Enforces SoD dual-review (applicant cannot confirm their own dual-review order),
   * forbids bypassing {@code UNKNOWN}, and atomically enqueues {@code payment.withdraw.succeeded.v1}
   * into {@code mq_outbox} for AP / Owner Settlement back-write.
   */
  public WithdrawOrderView confirmBankReceipt(
      long tenantId,
      long withdrawId,
      int expectedVersion,
      long reviewerId,
      String bankReceiptNo,
      String remark) {
    if (bankReceiptNo == null || bankReceiptNo.isBlank()) {
      throw new IllegalArgumentException("bankReceiptNo is required");
    }
    String cleanReceiptNo = bankReceiptNo.trim();
    if (cleanReceiptNo.length() > 128) {
      throw new IllegalArgumentException("bankReceiptNo must not exceed 128 characters");
    }
    WithdrawOrderView order = getOrderOrThrow(tenantId, withdrawId);
    if ("UNKNOWN".equals(order.status())) {
      throw new BusinessException(UNKNOWN_REQUIRES_QUERY);
    }
    if (!"FROZEN".equals(order.status()) && !"PENDING_REVIEW".equals(order.status())) {
      throw new BusinessException(INVALID_STATE);
    }
    boolean requiresDualReview = "PENDING_REVIEW".equals(order.status())
        || "BANK_FALLBACK".equals(order.channel())
        || (order.amount() != null && order.amount().compareTo(dualApprovalThreshold) >= 0);
    if (requiresDualReview && reviewerId == order.applicantUserId()) {
      throw new BusinessException(WITHDRAW_SELF_APPROVAL_FORBIDDEN);
    }
    Instant nowInstant = clock.instant();
    LocalDateTime now = toUtc(nowInstant);
    transition(
        tenantId, withdrawId, expectedVersion, List.of("FROZEN", "PENDING_REVIEW"), "SUCCEEDED",
        cleanReceiptNo, trimOrNull(remark), reviewerId, now, now, now,
        order, reviewerId, nowInstant);
    WithdrawOrderView updated = getOrderOrThrow(tenantId, withdrawId);
    notifyFinanceIfDepositRefund(tenantId, updated, reviewerId);
    return updated;
  }

  /**
   * Queries provider truth for an UNKNOWN withdraw order (never blindly retries submit).
   */
  public WithdrawOrderView reconcileUnknown(long tenantId, long withdrawId, int expectedVersion) {
    WithdrawOrderView order = getOrderOrThrow(tenantId, withdrawId);
    if (!"UNKNOWN".equals(order.status())) {
      throw new BusinessException(INVALID_STATE);
    }
    PayoutChannelPort adapter = adapters.get(order.channel());
    if (adapter == null) {
      throw new BusinessException(CHANNEL_UNSUPPORTED);
    }
    PayoutChannelPort.PayoutResult result =
        adapter.queryStatus(order.withdrawNo(), order.merchantMode(), order.credentialRef());
    String outcome = normalizeOutcome(result.outcome());
    if ("UNKNOWN".equals(outcome)) {
      return order;
    }
    Instant nowInstant = clock.instant();
    LocalDateTime now = toUtc(nowInstant);
    LocalDateTime finishedAt = ("SUCCEEDED".equals(outcome) || "FAILED".equals(outcome)) ? now : null;
    transition(
        tenantId, withdrawId, expectedVersion, List.of("UNKNOWN"), outcome,
        result.providerBillNo(), result.failReason(), null, null, finishedAt, now,
        order, order.reviewedBy(), nowInstant);
    WithdrawOrderView updated = getOrderOrThrow(tenantId, withdrawId);
    notifyFinanceIfDepositRefund(tenantId, updated, updated.reviewedBy());
    return updated;
  }

  /**
   * Batch job helper: actively queries provider truth for stale UNKNOWN withdraw orders
   * without blindly retrying submit. Continues past per-order errors so one tenant cannot stall others.
   */
  public int reconcileUnknownWithdrawsBatch(int batchSize) {
    int safeLimit = Math.max(1, Math.min(batchSize, 200));
    List<WithdrawOrderEntity> candidates;
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      candidates = session.getMapper(WithdrawOrderMapper.class).listUnknownWithdraws(safeLimit);
    }
    int resolved = 0;
    for (WithdrawOrderEntity row : candidates) {
      long tenantId = row.getTenantId();
      long id = row.getId();
      int version = row.getVersion();
      try {
        WithdrawOrderView after = reconcileUnknown(tenantId, id, version);
        if (!"UNKNOWN".equals(after.status())) {
          resolved++;
        }
      } catch (RuntimeException ignored) {
        // Keep UNKNOWN and retry status query on the next scheduled cycle.
      }
    }
    return resolved;
  }

  /**
   * Completes a WeChat V3 transfer-bills order after the user confirms receipt (WAIT_USER_CONFIRM -> SUCCEEDED).
   */
  public WithdrawOrderView confirmUserReceipt(
      long tenantId, long applicantUserId, long withdrawId, int expectedVersion) {
    WithdrawOrderView order = getOrderOrThrow(tenantId, withdrawId);
    if (order.applicantUserId() != applicantUserId) {
      throw new BusinessException(NOT_FOUND);
    }
    if (!"WAIT_USER_CONFIRM".equals(order.status())) {
      throw new BusinessException(INVALID_STATE);
    }
    Instant nowInstant = clock.instant();
    LocalDateTime now = toUtc(nowInstant);
    transition(
        tenantId, withdrawId, expectedVersion, List.of("WAIT_USER_CONFIRM"), "SUCCEEDED", null, null, null, null, now, now,
        order, order.reviewedBy(), nowInstant);
    WithdrawOrderView updated = getOrderOrThrow(tenantId, withdrawId);
    notifyFinanceIfDepositRefund(tenantId, updated, updated.reviewedBy());
    return updated;
  }

  private void notifyFinanceIfDepositRefund(long tenantId, WithdrawOrderView order, Long reviewerId) {
    DepositWithdrawSyncPort port = this.depositWithdrawSyncPort;
    if (port == null || order == null || !"DEPOSIT_REFUND".equals(order.sourceType())) {
      return;
    }
    port.syncDepositWithdrawStatus(new DepositWithdrawSyncPort.WithdrawStatusSyncReq(
        tenantId,
        order.id(),
        order.withdrawNo(),
        order.sourceId(),
        order.status(),
        order.amount(),
        order.currency(),
        order.providerBillNo(),
        order.failReason(),
        reviewerId));
  }

  private WithdrawOrderView getOrderOrThrow(long tenantId, long withdrawId) {
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      WithdrawOrderEntity row = session.getMapper(WithdrawOrderMapper.class).findById(tenantId, withdrawId);
      if (row == null) {
        throw new BusinessException(NOT_FOUND);
      }
      return toView(row);
    }
  }

  private void transition(
      long tenantId,
      long id,
      int expectedVersion,
      List<String> allowedFromStatuses,
      String targetStatus,
      String providerBillNo,
      String failReason,
      Long reviewedBy,
      LocalDateTime reviewedAt,
      LocalDateTime finishedAt,
      LocalDateTime now) {
    transition(tenantId, id, expectedVersion, allowedFromStatuses, targetStatus, providerBillNo, failReason,
        reviewedBy, reviewedAt, finishedAt, now, null, reviewedBy, clock.instant());
  }

  private void transition(
      long tenantId,
      long id,
      int expectedVersion,
      List<String> allowedFromStatuses,
      String targetStatus,
      String providerBillNo,
      String failReason,
      Long reviewedBy,
      LocalDateTime reviewedAt,
      LocalDateTime finishedAt,
      LocalDateTime now,
      WithdrawOrderView sourceOrder,
      Long effectiveReviewerId,
      Instant occurredAt) {
    try (SqlSession session = sqlSessionFactory.openSession(false)) {
      java.sql.Connection conn = session.getConnection();
      boolean switchedAutoCommit = false;
      boolean committed = false;
      try {
        if (conn.getAutoCommit()) {
          conn.setAutoCommit(false);
          switchedAutoCommit = true;
        }
        int updated = session.getMapper(WithdrawOrderMapper.class).transitionStatus(
            tenantId, id, expectedVersion, allowedFromStatuses, targetStatus,
            providerBillNo, failReason, reviewedBy, reviewedAt, finishedAt, now);
        if (updated != 1) {
          throw new BusinessException(CommonErrors.OPTIMISTIC_LOCK_CONFLICT);
        }
        if ("SUCCEEDED".equals(targetStatus) && sourceOrder != null) {
          enqueueWithdrawSucceededIfApBacked(
              conn, tenantId, sourceOrder, expectedVersion + 1L, providerBillNo, effectiveReviewerId, occurredAt);
        }
        if (switchedAutoCommit) {
          conn.commit();
        } else {
          session.commit();
        }
        committed = true;
      } catch (SQLException ex) {
        throw new IllegalStateException("Failed to enqueue withdraw outbox event: " + ex.getMessage(), ex);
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

  private void enqueueWithdrawSucceededIfApBacked(
      java.sql.Connection conn,
      long tenantId,
      WithdrawOrderView order,
      long aggregateVersion,
      String providerBillNo,
      Long reviewerId,
      Instant occurredAt) throws SQLException {
    JdbcOutboxStore store = this.outboxStore;
    InternalEventContext.Provider ctxProvider = this.internalContextProvider;
    if (store == null || ctxProvider == null) {
      return;
    }
    if (!"TECHNICIAN_COMMISSION".equals(order.sourceType()) && !"OWNER_SETTLEMENT".equals(order.sourceType())) {
      return;
    }
    String resolvedBillNo = providerBillNo != null && !providerBillNo.isBlank()
        ? providerBillNo.trim()
        : (order.providerBillNo() != null ? order.providerBillNo() : order.withdrawNo());
    String eventId = "evt-" + UUID.randomUUID();
    String amountStr = order.amount() == null ? "0.00" : order.amount().toPlainString();
    String reviewerField = reviewerId == null ? "null" : Long.toString(reviewerId);
    String payload = "{\"eventId\":\"" + eventId
        + "\",\"eventType\":\"" + WITHDRAW_SUCCEEDED_EVENT + "\",\"eventVersion\":\"1.0\""
        + ",\"aggregateType\":\"WithdrawOrder\",\"aggregateId\":\"" + order.id()
        + "\",\"aggregateVersion\":" + aggregateVersion
        + ",\"tenantId\":\"" + tenantId + "\",\"traceId\":\"" + eventId
        + "\",\"occurredAt\":\"" + occurredAt
        + "\",\"data\":{\"withdrawId\":" + order.id()
        + ",\"withdrawNo\":\"" + escapeJson(order.withdrawNo())
        + "\",\"sourceType\":\"" + escapeJson(order.sourceType())
        + "\",\"sourceId\":" + order.sourceId()
        + ",\"channel\":\"" + escapeJson(order.channel())
        + "\",\"amount\":\"" + amountStr
        + "\",\"currency\":\"" + escapeJson(order.currency())
        + "\",\"providerBillNo\":\"" + escapeJson(resolvedBillNo)
        + "\",\"reviewedBy\":" + reviewerField + "}}";
    OutboxEvent evt = new OutboxEvent(
        idGenerator.getAsLong(), tenantId, eventId, "WithdrawOrder",
        Long.toString(order.id()), aggregateVersion, WITHDRAW_SUCCEEDED_EVENT, "1.0", payload);
    store.enqueue(conn, ctxProvider.context(), "alop-payment", evt);
  }

  private static String escapeJson(String raw) {
    return raw == null ? "" : raw.replace("\\", "\\\\").replace("\"", "\\\"");
  }

  private static String normalizeOutcome(String raw) {
    String u = raw == null ? "UNKNOWN" : raw.trim().toUpperCase(Locale.ROOT);
    return switch (u) {
      case "SUCCEEDED", "WAIT_USER_CONFIRM", "FAILED", "UNKNOWN" -> u;
      default -> "UNKNOWN";
    };
  }

  private static String maskAccount(String raw) {
    if (raw == null || raw.isBlank()) {
      return null;
    }
    String t = raw.trim();
    if (t.length() <= 4) {
      return "****";
    }
    return "****" + t.substring(t.length() - 4);
  }

  private static String normalizeEnum(String raw, Set<String> allowed, String field) {
    if (raw == null || raw.isBlank()) {
      throw new IllegalArgumentException(field + " is required");
    }
    String val = raw.trim().toUpperCase(Locale.ROOT);
    if (!allowed.contains(val)) {
      throw new IllegalArgumentException(field + " must be one of " + allowed);
    }
    return val;
  }

  private static String trimOrNull(String val) {
    return (val == null || val.isBlank()) ? null : val.trim();
  }

  private static WithdrawOrderView toView(WithdrawOrderEntity r) {
    BigDecimal amt = r.getAmount() == null
        ? BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP)
        : r.getAmount().setScale(2, RoundingMode.HALF_UP);
    return new WithdrawOrderView(
        r.getId(),
        r.getWithdrawNo(),
        r.getApplicantUserId(),
        r.getSourceType(),
        r.getSourceId(),
        r.getChannel(),
        r.getMerchantMode(),
        r.getCredentialRef(),
        amt,
        r.getCurrency(),
        r.getPayeeName(),
        r.getPayeeAccountMasked(),
        r.getPayeeBankName(),
        r.getOriginalPaymentNo(),
        r.getStatus(),
        r.getProviderBillNo(),
        r.getFailReason(),
        r.getReviewedBy(),
        r.getReviewedAt(),
        r.getFinishedAt(),
        r.getVersion() == null ? 0 : r.getVersion(),
        r.getCreatedAt(),
        r.getUpdatedAt());
  }

  private static LocalDateTime toUtc(Instant instant) {
    return LocalDateTime.ofInstant(instant, ZoneOffset.UTC);
  }

  private static boolean isDuplicateKey(Throwable ex) {
    Throwable cur = ex;
    while (cur != null) {
      if (cur instanceof SQLException sqlEx) {
        String state = sqlEx.getSQLState();
        int code = sqlEx.getErrorCode();
        if ("23000".equals(state) || "23505".equals(state) || code == 1062 || code == 23505) {
          return true;
        }
      }
      String msg = cur.getMessage();
      if (msg != null && (msg.contains("Duplicate entry") || msg.contains("Unique index")
          || msg.contains("UNIQUE constraint") || msg.contains("23505"))) {
        return true;
      }
      cur = cur.getCause();
    }
    return false;
  }
}
