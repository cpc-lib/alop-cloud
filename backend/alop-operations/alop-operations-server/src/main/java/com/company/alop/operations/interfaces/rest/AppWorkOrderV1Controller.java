package com.company.alop.operations.interfaces.rest;

import com.company.alop.framework.common.error.BusinessException;
import com.company.alop.framework.common.tenant.TenantContext;
import com.company.alop.operations.application.service.OperationsWorkOrderService;
import com.company.alop.operations.application.service.WorkOrderBillingDispatchService;
import java.sql.SQLException;
import java.time.Instant;
import java.util.LinkedHashMap;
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

  @PostMapping
  public ResponseEntity<Map<String, Object>> createWorkOrder(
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
      return ResponseEntity.ok(Map.of(
          "code", "0", "message", "success", "traceId", tid,
          "data", Map.of("workOrderId", id, "workOrderNo", woNo, "status", "OPEN")));
    } catch (SQLException | RuntimeException ex) {
      return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
          .body(Map.of("code", "OPERATIONS_UNAVAILABLE", "message", "App work-order create unavailable", "traceId", tid));
    }
  }

  @GetMapping("/me")
  public ResponseEntity<Map<String, Object>> listMyWorkOrders(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    String tid = normalizeTraceId(traceId);
    try {
      List<Map<String, Object>> items = workOrderService
          .listCustomerWorkOrders(actor.tenantId(), actor.userId()).stream()
          .map(AppWorkOrderV1Controller::mapRow)
          .toList();
      return ResponseEntity.ok(Map.of("code", "0", "message", "success", "traceId", tid, "data", items));
    } catch (RuntimeException ex) {
      return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
          .body(Map.of("code", "OPERATIONS_UNAVAILABLE", "message", "App work-orders list unavailable", "traceId", tid));
    }
  }

  @GetMapping("/{workOrderId}")
  public ResponseEntity<Map<String, Object>> getMyWorkOrder(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @PathVariable("workOrderId") long workOrderId,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    String tid = normalizeTraceId(traceId);
    try {
      Map<String, Object> row = workOrderService.findCustomerWorkOrder(actor.tenantId(), workOrderId, actor.userId());
      if (row == null) {
        return ResponseEntity.status(HttpStatus.NOT_FOUND)
            .body(Map.of("code", "WORK_ORDER_NOT_FOUND", "message", "Work order not found", "traceId", tid));
      }
      return ResponseEntity.ok(Map.of("code", "0", "message", "success", "traceId", tid, "data", mapRow(row)));
    } catch (RuntimeException ex) {
      return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
          .body(Map.of("code", "OPERATIONS_UNAVAILABLE", "message", "App work-order detail unavailable", "traceId", tid));
    }
  }

  /**
   * Customer-safe billing & repair evidence summary for the caller's own work order.
   * Deliberately omits internal vendorSettleAmount / apPayableId fields.
   */
  @GetMapping("/{workOrderId}/billing-summary")
  public ResponseEntity<Map<String, Object>> getBillingSummary(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @PathVariable("workOrderId") long workOrderId,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    String tid = normalizeTraceId(traceId);
    try {
      if (workOrderService.findCustomerWorkOrder(actor.tenantId(), workOrderId, actor.userId()) == null) {
        return ResponseEntity.status(HttpStatus.NOT_FOUND)
            .body(Map.of("code", "WORK_ORDER_NOT_FOUND", "message", "Work order not found", "traceId", tid));
      }
      Map<String, Object> data = new LinkedHashMap<>();
      if (billingDispatchService != null) {
        try {
          WorkOrderBillingDispatchService.ChargeView c =
              billingDispatchService.getCharge(actor.tenantId(), workOrderId);
          data.put("charge", mapCustomerCharge(c));
        } catch (BusinessException ignored) {
          data.put("charge", null);
        }
        List<WorkOrderBillingDispatchService.DispatchView> dispatches =
            billingDispatchService.listDispatchesByWorkOrder(actor.tenantId(), workOrderId);
        if (!dispatches.isEmpty()) {
          WorkOrderBillingDispatchService.DispatchView latest = dispatches.get(0);
          Map<String, Object> disp = new LinkedHashMap<>();
          disp.put("status", latest.status());
          disp.put("arrivedAt", latest.arrivedAt());
          disp.put("completedAt", latest.completedAt());
          disp.put("beforeFileIds", latest.beforeFileIds());
          disp.put("afterFileIds", latest.afterFileIds());
          disp.put("warrantyDays", latest.warrantyDays());
          data.put("dispatch", disp);
        } else {
          data.put("dispatch", null);
        }
      } else {
        data.put("charge", null);
        data.put("dispatch", null);
      }
      return ResponseEntity.ok(Map.of("code", "0", "message", "success", "traceId", tid, "data", data));
    } catch (RuntimeException ex) {
      return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
          .body(Map.of("code", "OPERATIONS_UNAVAILABLE", "message", "Work-order billing summary unavailable", "traceId", tid));
    }
  }

  @PostMapping("/{workOrderId}/charge/confirm-quote")
  public ResponseEntity<Map<String, Object>> confirmQuote(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @PathVariable("workOrderId") long workOrderId,
      @RequestBody AppConfirmQuoteReq req,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    String tid = normalizeTraceId(traceId);
    try {
      if (workOrderService.findCustomerWorkOrder(actor.tenantId(), workOrderId, actor.userId()) == null) {
        return ResponseEntity.status(HttpStatus.NOT_FOUND)
            .body(Map.of("code", "WORK_ORDER_NOT_FOUND", "message", "Work order not found", "traceId", tid));
      }
      if (billingDispatchService == null) {
        return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
            .body(Map.of("code", "OPERATIONS_UNAVAILABLE", "message", "Billing service unavailable", "traceId", tid));
      }
      WorkOrderBillingDispatchService.ChargeView updated =
          billingDispatchService.confirmQuote(actor.tenantId(), workOrderId, req.version());
      return ResponseEntity.ok(Map.of(
          "code", "0", "message", "success", "traceId", tid,
          "data", mapCustomerCharge(updated)));
    } catch (BusinessException ex) {
      return ResponseEntity.status(HttpStatus.valueOf(ex.error().httpStatus()))
          .body(Map.of("code", ex.error().code(), "message", ex.getMessage(), "traceId", tid));
    } catch (RuntimeException ex) {
      return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
          .body(Map.of("code", "OPERATIONS_UNAVAILABLE", "message", "Confirm quote unavailable", "traceId", tid));
    }
  }

  private static Map<String, Object> mapCustomerCharge(WorkOrderBillingDispatchService.ChargeView c) {
    Map<String, Object> m = new LinkedHashMap<>();
    m.put("workOrderId", c.workOrderId());
    m.put("chargeMode", c.chargeMode());
    m.put("payerType", c.payerType());
    m.put("responsibilityReason", c.responsibilityReason());
    m.put("materialFee", c.materialFee());
    m.put("laborFee", c.laborFee());
    m.put("totalAmount", c.totalAmount());
    m.put("currency", c.currency());
    m.put("paymentStatus", c.paymentStatus());
    m.put("billId", c.billId());
    m.put("userConfirmedAt", c.userConfirmedAt());
    m.put("version", c.version());
    return m;
  }

  private static Map<String, Object> mapRow(Map<String, Object> r) {
    Map<String, Object> row = new LinkedHashMap<>();
    row.put("workOrderId", ((Number) col(r, "id")).longValue());
    row.put("workOrderNo", col(r, "work_order_no"));
    row.put("workOrderType", col(r, "work_order_type"));
    row.put("resourceUnitId", col(r, "resource_unit_id"));
    row.put("priority", col(r, "priority"));
    row.put("status", col(r, "status"));
    row.put("description", col(r, "description"));
    return row;
  }

  private static Object col(Map<String, Object> row, String key) {
    return row.containsKey(key) ? row.get(key) : row.get(key.toUpperCase(Locale.ROOT));
  }

  private static String normalizeTraceId(String traceId) {
    return (traceId != null && !traceId.isBlank()) ? traceId.trim() : UUID.randomUUID().toString();
  }
}
