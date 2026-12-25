package com.company.alop.operations.application.service;

import com.company.alop.framework.common.error.BusinessException;
import com.company.alop.framework.common.error.CommonErrors;
import com.company.alop.framework.common.error.ErrorDefinition;
import com.company.alop.framework.common.messaging.InternalEventContext;
import com.company.alop.framework.outbox.JdbcOutboxStore;
import com.company.alop.framework.outbox.OutboxEvent;
import com.company.alop.operations.infrastructure.persistence.mapper.WorkOrderBillingDispatchMapper;
import java.sql.SQLException;
import java.math.BigDecimal;
import java.math.RoundingMode;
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
import java.util.Set;
import java.util.function.LongSupplier;
import org.apache.ibatis.session.SqlSession;
import org.apache.ibatis.session.SqlSessionFactory;

/**
 * Work order billing (FREE vs PAID) and external dispatch pool service.
 * Uses optimistic-lock CAS (version column) for concurrent grab-pool claims without SELECT FOR UPDATE.
 */
public class WorkOrderBillingDispatchService {

  private static final ErrorDefinition NOT_FOUND =
      new ErrorDefinition("WORK_ORDER_EXT_NOT_FOUND", 404, false, "Work order charge or dispatch record not found");
  private static final Set<String> CHARGE_MODES = Set.of("FREE", "PAID");
  private static final Set<String> PAYER_TYPES = Set.of("TENANT", "OWNER", "PLATFORM");
  private static final Set<String> DISPATCH_MODES = Set.of("DIRECT", "POOL");
  private static final Set<String> ASSIGNEE_TYPES = Set.of("INTERNAL_STAFF", "VENDOR_COMPANY", "EXTERNAL_FREELANCER");

  private final SqlSessionFactory sqlSessionFactory;
  private final LongSupplier idGenerator;
  private final Clock clock;
  private final JdbcOutboxStore outboxStore;
  private final InternalEventContext.Provider internalContextProvider;

  public WorkOrderBillingDispatchService(
      SqlSessionFactory sqlSessionFactory, LongSupplier idGenerator, Clock clock) {
    this(sqlSessionFactory, idGenerator, clock, null, null);
  }

  public WorkOrderBillingDispatchService(
      SqlSessionFactory sqlSessionFactory,
      LongSupplier idGenerator,
      Clock clock,
      JdbcOutboxStore outboxStore,
      InternalEventContext.Provider internalContextProvider) {
    this.sqlSessionFactory = Objects.requireNonNull(sqlSessionFactory, "sqlSessionFactory must not be null");
    this.idGenerator = Objects.requireNonNull(idGenerator, "idGenerator must not be null");
    this.clock = Objects.requireNonNull(clock, "clock must not be null");
    this.outboxStore = outboxStore;
    this.internalContextProvider = internalContextProvider;
  }

  public record ChargeView(
      long id,
      long workOrderId,
      String chargeMode,
      String payerType,
      String responsibilityReason,
      BigDecimal materialFee,
      BigDecimal laborFee,
      BigDecimal totalAmount,
      BigDecimal vendorSettleAmount,
      String currency,
      String paymentStatus,
      Long billId,
      Long apPayableId,
      LocalDateTime userConfirmedAt,
      int version,
      LocalDateTime updatedAt) {}

  public record DispatchView(
      long id,
      long workOrderId,
      String dispatchMode,
      String assigneeType,
      Long assigneeId,
      Long supplierId,
      String status,
      LocalDateTime respondDeadlineAt,
      LocalDateTime acceptedAt,
      LocalDateTime arrivedAt,
      LocalDateTime completedAt,
      BigDecimal checkinLat,
      BigDecimal checkinLng,
      String beforeFileIds,
      String afterFileIds,
      int warrantyDays,
      int version,
      LocalDateTime updatedAt) {}

  /**
   * Desensitized grab-pool item: intentionally excludes assignee/door/phone details.
   */
  public record PoolSummaryView(
      long dispatchId,
      long workOrderId,
      String assigneeType,
      String status,
      LocalDateTime respondDeadlineAt,
      int warrantyDays,
      int version) {}

  public record CompleteDispatchResult(
      DispatchView dispatch,
      boolean externalSettlementRequired) {}

