package com.company.alop.payment.application.service;

import com.company.alop.framework.common.error.BusinessException;
import com.company.alop.framework.common.error.CommonErrors;
import com.company.alop.framework.common.error.ErrorDefinition;
import com.company.alop.payment.infrastructure.payout.PayoutChannelPort;
import com.company.alop.payment.infrastructure.persistence.mapper.WithdrawOrderMapper;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.Timestamp;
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

  private static final Set<String> SOURCE_TYPES = Set.of(
      "DEPOSIT_REFUND", "OVERPAYMENT_REFUND", "TECHNICIAN_COMMISSION", "OWNER_SETTLEMENT");
  private static final Set<String> CHANNELS = Set.of(
      "WECHAT_REFUND", "ALIPAY_REFUND", "WECHAT_TRANSFER", "ALIPAY_TRANSFER", "BANK_FALLBACK");

  private final SqlSessionFactory sqlSessionFactory;
  private final LongSupplier idGenerator;
  private final Clock clock;
  private final Map<String, PayoutChannelPort> adapters;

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
        Map<String, Object> existing = mapper.findByWithdrawNo(tenantId, withdrawNo);
        if (existing != null) {
          session.commit();
          committed = true;
          return toView(existing);
        }
        long id = idGenerator.getAsLong();
        mapper.insert(
            id, tenantId, withdrawNo, applicantUserId, sourceType, cmd.sourceId(),
            channel, merchantMode, trimOrNull(cmd.credentialRef()), amount, currency,
            trimOrNull(cmd.payeeName()), maskedAccount, trimOrNull(cmd.payeeBankName()),
            trimOrNull(cmd.originalPaymentNo()), initialStatus, now);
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
      List<Map<String, Object>> rows = session.getMapper(WithdrawOrderMapper.class)
          .listByApplicant(tenantId, applicantUserId, safeLimit);
      List<WithdrawOrderView> list = new ArrayList<>(rows.size());
      for (Map<String, Object> r : rows) {
        list.add(toView(r));
      }
      return list;
    }
  }

  public List<WithdrawOrderView> listAllWithdraws(long tenantId, String status, int limit) {
    String normStatus = (status == null || status.isBlank()) ? null : status.trim().toUpperCase(Locale.ROOT);
    int safeLimit = Math.max(1, Math.min(limit, 100));
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      List<Map<String, Object>> rows = session.getMapper(WithdrawOrderMapper.class)
          .listAll(tenantId, normStatus, safeLimit);
      List<WithdrawOrderView> list = new ArrayList<>(rows.size());
      for (Map<String, Object> r : rows) {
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
    PayoutChannelPort adapter = adapters.get(order.channel());
    if (adapter == null) {
      throw new BusinessException(CHANNEL_UNSUPPORTED);
    }

    String previousStatus = order.status();
    // Advance to SUBMITTED via optimistic CAS first to prevent double-payout race
    transition(tenantId, withdrawId, expectedVersion, "SUBMITTED", null, null, reviewerId, now, null, now);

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
            tenantId, withdrawId, expectedVersion + 1, previousStatus,
            null, ex.getMessage(), null, null, null, toUtc(clock.instant()));
      }
      throw ex;
    } catch (IllegalArgumentException ex) {
      // Local validation failure before any network call: safely revert out of SUBMITTED.
      transition(
          tenantId, withdrawId, expectedVersion + 1, previousStatus,
          null, ex.getMessage(), null, null, null, toUtc(clock.instant()));
      throw ex;
    }

    String outcome = normalizeOutcome(result.outcome());
    LocalDateTime finishedAt = ("SUCCEEDED".equals(outcome) || "FAILED".equals(outcome)) ? toUtc(clock.instant()) : null;
    transition(
        tenantId, withdrawId, expectedVersion + 1, outcome,
        result.providerBillNo(), result.failReason(), null, null, finishedAt, toUtc(clock.instant()));
    return getOrderOrThrow(tenantId, withdrawId);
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
    LocalDateTime now = toUtc(clock.instant());
    LocalDateTime finishedAt = ("SUCCEEDED".equals(outcome) || "FAILED".equals(outcome)) ? now : null;
    transition(
        tenantId, withdrawId, expectedVersion, outcome,
        result.providerBillNo(), result.failReason(), null, null, finishedAt, now);
    return getOrderOrThrow(tenantId, withdrawId);
  }

  /**
   * Batch job helper: actively queries provider truth for stale UNKNOWN withdraw orders
   * without blindly retrying submit. Continues past per-order errors so one tenant cannot stall others.
   */
  public int reconcileUnknownWithdrawsBatch(int batchSize) {
    int safeLimit = Math.max(1, Math.min(batchSize, 200));
    List<Map<String, Object>> candidates;
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      candidates = session.getMapper(WithdrawOrderMapper.class).listUnknownWithdraws(safeLimit);
    }
    int resolved = 0;
    for (Map<String, Object> row : candidates) {
      long tenantId = toLong(col(row, "tenant_id"));
      long id = toLong(col(row, "id"));
      int version = toInt(col(row, "version"));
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
    LocalDateTime now = toUtc(clock.instant());
    transition(tenantId, withdrawId, expectedVersion, "SUCCEEDED", null, null, null, null, now, now);
    return getOrderOrThrow(tenantId, withdrawId);
  }

  private WithdrawOrderView getOrderOrThrow(long tenantId, long withdrawId) {
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      Map<String, Object> row = session.getMapper(WithdrawOrderMapper.class).findById(tenantId, withdrawId);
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
      String targetStatus,
      String providerBillNo,
      String failReason,
      Long reviewedBy,
      LocalDateTime reviewedAt,
      LocalDateTime finishedAt,
      LocalDateTime now) {
    try (SqlSession session = sqlSessionFactory.openSession(false)) {
      boolean committed = false;
      try {
        int updated = session.getMapper(WithdrawOrderMapper.class).transitionStatus(
            tenantId, id, expectedVersion, targetStatus,
            providerBillNo, failReason, reviewedBy, reviewedAt, finishedAt, now);
        if (updated != 1) {
          throw new BusinessException(CommonErrors.OPTIMISTIC_LOCK_CONFLICT);
        }
        session.commit();
        committed = true;
      } finally {
        if (!committed) {
          session.rollback();
        }
      }
    }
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

  private static WithdrawOrderView toView(Map<String, Object> r) {
    return new WithdrawOrderView(
        toLong(col(r, "id")),
        toStr(col(r, "withdraw_no")),
        toLong(col(r, "applicant_user_id")),
        toStr(col(r, "source_type")),
        toLong(col(r, "source_id")),
        toStr(col(r, "channel")),
        toStr(col(r, "merchant_mode")),
        toStr(col(r, "credential_ref")),
        toMoney(col(r, "amount")),
        toStr(col(r, "currency")),
        toStr(col(r, "payee_name")),
        toStr(col(r, "payee_account_masked")),
        toStr(col(r, "payee_bank_name")),
        toStr(col(r, "original_payment_no")),
        toStr(col(r, "status")),
        toStr(col(r, "provider_bill_no")),
        toStr(col(r, "fail_reason")),
        toNullableLong(col(r, "reviewed_by")),
        toLocalDateTime(col(r, "reviewed_at")),
        toLocalDateTime(col(r, "finished_at")),
        toInt(col(r, "version")),
        toLocalDateTime(col(r, "created_at")),
        toLocalDateTime(col(r, "updated_at")));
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

  private static Long toNullableLong(Object val) {
    return val == null ? null : toLong(val);
  }

  private static int toInt(Object val) {
    return val instanceof Number n ? n.intValue() : Integer.parseInt(String.valueOf(val));
  }

  private static String toStr(Object val) {
    return val == null ? null : String.valueOf(val);
  }

  private static BigDecimal toMoney(Object val) {
    if (val == null) return BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);
    BigDecimal bd = val instanceof BigDecimal b ? b : new BigDecimal(String.valueOf(val));
    return bd.setScale(2, RoundingMode.HALF_UP);
  }

  private static LocalDateTime toLocalDateTime(Object val) {
    if (val == null) return null;
    if (val instanceof LocalDateTime ldt) return ldt;
    if (val instanceof Timestamp ts) return ts.toLocalDateTime();
    if (val instanceof java.util.Date d) return LocalDateTime.ofInstant(d.toInstant(), ZoneOffset.UTC);
    return LocalDateTime.parse(String.valueOf(val).replace(' ', 'T'));
  }
}
