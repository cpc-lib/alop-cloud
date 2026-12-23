package com.company.alop.operations.interfaces.internal;

import com.company.alop.framework.common.error.BusinessException;
import com.company.alop.operations.application.command.OperationsCommandHandler;
import com.company.alop.operations.application.command.OperationsCommands;
import com.company.alop.operations.application.query.OperationsQueries;
import com.company.alop.operations.application.query.OperationsQueryHandler;
import com.company.alop.operations.domain.model.OperationsErrors;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Internal mTLS operations endpoints for work orders, SLA scan and handover queries. */
@RestController
@RequestMapping("/internal/operations/v1")
public class OperationsInternalController {

  private final OperationsQueryHandler queryHandler;
  private final OperationsCommandHandler commandHandler;

  public OperationsInternalController(
      OperationsQueryHandler queryHandler, OperationsCommandHandler commandHandler) {
    this.queryHandler = Objects.requireNonNull(queryHandler, "queryHandler must not be null");
    this.commandHandler = Objects.requireNonNull(commandHandler, "commandHandler must not be null");
  }

  public record ScanSlaReq(Instant now) {}

  @GetMapping("/work-orders")
  public ResponseEntity<Map<String, Object>> listOpenWorkOrders(
      @RequestHeader("X-Tenant-Id") long tenantId,
      @RequestParam(value = "status", required = false) String status,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> queryHandler.listOpenWorkOrders(
        new OperationsQueries.ListOpenWorkOrdersQuery(tenantId)));
  }

  @GetMapping("/work-orders/{workOrderId}")
  public ResponseEntity<Map<String, Object>> getWorkOrder(
      @RequestHeader("X-Tenant-Id") long tenantId,
      @PathVariable("workOrderId") long workOrderId,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> queryHandler.getWorkOrder(
        new OperationsQueries.GetWorkOrderQuery(tenantId, workOrderId))
        .orElseThrow(() -> new BusinessException(OperationsErrors.NOT_FOUND)));
  }

  @GetMapping("/customers/{customerId}/work-orders")
  public ResponseEntity<Map<String, Object>> listCustomerWorkOrders(
      @RequestHeader("X-Tenant-Id") long tenantId,
      @PathVariable("customerId") long customerId,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> queryHandler.listCustomerWorkOrders(
        new OperationsQueries.ListCustomerWorkOrdersQuery(tenantId, customerId)));
  }

  @GetMapping("/handovers/{handoverId}")
  public ResponseEntity<Map<String, Object>> getHandover(
      @RequestHeader("X-Tenant-Id") long tenantId,
      @PathVariable("handoverId") long handoverId,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> queryHandler.getHandover(
        new OperationsQueries.GetHandoverQuery(tenantId, handoverId)));
  }

  @GetMapping("/resources/{resourceUnitId}/conflict-tasks")
  public ResponseEntity<Map<String, Object>> listConflictTasks(
      @RequestHeader("X-Tenant-Id") long tenantId,
      @PathVariable("resourceUnitId") long resourceUnitId,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> queryHandler.listOpenConflictTasks(
        new OperationsQueries.ListOpenConflictTasksQuery(tenantId, resourceUnitId)));
  }

  @PostMapping("/work-orders/sla-scan")
  public ResponseEntity<Map<String, Object>> scanSla(
      @RequestHeader("X-Tenant-Id") long tenantId,
      @RequestBody(required = false) ScanSlaReq req,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> commandHandler.scanSla(
        new OperationsCommands.ScanSlaCommand(tenantId, req == null ? null : req.now())));
  }

  @FunctionalInterface
  private interface Action<T> { T run(); }

  private static ResponseEntity<Map<String, Object>> execute(String traceId, Action<?> action) {
    String tid = (traceId != null && !traceId.isBlank()) ? traceId.trim() : UUID.randomUUID().toString();
    try {
      Object data = action.run();
      Map<String, Object> body = new LinkedHashMap<>();
      body.put("code", "0");
      body.put("message", "success");
      body.put("traceId", tid);
      if (data != null) {
        body.put("data", data);
      }
      return ResponseEntity.ok(body);
    } catch (BusinessException ex) {
      return ResponseEntity.status(HttpStatus.valueOf(ex.error().httpStatus()))
          .body(Map.of("code", ex.error().code(), "message", ex.getMessage(), "traceId", tid));
    } catch (IllegalArgumentException ex) {
      return ResponseEntity.badRequest()
          .body(Map.of("code", "INVALID_ARGUMENT", "message", ex.getMessage(), "traceId", tid));
    } catch (RuntimeException ex) {
      return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
          .body(Map.of("code", "OPERATIONS_UNAVAILABLE",
              "message", "Operations dependency unavailable", "traceId", tid));
    }
  }
}
