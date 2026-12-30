package cc.ivera.alop.operations.application.service;

import cc.ivera.alop.framework.common.error.BusinessException;
import cc.ivera.alop.framework.common.error.CommonErrors;
import cc.ivera.alop.framework.common.error.ErrorDefinition;
import cc.ivera.alop.framework.common.messaging.InternalEventContext;
import cc.ivera.alop.framework.common.workflow.WorkflowApprovalPort;
import cc.ivera.alop.framework.outbox.JdbcOutboxStore;
import cc.ivera.alop.framework.outbox.OutboxEvent;
import cc.ivera.alop.operations.infrastructure.persistence.entity.WorkOrderBillingRefRowEntity;
import cc.ivera.alop.operations.infrastructure.persistence.entity.WorkOrderChargeEntity;
import cc.ivera.alop.operations.infrastructure.persistence.entity.WorkOrderDispatchEntity;
import cc.ivera.alop.operations.infrastructure.persistence.mapper.WorkOrderBillingDispatchMapper;
import java.sql.Connection;
import java.sql.SQLException;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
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
      WorkOrderChargeEntity row = session.getMapper(WorkOrderBillingDispatchMapper.class)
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
    BigDecimal total = "FREE".equals(mode)
        ? BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP)
        : mat.add(lab).setScale(2, RoundingMode.HALF_UP);
    BigDecimal settle = nonNegativeMoney(vendorSettleAmount);
    String paymentStatus = "FREE".equals(mode)
        ? "NOT_REQUIRED"
        : (total.compareTo(BigDecimal.ZERO) > 0 ? "QUOTED" : "PENDING_QUOTE");
    String normCurrency = (currency == null || currency.isBlank()) ? "CNY" : currency.trim().toUpperCase(Locale.ROOT);
    LocalDateTime now = toUtc(clock.instant());

    return inLocalTransaction((mapper, conn) -> {
      WorkOrderChargeEntity existing = mapper.findChargeByWorkOrder(tenantId, workOrderId);
      if (existing == null) {
        long id = idGenerator.getAsLong();
        try {
          mapper.insertCharge(
              id, tenantId, workOrderId, mode, payer, trimOrNull(responsibilityReason),
              mat, lab, total, settle, normCurrency, paymentStatus, now);
        } catch (RuntimeException dupEx) {
          if (isDuplicateKey(dupEx)) {
            throw new BusinessException(CommonErrors.OPTIMISTIC_LOCK_CONFLICT);
          }
          throw dupEx;
        }
      } else {
        if (expectedVersion == null) {
          throw new BusinessException(CommonErrors.OPTIMISTIC_LOCK_CONFLICT);
        }
        if (mapper.updateCharge(
            tenantId, workOrderId, expectedVersion, mode, payer, trimOrNull(responsibilityReason),
            mat, lab, total, settle, paymentStatus, now) != 1) {
          throw new BusinessException(CommonErrors.OPTIMISTIC_LOCK_CONFLICT);
        }
      }
      WorkOrderChargeEntity updated = mapper.findChargeByWorkOrder(tenantId, workOrderId);
      ChargeView view = toChargeView(updated);
      // Note (P0-12): operations.work_order.bill_requested.v1 is emitted exclusively in confirmQuote()
      // on QUOTED -> BILLED so quote revisions can never trigger duplicate bills.
      if ("PAID".equals(mode) && "QUOTED".equals(paymentStatus)) {
        Long customerId = resolveCustomerIdBestEffort(mapper, tenantId, workOrderId);
        if (customerId != null && customerId > 0) {
          enqueueEventIfConfigured(
              conn,
              tenantId,
              "WorkOrder",
              Long.toString(workOrderId),
              view.version(),
              "operations.work_order.quoted.v1",
              "{\"workOrderId\":" + workOrderId
                  + ",\"customerId\":" + customerId
                  + ",\"totalAmount\":\"" + view.totalAmount().toPlainString()
                  + "\",\"currency\":\"" + view.currency() + "\"}");
        }
      }
      return view;
    });
  }

  public static final ErrorDefinition QUOTE_APPROVAL_REQUIRED = new ErrorDefinition(
      "QUOTE_APPROVAL_REQUIRED", 409, false,
      "Work-order quote must pass internal work-order-quote-approval workflow before user confirmation");

  private volatile WorkflowApprovalPort workflowApprovalPort = WorkflowApprovalPort.disabled();

  public void setWorkflowApprovalPort(WorkflowApprovalPort port) {
    this.workflowApprovalPort = port == null ? WorkflowApprovalPort.disabled() : port;
  }

  public String getQuoteApprovalStatus(long tenantId, long workOrderId) {
    if (!workflowApprovalPort.isEnabled()) {
      return "NOT_REQUIRED";
    }
    try {
      return workflowApprovalPort.findApproval(tenantId, "WORK_ORDER_CHARGE", workOrderId)
          .map(WorkflowApprovalPort.ApprovalSnapshot::status)
          .orElse("PENDING_SUBMIT");
    } catch (RuntimeException ex) {
      return "UNAVAILABLE";
    }
  }

  public ChargeView confirmQuote(long tenantId, long workOrderId, int expectedVersion) {
    if (workflowApprovalPort.isEnabled()) {
      var approval = workflowApprovalPort.findApproval(tenantId, "WORK_ORDER_CHARGE", workOrderId);
      if (approval.isEmpty() || !approval.get().isApproved()) {
        throw new BusinessException(QUOTE_APPROVAL_REQUIRED);
      }
    }
    LocalDateTime now = toUtc(clock.instant());
    return inLocalTransaction((mapper, conn) -> {
      if (mapper.findChargeByWorkOrder(tenantId, workOrderId) == null) {
        throw new BusinessException(NOT_FOUND);
      }
      if (mapper.confirmChargeQuote(tenantId, workOrderId, expectedVersion, now) != 1) {
        throw new BusinessException(CommonErrors.OPTIMISTIC_LOCK_CONFLICT);
      }
      WorkOrderChargeEntity updated = mapper.findChargeByWorkOrder(tenantId, workOrderId);
      ChargeView view = toChargeView(updated);
      WorkOrderBillingRefRowEntity woRef = resolveBillingRefBestEffort(mapper, tenantId, workOrderId);
      String woNo = (woRef != null && woRef.getWorkOrderNo() != null)
          ? woRef.getWorkOrderNo().replace("\\", "\\\\").replace("\"", "\\\"")
          : "WO-" + workOrderId;
      Long custId = woRef != null ? woRef.getCustomerId() : null;
      Long agId = woRef != null ? woRef.getAgreementId() : null;
      enqueueEventIfConfigured(
          conn,
          tenantId,
          "WorkOrderCharge",
          Long.toString(view.id()),
          view.version(),
          "operations.work_order.bill_requested.v1",
          "{\"workOrderId\":" + workOrderId
              + ",\"workOrderNo\":\"" + woNo + "\""
              + ",\"customerId\":" + (custId == null ? "null" : custId)
              + ",\"agreementId\":" + (agId == null ? "null" : agId)
              + ",\"totalAmount\":\"" + view.totalAmount().toPlainString()
              + "\",\"currency\":\"" + view.currency()
              + "\",\"payerType\":\"" + view.payerType() + "\"}");
      return view;
    });
  }

  public ChargeView rejectQuote(long tenantId, long workOrderId, int expectedVersion, String reason) {
    String cleanReason = trimOrNull(reason);
    if (cleanReason == null) {
      cleanReason = "租客对报价存疑，申请重新核价";
    }
    LocalDateTime now = toUtc(clock.instant());
    try (SqlSession session = sqlSessionFactory.openSession(false)) {
      boolean committed = false;
      try {
        WorkOrderBillingDispatchMapper mapper = session.getMapper(WorkOrderBillingDispatchMapper.class);
        WorkOrderChargeEntity existing = mapper.findChargeByWorkOrder(tenantId, workOrderId);
        if (existing == null) {
          throw new BusinessException(NOT_FOUND);
        }
        String mergedReason = mergeRejectionReason(existing.getResponsibilityReason(), cleanReason);
        if (mapper.rejectChargeQuote(tenantId, workOrderId, expectedVersion, mergedReason, now) != 1) {
          throw new BusinessException(CommonErrors.OPTIMISTIC_LOCK_CONFLICT);
        }
        WorkOrderChargeEntity updated = mapper.findChargeByWorkOrder(tenantId, workOrderId);
        session.commit();
        committed = true;
        return toChargeView(updated);
      } finally {
        if (!committed) {
          session.rollback();
        }
      }
    }
  }

  private static String mergeRejectionReason(String existing, String rejection) {
    String base = trimOrNull(existing);
    if (base != null) {
      int idx = base.indexOf(" [租客拒签:");
      if (idx >= 0) {
        base = base.substring(0, idx).trim();
      }
    }
    String combined = (base == null || base.isEmpty())
        ? "[租客拒签: " + rejection + "]"
        : base + " [租客拒签: " + rejection + "]";
    return combined.length() > 256 ? combined.substring(0, 256) : combined;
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
        try {
          mapper.insertDispatch(
              id, tenantId, workOrderId, mode, aType, assigneeId, supplierId,
              status, respondDeadlineAt, acceptedAt, safeWarranty, now);
        } catch (RuntimeException dupEx) {
          if (isDuplicateKey(dupEx)) {
            throw new BusinessException(CommonErrors.OPTIMISTIC_LOCK_CONFLICT);
          }
          throw dupEx;
        }
        WorkOrderDispatchEntity saved = mapper.findDispatchById(tenantId, id);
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
      List<WorkOrderDispatchEntity> rows = session.getMapper(WorkOrderBillingDispatchMapper.class)
          .listDispatchesByWorkOrder(tenantId, workOrderId);
      List<DispatchView> list = new ArrayList<>(rows.size());
      for (WorkOrderDispatchEntity r : rows) {
        list.add(toDispatchView(r));
      }
      return list;
    }
  }

  public List<DispatchView> listDispatchesByAssignee(long tenantId, long assigneeId, int limit) {
    int safeLimit = Math.max(1, Math.min(limit, 100));
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      List<WorkOrderDispatchEntity> rows = session.getMapper(WorkOrderBillingDispatchMapper.class)
          .listDispatchesByAssignee(tenantId, assigneeId, safeLimit);
      List<DispatchView> list = new ArrayList<>(rows.size());
      for (WorkOrderDispatchEntity r : rows) {
        list.add(toDispatchView(r));
      }
      return list;
    }
  }

  public DispatchView getDispatch(long tenantId, long dispatchId) {
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      WorkOrderDispatchEntity row = session.getMapper(WorkOrderBillingDispatchMapper.class)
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
      List<WorkOrderDispatchEntity> rows = session.getMapper(WorkOrderBillingDispatchMapper.class)
          .listOpenPoolDispatches(tenantId, safeLimit);
      List<PoolSummaryView> list = new ArrayList<>(rows.size());
      for (WorkOrderDispatchEntity r : rows) {
        list.add(new PoolSummaryView(
            r.getId(),
            r.getWorkOrderId(),
            r.getAssigneeType(),
            r.getStatus(),
            r.getRespondDeadlineAt(),
            r.getWarrantyDays() == null ? 0 : r.getWarrantyDays(),
            r.getVersion() == null ? 0 : r.getVersion()));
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
        WorkOrderDispatchEntity updated = mapper.findDispatchById(tenantId, dispatchId);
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
        WorkOrderDispatchEntity updated = mapper.findDispatchById(tenantId, dispatchId);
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
    return inLocalTransaction((mapper, conn) -> {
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
        WorkOrderChargeEntity charge = mapper.findChargeByWorkOrder(tenantId, updated.workOrderId());
        if (charge == null || charge.getApPayableId() == null) {
          BigDecimal settleAmt = charge != null ? scaledMoney(charge.getVendorSettleAmount()) : BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);
          String currency = (charge != null && charge.getCurrency() != null && !charge.getCurrency().isBlank())
              ? charge.getCurrency() : "CNY";
          enqueueEventIfConfigured(
              conn,
              tenantId,
              "WorkOrderDispatch",
              Long.toString(updated.id()),
              updated.version(),
              "operations.work_order.ap_payable_requested.v1",
              "{\"workOrderId\":" + updated.workOrderId()
                  + ",\"dispatchId\":" + updated.id()
                  + ",\"assigneeType\":\"" + updated.assigneeType()
                  + "\",\"assigneeId\":" + (updated.assigneeId() == null ? "null" : updated.assigneeId())
                  + ",\"supplierId\":" + (updated.supplierId() == null ? "null" : updated.supplierId())
                  + ",\"vendorSettleAmount\":\"" + settleAmt.toPlainString()
                  + "\",\"currency\":\"" + currency + "\"}");
        }
      }
      Long customerId = resolveCustomerIdBestEffort(mapper, tenantId, updated.workOrderId());
      if (customerId != null && customerId > 0) {
        enqueueEventIfConfigured(
            conn,
            tenantId,
            "WorkOrder",
            Long.toString(updated.workOrderId()),
            updated.version(),
            "operations.work_order.completed.v1",
            "{\"workOrderId\":" + updated.workOrderId()
                + ",\"dispatchId\":" + updated.id()
                + ",\"customerId\":" + customerId + "}");
      }
      return new CompleteDispatchResult(updated, externalSettlementRequired);
    });
  }

  @FunctionalInterface
  private interface TxWork<T> {
    T run(WorkOrderBillingDispatchMapper mapper, Connection conn) throws SQLException;
  }

  private <T> T inLocalTransaction(TxWork<T> work) {
    try (SqlSession session = sqlSessionFactory.openSession(false)) {
      Connection conn = session.getConnection();
      boolean prevAutoCommit = conn.getAutoCommit();
      if (prevAutoCommit) {
        conn.setAutoCommit(false);
      }
      boolean committed = false;
      try {
        WorkOrderBillingDispatchMapper mapper = session.getMapper(WorkOrderBillingDispatchMapper.class);
        T out = work.run(mapper, conn);
        session.flushStatements();
        conn.commit();
        committed = true;
        return out;
      } catch (SQLException ex) {
        throw new IllegalStateException("WorkOrderBillingDispatch transaction failed", ex);
      } finally {
        if (!committed) {
          try {
            conn.rollback();
          } catch (SQLException ignored) {
          }
        }
        if (prevAutoCommit) {
          try {
            conn.setAutoCommit(true);
          } catch (SQLException ignored) {
          }
        }
      }
    } catch (SQLException ex) {
      throw new IllegalStateException("Failed to open transaction", ex);
    }
  }

  private void enqueueEventIfConfigured(
      Connection conn,
      long tenantId,
      String aggregateType,
      String aggregateId,
      long aggregateVersion,
      String eventType,
      String dataJson) throws SQLException {
    if (outboxStore == null || internalContextProvider == null) {
      return;
    }
    String eventId = "evt-" + idGenerator.getAsLong();
    String payload = "{\"eventId\":\"" + eventId
        + "\",\"eventType\":\"" + eventType
        + "\",\"eventVersion\":\"1.0\""
        + ",\"aggregateType\":\"" + aggregateType + "\""
        + ",\"aggregateId\":\"" + aggregateId + "\""
        + ",\"aggregateVersion\":" + aggregateVersion
        + ",\"tenantId\":\"" + tenantId + "\""
        + ",\"traceId\":\"" + eventId + "\""
        + ",\"occurredAt\":\"" + clock.instant() + "\""
        + ",\"data\":" + dataJson + "}";
    OutboxEvent evt = new OutboxEvent(
        idGenerator.getAsLong(), tenantId, eventId, aggregateType,
        aggregateId, aggregateVersion, eventType, "1.0", payload);
    outboxStore.enqueue(conn, internalContextProvider.context(), "alop-operations", evt);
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

  private static BigDecimal scaledMoney(BigDecimal val) {
    return val == null
        ? BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP)
        : val.setScale(2, RoundingMode.HALF_UP);
  }

  private static ChargeView toChargeView(WorkOrderChargeEntity r) {
    return new ChargeView(
        r.getId(),
        r.getWorkOrderId(),
        r.getChargeMode(),
        r.getPayerType(),
        r.getResponsibilityReason(),
        scaledMoney(r.getMaterialFee()),
        scaledMoney(r.getLaborFee()),
        scaledMoney(r.getTotalAmount()),
        scaledMoney(r.getVendorSettleAmount()),
        r.getCurrency(),
        r.getPaymentStatus(),
        r.getBillId(),
        r.getApPayableId(),
        r.getUserConfirmedAt(),
        r.getVersion() == null ? 0 : r.getVersion(),
        r.getUpdatedAt());
  }

  private static DispatchView toDispatchView(WorkOrderDispatchEntity r) {
    return new DispatchView(
        r.getId(),
        r.getWorkOrderId(),
        r.getDispatchMode(),
        r.getAssigneeType(),
        r.getAssigneeId(),
        r.getSupplierId(),
        r.getStatus(),
        r.getRespondDeadlineAt(),
        r.getAcceptedAt(),
        r.getArrivedAt(),
        r.getCompletedAt(),
        r.getCheckinLat(),
        r.getCheckinLng(),
        r.getBeforeFileIds(),
        r.getAfterFileIds(),
        r.getWarrantyDays() == null ? 0 : r.getWarrantyDays(),
        r.getVersion() == null ? 0 : r.getVersion(),
        r.getUpdatedAt());
  }

  private static Long resolveCustomerIdBestEffort(
      WorkOrderBillingDispatchMapper mapper, long tenantId, long workOrderId) {
    try {
      return mapper.findWorkOrderCustomerId(tenantId, workOrderId);
    } catch (RuntimeException ignored) {
      return null;
    }
  }

  private static WorkOrderBillingRefRowEntity resolveBillingRefBestEffort(
      WorkOrderBillingDispatchMapper mapper, long tenantId, long workOrderId) {
    try {
      return mapper.findWorkOrderBillingRef(tenantId, workOrderId);
    } catch (RuntimeException ignored) {
      return null;
    }
  }

  private static LocalDateTime toUtc(Instant instant) {
    return LocalDateTime.ofInstant(instant, ZoneOffset.UTC);
  }
}
