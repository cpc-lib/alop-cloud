package com.company.alop.operations.interfaces.rest;

import com.company.alop.framework.common.error.BusinessException;
import com.company.alop.framework.common.tenant.TenantContext;
import com.company.alop.operations.application.service.WorkOrderBillingDispatchService;
import java.math.BigDecimal;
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

/**
 * External technician app-portal endpoints (/api/app/v1/technician/dispatches/**).
 * Enforces actor.userId() ownership isolation — ignores client-supplied assigneeId.
 */
@RestController
@RequestMapping("/api/app/v1/technician/dispatches")
public class AppTechnicianDispatchV1Controller {

  public static final String TENANT_CONTEXT_ATTR = "alop.tenantContext";

  private final WorkOrderBillingDispatchService service;

  public AppTechnicianDispatchV1Controller(WorkOrderBillingDispatchService service) {
    this.service = Objects.requireNonNull(service, "service must not be null");
  }

  public record ClaimReq(int version, String assigneeType, Long supplierId) {}

  public record CheckinReq(int version, BigDecimal checkinLat, BigDecimal checkinLng, String beforeFileIds) {}

  public record CompleteReq(int version, String afterFileIds) {}

  @GetMapping("/pool")
  public ResponseEntity<Map<String, Object>> listPool(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @RequestParam(value = "limit", defaultValue = "30") int limit,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> Map.of("items", service.listOpenPoolSummaries(actor.tenantId(), limit)));
  }

  @GetMapping("/mine")
  public ResponseEntity<Map<String, Object>> listMine(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @RequestParam(value = "limit", defaultValue = "30") int limit,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> Map.of("items",
        service.listDispatchesByAssignee(actor.tenantId(), actor.userId(), limit)));
  }

  @PostMapping("/{dispatchId}/claim")
  public ResponseEntity<Map<String, Object>> claim(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @PathVariable("dispatchId") long dispatchId,
      @RequestBody ClaimReq req,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    String aType = (req.assigneeType() == null || req.assigneeType().isBlank())
        ? "EXTERNAL_FREELANCER"
        : req.assigneeType();
    return execute(traceId, () -> service.claimPoolDispatch(
        actor.tenantId(), dispatchId, req.version(), aType, actor.userId(), req.supplierId()));
  }

  @PostMapping("/{dispatchId}/checkin")
  public ResponseEntity<Map<String, Object>> checkin(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @PathVariable("dispatchId") long dispatchId,
      @RequestBody CheckinReq req,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> {
      WorkOrderBillingDispatchService.DispatchView cur = service.getDispatch(actor.tenantId(), dispatchId);
      if (cur.assigneeId() == null || cur.assigneeId() != actor.userId()) {
        return null;
      }
      return service.checkinDispatch(
          actor.tenantId(), dispatchId, req.version(), req.checkinLat(), req.checkinLng(), req.beforeFileIds());
    }, true);
  }

  @PostMapping("/{dispatchId}/complete")
  public ResponseEntity<Map<String, Object>> complete(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @PathVariable("dispatchId") long dispatchId,
      @RequestBody CompleteReq req,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> {
      WorkOrderBillingDispatchService.DispatchView cur = service.getDispatch(actor.tenantId(), dispatchId);
      if (cur.assigneeId() == null || cur.assigneeId() != actor.userId()) {
        return null;
      }
      return service.completeDispatch(actor.tenantId(), dispatchId, req.version(), req.afterFileIds());
    }, true);
  }

  @FunctionalInterface
  private interface Action<T> { T run(); }

  private static ResponseEntity<Map<String, Object>> execute(String traceId, Action<?> action) {
    return execute(traceId, action, false);
  }

  private static ResponseEntity<Map<String, Object>> execute(
      String traceId, Action<?> action, boolean denyOnNull) {
    String tid = (traceId != null && !traceId.isBlank()) ? traceId.trim() : UUID.randomUUID().toString();
    try {
      Object data = action.run();
      if (denyOnNull && data == null) {
        return ResponseEntity.status(HttpStatus.FORBIDDEN)
            .body(Map.of("code", "DISPATCH_ACCESS_DENIED", "message", "Dispatch belongs to another assignee", "traceId", tid));
      }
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
          .body(Map.of("code", "OPERATIONS_UNAVAILABLE", "message", "Technician service unavailable", "traceId", tid));
    }
  }
}
