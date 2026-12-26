package cc.ivera.alop.operations.interfaces.rest;

import cc.ivera.alop.framework.common.error.BusinessException;
import cc.ivera.alop.framework.common.tenant.TenantContext;
import cc.ivera.alop.framework.common.web.ApiEnvelope;
import cc.ivera.alop.operations.application.service.WorkOrderBillingDispatchService;
import java.math.BigDecimal;
import java.util.List;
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

  public record DispatchItemsResponse<T>(List<T> items) {}

  @GetMapping("/pool")
  public ResponseEntity<ApiEnvelope<DispatchItemsResponse<WorkOrderBillingDispatchService.PoolSummaryView>>> listPool(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @RequestParam(value = "limit", defaultValue = "30") int limit,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> new DispatchItemsResponse<>(service.listOpenPoolSummaries(actor.tenantId(), limit)));
  }

  @GetMapping("/mine")
  public ResponseEntity<ApiEnvelope<DispatchItemsResponse<WorkOrderBillingDispatchService.DispatchView>>> listMine(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @RequestParam(value = "limit", defaultValue = "30") int limit,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> new DispatchItemsResponse<>(
        service.listDispatchesByAssignee(actor.tenantId(), actor.userId(), limit)));
  }

  @PostMapping("/{dispatchId}/claim")
  public ResponseEntity<ApiEnvelope<WorkOrderBillingDispatchService.DispatchView>> claim(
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
  public ResponseEntity<ApiEnvelope<WorkOrderBillingDispatchService.DispatchView>> checkin(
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
  public ResponseEntity<ApiEnvelope<WorkOrderBillingDispatchService.CompleteDispatchResult>> complete(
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

  private static <T> ResponseEntity<ApiEnvelope<T>> execute(String traceId, Action<T> action) {
    return execute(traceId, action, false);
  }

  private static <T> ResponseEntity<ApiEnvelope<T>> execute(
      String traceId, Action<T> action, boolean denyOnNull) {
    String tid = (traceId != null && !traceId.isBlank()) ? traceId.trim() : UUID.randomUUID().toString();
    try {
      T data = action.run();
      if (denyOnNull && data == null) {
        return ResponseEntity.status(HttpStatus.FORBIDDEN)
            .body(ApiEnvelope.error("DISPATCH_ACCESS_DENIED", "Dispatch belongs to another assignee", tid));
      }
      return ResponseEntity.ok(ApiEnvelope.ok(data, tid));
    } catch (BusinessException ex) {
      return ResponseEntity.status(HttpStatus.valueOf(ex.error().httpStatus()))
          .body(ApiEnvelope.error(ex.error().code(), ex.getMessage(), tid));
    } catch (IllegalArgumentException ex) {
      return ResponseEntity.badRequest()
          .body(ApiEnvelope.error("INVALID_ARGUMENT", ex.getMessage(), tid));
    } catch (RuntimeException ex) {
      return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
          .body(ApiEnvelope.error("OPERATIONS_UNAVAILABLE", "Technician service unavailable", tid));
    }
  }
}
