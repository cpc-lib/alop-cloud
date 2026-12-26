package cc.ivera.alop.operations.interfaces.rest;

import cc.ivera.alop.framework.common.error.BusinessException;
import cc.ivera.alop.framework.common.tenant.TenantContext;
import cc.ivera.alop.framework.common.web.ApiEnvelope;
import cc.ivera.alop.operations.application.service.OperationsWorkOrderService;
import cc.ivera.alop.operations.application.service.WorkOrderBillingDispatchService;
import java.math.BigDecimal;
import java.sql.SQLException;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import javax.sql.DataSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Customer-facing app-portal work-order endpoints (/api/app/v1/work-orders/**). */
@RestController
@RequestMapping("/api/app/v1/work-orders")
public class AppWorkOrderV1Controller {

  public static final String TENANT_CONTEXT_ATTR = "alop.tenantContext";

  private final OperationsWorkOrderService workOrderService;
  private final WorkOrderBillingDispatchService billingDispatchService;

  @Autowired
  public AppWorkOrderV1Controller(
      OperationsWorkOrderService workOrderService,
      WorkOrderBillingDispatchService billingDispatchService) {
    this.workOrderService = Objects.requireNonNull(workOrderService, "workOrderService must not be null");
    this.billingDispatchService = billingDispatchService;
  }

  public AppWorkOrderV1Controller(OperationsWorkOrderService workOrderService) {
    this(workOrderService, (WorkOrderBillingDispatchService) null);
  }

  public AppWorkOrderV1Controller(OperationsWorkOrderService workOrderService, DataSource unused) {
    this(workOrderService, (WorkOrderBillingDispatchService) null);
  }

  public record AppConfirmQuoteReq(int version) {}

  public record AppCreateWorkOrderReq(
      String workOrderNo, String workOrderType, Long resourceUnitId,
      String priority, Instant slaDueAt, String description) {}

  public record WorkOrderCreatedResponse(long workOrderId, String workOrderNo, String status) {}
  public record CustomerWorkOrderItem(
      long workOrderId, String workOrderNo, String workOrderType, Object resourceUnitId,
      String priority, String status, String description) {}
  public record CustomerChargeSummary(
      long workOrderId, String chargeMode, String payerType, String responsibilityReason,
      BigDecimal materialFee, BigDecimal laborFee, BigDecimal totalAmount, String currency,
      String paymentStatus, Long billId, LocalDateTime userConfirmedAt, int version) {}
  public record CustomerDispatchSummary(
      String status, LocalDateTime arrivedAt, LocalDateTime completedAt,
      String beforeFileIds, String afterFileIds, int warrantyDays) {}
  public record WorkOrderBillingSummaryResponse(
      CustomerChargeSummary charge, CustomerDispatchSummary dispatch) {}

  @PostMapping
  public ResponseEntity<ApiEnvelope<WorkOrderCreatedResponse>> createWorkOrder(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @RequestBody AppCreateWorkOrderReq req,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    String tid = normalizeTraceId(traceId);
    long tenantId = actor.tenantId();
    String woNo = (req.workOrderNo() != null && !req.workOrderNo().isBlank())
        ? req.workOrderNo().trim()
        : "WO-" + UUID.randomUUID().toString().replace("-", "").substring(0, 16).toUpperCase(Locale.ROOT);
    String type = (req.workOrderType() != null && !req.workOrderType().isBlank())
        ? req.workOrderType().trim().toUpperCase(Locale.ROOT) : "REPAIR";
    String priority = (req.priority() != null && !req.priority().isBlank())
        ? req.priority().trim().toUpperCase(Locale.ROOT) : "MEDIUM";
    try {
      long id = workOrderService.createWorkOrderForCustomer(
          tenantId, actor.userId(), woNo, type, req.resourceUnitId(), priority, req.slaDueAt(), req.description());
      return ResponseEntity.ok(ApiEnvelope.ok(new WorkOrderCreatedResponse(id, woNo, "OPEN"), tid));
    } catch (SQLException | RuntimeException ex) {
      return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
          .body(ApiEnvelope.error("OPERATIONS_UNAVAILABLE", "App work-order create unavailable", tid));
    }
  }

  @GetMapping("/me")
  public ResponseEntity<ApiEnvelope<List<CustomerWorkOrderItem>>> listMyWorkOrders(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    String tid = normalizeTraceId(traceId);
    try {
      List<CustomerWorkOrderItem> items = workOrderService
          .listCustomerWorkOrders(actor.tenantId(), actor.userId()).stream()
          .map(AppWorkOrderV1Controller::mapRow)
          .toList();
      return ResponseEntity.ok(ApiEnvelope.ok(items, tid));
    } catch (RuntimeException ex) {
      return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
          .body(ApiEnvelope.error("OPERATIONS_UNAVAILABLE", "App work-orders list unavailable", tid));
    }
  }

  @GetMapping("/{workOrderId}")
  public ResponseEntity<ApiEnvelope<CustomerWorkOrderItem>> getMyWorkOrder(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @PathVariable("workOrderId") long workOrderId,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    String tid = normalizeTraceId(traceId);
    try {
      Map<String, Object> row = workOrderService.findCustomerWorkOrder(actor.tenantId(), workOrderId, actor.userId());
      if (row == null) {
        return ResponseEntity.status(HttpStatus.NOT_FOUND)
            .body(ApiEnvelope.error("WORK_ORDER_NOT_FOUND", "Work order not found", tid));
      }
      return ResponseEntity.ok(ApiEnvelope.ok(mapRow(row), tid));
    } catch (RuntimeException ex) {
      return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
          .body(ApiEnvelope.error("OPERATIONS_UNAVAILABLE", "App work-order detail unavailable", tid));
    }
  }

  /**
   * Customer-safe billing & repair evidence summary for the caller's own work order.
   * Deliberately omits internal vendorSettleAmount / apPayableId fields.
   */
  @GetMapping("/{workOrderId}/billing-summary")
  public ResponseEntity<ApiEnvelope<WorkOrderBillingSummaryResponse>> getBillingSummary(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @PathVariable("workOrderId") long workOrderId,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    String tid = normalizeTraceId(traceId);
    try {
      if (workOrderService.findCustomerWorkOrder(actor.tenantId(), workOrderId, actor.userId()) == null) {
        return ResponseEntity.status(HttpStatus.NOT_FOUND)
            .body(ApiEnvelope.error("WORK_ORDER_NOT_FOUND", "Work order not found", tid));
      }
      CustomerChargeSummary charge = null;
      CustomerDispatchSummary dispatch = null;
      if (billingDispatchService != null) {
        try {
          WorkOrderBillingDispatchService.ChargeView c =
              billingDispatchService.getCharge(actor.tenantId(), workOrderId);
          charge = mapCustomerCharge(c);
        } catch (BusinessException ignored) {
          charge = null;
        }
        List<WorkOrderBillingDispatchService.DispatchView> dispatches =
            billingDispatchService.listDispatchesByWorkOrder(actor.tenantId(), workOrderId);
        if (!dispatches.isEmpty()) {
          WorkOrderBillingDispatchService.DispatchView latest = dispatches.get(0);
          dispatch = new CustomerDispatchSummary(
              latest.status(),
              latest.arrivedAt(),
              latest.completedAt(),
              latest.beforeFileIds(),
              latest.afterFileIds(),
              latest.warrantyDays());
        }
      }
      return ResponseEntity.ok(ApiEnvelope.ok(new WorkOrderBillingSummaryResponse(charge, dispatch), tid));
    } catch (RuntimeException ex) {
      return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
          .body(ApiEnvelope.error("OPERATIONS_UNAVAILABLE", "Work-order billing summary unavailable", tid));
    }
  }

  @PostMapping("/{workOrderId}/charge/confirm-quote")
  public ResponseEntity<ApiEnvelope<CustomerChargeSummary>> confirmQuote(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @PathVariable("workOrderId") long workOrderId,
      @RequestBody AppConfirmQuoteReq req,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    String tid = normalizeTraceId(traceId);
    try {
      if (workOrderService.findCustomerWorkOrder(actor.tenantId(), workOrderId, actor.userId()) == null) {
        return ResponseEntity.status(HttpStatus.NOT_FOUND)
            .body(ApiEnvelope.error("WORK_ORDER_NOT_FOUND", "Work order not found", tid));
      }
      if (billingDispatchService == null) {
        return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
            .body(ApiEnvelope.error("OPERATIONS_UNAVAILABLE", "Billing service unavailable", tid));
      }
      WorkOrderBillingDispatchService.ChargeView updated =
          billingDispatchService.confirmQuote(actor.tenantId(), workOrderId, req.version());
      return ResponseEntity.ok(ApiEnvelope.ok(mapCustomerCharge(updated), tid));
    } catch (BusinessException ex) {
      return ResponseEntity.status(HttpStatus.valueOf(ex.error().httpStatus()))
          .body(ApiEnvelope.error(ex.error().code(), ex.getMessage(), tid));
    } catch (RuntimeException ex) {
      return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
          .body(ApiEnvelope.error("OPERATIONS_UNAVAILABLE", "Confirm quote unavailable", tid));
    }
  }

  private static CustomerChargeSummary mapCustomerCharge(WorkOrderBillingDispatchService.ChargeView c) {
    return new CustomerChargeSummary(
        c.workOrderId(),
        c.chargeMode(),
        c.payerType(),
        c.responsibilityReason(),
        c.materialFee(),
        c.laborFee(),
        c.totalAmount(),
        c.currency(),
        c.paymentStatus(),
        c.billId(),
        c.userConfirmedAt(),
        c.version());
  }

  private static CustomerWorkOrderItem mapRow(Map<String, Object> r) {
    return new CustomerWorkOrderItem(
        ((Number) col(r, "id")).longValue(),
        (String) col(r, "work_order_no"),
        (String) col(r, "work_order_type"),
        col(r, "resource_unit_id"),
        (String) col(r, "priority"),
        (String) col(r, "status"),
        (String) col(r, "description"));
  }

  private static Object col(Map<String, Object> row, String key) {
    return row.containsKey(key) ? row.get(key) : row.get(key.toUpperCase(Locale.ROOT));
  }

  private static String normalizeTraceId(String traceId) {
    return (traceId != null && !traceId.isBlank()) ? traceId.trim() : UUID.randomUUID().toString();
  }
}