  public ChargeView getCharge(long tenantId, long workOrderId) {
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      Map<String, Object> row = session.getMapper(WorkOrderBillingDispatchMapper.class)
          .findChargeByWorkOrder(tenantId, workOrderId);
      if (row == null) {
        throw new BusinessException(NOT_FOUND);
      }
      return toChargeView(row);
    }
  }

  public ChargeView upsertCharge(
      long tenantId,
      long workOrderId,
      Integer expectedVersion,
      String chargeMode,
      String payerType,
      String responsibilityReason,
      BigDecimal materialFee,
      BigDecimal laborFee,
      BigDecimal vendorSettleAmount,
      String currency) {
    String mode = normalizeEnum(chargeMode, CHARGE_MODES, "chargeMode");
    String payer = normalizeEnum(payerType, PAYER_TYPES, "payerType");
    BigDecimal mat = nonNegativeMoney(materialFee);
    BigDecimal lab = nonNegativeMoney(laborFee);
    BigDecimal total = mat.add(lab).setScale(2, RoundingMode.HALF_UP);
    BigDecimal settle = nonNegativeMoney(vendorSettleAmount);
    if ("FREE".equals(mode)) {
      total = BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);
    }
    String paymentStatus = "FREE".equals(mode)
        ? "NOT_REQUIRED"
        : (total.compareTo(BigDecimal.ZERO) > 0 ? "QUOTED" : "PENDING_QUOTE");
    String normCurrency = (currency == null || currency.isBlank()) ? "CNY" : currency.trim().toUpperCase(Locale.ROOT);
    LocalDateTime now = toUtc(clock.instant());

    try (SqlSession session = sqlSessionFactory.openSession(false)) {
      boolean committed = false;
      try {
        WorkOrderBillingDispatchMapper mapper = session.getMapper(WorkOrderBillingDispatchMapper.class);
        Map<String, Object> existing = mapper.findChargeByWorkOrder(tenantId, workOrderId);
        if (existing == null) {
          long id = idGenerator.getAsLong();
          mapper.insertCharge(
              id, tenantId, workOrderId, mode, payer, trimOrNull(responsibilityReason),
              mat, lab, total, settle, normCurrency, paymentStatus, now);
        } else {
          int ver = expectedVersion != null ? expectedVersion : toInt(col(existing, "version"));
          if (mapper.updateCharge(
              tenantId, workOrderId, ver, mode, payer, trimOrNull(responsibilityReason),
              mat, lab, total, settle, paymentStatus, now) != 1) {
            throw new BusinessException(CommonErrors.OPTIMISTIC_LOCK_CONFLICT);
          }
        }
        Map<String, Object> updated = mapper.findChargeByWorkOrder(tenantId, workOrderId);
        ChargeView view = toChargeView(updated);
        enqueueEventIfConfigured(
            session,
            tenantId,
            "WorkOrderCharge",
            Long.toString(view.id()),
            view.version(),
            "operations.work_order.bill_requested.v1",
            "{\"workOrderId\":" + workOrderId
                + ",\"totalAmount\":\"" + view.totalAmount().toPlainString()
                + "\",\"currency\":\"" + view.currency()
                + "\",\"payerType\":\"" + view.payerType() + "\"}");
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

  public ChargeView confirmQuote(long tenantId, long workOrderId, int expectedVersion) {
    LocalDateTime now = toUtc(clock.instant());
    try (SqlSession session = sqlSessionFactory.openSession(false)) {
      boolean committed = false;
      try {
        WorkOrderBillingDispatchMapper mapper = session.getMapper(WorkOrderBillingDispatchMapper.class);
        if (mapper.findChargeByWorkOrder(tenantId, workOrderId) == null) {
          throw new BusinessException(NOT_FOUND);
        }
        if (mapper.confirmChargeQuote(tenantId, workOrderId, expectedVersion, now) != 1) {
          throw new BusinessException(CommonErrors.OPTIMISTIC_LOCK_CONFLICT);
        }
        Map<String, Object> updated = mapper.findChargeByWorkOrder(tenantId, workOrderId);
        ChargeView view = toChargeView(updated);
        enqueueEventIfConfigured(
            session,
            tenantId,
            "WorkOrderCharge",
            Long.toString(view.id()),
            view.version(),
            "operations.work_order.bill_requested.v1",
            "{\"workOrderId\":" + workOrderId
                + ",\"totalAmount\":\"" + view.totalAmount().toPlainString()
                + "\",\"currency\":\"" + view.currency()
                + "\",\"payerType\":\"" + view.payerType() + "\"}");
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

  public DispatchView createDispatch(
      long tenantId,
      long workOrderId,
      String dispatchMode,
      String assigneeType,
      Long assigneeId,
      Long supplierId,
      LocalDateTime respondDeadlineAt,
      Integer warrantyDays) {
    String mode = normalizeEnum(dispatchMode, DISPATCH_MODES, "dispatchMode");
    String aType = normalizeEnum(assigneeType, ASSIGNEE_TYPES, "assigneeType");
    if ("DIRECT".equals(mode) && assigneeId == null) {
      throw new IllegalArgumentException("assigneeId is required for DIRECT dispatch");
    }
    int safeWarranty = (warrantyDays == null || warrantyDays < 0) ? 30 : warrantyDays;
    LocalDateTime now = toUtc(clock.instant());
    String status = "DIRECT".equals(mode) ? "ACCEPTED" : "OFFERED";
    LocalDateTime acceptedAt = "DIRECT".equals(mode) ? now : null;
    long id = idGenerator.getAsLong();

    try (SqlSession session = sqlSessionFactory.openSession(false)) {
      boolean committed = false;
      try {
        WorkOrderBillingDispatchMapper mapper = session.getMapper(WorkOrderBillingDispatchMapper.class);
        mapper.insertDispatch(
            id, tenantId, workOrderId, mode, aType, assigneeId, supplierId,
            status, respondDeadlineAt, acceptedAt, safeWarranty, now);
        Map<String, Object> saved = mapper.findDispatchById(tenantId, id);
        session.commit();
        committed = true;
        return toDispatchView(saved);
      } finally {
        if (!committed) {
          session.rollback();
        }
      }
    }
  }

  public List<DispatchView> listDispatchesByWorkOrder(long tenantId, long workOrderId) {
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      List<Map<String, Object>> rows = session.getMapper(WorkOrderBillingDispatchMapper.class)
          .listDispatchesByWorkOrder(tenantId, workOrderId);
      List<DispatchView> list = new ArrayList<>(rows.size());
      for (Map<String, Object> r : rows) {
        list.add(toDispatchView(r));
      }
      return list;
    }
  }

  public List<DispatchView> listDispatchesByAssignee(long tenantId, long assigneeId, int limit) {
    int safeLimit = Math.max(1, Math.min(limit, 100));
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      List<Map<String, Object>> rows = session.getMapper(WorkOrderBillingDispatchMapper.class)
          .listDispatchesByAssignee(tenantId, assigneeId, safeLimit);
      List<DispatchView> list = new ArrayList<>(rows.size());
      for (Map<String, Object> r : rows) {
        list.add(toDispatchView(r));
      }
      return list;
    }
  }

  public DispatchView getDispatch(long tenantId, long dispatchId) {
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      Map<String, Object> row = session.getMapper(WorkOrderBillingDispatchMapper.class)
          .findDispatchById(tenantId, dispatchId);
      if (row == null) {
        throw new BusinessException(NOT_FOUND);
      }
      return toDispatchView(row);
    }
  }

  public List<PoolSummaryView> listOpenPoolSummaries(long tenantId, int limit) {
    int safeLimit = Math.max(1, Math.min(limit, 100));
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      List<Map<String, Object>> rows = session.getMapper(WorkOrderBillingDispatchMapper.class)
          .listOpenPoolDispatches(tenantId, safeLimit);
      List<PoolSummaryView> list = new ArrayList<>(rows.size());
      for (Map<String, Object> r : rows) {
        list.add(new PoolSummaryView(
            toLong(col(r, "id")),
            toLong(col(r, "work_order_id")),
            toStr(col(r, "assignee_type")),
            toStr(col(r, "status")),
            toLocalDateTime(col(r, "respond_deadline_at")),
            toInt(col(r, "warranty_days")),
            toInt(col(r, "version"))));
      }
      return list;
    }
  }

  public DispatchView claimPoolDispatch(
      long tenantId,
      long dispatchId,
      int expectedVersion,
      String assigneeType,
      long assigneeId,
      Long supplierId) {
    String aType = normalizeEnum(assigneeType, ASSIGNEE_TYPES, "assigneeType");
    LocalDateTime now = toUtc(clock.instant());
    try (SqlSession session = sqlSessionFactory.openSession(false)) {
      boolean committed = false;
      try {
        WorkOrderBillingDispatchMapper mapper = session.getMapper(WorkOrderBillingDispatchMapper.class);
        if (mapper.findDispatchById(tenantId, dispatchId) == null) {
          throw new BusinessException(NOT_FOUND);
        }
        if (mapper.claimPoolDispatch(tenantId, dispatchId, expectedVersion, aType, assigneeId, supplierId, now) != 1) {
          throw new BusinessException(CommonErrors.OPTIMISTIC_LOCK_CONFLICT);
        }
        Map<String, Object> updated = mapper.findDispatchById(tenantId, dispatchId);
        session.commit();
        committed = true;
        return toDispatchView(updated);
      } finally {
        if (!committed) {
          session.rollback();
        }
      }
    }
  }

  public DispatchView checkinDispatch(
      long tenantId,
      long dispatchId,
      int expectedVersion,
      BigDecimal checkinLat,
      BigDecimal checkinLng,
      String beforeFileIds) {
    LocalDateTime now = toUtc(clock.instant());
    try (SqlSession session = sqlSessionFactory.openSession(false)) {
      boolean committed = false;
      try {
        WorkOrderBillingDispatchMapper mapper = session.getMapper(WorkOrderBillingDispatchMapper.class);
        if (mapper.findDispatchById(tenantId, dispatchId) == null) {
          throw new BusinessException(NOT_FOUND);
        }
        if (mapper.checkinDispatch(
            tenantId, dispatchId, expectedVersion, checkinLat, checkinLng, trimOrNull(beforeFileIds), now) != 1) {
          throw new BusinessException(CommonErrors.OPTIMISTIC_LOCK_CONFLICT);
        }
        Map<String, Object> updated = mapper.findDispatchById(tenantId, dispatchId);
        session.commit();
        committed = true;
        return toDispatchView(updated);
      } finally {
        if (!committed) {
          session.rollback();
        }
      }
    }
  }

  public CompleteDispatchResult completeDispatch(
      long tenantId,
      long dispatchId,
      int expectedVersion,
      String afterFileIds) {
    LocalDateTime now = toUtc(clock.instant());
    try (SqlSession session = sqlSessionFactory.openSession(false)) {
      boolean committed = false;
      try {
        WorkOrderBillingDispatchMapper mapper = session.getMapper(WorkOrderBillingDispatchMapper.class);
        if (mapper.findDispatchById(tenantId, dispatchId) == null) {
          throw new BusinessException(NOT_FOUND);
        }
        if (mapper.completeDispatch(tenantId, dispatchId, expectedVersion, trimOrNull(afterFileIds), now) != 1) {
          throw new BusinessException(CommonErrors.OPTIMISTIC_LOCK_CONFLICT);
        }
        DispatchView updated = toDispatchView(mapper.findDispatchById(tenantId, dispatchId));
        boolean externalSettlementRequired =
            "VENDOR_COMPANY".equals(updated.assigneeType())
                || "EXTERNAL_FREELANCER".equals(updated.assigneeType());
        if (externalSettlementRequired) {
          enqueueEventIfConfigured(
              session,
              tenantId,
              "WorkOrderDispatch",
              Long.toString(updated.id()),
              updated.version(),
              "operations.work_order.ap_payable_requested.v1",
              "{\"workOrderId\":" + updated.workOrderId()
                  + ",\"dispatchId\":" + updated.id()
                  + ",\"assigneeType\":\"" + updated.assigneeType()
                  + "\",\"assigneeId\":" + (updated.assigneeId() == null ? "null" : updated.assigneeId())
                  + ",\"supplierId\":" + (updated.supplierId() == null ? "null" : updated.supplierId()) + "}");
        }
        session.commit();
        committed = true;
        return new CompleteDispatchResult(updated, externalSettlementRequired);
      } finally {
        if (!committed) {
          session.rollback();
        }
      }
    }
  }

  private void enqueueEventIfConfigured(
      SqlSession session,
      long tenantId,
      String aggregateType,
      String aggregateId,
      long aggregateVersion,
      String eventType,
      String dataJson) {
    if (outboxStore == null || internalContextProvider == null) {
      return;
    }
    try {
      String eventId = "evt-" + idGenerator.getAsLong();
      String payload = "{\"eventId\":\"" + eventId
          + "\",\"eventType\":\"" + eventType
          + "\",\"eventVersion\":\"1.0\",\"tenantId\":" + tenantId
          + ",\"data\":" + dataJson + "}";
      OutboxEvent evt = new OutboxEvent(
          idGenerator.getAsLong(), tenantId, eventId, aggregateType,
          aggregateId, aggregateVersion, eventType, "1.0", payload);
      outboxStore.enqueue(session.getConnection(), internalContextProvider.context(), "alop-operations", evt);
    } catch (SQLException ex) {
      throw new IllegalStateException("Failed to enqueue outbox event " + eventType, ex);
    }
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

  private static BigDecimal nonNegativeMoney(BigDecimal val) {
    if (val == null) {
      return BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);
    }
    if (val.compareTo(BigDecimal.ZERO) < 0) {
      throw new IllegalArgumentException("monetary amount must be non-negative");
    }
    return val.setScale(2, RoundingMode.HALF_UP);
  }

  private static String trimOrNull(String val) {
    return (val == null || val.isBlank()) ? null : val.trim();
  }

  private static ChargeView toChargeView(Map<String, Object> r) {
    return new ChargeView(
        toLong(col(r, "id")),
        toLong(col(r, "work_order_id")),
        toStr(col(r, "charge_mode")),
        toStr(col(r, "payer_type")),
        toStr(col(r, "responsibility_reason")),
        toMoney(col(r, "material_fee")),
        toMoney(col(r, "labor_fee")),
        toMoney(col(r, "total_amount")),
        toMoney(col(r, "vendor_settle_amount")),
        toStr(col(r, "currency")),
        toStr(col(r, "payment_status")),
        toNullableLong(col(r, "bill_id")),
        toNullableLong(col(r, "ap_payable_id")),
        toLocalDateTime(col(r, "user_confirmed_at")),
        toInt(col(r, "version")),
        toLocalDateTime(col(r, "updated_at")));
  }

  private static DispatchView toDispatchView(Map<String, Object> r) {
    return new DispatchView(
        toLong(col(r, "id")),
        toLong(col(r, "work_order_id")),
        toStr(col(r, "dispatch_mode")),
        toStr(col(r, "assignee_type")),
        toNullableLong(col(r, "assignee_id")),
        toNullableLong(col(r, "supplier_id")),
        toStr(col(r, "status")),
        toLocalDateTime(col(r, "respond_deadline_at")),
        toLocalDateTime(col(r, "accepted_at")),
        toLocalDateTime(col(r, "arrived_at")),
        toLocalDateTime(col(r, "completed_at")),
        toDecimalOrNull(col(r, "checkin_lat")),
        toDecimalOrNull(col(r, "checkin_lng")),
        toStr(col(r, "before_file_ids")),
        toStr(col(r, "after_file_ids")),
        toInt(col(r, "warranty_days")),
        toInt(col(r, "version")),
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

  private static BigDecimal toDecimalOrNull(Object val) {
    if (val == null) return null;
    return val instanceof BigDecimal b ? b : new BigDecimal(String.valueOf(val));
  }

  private static LocalDateTime toLocalDateTime(Object val) {
    if (val == null) return null;
    if (val instanceof LocalDateTime ldt) return ldt;
    if (val instanceof Timestamp ts) return ts.toLocalDateTime();
    if (val instanceof java.util.Date d) return LocalDateTime.ofInstant(d.toInstant(), ZoneOffset.UTC);
    return LocalDateTime.parse(String.valueOf(val).replace(' ', 'T'));
  }
}
