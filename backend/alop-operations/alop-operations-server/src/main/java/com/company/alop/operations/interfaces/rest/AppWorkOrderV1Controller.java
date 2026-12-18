package com.company.alop.operations.interfaces.rest;

import com.company.alop.framework.common.tenant.TenantContext;
import com.company.alop.operations.application.service.OperationsWorkOrderService;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import javax.sql.DataSource;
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
  private final DataSource dataSource;

  public AppWorkOrderV1Controller(OperationsWorkOrderService workOrderService, DataSource dataSource) {
    this.workOrderService = Objects.requireNonNull(workOrderService, "workOrderService must not be null");
    this.dataSource = Objects.requireNonNull(dataSource, "dataSource must not be null");
  }

  public record AppCreateWorkOrderReq(
      String workOrderNo, String workOrderType, Long resourceUnitId,
      String priority, Instant slaDueAt, String description) {}

  @PostMapping
  public ResponseEntity<Map<String, Object>> createWorkOrder(
      @RequestAttribute(value = TENANT_CONTEXT_ATTR, required = false) TenantContext actor,
      @RequestHeader(value = "X-Tenant-Id", required = false) Long headerTenantId,
      @RequestBody AppCreateWorkOrderReq req,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    String tid = normalizeTraceId(traceId);
    long tenantId = actor != null ? actor.tenantId() : (headerTenantId != null ? headerTenantId : 0L);
    String woNo = (req.workOrderNo() != null && !req.workOrderNo().isBlank())
        ? req.workOrderNo().trim() : "WO-" + System.currentTimeMillis();
    String type = (req.workOrderType() != null && !req.workOrderType().isBlank())
        ? req.workOrderType().trim().toUpperCase() : "REPAIR";
    String priority = (req.priority() != null && !req.priority().isBlank())
        ? req.priority().trim().toUpperCase() : "MEDIUM";
    try {
      long id = workOrderService.createWorkOrder(
          tenantId, woNo, type, req.resourceUnitId(), priority, req.slaDueAt(), req.description());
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
      @RequestAttribute(value = TENANT_CONTEXT_ATTR, required = false) TenantContext actor,
      @RequestHeader(value = "X-Tenant-Id", required = false) Long headerTenantId,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    String tid = normalizeTraceId(traceId);
    long tenantId = actor != null ? actor.tenantId() : (headerTenantId != null ? headerTenantId : 0L);
    try (Connection conn = dataSource.getConnection();
         PreparedStatement ps = conn.prepareStatement(
             "SELECT id, work_order_no, work_order_type, resource_unit_id, priority, status, sla_due_at, description "
                 + "FROM operation_work_order WHERE tenant_id = ? ORDER BY id DESC LIMIT 50")) {
      ps.setLong(1, tenantId);
      List<Map<String, Object>> items = new ArrayList<>();
      try (ResultSet rs = ps.executeQuery()) {
        while (rs.next()) {
          Map<String, Object> row = new LinkedHashMap<>();
          row.put("workOrderId", rs.getLong("id"));
          row.put("workOrderNo", rs.getString("work_order_no"));
          row.put("workOrderType", rs.getString("work_order_type"));
          row.put("resourceUnitId", rs.getObject("resource_unit_id"));
          row.put("priority", rs.getString("priority"));
          row.put("status", rs.getString("status"));
          row.put("description", rs.getString("description"));
          items.add(row);
        }
      }
      return ResponseEntity.ok(Map.of("code", "0", "message", "success", "traceId", tid, "data", items));
    } catch (SQLException | RuntimeException ex) {
      return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
          .body(Map.of("code", "OPERATIONS_UNAVAILABLE", "message", "App work-orders list unavailable", "traceId", tid));
    }
  }

  @GetMapping("/{workOrderId}")
  public ResponseEntity<Map<String, Object>> getMyWorkOrder(
      @RequestAttribute(value = TENANT_CONTEXT_ATTR, required = false) TenantContext actor,
      @RequestHeader(value = "X-Tenant-Id", required = false) Long headerTenantId,
      @PathVariable("workOrderId") long workOrderId,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    String tid = normalizeTraceId(traceId);
    long tenantId = actor != null ? actor.tenantId() : (headerTenantId != null ? headerTenantId : 0L);
    try (Connection conn = dataSource.getConnection();
         PreparedStatement ps = conn.prepareStatement(
             "SELECT id, work_order_no, work_order_type, resource_unit_id, priority, status, sla_due_at, description "
                 + "FROM operation_work_order WHERE tenant_id = ? AND id = ?")) {
      ps.setLong(1, tenantId);
      ps.setLong(2, workOrderId);
      try (ResultSet rs = ps.executeQuery()) {
        if (!rs.next()) {
          return ResponseEntity.status(HttpStatus.NOT_FOUND)
              .body(Map.of("code", "WORK_ORDER_NOT_FOUND", "message", "Work order not found", "traceId", tid));
        }
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("workOrderId", rs.getLong("id"));
        data.put("workOrderNo", rs.getString("work_order_no"));
        data.put("workOrderType", rs.getString("work_order_type"));
        data.put("resourceUnitId", rs.getObject("resource_unit_id"));
        data.put("priority", rs.getString("priority"));
        data.put("status", rs.getString("status"));
        data.put("description", rs.getString("description"));
        return ResponseEntity.ok(Map.of("code", "0", "message", "success", "traceId", tid, "data", data));
      }
    } catch (SQLException | RuntimeException ex) {
      return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
          .body(Map.of("code", "OPERATIONS_UNAVAILABLE", "message", "App work-order detail unavailable", "traceId", tid));
    }
  }

  private static String normalizeTraceId(String traceId) {
    return (traceId != null && !traceId.isBlank()) ? traceId.trim() : UUID.randomUUID().toString();
  }
}
