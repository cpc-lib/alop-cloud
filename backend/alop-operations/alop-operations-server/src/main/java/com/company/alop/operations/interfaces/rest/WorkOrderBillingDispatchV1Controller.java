package com.company.alop.operations.interfaces.rest;

import com.company.alop.framework.common.error.BusinessException;
import com.company.alop.framework.common.tenant.TenantContext;
import com.company.alop.framework.datascope.DataScope;
import com.company.alop.framework.datascope.RequirePermission;
import com.company.alop.operations.application.service.WorkOrderBillingDispatchService;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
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
public class WorkOrderBillingDispatchV1Controller {

  public static final String TENANT_CONTEXT_ATTR = "alop.tenantContext";

  private final WorkOrderBillingDispatchService service;

  public WorkOrderBillingDispatchV1Controller(WorkOrderBillingDispatchService service) {
    this.service = Objects.requireNonNull(service, "service must not be null");
  }

  public record UpsertChargeReq(
      Integer version,
      String chargeMode,
      String payerType,
      String responsibilityReason,
      BigDecimal materialFee,
      BigDecimal laborFee,
      BigDecimal vendorSettleAmount,
      String currency) {}

  public record ConfirmQuoteReq(int version) {}

  public record CreateDispatchReq(
      String dispatchMode,
      String assigneeType,
      Long assigneeId,
      Long supplierId,
      LocalDateTime respondDeadlineAt,
      Integer warrantyDays) {}

  public record ClaimPoolReq(
      int version,
      String assigneeType,
      long assigneeId,
      Long supplierId) {}

  public record CheckinReq(
      int version,
      BigDecimal checkinLat,
      BigDecimal checkinLng,
      String beforeFileIds) {}

  public record CompleteDispatchReq(
      int version,
      String afterFileIds) {}

  @RequirePermission("asset:edit")
  @GetMapping("/{workOrderId}/charge")
  public ResponseEntity<Map<String, Object>> getCharge(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @PathVariable("workOrderId") long workOrderId,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> service.getCharge(actor.tenantId(), workOrderId));
  }

  @RequirePermission("asset:edit")
  @PostMapping("/{workOrderId}/charge")
  public ResponseEntity<Map<String, Object>> upsertCharge(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @PathVariable("workOrderId") long workOrderId,
      @RequestBody UpsertChargeReq req,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> service.upsertCharge(
        actor.tenantId(),
        workOrderId,
        req.version(),
        req.chargeMode(),
        req.payerType(),
        req.responsibilityReason(),
        req.materialFee(),
        req.laborFee(),
        req.vendorSettleAmount(),
        req.currency()));
  }

  @RequirePermission("asset:edit")
  @PostMapping("/{workOrderId}/charge/confirm-quote")
  public ResponseEntity<Map<String, Object>> confirmQuote(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @PathVariable("workOrderId") long workOrderId,
      @RequestBody ConfirmQuoteReq req,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> service.confirmQuote(actor.tenantId(), workOrderId, req.version()));
  }

  @RequirePermission("asset:edit")
  @GetMapping("/{workOrderId}/dispatches")
  public ResponseEntity<Map<String, Object>> listDispatches(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @PathVariable("workOrderId") long workOrderId,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> Map.of("items", service.listDispatchesByWorkOrder(actor.tenantId(), workOrderId)));
  }

  @RequirePermission("asset:edit")
  @PostMapping("/{workOrderId}/dispatches")
  public ResponseEntity<Map<String, Object>> createDispatch(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @PathVariable("workOrderId") long workOrderId,
      @RequestBody CreateDispatchReq req,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> service.createDispatch(
        actor.tenantId(),
        workOrderId,
        req.dispatchMode(),
        req.assigneeType(),
        req.assigneeId(),
        req.supplierId(),
        req.respondDeadlineAt(),
        req.warrantyDays()));
  }

  @RequirePermission("asset:edit")
  @GetMapping("/dispatch-pool")
  public ResponseEntity<Map<String, Object>> listPool(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @RequestParam(value = "limit", defaultValue = "30") int limit,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> Map.of("items", service.listOpenPoolSummaries(actor.tenantId(), limit)));
  }

  @RequirePermission("asset:edit")
  @PostMapping("/dispatches/{dispatchId}/claim")
  public ResponseEntity<Map<String, Object>> claimPool(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @PathVariable("dispatchId") long dispatchId,
      @RequestBody ClaimPoolReq req,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> service.claimPoolDispatch(
        actor.tenantId(), dispatchId, req.version(), req.assigneeType(), req.assigneeId(), req.supplierId()));
  }

  @RequirePermission("asset:edit")
  @PostMapping("/dispatches/{dispatchId}/checkin")
  public ResponseEntity<Map<String, Object>> checkin(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @PathVariable("dispatchId") long dispatchId,
      @RequestBody CheckinReq req,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> service.checkinDispatch(
        actor.tenantId(), dispatchId, req.version(), req.checkinLat(), req.checkinLng(), req.beforeFileIds()));
  }

  @RequirePermission("asset:edit")
  @PostMapping("/dispatches/{dispatchId}/complete")
  public ResponseEntity<Map<String, Object>> complete(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @PathVariable("dispatchId") long dispatchId,
      @RequestBody CompleteDispatchReq req,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> service.completeDispatch(
        actor.tenantId(), dispatchId, req.version(), req.afterFileIds()));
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
          .body(Map.of("code", "OPERATIONS_UNAVAILABLE", "message", "Operations service unavailable", "traceId", tid));
    }
  }
}
