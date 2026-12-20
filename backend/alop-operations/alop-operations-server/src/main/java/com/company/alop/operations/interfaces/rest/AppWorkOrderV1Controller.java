package com.company.alop.operations.interfaces.rest;

import com.company.alop.framework.common.tenant.TenantContext;
import com.company.alop.operations.application.service.OperationsWorkOrderService;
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

  @Autowired
  public AppWorkOrderV1Controller(OperationsWorkOrderService workOrderService) {
    this.workOrderService = Objects.requireNonNull(workOrderService, "workOrderService must not be null");
  }

  public AppWorkOrderV1Controller(OperationsWorkOrderService workOrderService, DataSource unused) {
    this(workOrderService);
  }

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
