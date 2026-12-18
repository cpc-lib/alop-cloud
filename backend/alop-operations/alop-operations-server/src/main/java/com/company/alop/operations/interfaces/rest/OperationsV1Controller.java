package com.company.alop.operations.interfaces.rest;

import com.company.alop.framework.common.error.BusinessException;
import com.company.alop.framework.common.tenant.TenantContext;
import com.company.alop.framework.datascope.DataScope;
import com.company.alop.framework.datascope.RequirePermission;
import com.company.alop.operations.application.service.OperationsWorkOrderService;
import java.sql.SQLException;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@DataScope(resourceType = "WORK_ORDER")
@RequestMapping("/api/admin/v1/work-orders")
public class OperationsV1Controller {

  public static final String TENANT_CONTEXT_ATTR = "alop.tenantContext";

  private final OperationsWorkOrderService service;

  public OperationsV1Controller(OperationsWorkOrderService service) {
    this.service = Objects.requireNonNull(service, "service must not be null");
  }

  public record CreateWorkOrderReq(
      String workOrderNo, String type, Long resourceUnitId, String priority, Instant slaDueAt, String description) {}

  @RequirePermission("asset:edit")
  @PostMapping
  public ResponseEntity<Map<String, Object>> create(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @RequestBody CreateWorkOrderReq req,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> Map.of("workOrderId",
        service.createWorkOrder(actor.tenantId(), req.workOrderNo(), req.type(),
            req.resourceUnitId(), req.priority(), req.slaDueAt(), req.description())));
  }

  @RequirePermission("asset:edit")
  @PostMapping("/{workOrderId}/complete")
  public ResponseEntity<Map<String, Object>> complete(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @PathVariable("workOrderId") long workOrderId,
      @RequestParam("assigneeId") long assigneeId,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> {
      service.assignAndComplete(actor.tenantId(), workOrderId, assigneeId);
      return Map.of("workOrderId", workOrderId, "status", "COMPLETED");
    });
  }

  @FunctionalInterface
  private interface SqlAction<T> { T run() throws SQLException; }

  private static ResponseEntity<Map<String, Object>> execute(String traceId, SqlAction<?> action) {
    String tid = (traceId != null && !traceId.isBlank()) ? traceId.trim() : UUID.randomUUID().toString();
    try {
      Object data = action.run();
      Map<String, Object> body = new LinkedHashMap<>();
      body.put("code", "0"); body.put("message", "success"); body.put("traceId", tid);
      if (data != null) body.put("data", data);
      return ResponseEntity.ok(body);
    } catch (BusinessException ex) {
      return ResponseEntity.status(HttpStatus.valueOf(ex.error().httpStatus()))
          .body(Map.of("code", ex.error().code(), "message", ex.getMessage(), "traceId", tid));
    } catch (SQLException | RuntimeException ex) {
      return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
          .body(Map.of("code", "OPERATIONS_UNAVAILABLE", "message", "Operations dependency unavailable", "traceId", tid));
    }
  }
}
